#!/usr/bin/env python3
"""Writes the hidden line that tells each edition whether a release holds anything new for it.

All editions share one version, so some files in a release are the old ones under a new number. Nobody should be asked
to download those. This compares every app with the one of the last release, leaving out the version number and the
signature, and prints for each since which version it is the same. Put the line anywhere in the release notes.

Usage: tools/changed.py 3.4.1 folder-with-the-new-apps folder-with-the-last-release's last-release-notes.md [names]
The names, such as Slim or Mobile-Slim, are of files that did change, but not enough to ask anyone to update.
"""
import hashlib, os, re, sys, zipfile

def apps(folder):
    return {m[1]: (os.path.join(folder, f), m[2]) for f in sorted(os.listdir(folder))
            for m in [re.fullmatch(r"(.+?)PanGalacticMonkey([\d.]+)\.apk", f)] if m}

def inside(path):
    with zipfile.ZipFile(path) as z:
        return {n: hashlib.sha256(z.read(n)).digest() for n in z.namelist()
                if n != "AndroidManifest.xml" and not n.startswith("META-INF/")}

def line(version, new, old, notes, minor=()):
    before = re.search(r"<!-- changed (.*?) -->", notes)
    since = dict(w.split("=") for w in before[1].split()) if before else {}
    new, old = apps(new), apps(old)
    if not new: sys.exit("No apps in the new folder")
    unknown = set(minor) - set(new)
    if unknown: sys.exit("No such file: " + ", ".join(sorted(unknown)))
    out = []
    for name, (path, _) in new.items():
        a, b = inside(path), inside(old[name][0]) if name in old else None
        differ = [] if b is None else sorted(n for n in a.keys() | b.keys() if a.get(n) != b.get(n))
        same = b is not None and (not differ or name in minor)
        out.append(name + "=" + (since.get(name, old[name][1]) if same else version))
        print(f"{name}: " + ("the same" if b is not None and not differ else "new" if b is None else
              f"{len(differ)} files differ, such as {differ[0]}" + (" (minor)" if same else "")), file=sys.stderr)
    return "<!-- changed " + " ".join(out) + " -->"

if __name__ == "__main__":
    if len(sys.argv) < 5: sys.exit(__doc__)
    print(line(sys.argv[1], sys.argv[2], sys.argv[3], open(sys.argv[4], encoding="utf-8").read(), sys.argv[5:]))
