# Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
# SPDX-License-Identifier: Apache-2.0
"""Fails the build when the app breaks one of the written safety rules (see CONTRIBUTING.md).

  check_rules.py source <folder of app/src/main>
      Reads the code and the layouts:
      - no logging. What an app writes to the log can be read by a computer on the USB cable.
      - no clipboard. Other apps and the keyboard can read it.
      - every PendingIntent is immutable, so the app that receives it cannot change it.
      - every text field asks the keyboard not to learn from what is typed.
      - no containsAlias. Android also says no there when its key store is only in trouble.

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
FORBIDDEN = (
    (re.compile(r'\bandroid\.util\.Log\b|\bjava\.util\.logging\b|\bLog\.(?:v|d|i|w|e|wtf|println)\s*\('), 'writes to the log'),
    (re.compile(r'\bSystem\.(?:out|err)\b|\.printStackTrace\s*\('), 'writes to the log'),
    (re.compile(r'\bClipboardManager\b|\bCLIPBOARD_SERVICE\b|"clipboard"'), 'uses the clipboard'),
    (re.compile(r'\bFLAG_MUTABLE\b'), 'makes a PendingIntent that others can change'),
    (re.compile(r'\bRECEIVER_EXPORTED\b'), 'listens to other apps in code, where exported.txt does not see it'),
    (re.compile(r'\.(?:containsAlias|isKeyEntry)\s*\('),
     'asks for a key in a way that also says no when the key store is in trouble (see SureKeys)'),
    (re.compile(r'\bSearchView\b'), 'uses a SearchView, whose text field cannot be checked'),
)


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


def java_faults(name, text):
    code = without_comments(text)
    faults = []

    def fault(at, what):
        faults.append(f'{name}:{code.count(chr(10), 0, at) + 1}: {what}')

    for pattern, what in FORBIDDEN:
        for match in pattern.finditer(code):
            fault(match.start(), what)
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


def source_faults(root):
    root = pathlib.Path(root)
    code = sorted(root.glob('java/**/*.java'))
    layouts = sorted(root.glob('res/layout*/*.xml'))
    if not code or not layouts:
        return [f'{root}: no code or no layouts found, so nothing was checked']
    faults = []
    for file in code:
        faults += java_faults(file.name, file.read_text(encoding='utf-8'))
    for file in layouts:
        faults += layout_faults(file.name, file.read_text(encoding='utf-8'))
    return faults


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
    if len(arguments) == 2 and arguments[0] == 'source':
        faults = source_faults(arguments[1])
    elif len(arguments) == 3 and arguments[0] == 'parts':
        faults = part_faults(*(pathlib.Path(file).read_text(encoding='utf-8') for file in arguments[1:]))
    elif len(arguments) == 3 and arguments[0] == 'access':
        faults = access_faults(*(pathlib.Path(file).read_text(encoding='utf-8') for file in arguments[1:]))
    else:
        sys.exit(__doc__)
    for fault in faults:
        print(f'::error::{fault}')
    if faults:
        sys.exit(1)
    print('No safety rule is broken.')


if __name__ == '__main__':
    main(sys.argv[1:])
