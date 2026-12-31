#!/usr/bin/env python3
"""Puts the remote pointer of the finished Hefty 3.3.0 files right.  usage: fix_pointer.py in.apk out.apk

BareTvCursor took it for granted that the toolbar is on top. With the toolbar at the bottom, the
pointer started below the screen, and only every other press on Down scrolled. The source is fixed
in patches/hefty/0008. This makes nearly the same change in the files that were already built: they
look at the toolbar only, not at the bar for tab groups. Newer builds don't need it. Align and sign
the result again afterward."""
import hashlib, re, shutil, struct, subprocess, sys, tempfile, zipfile, zlib, os

START = (rb'\x54\x22..\x14\x00%s\x6e\x20..\x02\x00\x0c\x02\x71\x20..\x43\x00')  # the bar, and where the page is
TOOLBAR, OTHER_BAR = b'\x2a\x04\x01\x7f', b'\xa8\x02\x01\x7f'
NOTHING = b'\x00\x00'
# pageTop:    ... barTop; [height of the bar; add; Math.max]; return
TOP = re.compile(START % re.escape(TOOLBAR) +
                 rb'\x0c\x04\x12\x10\x44\x04\x04\x00\x38\x02\x19\x00\x6e\x10..\x02\x00\x0a\x01\x38\x01\x13\x00'
                 rb'\x71\x20..\x23\x00\x0c\x03\x44\x03\x03\x00'
                 rb'(?P<cut>(?P<height>\x6e\x10..\x02\x00\x0a\x02\xb0\x32)\x71\x20..\x24\x00\x0a\x02)\x82\x22\x28\x02\x82\x42\x0f\x02', re.S)
# pageBottom: ... bottom of the page; is there a bar; [is it shown; is it high; barTop; minus 1; Math.min]; return
BOTTOM = re.compile(START % (rb'(?P<id>' + re.escape(OTHER_BAR) + rb')') +
                    rb'\x0c\x00\x12\x11\x44\x00\x00\x01\x6e\x10..\x04\x00\x0a\x04\xb0\x04\xb1\x14\x38\x02\x1b\x00'
                    rb'(?P<cut>(?P<shown>\x6e\x10..\x02\x00)\x0a\x00\x38\x00\x15\x00\x6e\x10..\x02\x00\x0a\x00\x3d\x00\x0f\x00'
                    rb'(?P<where>\x71\x20..\x23\x00\x0c\x02\x44\x02\x02\x01)(?P<min>\xb1\x12\x71\x20..\x24\x00\x0a\x02))'
                    rb'\x82\x22\x28\x02\x82\x42\x0f\x02', re.S)

src, dst = sys.argv[1:3]
dex = bytearray(zipfile.ZipFile(src).read('classes.dex'))


def once(pattern):
    found = [m for m in pattern.finditer(bytes(dex)) if m.start() % 2 == 0]
    if len(found) != 1:
        sys.exit(f'expected the method once, found it {len(found)} times')
    return found[0]


def put(at, old, new):
    assert len(new) <= len(old)
    dex[at:at + len(old)] = new + NOTHING * ((len(old) - len(new)) // 2)


m = once(TOP)      # if barTop > top, return top; otherwise the lower edge of the bar
put(m.start('cut'), m['cut'], b'\x36\x43\x0b\x00' + m['height'])
m = once(BOTTOM)   # if the toolbar is shown and barTop > top of the page, stop above it
put(m.start('id'), m['id'], TOOLBAR)
put(m.start('cut'), m['cut'], m['shown'] + b'\x0a\x01\x38\x01\x15\x00' + m['where'] + b'\x37\x02\x0d\x00' + m['min'])

dex[12:32] = hashlib.sha1(dex[32:]).digest()
dex[8:12] = struct.pack('<I', zlib.adler32(bytes(dex[12:])) & 0xffffffff)
shutil.copy(src, dst)
with tempfile.TemporaryDirectory() as d:
    open(os.path.join(d, 'classes.dex'), 'wb').write(dex)
    subprocess.run(['zip', '-q', '-0', '-X', os.path.abspath(dst), 'classes.dex'], cwd=d, check=True)
print('fixed')
