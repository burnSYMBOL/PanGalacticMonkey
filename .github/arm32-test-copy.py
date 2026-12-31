"""arm32-test-copy.py in.apk out.apk: Hefty for the translating emulator only, never for a release.

Chromium puts its own FindClass into Android's table of calls (HookJniFindClass in base/android/jni_android.cc). On an
ARM device that is fine. In the emulator the Intel part of Android then jumps into ARM code and stops. This leaves out
the one instruction that stores it; everything else stays as released.
"""
import sys, zipfile

STORE = bytes.fromhex('266004487844b06170bd')  # str r6,[r4]; ldr r0; add r0,pc; str r0,[r6,#24]; pop
src, dst = zipfile.ZipFile(sys.argv[1]), zipfile.ZipFile(sys.argv[2], 'w')
for i in src.infolist():
    if i.filename.startswith('META-INF/') and i.filename.endswith(('.RSA', '.SF', '.MF', '.EC')):
        continue
    b = src.read(i)
    if i.filename.endswith('/libchrome.so'):
        if b.count(STORE) != 1:
            sys.exit('The place to change was not found')
        at = b.index(STORE) + 6
        b = b[:at] + b'\x00\xbf' + b[at + 2:]
    dst.writestr(i, b, compress_type=i.compress_type, compresslevel=1)
dst.close()
