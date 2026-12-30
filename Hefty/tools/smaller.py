#!/usr/bin/env python3
"""Compresses the browser engine inside an app file, which halves the download. Usage: smaller.py in.apk out.apk [version]

With a version, such as 3.4.0, the app also gets that number.

Chromium stores the engine uncompressed, so Android can use it from inside the app file. Android can also unpack it once,
while installing, and then it runs just the same. That takes more storage on the device, as both copies stay there.
"""
import re, struct, sys, zipfile

EXTRACT_NATIVE_LIBS, VERSION_CODE, VERSION_NAME = 0x010104EA, 0x0101021B, 0x0101021C


def attributes(data):
    """The android: attributes in a compiled manifest, as (place, id, kind of value, value)."""
    at, ids = 8, ()
    while at < len(data):
        kind, _, size = struct.unpack_from('<HHI', data, at)
        if kind == 0x0180:  # the resource ids that belong to the first names
            ids = struct.unpack_from(f'<{(size - 8) // 4}I', data, at + 8)
        elif kind == 0x0102:  # the start of an element
            first, each, count = struct.unpack_from('<HHH', data, at + 24)
            for i in range(count):
                a = at + 16 + first + i * each
                _, name, _, _, _, value_type, value = struct.unpack_from('<IIIHBBI', data, a)
                if name < len(ids):
                    yield a, ids[name], value_type, value
        at += size


def the_one(data, wanted):
    found = [x for x in attributes(data) if x[1] == wanted]
    assert len(found) == 1, f'{len(found)} of {wanted:#x} in the manifest'
    return found[0]


def unpack_engine(data):
    """Sets android:extractNativeLibs."""
    at, _, value_type, _ = the_one(data, EXTRACT_NATIVE_LIBS)
    assert value_type == 0x12, 'not a yes or no'
    struct.pack_into('<I', data, at + 16, 0xFFFFFFFF)


def renumber(data, version):
    """Sets the version's name and number. The last digit of the number is the processor, and stays."""
    major, minor, patch = map(int, re.fullmatch(r'(\d+)\.(\d{1,2})\.(\d{1,2})', version).groups())
    at, _, _, old = the_one(data, VERSION_CODE)
    struct.pack_into('<I', data, at + 16, 100000000 + major * 1000000 + minor * 10000 + patch * 100 + old % 10)
    at, _, _, text = the_one(data, VERSION_NAME)
    # The texts come first in the file. Write them again with the new one in its place.
    kind, head, size, count, styles, flags, start, _ = struct.unpack_from('<HHIIIIII', data, 8)
    assert kind == 1 and styles == 0 and at > 8 + size
    offsets = list(struct.unpack_from(f'<{count}I', data, 8 + head)) + [size - start]
    parts = [bytes(data[8 + start + a:8 + start + b]) for a, b in zip(offsets, offsets[1:])]
    n = len(version)
    parts[text] = bytes([n, n]) + version.encode() + b'\0' if flags & 0x100 else struct.pack('<H', n) + version.encode('utf-16-le') + b'\0\0'
    body, places = b'', []
    for part in parts:
        places.append(len(body))
        body += part
    body += b'\0' * (-len(body) % 4)
    pool = struct.pack('<HHIIIIII', kind, head, start + len(body), count, 0, flags, start, 0) + struct.pack(f'<{count}I', *places) + body
    data[8:8 + size] = pool
    struct.pack_into('<I', data, 4, len(data))


with zipfile.ZipFile(sys.argv[1]) as old, zipfile.ZipFile(sys.argv[2], 'w') as new:
    for item in old.infolist():
        data = old.read(item)
        info = zipfile.ZipInfo(item.filename, item.date_time)
        info.compress_type = item.compress_type
        if item.filename == 'AndroidManifest.xml':
            data = bytearray(data)
            unpack_engine(data)
            if len(sys.argv) > 3:
                renumber(data, sys.argv[3])
            data = bytes(data)
        elif item.filename.startswith('lib/') and item.filename.endswith('.so'):
            info.compress_type = zipfile.ZIP_DEFLATED
        new.writestr(info, data, compresslevel=9)
