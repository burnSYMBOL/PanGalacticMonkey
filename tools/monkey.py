"""The PanGalactic Monkey, with a letter for each edition: S, C or H. Needs Pillow. make_icons.py draws every icon with it."""
import random
from PIL import Image, ImageChops, ImageDraw, ImageFont

NIGHT, N = "#1d1440", 2048
COLOR = {"S": ("#7be8d8", "#2fb5b0"), "C": ("#ffd76e", "#f2a93b"), "H": ("#ff9fbd", "#ec5f8d")}
NAME = {"S": "Slim", "C": "Chunky", "H": "Hefty"}
ROUND = "/System/Library/Fonts/Supplemental/Arial Rounded Bold.ttf"


def blend(a, b, t): return tuple(round(int(a[i:i + 2], 16) * (1 - t) + int(b[i:i + 2], 16) * t) for i in (1, 3, 5)) + (255,)


def fill(mask, a, b=None):
    """A shape, coloured from a at its top to b at its bottom."""
    box, line = mask.getbbox(), Image.new("RGBA", (1, N))
    for y in range(N): line.putpixel((0, y), blend(a, b or a, min(1, max(0, (y - box[1]) / (box[3] - box[1])))))
    line = line.resize((N, N)); line.putalpha(mask); return line


def oval(x, y, rx, ry=None):
    k, ry, m = N / 100, ry or rx, Image.new("L", (N, N))
    ImageDraw.Draw(m).ellipse([(x - rx) * k, (y - ry) * k, (x + rx) * k, (y + ry) * k], fill=255); return m


def face(im):
    def put(x, y, rx, ry, a, b=None): im.alpha_composite(fill(oval(50 + x, 50 + y, rx, ry), a, b))
    for s in (-1, 1): put(s * 28.5, -2.5, 12.3, 13.8, "#d0abf0", "#b487de"); put(s * 27.5, -2.5, 7.4, 8.6, "#ecdcfb", "#e3cdf8")
    k = N / 100; ImageDraw.Draw(im).rounded_rectangle([49.1 * k, 14 * k, 50.9 * k, 23 * k], .9 * k, fill="#83dd96")
    put(0, -35.6, 3.1, 3.1, "#fff2a0", "#ffd23e"); put(0, 2.2, 30.6, 30.9, "#55b673", "#2f8a50"); put(0, 2.2, 29.5, 29.8, "#9aecab", "#6fcf87")
    for s in (-1, 1):
        put(s * 22, 10.6, 5, 4.4, "#f7bccb")
        put(s * 12.2, -2, 10.6, 12.6, "#ffffff", "#eef0ff"); put(s * 11.8, -2, 7.9, 8.3, "#3a2668", "#22143f"); put(s * 11.8, -1.6, 4.3, 4.6, "#0c0716")
        put(s * 11.8 - 2.9, -5.6, 2.3, 2.3, "#ffffff"); put(s * 11.8 + 2.2, 1.4, 1.2, 1.2, "#ffffff")
    put(0, 16.6, 4.2, 2.9, "#1f6b3e"); put(0, 14.4, 4.0, 3.4, "#62c282", "#3f9d60")


def stars(size, count, seed, sizes):
    r, im = random.Random(seed), Image.new("RGBA", size); d = ImageDraw.Draw(im)
    for _ in range(count):
        x, y, z = r.random() * size[0], r.random() * size[1], r.choice(sizes); d.ellipse([x - z, y - z, x + z, y + z], fill=r.choice(("#ffffff", "#c9a2ee", "#9fb6ff")))
    return im


def badge(im, letter, x, y, r):
    gap = oval(x, y, r + 2.6); im.putalpha(ImageChops.subtract(im.getchannel("A"), gap))
    im.alpha_composite(fill(gap, NIGHT)); im.alpha_composite(fill(oval(x, y, r), *COLOR[letter])); im.alpha_composite(fill(glyph(letter, x, y, r), NIGHT))


def glyph(letter, x, y, r):
    k, m = N / 100, Image.new("L", (N, N)); ImageDraw.Draw(m).text((x * k, y * k), letter, font=ImageFont.truetype(ROUND, int(r * 1.5 * k)), fill=255, anchor="mm")
    b = m.getbbox(); return ImageChops.offset(m, int(x * k - (b[0] + b[2]) / 2), int(y * k - (b[1] + b[3]) / 2))


def porthole(letter):
    """The whole icon, for where nothing else is put around it."""
    im = Image.new("RGBA", (N, N)); im.alpha_composite(fill(oval(50, 50, 48.5), "#a9d2ff", "#b9a8f5")); hole = oval(50, 50, 44.3); im.alpha_composite(fill(hole, "#2a1c5c", "#150d31"))
    sky = stars((N, N), 70, 7, (3, 4, 5, 8)); sky.putalpha(ImageChops.multiply(sky.getchannel("A"), hole)); im.alpha_composite(sky)
    face(im); badge(im, letter, 78, 78, 19); return im


def head(letter):
    """Only the monkey and its letter, for where Android or a page puts a shape of its own behind it."""
    im = Image.new("RGBA", (N, N)); face(im); badge(im, letter, 75, 76, 18); return im


def outline(letter):
    """The same in one colour, for Android's themed icons."""
    gap = lambda m, *cut: [m := ImageChops.subtract(m, c) for c in cut][-1]
    skull = oval(50, 52.2, 30)
    m = ImageChops.lighter(oval(21.5, 47.5, 12), oval(78.5, 47.5, 12)); m = gap(m, oval(50, 52.2, 32.5), oval(20, 47.5, 6, 7), oval(80, 47.5, 6, 7))
    eyes = ImageChops.lighter(oval(37.8, 48, 10.5, 12.5), oval(62.2, 48, 10.5, 12.5)); pupils = ImageChops.lighter(oval(38.5, 48, 6.4, 7), oval(61.5, 48, 6.4, 7))
    m = ImageChops.lighter(m, ImageChops.lighter(gap(skull, eyes, oval(50, 65.5, 4, 3.2)), pupils)); m = ImageChops.lighter(m, oval(50, 14.4, 3.4))
    k = N / 100; ImageDraw.Draw(m).rectangle([49 * k, 15 * k, 51 * k, 24 * k], fill=255)
    m = ImageChops.lighter(gap(m, oval(75, 76, 20.6)), gap(oval(75, 76, 18), glyph(letter, 75, 76, 18)))
    im = Image.new("RGBA", (N, N), "#ffffff"); im.putalpha(m); return im


def banner(letter, count=60):
    """What the home screen of a TV shows, 1280 x 720. Each star adds to the file, and none may sit on the text."""
    im = Image.new("RGBA", (1280, 720), NIGHT); im.alpha_composite(stars((1280, 720), count, 4, (1.5, 2, 3))); ImageDraw.Draw(im).rectangle([620, 180, 1260, 490], fill=NIGHT)
    im.alpha_composite(head(letter).resize((680, 680), Image.LANCZOS), (-20, 30)); d = ImageDraw.Draw(im)
    size = lambda text, most, width: next(f for n in range(most, 20, -2) if (f := ImageFont.truetype(ROUND, n)).getlength(text) <= width)
    d.text((632, 300), NAME[letter], font=size(NAME[letter], 200, 600), fill=COLOR[letter][0], anchor="lm"); d.text((638, 440), "PanGalactic Monkey", font=size("PanGalactic Monkey", 70, 600), fill="#e3cdf8", anchor="lm")
    return im
