# Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
# SPDX-License-Identifier: Apache-2.0
"""Fails the build when the app breaks one of the written safety rules (see CONTRIBUTING.md).

  check_rules.py source <folder of app/src/main> [no-layouts] [door=<File.java>] [clipboard=<File.java>]
      Reads the code and the layouts. "no-layouts" is for a folder that has none, or it fails on finding none:
      - no logging. What an app writes to the log can be read by a computer on the USB cable.
      - no clipboard. Other apps and the keyboard can read it. Only the bench may, in the one file named: all
        that is in there is made up.
      - every PendingIntent is immutable, so the app that receives it cannot change it.
      - every text field asks the keyboard not to learn from what is typed.
      - no containsAlias. Android also says no there when its key store is only in trouble.
      - no network code and no web page, except in the one file named as the door.

  check_rules.py ways-out <ways-out.txt> <folder of app/src/main> [more folders of the same app]
      An app without internet can still ask another app to open an address, to search, to share or to save, or
      talk to a service of another app. Another app's own link or shortcut counts too. Compares the usual ways to do that with the list, with how often each is
      there. "Slip" is a place that makes what goes to Comms. It finds what people write by habit, not somebody
      who hides it. That is what the review is for.

  check_rules.py fence <top folder of the repository>
      The bench is a side app for trying AIs. It has internet, outside libraries and a throwaway key, so nothing in
      the core, in Comms or in the link may use anything from it, and the jobs that sign and release may not name it.

  check_rules.py permissions <permissions.txt> <manifest dump> [never=<permission>]
      Compares what the finished app asks for, in any of Android's ways of asking, with the list. A
      permission named as never fails even if it is on the list. Two apps with the same signing key could share
      their permissions through a sharedUserId, so that fails too.

  check_rules.py parts <exported.txt> <manifest dump>
      Compares the app parts that other apps can start with the list in exported.txt. The dump is what
      "aapt2 dump xmltree --file AndroidManifest.xml app.apk" prints, so it is the finished app that is
      checked, with whatever a library may have added.

  check_rules.py access <special-access.txt> <manifest dump>
      Some access is not a permission the app asks for, but a part that Android connects to: reading
      notifications, the accessibility service, a VPN. Each asks Android for a permission named BIND_...
      Compares those parts, exported or not, with the list in special-access.txt. What is in
      NEVER_ACCESS fails even if it is on the list.

It reads text and does not understand Java. It catches slips, not someone who wants to hide something.
"""
import pathlib
import re
import sys

NO_LEARNING_CODE = 'IME_FLAG_NO_PERSONALIZED_LEARNING'
NO_LEARNING_LAYOUT = 'flagNoPersonalizedLearning'
# The never list, as far as it is this kind of access. Say why in public before taking one off.
NEVER_ACCESS = {f'android.permission.BIND_{name}' for name in (
    'ACCESSIBILITY_SERVICE', 'DEVICE_ADMIN', 'VPN_SERVICE', 'AUTOFILL_SERVICE', 'CREDENTIAL_PROVIDER_SERVICE',
    'INCALL_SERVICE', 'SCREENING_SERVICE', 'CALL_REDIRECTION_SERVICE', 'TELECOM_CONNECTION_SERVICE')}
PARTS = ('activity', 'activity-alias', 'service', 'receiver', 'provider')
CLIPBOARD = 'uses the clipboard'
FORBIDDEN = (
    (re.compile(r'\bandroid\.util\.Log\b|\bjava\.util\.logging\b|\bLog\.(?:v|d|i|w|e|wtf|println)\s*\('), 'writes to the log'),
    (re.compile(r'\bSystem\.(?:out|err)\b|\.printStackTrace\s*\('), 'writes to the log'),
    (re.compile(r'\bClipboardManager\b|\bCLIPBOARD_SERVICE\b|"clipboard"'), CLIPBOARD),
    (re.compile(r'\bFLAG_MUTABLE\b'), 'makes a PendingIntent that others can change'),
    (re.compile(r'\bRECEIVER_EXPORTED\b'), 'listens to other apps in code, where exported.txt does not see it'),
    (re.compile(r'\.(?:containsAlias|isKeyEntry)\s*\('),
     'asks for a key in a way that also says no when the key store is in trouble (see SureKeys)'),
    (re.compile(r'\bSearchView\b'), 'uses a SearchView, whose text field cannot be checked'),
)
NETWORK = re.compile(
    r'\bjava\.net\.(?!URLEncoder\b|URLDecoder\b)|\bjavax\.net\b|\bandroid\.webkit\b|\bandroid\.net\.http\b'
    r'|\bandroid\.net\.(?:ssl|Network|LocalSocket|TrafficStats|VpnService)|\bjava\.nio\.channels\.\w*(?:Socket|Datagram)'
    r'|\bWebView\b|\bDownloadManager\b|\bDOWNLOAD_SERVICE\b|"download"|\bopenConnection\s*\(|\bopenStream\s*\('
    r'|\bOkHttp\w*|\bCronet\w*|\bimport\s+(?:java\.nio\.channels|android\.net|android\.system)\.\*'
    r'|\bLocalSocket\b|\bsetDataSource\s*\(|\bandroid\.system\.Os\b|\bProcessBuilder\b|\bgetRuntime\s*\(')
WAY_OUT = re.compile(r'\b(ACTION_(?:VIEW|WEB_SEARCH|SEARCH|SEND|SENDTO|SEND_MULTIPLE|PROCESS_TEXT|ASSIST|DIAL|CALL|INSERT|INSERT_OR_EDIT'
                     r'|EDIT|TRANSLATE|DEFINE|CREATE_DOCUMENT|OPEN_DOCUMENT_TREE))\b'
                     r'|"android\.intent\.action\.(\w+)"|\b(parseUri)\s*\(|\b(sendBroadcast\w*)\s*\('
                     r'|\b((?:bind|start|startForeground)Service\w*)\s*\(|\bnew\s+(Slip)\s*\('
                     r'|(?<!void )\b(startIntentSender\w*)\s*\(|\.(startShortcut)\s*\('
                     r'|\b(ACTION_APP_NOTIFICATION_SETTINGS)\b')


def without_comments(code):
    """The code with its comments blanked out, line numbers kept. Text in quotes stays."""
    pattern = re.compile(r'"(?:\\.|[^"\\\n])*"|\'(?:\\.|[^\'\\\n])*\'|/\*.*?\*/|//[^\n]*', re.S)

    def blank(match):
        text = match.group(0)
        return re.sub(r'[^\n]', ' ', text) if text.startswith('/') else text

    return pattern.sub(blank, code)


def statement_at(code, start):
    """From here to the end of the statement."""
    end = code.find(';', start)
    return code[start:] if end < 0 else code[start:end]


def java_faults(name, text, is_door=False, may_copy=False):
    code = without_comments(text)
    faults = []

    def fault(at, what):
        faults.append(f'{name}:{code.count(chr(10), 0, at) + 1}: {what}')

    for pattern, what in FORBIDDEN:
        if may_copy and what == CLIPBOARD:
            continue
        for match in pattern.finditer(code):
            fault(match.start(), what)
    if not is_door:
        for match in NETWORK.finditer(code):
            fault(match.start(), 'network code outside the door')
    for match in re.finditer(r'\bPendingIntent\s*\.\s*get\w+\s*\(', code):
        if 'FLAG_IMMUTABLE' not in statement_at(code, match.start()):
            fault(match.start(), 'a PendingIntent without FLAG_IMMUTABLE')
    made = list(re.finditer(r'(?:\b(\w+)\s*=\s*)?\bnew\s+(?:\w+\.)*\w*(?:EditText|AutoCompleteTextView)\s*\(',
                            code))
    for match in made:
        field = match.group(1)  # A field that is given no name cannot be followed, so it is a fault too.
        # Up to where another field gets the same name, which may be in another method.
        end = min((m.start() for m in made if m.group(1) == field and m.start() > match.start()),
                  default=len(code))
        if not field or not re.search(rf'\b{field}\s*\.\s*setImeOptions\s*\([^;]*{NO_LEARNING_CODE}',
                                      code[match.end():end]):
            fault(match.start(), f'a text field without {NO_LEARNING_CODE}')
    return faults


def layout_faults(name, text):
    code = re.sub(r'<!--.*?-->', lambda m: re.sub(r'[^\n]', ' ', m.group(0)), text, flags=re.S)
    return [f'{name}:{code.count(chr(10), 0, m.start()) + 1}: a text field without {NO_LEARNING_LAYOUT}'
            for m in re.finditer(r'<(?:\w+\.)*\w*(EditText|AutoCompleteTextView|SearchView)\b[^>]*>', code)
            if NO_LEARNING_LAYOUT not in m.group(0) or m.group(1) == 'SearchView']


def source_faults(root, with_layouts=True, door=None, clipboard=None):
    root = pathlib.Path(root)
    code = sorted(root.glob('java/**/*.java'))
    layouts = sorted(root.glob('res/layout*/*.xml'))
    if not code or bool(layouts) != with_layouts:
        return [f'{root}: no code, or not the layouts that were expected, so nothing was checked']
    for named in filter(None, (door, clipboard)):
        if [file.name for file in code].count(named) != 1:
            return [f'{root}: there must be exactly one {named}']
    faults = []
    for file in code:
        faults += java_faults(file.name, file.read_text(encoding='utf-8'), file.name == door,
                              file.name == clipboard)
    for file in layouts:
        faults += layout_faults(file.name, file.read_text(encoding='utf-8'))
    return faults


def fence_faults(root):
    """Where the bench is used by something that goes on a real phone, or by the jobs that sign and release."""
    root, faults = pathlib.Path(root), []
    if not (root / 'bench/build.gradle').is_file():
        return ['there is no bench, so nothing was checked']
    files = [root / 'app/build.gradle', root / 'comms/build.gradle', root / 'build.gradle']
    for folder in ('app/src', 'comms/src', 'link'):
        files += [file for file in sorted((root / folder).rglob('*')) if file.suffix in ('.java', '.xml', '.kt')]
    if len(files) < 20:
        return ['the code of the two apps was not found, so nothing was checked']
    for file in files:
        for number, line in enumerate(file.read_text(encoding='utf-8').splitlines(), 1):
            if re.search(r'\bbench\b', line, re.I):
                faults.append(f'{file.relative_to(root)}:{number}: uses or names the bench')
    bench = without_comments((root / 'bench/build.gradle').read_text(encoding='utf-8'))
    if not re.search(r"withBuildType\('release'\)\)\s*\{\s*it\.enable\s*=\s*false\s*\}", bench):
        faults.append('bench/build.gradle: the release build must be off')
    workflow = (root / '.github/workflows/build.yml').read_text(encoding='utf-8')
    jobs = dict(re.findall(r'(?ms)^  (\w+):\n(.*?)(?=^  \w+:\n|\Z)', workflow.split('\njobs:\n', 1)[-1]))
    for job in ('sign', 'release'):
        if job not in jobs:
            faults.append(f'build.yml: the job {job} was not found')
        elif re.search(r'bench', jobs[job], re.I):
            faults.append(f'build.yml: the job {job} names the bench')
    handed = re.search(r'(?s)name: release-unsigned\n(.*?)retention-days', jobs.get('check', ''))
    if not handed or 'bench' in handed.group(1).lower():
        faults.append('build.yml: what is handed on to be signed was not found, or holds the bench')
    return faults


def ways_out(*roots):
    """Each way out of the app, as 'File.java way count'."""
    found = {}
    for file in (file for root in roots for file in sorted(pathlib.Path(root).glob('java/**/*.java'))):
        for match in WAY_OUT.finditer(without_comments(file.read_text(encoding='utf-8'))):
            place = f'{file.name} {next(filter(None, match.groups()))}'
            found[place] = found.get(place, 0) + 1
    return {f'{place} {count}' for place, count in found.items()}


def way_out_faults(listed, *roots):
    for root in roots:
        if not list(pathlib.Path(root).glob('java/**/*.java')):
            return [f'{root}: no code found, so nothing was checked']
    allowed, found = lines_of(listed), ways_out(*roots)
    return ([f'a way out of the app that is not in the list: {way}' for way in sorted(found - allowed)]
            + [f'in the list of ways out but not in the code: {way}' for way in sorted(allowed - found)])


def permission_faults(listed, dump, never=None):
    asked, element, faults = set(), None, []
    seen_manifest = False
    for line in dump.splitlines():
        start = re.match(r'\s*E: (\S+)', line)
        if start:
            element = start.group(1)
            seen_manifest |= element == 'manifest'
            continue
        attribute = re.match(r'\s*A: (?:\S*:)?(name|sharedUserId)\(0x[0-9a-f]+\)=(.*)', line)
        if not attribute:
            continue
        if attribute.group(1) == 'sharedUserId':
            faults.append('the app has a sharedUserId, so it could share permissions with another app')
        elif element and element.startswith('uses-permission'):
            quoted = re.match(r'"([^"]*)"', attribute.group(2).strip())
            if not quoted:
                raise ValueError(f'a permission that is not written out: {attribute.group(2)}')
            asked.add(quoted.group(1))
    if not seen_manifest:
        raise ValueError('no manifest found in the dump, so nothing was checked')
    allowed = lines_of(listed)
    if never and never in asked | allowed:
        faults.append(f'this app may never have {never}')
    return (faults + [f'a permission that is not in the list: {each}' for each in sorted(asked - allowed)]
            + [f'in the list of permissions but not asked for: {each}' for each in sorted(allowed - asked)])


def all_parts(dump):
    """Every part of the app, with what the manifest says of it. Raises if the dump makes no sense."""
    parts = []
    current = None
    application = {}
    for line in dump.splitlines():
        element = re.match(r'\s*E: (\S+)', line)
        if element:
            current = None
            if element.group(1) in PARTS:
                current = {'kind': element.group(1)}
                parts.append(current)
            elif element.group(1) == 'application':
                current = application
            continue
        attribute = re.match(r'\s*A: (?:\S*:)?(name|exported|permission|readPermission|writePermission)'
                             r'\(0x[0-9a-f]+\)=(.*)', line)
        if current is not None and attribute:
            value = attribute.group(2).strip()
            quoted = re.match(r'"([^"]*)"', value)
            if not quoted and attribute.group(1).lower().endswith('permission'):
                # A text from the resources can differ per phone, so it says nothing sure.
                raise ValueError(f'a permission that is not written out: {value}')
            current[attribute.group(1)] = quoted.group(1) if quoted else value
    if not parts:
        raise ValueError('no app parts found in the manifest dump, so nothing was checked')
    if 'permission' in application:  # Android gives it to every part that names none of its own.
        for part in parts:
            part.setdefault('permission', application['permission'])
    return parts


def exported_parts(dump):
    """Each part that other apps can start, as 'kind name permission'."""
    found = []
    for part in all_parts(dump):
        exported = part.get('exported', 'false')
        if exported not in ('true', 'false') and not exported.startswith('(type 0x12)'):
            raise ValueError(f'cannot read whether {part} is exported')
        if exported == 'true' or exported.lower().startswith('(type 0x12)0xffffffff'):
            guard = part.get('permission', 'no-permission')
            if 'readPermission' in part or 'writePermission' in part:
                guard = (f"read={part.get('readPermission', guard)} "
                         f"write={part.get('writePermission', guard)}")
            found.append(f"{part['kind']} {part['name']} {guard}")
    return sorted(found)


def special_access(dump):
    """Each part that asks for a BIND_ permission, so Android can give it special access."""
    return sorted(f"{part['kind']} {part['name']} {part['permission']}" for part in all_parts(dump)
                  if '.permission.BIND_' in part.get('permission', ''))


def lines_of(listed):
    return {line.strip() for line in listed.splitlines() if line.strip() and not line.startswith('#')}


def access_faults(listed, dump):
    allowed = lines_of(listed)
    found = set(special_access(dump))
    return ([f'on the never list: {part}' for part in sorted(found) if part.split()[-1] in NEVER_ACCESS]
            + [f'special access that is not in the list: {part}' for part in sorted(found - allowed)]
            + [f'in the list of special access but not in the app: {part}' for part in sorted(allowed - found)])


def part_faults(listed, dump):
    allowed = lines_of(listed)
    found = set(exported_parts(dump))
    return ([f'exported but not in the list: {part}' for part in sorted(found - allowed)]
            + [f'in the list but not exported: {part}' for part in sorted(allowed - found)])


def main(arguments):
    kind, rest = arguments[0] if arguments else '', arguments[1:]
    options = dict(each.split('=', 1) for each in rest if re.match(r'(?:door|never|clipboard)=.', each))
    plain = [each for each in rest if each.split('=', 1)[0] not in options and each != 'no-layouts']
    checks = {'parts': part_faults, 'access': access_faults}
    if kind == 'source' and len(plain) == 1:
        faults = source_faults(plain[0], 'no-layouts' not in rest, options.get('door'),
                               options.get('clipboard'))
    elif kind == 'fence' and len(plain) == 1:
        faults = fence_faults(plain[0])
    elif kind == 'ways-out' and len(plain) >= 2:
        faults = way_out_faults(pathlib.Path(plain[0]).read_text(encoding='utf-8'), *plain[1:])
    elif kind in checks and len(plain) == 2:
        faults = checks[kind](*(pathlib.Path(file).read_text(encoding='utf-8') for file in plain))
    elif kind == 'permissions' and len(plain) == 2:
        faults = permission_faults(*(pathlib.Path(file).read_text(encoding='utf-8') for file in plain),
                                   options.get('never'))
    else:
        sys.exit(__doc__)
    for fault in faults:
        print(f'::error::{fault}')
    if faults:
        sys.exit(1)
    print('No safety rule is broken.')


if __name__ == '__main__':
    main(sys.argv[1:])
