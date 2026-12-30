#!/usr/bin/env python3
"""Compresses the browser engine inside an app file, which halves the download. Usage: smaller.py in.apk out.apk

Chromium stores the engine uncompressed, so Android can use it from inside the app file. Android can also unpack it once,
while installing, and then it runs just the same. That takes more storage on the device, as both copies stay there.
"""
import struct, sys, zipfile, zlib

EXTRACT_NATIVE_LIBS = 0x010104EA


def unpack_engine(manifest):
    """Sets android:extractNativeLibs in a compiled manifest."""
    data, at = bytearray(manifest), 8
    names = None
    while at < len(data):
        kind, _, size = struct.unpack_from('<HHI', data, at)
        if kind == 0x0180:  # the resource ids that belong to the first names
            ids = struct.unpack_from(f'<{(size - 8) // 4}I', data, at + 8)
            names = ids.index(EXTRACT_NATIVE_LIBS)
        elif kind == 0x0102 and names is not None:  # the start of an element
            first, each, count = struct.unpack_from('<HHH', data, at + 24)
            for i in range(count):
                a = at + 16 + first + i * each
                _, name, _, _, _, value_type, _ = struct.unpack_from('<IIIHBBI', data, a)
                if name == names:
                    assert value_type == 0x12, 'not a yes or no'
                    struct.pack_into('<I', data, a + 16, 0xFFFFFFFF)
                    return bytes(data)
        at += size
    raise SystemExit('the manifest does not say extractNativeLibs')


with zipfile.ZipFile(sys.argv[1]) as old, zipfile.ZipFile(sys.argv[2], 'w') as new:
    for item in old.infolist():
        data = old.read(item)
        info = zipfile.ZipInfo(item.filename, item.date_time)
        info.compress_type = item.compress_type
        if item.filename == 'AndroidManifest.xml':
            data = unpack_engine(data)
        elif item.filename.startswith('lib/') and item.filename.endswith('.so'):
            info.compress_type = zipfile.ZIP_DEFLATED
        new.writestr(info, data, compresslevel=9)
