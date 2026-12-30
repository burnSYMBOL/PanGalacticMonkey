#!/usr/bin/env python3
"""Writes Chunky/src/main/assets/engine-colors.txt, which EngineColors.java uses to put blue videos right.

    python3 tools/engine-colors.py path/to/geckoview-VERSION.aar

Run it again whenever build.gradle asks for another GeckoView. With an old file nothing breaks: the app notices that
the engine differs and goes back to the slower filter in colors.js.

Gecko draws a video with one of a few small programs (shaders) for the graphics chip, kept as plain text in
libxul.so. This adds a line to those that swaps a video's two color channels while it is drawn anyway. A video's
picture is stored with its rows running upwards and a WebGL canvas's isn't, which is how the two are told apart.
Every new text fits in the room of the old one. Gecko also keeps finished programs on disk under a key made from their
text, so the key changes too.
"""
import re, struct, sys, zipfile, zlib

SWAP = b'c.rgb+=vUv.z*dot(c.rgb,vec3(-.6146,.0687,.5459))*vec3(1.575,-.2808,-1.856);'  # BT.709, see VideoColors


def siphash13(data):
    """Rust's DefaultHasher."""
    m64 = (1 << 64) - 1
    v = [0x736f6d6570736575, 0x646f72616e646f6d, 0x6c7967656e657261, 0x7465646279746573]
    rot = lambda x, b: ((x << b) | (x >> (64 - b))) & m64

    def round_():
        v[0] = (v[0] + v[1]) & m64; v[1] = rot(v[1], 13) ^ v[0]; v[0] = rot(v[0], 32)
        v[2] = (v[2] + v[3]) & m64; v[3] = rot(v[3], 16) ^ v[2]
        v[0] = (v[0] + v[3]) & m64; v[3] = rot(v[3], 21) ^ v[0]
        v[2] = (v[2] + v[1]) & m64; v[1] = rot(v[1], 17) ^ v[2]; v[2] = rot(v[2], 32)

    whole = len(data) - len(data) % 8
    words = [struct.unpack_from('<Q', data, i)[0] for i in range(0, whole, 8)]
    words.append(int.from_bytes(data[whole:], 'little') | (len(data) & 255) << 56)
    for w in words:
        v[3] ^= w; round_(); v[0] ^= w
    v[2] ^= 255; round_(); round_(); round_()
    return v[0] ^ v[1] ^ v[2] ^ v[3]


def swap(text, old, new):
    assert text.count(old) == 1, (old, text.count(old))
    return text.replace(old, new)


def tight(text):
    """Without the comments and spaces, to make room."""
    text = re.sub(rb'// .*\n// .*\n\n', b'', text)
    text = re.sub(rb' ?([(),*/+]) ?', rb'\1', re.sub(rb'\n +', b'\n', text))
    for old, new in ((b' = ', b'='), (b'uniform lowp samplerE', b'uniform samplerE'), (b' : enable', b':enable'),
                     (b'main()\n{', b'main(){'), (b'varying highp vec', b'varying vec'), (b';\n', b';'), (b'{\n', b'{')):
        text = text.replace(old, new)
    return text


def simple(sample, out, where):
    def edit(f):
        f = swap(f, b'highp vec2 vUv;', b'vec3 vUv;')
        at = where.replace(b'vUv', b'vUv.xy', 1)
        f = swap(f, b'%s = %s (sColor0, %s);' % (out, sample, where), b'vec4 c=%s(sColor0,%s);%s%s=c;' % (sample, at, SWAP, out))
        return f.replace(b'oFragColor', b'o').replace(b'out highp vec4 o', b'out vec4 o')
    return edit


def clipped(sample):
    def edit(f):
        read = b'%s (sColor0, min (max (vUv, vUVBounds.xy), vUVBounds.zw))' % sample
        f = swap(swap(f, b'highp vec2 vUv;', b'vec3 vUv;'), read, b'c')
        return swap(f, b'void main ()\n{', b'void main ()\n{vec4 c=%s;%s' % (read.replace(b'vUv,', b'vUv.xy,'), SWAP))
    return edit


def composite(v):
    v = swap(v, b'highp vec2 vUv;', b'highp vec3 vUv;')
    return swap(v, b'vUv = uv_2;', b'vUv = vec3(uv_2, float(aUvRect0.y>aUvRect0.w));')


def scale(v):
    v = swap(v, b'highp vec2 vUv;', b'highp vec3 vUv;')
    v = swap(v, b'  vUv = (aScale', b'  vUv.z = float(aScaleSourceRect.y>aScaleSourceRect.w);\n  vUv.xy = (aScale')
    return re.sub(rb'vUv = \(vUv / ', b'vUv.xy = (vUv.xy / ', v)


def quad_vertex(v):
    v = swap(v, b'out highp vec2 v_uv0;', b'out highp vec3 v_uv0;')
    ends = re.search(rb'mix \((seg_uv_rect_p0_\d+), (seg_uv_rect_p1_\d+),', v).groups()
    return re.sub(rb'v_uv0 = \((\w+ / \w+)\);', b'v_uv0 = vec3(\\1, float(%s.y>%s.y));' % ends, v)


def quad(f):
    f = swap(swap(f, b'in highp vec2 v_uv0;', b'in highp vec3 v_uv0;'), b'max (v_uv0,', b'max (v_uv0.xy,')
    name = re.search(rb'(\w+) = texture \(sColor0', f).group(1)
    line = re.search(rb'\n +texel_\d+ = %s;' % name, f).group()
    return swap(f, line, b'\n' + SWAP.replace(b'c.rgb', name + b'.rgb').replace(b'vUv', b'v_uv0') + line)


INSIDE = b'min (max (vUv, vUvRect.xy), vUvRect.zw)'
SHADERS = [
    ('composite', '"FAST_PATH", "TEXTURE_EXTERNAL"', composite, simple(b'texture', b'oFragColor', b'vUv')),
    ('composite', '"FAST_PATH", "TEXTURE_EXTERNAL_ESSL1"', composite, simple(b'texture2D', b'gl_FragColor', b'vUv')),
    ('composite', '"TEXTURE_EXTERNAL"', composite, clipped(b'texture')),
    ('composite', '"TEXTURE_EXTERNAL_ESSL1"', composite, clipped(b'texture2D')),
    ('cs_scale', '"TEXTURE_EXTERNAL"', scale, simple(b'texture', b'oFragColor', INSIDE)),
    ('cs_scale', '"TEXTURE_EXTERNAL_ESSL1"', scale, simple(b'texture2D', b'gl_FragColor', INSIDE)),
    ('ps_quad_textured', '"TEXTURE_EXTERNAL"', quad_vertex, quad),
]


def changes(lib):
    """(place in the file, old text, new text) for each change."""
    found = []
    for number, (name, features, vertex, fragment) in enumerate(SHADERS):
        head = ('// %s\n// features: [%s]\n' % (name, features)).encode()
        at = [lib.rfind(b'#version', 0, m.start()) for m in re.finditer(re.escape(head), lib)]
        assert len(at) == 2, (name, features, at)
        old = [lib[i:lib.find(b'\n}\n', i) + 3] for i in at]
        key = b'%016x' % siphash13(old[0] + b'\n' + old[1] + b'\n')
        assert lib.count(key) == 1, (name, features, 'key', lib.count(key))
        for i, text, edit in zip(at, old, (vertex, fragment)):
            new = tight(edit(text))
            assert len(new) <= len(text), (name, features, 'is %d too long' % (len(new) - len(text)))
            found.append((i, text, new))
        found.append((lib.find(key), key, b'b1e%03d' % number + key[6:]))
    return found


aar = zipfile.ZipFile(sys.argv[1])
both = [changes(aar.read('jni/%s/libxul.so' % abi)) for abi in ('armeabi-v7a', 'arm64-v8a')]
assert [c[1:] for c in both[0]] == [c[1:] for c in both[1]], 'the two versions of the engine differ'
version = re.search(r'geckoview-([\d.]+)\.aar', sys.argv[1]).group(1)
with open(__file__.rsplit('/', 2)[0] + '/Chunky/src/main/assets/engine-colors.txt' if '/' in __file__ else '../Chunky/src/main/assets/engine-colors.txt', 'w') as out:
    out.write('GeckoView %s, by tools/engine-colors.py: place in the 32-bit and 64-bit libxul.so, length, CRC-32, new text\n' % version)
    for (i, old, new), (j, _, _) in zip(*both):
        out.write('%d %d %d %d %s\n' % (i, j, len(old), zlib.crc32(old), new.decode().replace('\n', '\\n')))
print('%d changes for GeckoView %s' % (len(both[0]), version))
