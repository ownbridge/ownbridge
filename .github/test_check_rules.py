# Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
# SPDX-License-Identifier: Apache-2.0
"""Shows that check_rules.py finds what it should. A check that cannot fail is worth nothing."""
import contextlib
import io
import pathlib
import shutil
import tempfile
import unittest

import check_rules as rules

DUMP = '''N: android=http://schemas.android.com/apk/res/android (line=2)
  E: manifest (line=2)
    A: package="app.ownbridge" (Raw: "app.ownbridge")
      E: application (line=30)
        A: http://schemas.android.com/apk/res/android:name(0x01010003)="app.ownbridge.App" (Raw: "app.ownbridge.App")
          E: activity (line=36)
            A: http://schemas.android.com/apk/res/android:name(0x01010003)="app.ownbridge.HomeActivity" (Raw: "app.ownbridge.HomeActivity")
            A: http://schemas.android.com/apk/res/android:exported(0x01010010)=true
              E: intent-filter (line=43)
                  E: action (line=44)
                    A: http://schemas.android.com/apk/res/android:name(0x01010003)="android.intent.action.MAIN" (Raw: "android.intent.action.MAIN")
          E: activity (line=54)
            A: http://schemas.android.com/apk/res/android:name(0x01010003)="app.ownbridge.SettingsActivity" (Raw: "app.ownbridge.SettingsActivity")
            A: http://schemas.android.com/apk/res/android:exported(0x01010010)=false
          E: service (line=60)
            A: http://schemas.android.com/apk/res/android:name(0x01010003)="app.ownbridge.Listener" (Raw: "app.ownbridge.Listener")
            A: http://schemas.android.com/apk/res/android:permission(0x01010006)="android.permission.BIND" (Raw: "android.permission.BIND")
            A: http://schemas.android.com/apk/res/android:exported(0x01010010)=(type 0x12)0xffffffff
'''
LISTED = '''# a comment
activity app.ownbridge.HomeActivity no-permission
service app.ownbridge.Listener android.permission.BIND
'''


class CheckRulesTest(unittest.TestCase):
    def java(self, code):
        return rules.java_faults('A.java', code)

    def test_clean_code_passes(self):
        self.assertEqual([], self.java('int a = 1; // Log.d( is fine in a comment\n/* System.out */ String s = "// x";'))

    def test_logging_is_found_with_its_line(self):
        self.assertEqual(['A.java:2: writes to the log'], self.java('int a;\nLog.d("t", text);'))
        self.assertTrue(self.java('import android.util.Log;'))
        self.assertTrue(self.java('System.out.println(text);'))
        self.assertTrue(self.java('failed.printStackTrace();'))

    def test_a_dialog_is_not_a_log(self):
        self.assertEqual([], self.java('dialog.d(); catalog.i(1); MyLog x;'))

    def test_code_after_a_quoted_comment_sign_is_still_read(self):
        self.assertTrue(self.java('String s = "http://x"; Log.e("t", s);'))

    def test_asking_for_a_key_the_unsure_way_is_found(self):
        self.assertTrue(self.java('return store.containsAlias(alias);'))
        self.assertTrue(self.java('return open()\n    .isKeyEntry(alias);'))
        self.assertEqual([], self.java('return store.getKey(alias, null) != null; // not containsAlias('))

    def test_the_clipboard_is_found(self):
        self.assertTrue(self.java('getSystemService(ClipboardManager.class)'))

        self.assertTrue(self.java('getSystemService("clipboard")'))

    def test_other_ways_round_are_found(self):
        self.assertTrue(self.java('import java.util.logging.Logger;'))
        self.assertTrue(self.java('registerReceiver(r, filter, Context.RECEIVER_EXPORTED);'))
        self.assertEqual([], self.java('registerReceiver(r, filter, Context.RECEIVER_NOT_EXPORTED);'))
        self.assertTrue(self.java('SearchView box = new SearchView(home);'))

    def test_a_pending_intent_must_be_immutable(self):
        self.assertTrue(self.java('PendingIntent.getActivity(this, 0, intent, 0);'))
        self.assertTrue(self.java('PendingIntent.getService(this, 0, i, PendingIntent.FLAG_MUTABLE);'))
        self.assertEqual([], self.java('PendingIntent.getActivity(this, 0, intent,\n PendingIntent.FLAG_IMMUTABLE);'))

    def test_a_text_field_in_code_must_not_teach_the_keyboard(self):
        self.assertTrue(self.java('EditText f = new EditText(home);'))
        self.assertEqual([], self.java('EditText f = new EditText(home);\n'
                                       'f.setImeOptions(f.getImeOptions() | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);'))

    def test_one_field_set_twice_does_not_cover_for_another(self):
        flag = '.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);'
        self.assertEqual(1, len(self.java('EditText a = new EditText(home); EditText b = new EditText(home);'
                                          f'a{flag} a{flag}')))
        self.assertTrue(self.java('add(new EditText(home));'))
        self.assertEqual([], self.java('EditText a = new EditText(home); EditText b = new EditText(home);'
                                       f'a{flag} b{flag}'))
        self.assertTrue(self.java('EditText f = new EditText(home); EditText b = new EditText(home);\n'
                                  f'b{flag}\nEditText f = new EditText(home); f{flag}'))
        self.assertTrue(self.java('EditText f = new android.widget.EditText(home);'))
        self.assertTrue(self.java('View f = new AutoCompleteTextView(home);'))

    def test_a_provider_guarded_only_for_reading_says_so(self):
        dump = DUMP.replace(':permission(0x01010006)', ':readPermission(0x01010007)')
        self.assertIn('service app.ownbridge.Listener read=android.permission.BIND write=no-permission',
                      rules.exported_parts(dump))

    def test_a_text_field_in_a_layout_must_not_teach_the_keyboard(self):
        self.assertTrue(rules.layout_faults('a.xml', '<EditText\n android:hint="x" />'))
        self.assertEqual([], rules.layout_faults(
            'a.xml', '<EditText android:imeOptions="flagNoExtractUi|flagNoPersonalizedLearning" />'))
        self.assertTrue(rules.layout_faults(
            'a.xml', '<SearchView android:imeOptions="flagNoPersonalizedLearning" />'))
        self.assertTrue(rules.layout_faults(
            'a.xml', '<!-- flagNoPersonalizedLearning --><EditText android:hint="x" />'))

    def test_the_listed_parts_pass(self):
        self.assertEqual([], rules.part_faults(LISTED, DUMP))

    def test_a_new_exported_part_is_found(self):
        self.assertEqual(['exported but not in the list: service app.ownbridge.Listener android.permission.BIND'],
                         rules.part_faults(LISTED.replace('service', '# service'), DUMP))

    def test_a_part_that_lost_its_permission_is_found(self):
        lost = '\n'.join(line for line in DUMP.splitlines() if ':permission(' not in line)
        self.assertEqual(2, len(rules.part_faults(LISTED, lost)))

    def listener(self, exported='false', access='NOTIFICATION_LISTENER_SERVICE'):
        return (DUMP.replace('"android.permission.BIND"', f'"android.permission.BIND_{access}"')
                .replace('(type 0x12)0xffffffff', exported))

    def test_special_access_is_found_also_when_the_part_is_not_exported(self):
        for exported in ('false', 'true', '(type 0x12)0xffffffff'):
            self.assertEqual(
                ['special access that is not in the list: service app.ownbridge.Listener '
                 'android.permission.BIND_NOTIFICATION_LISTENER_SERVICE'],
                rules.access_faults('# nothing', self.listener(exported)))

    def test_listed_special_access_passes_and_a_stale_line_does_not(self):
        line = 'service app.ownbridge.Listener android.permission.BIND_NOTIFICATION_LISTENER_SERVICE'
        self.assertEqual([], rules.access_faults(line, self.listener()))
        self.assertEqual([f'in the list of special access but not in the app: {line}'],
                         rules.access_faults(line, DUMP))

    def test_the_never_list_fails_even_when_it_is_listed(self):
        for access in ('ACCESSIBILITY_SERVICE', 'DEVICE_ADMIN', 'VPN_SERVICE', 'AUTOFILL_SERVICE',
                       'CREDENTIAL_PROVIDER_SERVICE', 'INCALL_SERVICE', 'SCREENING_SERVICE',
                       'CALL_REDIRECTION_SERVICE', 'TELECOM_CONNECTION_SERVICE'):
            line = f'service app.ownbridge.Listener android.permission.BIND_{access}'
            self.assertEqual([f'on the never list: {line}'], rules.access_faults(line, self.listener(access=access)))

    def test_a_permission_on_the_whole_app_counts_for_its_parts(self):
        app = '(Raw: "app.ownbridge.App")\n'
        line = '\n'.join(l for l in DUMP.replace(app, app + '        A: http://schemas.android.com/apk/res/android:'
                         'permission(0x01010006)="android.permission.BIND_VPN_SERVICE" (Raw: "x")\n').splitlines()
                         if 'permission.BIND"' not in l)
        self.assertIn('on the never list: service app.ownbridge.Listener android.permission.BIND_VPN_SERVICE',
                      rules.access_faults('', line))

    def test_a_permission_that_is_not_written_out_is_an_error(self):
        with self.assertRaises(ValueError):
            rules.access_faults('', DUMP.replace('"android.permission.BIND" (Raw: "android.permission.BIND")', '@0x7f0e0001'))

    def test_the_access_command_fails_the_build(self):
        with tempfile.TemporaryDirectory() as folder:
            listed, dump = pathlib.Path(folder, 'listed'), pathlib.Path(folder, 'dump')
            listed.write_text('')
            dump.write_text(self.listener())
            with contextlib.redirect_stdout(io.StringIO()), self.assertRaises(SystemExit):
                rules.main(['access', str(listed), str(dump)])

    def test_network_code_is_found_except_in_the_door(self):
        for code in ('import java.net.URL;', 'import java.net.*;', 'new java.net.Socket();', 'WebView page;',
                     'import javax.net.ssl.HttpsURLConnection;', 'import android.webkit.WebSettings;',
                     'address.openStream();', 'import android.net.*;', 'import java.nio.channels.*;',
                     'player.setDataSource(address);', 'new ProcessBuilder("curl");', 'android.system.Os.socket();', 'getSystemService(DownloadManager.class);',
                     'import android.net.ConnectivityManager; Network n; android.net.Network m;'):
            self.assertTrue(self.java(code), code)
            self.assertEqual([], rules.java_faults('Door.java', code, is_door=True))
        self.assertEqual([], self.java('import java.net.URLEncoder; import android.net.Uri;'))

    def folder(self, **files):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        java = pathlib.Path(folder.name, 'java')
        java.mkdir()
        for name, code in files.items():
            (java / f'{name}.java').write_text(code)
        return folder.name

    def test_the_door_must_be_there_and_layouts_as_expected(self):
        self.assertEqual([], rules.source_faults(self.folder(Door='java.net.URL a;'), False, 'Door.java'))
        self.assertTrue(rules.source_faults(self.folder(A='int a;'), False, 'Door.java'))
        self.assertTrue(rules.source_faults(self.folder(A='java.net.URL a;', Door=''), False, 'Door.java'))
        self.assertTrue(rules.source_faults(self.folder(A='int a;')))

    def test_a_new_way_out_is_found_and_so_is_one_more_of_the_same(self):
        root = self.folder(A='new Intent(Intent.ACTION_VIEW, a); // ACTION_SEND\nString s = "android.intent.action.SEND";')
        self.assertEqual([], rules.way_out_faults('A.java ACTION_VIEW 1\nA.java SEND 1', root))
        self.assertEqual(2, len(rules.way_out_faults('A.java ACTION_VIEW 2\nA.java SEND 1', root)))
        self.assertEqual(1, len(rules.way_out_faults('A.java ACTION_VIEW 1', root)))
        self.assertTrue(rules.way_out_faults('', '/nonexistent'))

    def test_a_way_out_is_found_in_every_folder_and_of_every_kind(self):
        clean = self.folder(A='int a;')
        for code in ('bindService(a, b, c);', 'startService(a);', 'Intent.ACTION_CREATE_DOCUMENT', 'new Slip(a, b, c);',
                     'Intent.ACTION_INSERT_OR_EDIT', 'Intent.ACTION_TRANSLATE', 'startIntentSender(a, null, 0, 0, 0);',
                     'apps.startShortcut(a, null, null);', 'Settings.ACTION_APP_NOTIFICATION_SETTINGS'):
            self.assertEqual(1, len(rules.way_out_faults('', clean, self.folder(B=code))), code)
        self.assertEqual([], rules.way_out_faults('', clean, clean))

    def asks(self, element, more=''):
        name = 'http://schemas.android.com/apk/res/android'
        return (f'  E: manifest (line=2)\n{more}      E: {element} (line=5)\n'
                f'        A: {name}:name(0x01010003)="android.permission.INTERNET" (Raw: "x")\n')

    def test_a_permission_is_found_in_every_way_of_asking(self):
        for element in ('uses-permission', 'uses-permission-sdk-23', 'uses-permission-sdk-m'):
            dump = self.asks(element)
            self.assertEqual(1, len(rules.permission_faults('', dump)))
            self.assertEqual([], rules.permission_faults('android.permission.INTERNET', dump))
            self.assertEqual(['this app may never have android.permission.INTERNET'], rules.permission_faults(
                'android.permission.INTERNET', dump, 'android.permission.INTERNET'))
        self.assertEqual(1, len(rules.permission_faults('android.permission.INTERNET', self.asks('activity'))))
        with self.assertRaises(ValueError):
            rules.permission_faults('', 'nothing useful')

    def test_a_shared_user_is_found(self):
        shared = '    A: http://schemas.android.com/apk/res/android:sharedUserId(0x0101000b)="app.x" (Raw: "app.x")\n'
        self.assertEqual(1, len(rules.permission_faults(
            'android.permission.INTERNET', self.asks('uses-permission', shared))))

    def test_the_permissions_command_fails_the_build(self):
        with tempfile.TemporaryDirectory() as folder:
            listed, dump = pathlib.Path(folder, 'listed'), pathlib.Path(folder, 'dump')
            listed.write_text('android.permission.INTERNET')
            dump.write_text(self.asks('uses-permission'))
            with contextlib.redirect_stdout(io.StringIO()):
                rules.main(['permissions', str(listed), str(dump)])
                with self.assertRaises(SystemExit):
                    rules.main(['permissions', str(listed), str(dump), 'never=android.permission.INTERNET'])
                with self.assertRaises(SystemExit): # An empty one must not switch the ban off.
                    rules.main(['permissions', str(listed), str(dump), 'never='])

    def test_an_unreadable_dump_is_an_error_and_not_a_pass(self):
        with self.assertRaises(ValueError):
            rules.exported_parts('nothing useful')

    def test_the_clipboard_is_only_for_the_file_that_was_named(self):
        with tempfile.TemporaryDirectory() as folder:
            code = pathlib.Path(folder, 'java')
            code.mkdir()
            (code / 'Results.java').write_text('ClipboardManager board;')
            self.assertEqual(1, len(rules.source_faults(folder, False)))
            self.assertEqual([], rules.source_faults(folder, False, clipboard='Results.java'))
            (code / 'Other.java').write_text('ClipboardManager board; void a() { Log.d("a", "b"); }')
            self.assertEqual(2, len(rules.source_faults(folder, False, clipboard='Results.java')))
            self.assertEqual(1, len(rules.source_faults(folder, False, clipboard='Gone.java')))

    def test_the_bench_stays_behind_its_fence(self):
        real = pathlib.Path(__file__).resolve().parent.parent
        self.assertEqual([], rules.fence_faults(real))
        self.assertTrue(rules.fence_faults('/nonexistent'))
        breaks = {
            'app/build.gradle': ('dependencies {', "dependencies { implementation project(':bench')"),
            'comms/src/main/java/app/ownbridge/comms/Door.java': ('import java.net.URL;',
                                                                 'import app.ownbridge.bench.Mask;'),
            'bench/build.gradle': ('it.enable = false', 'it.enable = true'),
            '.github/workflows/build.yml': ('sign release-unsigned.apk ownbridge.apk', 'sign bench.apk x.apk'),
        }
        for name, (old, new) in breaks.items():
            with tempfile.TemporaryDirectory() as folder:
                for part in ('app', 'comms', 'link', 'bench/build.gradle', 'build.gradle', '.github/workflows'):
                    copy = pathlib.Path(folder, part)
                    copy.parent.mkdir(parents=True, exist_ok=True)
                    if (real / part).is_dir():
                        shutil.copytree(real / part, copy, ignore=shutil.ignore_patterns('build'))
                    else:
                        shutil.copy(real / part, copy)
                self.assertEqual([], rules.fence_faults(folder))
                broken = pathlib.Path(folder, name)
                text = broken.read_text(encoding='utf-8')
                self.assertIn(old, text)
                broken.write_text(text.replace(old, new), encoding='utf-8')
                self.assertEqual(1, len(rules.fence_faults(folder)), name)

    def test_an_empty_folder_is_a_fault(self):
        self.assertTrue(rules.source_faults('/nonexistent'))


if __name__ == '__main__':
    unittest.main()
