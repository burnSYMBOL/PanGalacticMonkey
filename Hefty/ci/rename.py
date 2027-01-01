#!/usr/bin/env python3
"""Gives the browser Hefty's own name after the patches are applied. Usage: rename.py path/to/chromium/src

Bare's name belongs to Bare, so Hefty may not go by it. Licence notices and code comments keep it: that is the credit.

Chromium finds the translation of a text by a fingerprint of its English wording. Changing "Bare" to "Hefty"
changes the fingerprint, so this also moves every translation to its text's new fingerprint.
"""
import hashlib, os, re, subprocess, sys
import xml.etree.ElementTree as ET

NEW = "Hefty"
REPO = "https://github.com/burnSYMBOL/PanGalacticMonkey"
BARE = re.compile(r"(?<![A-Za-z])Bare(?![A-Za-z])")

os.chdir(sys.argv[1])


def read(path):
    with open(path, encoding="utf-8", newline="") as f:
        return f.read()


def write(path, text):
    with open(path, "w", encoding="utf-8", newline="") as f:
        f.write(text)


def fingerprint(text):
    n = int(hashlib.md5(text.encode("utf-8")).hexdigest()[:16], 16)
    return n - (1 << 64) if n >> 63 else n


def message_id(node):
    """The same sum as tools/grit/grit/extern/tclib.py."""
    text = node.text or ""
    for ph in node:
        text += ph.get("name").upper() + (ph.tail or "") if ph.tag == "ph" else (ph.tail or "")
    text = text.strip()
    if text.startswith("'''"):
        text = text[3:]
    if text.endswith("'''"):
        text = text[:-3]
    text = text.strip() if not text else text
    fp = fingerprint(text)
    if node.get("meaning"):
        fp2 = fingerprint(node.get("meaning"))
        fp = fp2 + (fp << 1) + (1 if fp < 0 else 0)
    return str(fp & 0x7FFFFFFFFFFFFFFF)


def messages(xml):
    return [m for m in ET.fromstring(xml.encode("utf-8")).iter("message")]


# Only files that say "Bare"; -z because git quotes unusual names otherwise.
found = subprocess.run(
    ["git", "grep", "-lzw", "Bare", "--", "chrome", "components", "ui"],
    capture_output=True, text=True, check=True).stdout.split("\0")
found = [f for f in found if f.endswith((".grd", ".grdp", ".xtb")) or re.search(r"/res[^/]*/values[^/]*/[^/]+\.xml$", f)]

# 1. English texts, noting each one's old and new fingerprint.
moved, texts, others = {}, 0, []
for path in (f for f in found if f.endswith((".grd", ".grdp"))):
    old = read(path)
    new = re.sub(r"<message\b.*?</message>", lambda m: BARE.sub(NEW, m.group(0)), old, flags=re.S)
    before, after = messages(old), messages(new)
    assert len(before) == len(after), path
    for a, b in zip(before, after):
        if a.get("use_name_for_id") == "true":
            continue
        x, y = message_id(a), message_id(b)
        if x != y:
            moved[x] = y
            texts += 1
        elif a.get("translateable") != "false":
            others.append(x)
    write(path, new)

# 2. Translations. A text without "Bare" in its own translation still has to move, so look at every file.
xtbs = subprocess.run(["git", "ls-files", "-z", "chrome/*.xtb", "components/*.xtb", "ui/*.xtb"], capture_output=True, text=True, check=True).stdout.split("\0")
used, translations, known = set(), 0, set()
for path in (f for f in xtbs if f and os.path.exists(f)):
    old = read(path)
    known |= (present := set(re.findall(r'<translation id="(\d+)"', old)))

    def fix(m):
        global translations
        ident, body = m.group(1), BARE.sub(NEW, m.group(2))
        if ident in moved and moved[ident] not in present:
            used.add(ident)
            translations += 1
            ident = moved[ident]
        return '<translation id="%s"%s</translation>' % (ident, body)

    new = re.sub(r'<translation id="(\d+)"(.*?)</translation>', fix, old, flags=re.S)
    if new != old:
        write(path, new)

# 3. Android's own text files.
for path in (f for f in found if f.endswith(".xml")):
    old = read(path)
    write(path, re.sub(r"(<(string|item|plurals)\b[^>]*>)(.*?)(</\2>)",
                       lambda m: m.group(1) + BARE.sub(NEW, m.group(3)) + m.group(4), old, flags=re.S))

# The name under the icon, next to "PanGalactic Monkey Slim" and "PanGalactic Monkey Chunky". Inside it is just Hefty.
LABEL = "chrome/android/java/res_chromium_base/values/bare_launcher_label.xml"
text = read(LABEL)
assert text.count(">%s<" % NEW) == 1, LABEL
write(LABEL, text.replace(">%s<" % NEW, ">PanGalactic Monkey %s<" % NEW))

# 4. The few names and addresses in code.
J = "chrome/android/java/src/org/chromium/chrome/browser/"
for path, old, new in [
    # Without this, Hefty would offer Bare's releases as its own updates.
    (J + "bare/BareUpdateCheck.java", '"https://github.com/BareBrowser/bare-browser"', '"%s"' % REPO),
    (J + "bare/BareUpdateCheck.java", 'version == null ? "Bare" : "Bare/" + version', 'version == null ? "Hefty" : "Hefty/" + version'),
    # Slim, Chunky and Hefty have the same version and come out together, under tags such as V3.3.0.
    (J + "bare/BareUpdateCheck.java", 'REPO + "/releases/latest"', 'REPO + "/releases"'),
    (J + "bare/BareUpdateCheck.java", 'return REPO + "/releases/tag/" + tag;', # Straight to the file for this device. Phones and TVs share it, since Hefty adapts to the screen by itself.
     'return REPO + "/releases/download/" + tag + "/" + (android.os.Process.is64Bit() ? "ARM64" : "ARM32")'
     ' + "-HeftyPanGalacticMonkey" + tag.substring(1) + ".apk";'),
    (J + "bare/BareUpdateCheck.java", r'Pattern.compile("v\\d', r'Pattern.compile("V\\d'),
    (J + "bare/BareUpdateCheck.java", r'"v?(\\d{1,9})', r'"[vV]?(\\d{1,9})'),
    (J + "feedback/HelpAndFeedbackLauncherImpl.java", '"https://github.com/BareBrowser/bare-browser"', '"%s"' % REPO),
    (J + "bare/backup/BareAutoBackup.java", '"Bare backup.bare"', '"Hefty backup.bare"'),
    (J + "bare/backup/BareAutoBackup.java", '"Bare backup.bare.tmp"', '"Hefty backup.bare.tmp"'),
    ("chrome/browser/ui/android/extensions/extension_install_dialog_view_android.cc", 'u"Bare can\'t check', 'u"Hefty can\'t check'),
    (J + "bare/passwords/BarePasswordsClipboard.java", '"Bare Passwords"', '"Hefty Passwords"'),
    (J + "bare/passwords/BarePasswordsImportExportFragment.java", '"Bare passwords.csv"', '"Hefty passwords.csv"'),
]:
    text = read(path)
    assert text.count(old) == 1, "%s: expected one %s" % (path, old)
    write(path, text.replace(old, new))

print("[rename] %d texts, %d of them translated, %d translations moved" % (texts, len(used), translations))
# Texts that never said "Bare" show whether the sum is still Chromium's: practically all of them have a translation.
right = sum(x in known for x in others) / len(others)
assert right > 0.9, "only %d%% of the fingerprints match, so Chromium has changed how it makes them" % (right * 100)
