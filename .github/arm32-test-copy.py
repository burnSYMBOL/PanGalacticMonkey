"""arm32-test-copy.py in.apk out.apk: Hefty for the translating emulator only, never for a release.

Chromium puts its own FindClass into Android's table of calls (HookJniFindClass in base/android/jni_android.cc). On an
ARM device that is fine. In the emulator the Intel part of Android then jumps into ARM code and stops. This leaves out
the one instruction that stores it.

Page processes are normally copied from a process that has Chromium loaded (useAppZygote). The emulator can't translate
in such a copy, so here they start the ordinary way, which Chromium also does on small devices.
Everything else stays as released.
"""
import struct, sys, zipfile

STORE = bytes.fromhex('266004487844b06170bd')  # str r6,[r4]; ldr r0; add r0,pc; str r0,[r6,#24]; pop
USE_APP_ZYGOTE = 0x01010597


def without_zygote(b):
    b = bytearray(b)
    at, name, done = 8, None, 0
    while at < len(b):
        kind, head, size = struct.unpack_from('<HHI', b, at)
        if kind == 0x0180:  # the resource ids of the attribute names
            ids = struct.unpack_from('<%dI' % ((size - head) // 4), b, at + head)
            name = ids.index(USE_APP_ZYGOTE)
        elif kind == 0x0102:  # an element
            first, each, count = struct.unpack_from('<HHH', b, at + head + 8)
            for i in range(count):
                a = at + head + first + i * each
                if struct.unpack_from('<I', b, a + 4)[0] == name:
                    struct.pack_into('<I', b, a + 16, 0)
                    done += 1
        at += size
    if not done:
        sys.exit('useAppZygote was not found')
    return bytes(b)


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
    if i.filename == 'AndroidManifest.xml':
        b = without_zygote(b)
    dst.writestr(i, b, compress_type=i.compress_type, compresslevel=1)
dst.close()
