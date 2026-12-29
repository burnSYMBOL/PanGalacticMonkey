#!/usr/bin/env python3
"""Draws Hefty's icons and home screen banner into assets/overlay (needs Pillow). Usage: make_icons.py [path/to/patched/chromium/src]"""
import os, random, sys
from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "assets/overlay")
RES = "chrome/android/java/res_chromium_base/"
NIGHT, GREEN, DEEP, LILAC, PALE = "#1d1440", "#83dd96", "#4aa866", "#c9a2ee", "#e3cdf8"
S = 2048


def monkey(mono=False):
    """The PanGalactic monkey with a barbell overhead, on a clear 100 x 100 canvas."""
    im = Image.new("RGBA", (S, S), (0, 0, 0, 0)); d = ImageDraw.Draw(im); u = S / 100
    def c(color): return "#ffffff" if mono else color
    def oval(x, y, rx, ry, fill): d.ellipse([(x - rx) * u, (y - ry) * u, (x + rx) * u, (y + ry) * u], fill=fill)
    def box(x0, y0, x1, y1, r, fill): d.rounded_rectangle([x0 * u, y0 * u, x1 * u, y1 * u], r * u, fill=fill)
    def limb(points, w, fill):
        for (x0, y0), (x1, y1) in zip(points, points[1:]): d.line([x0 * u, y0 * u, x1 * u, y1 * u], fill=fill, width=int(w * u))
        for x, y in points: oval(x, y, w / 2, w / 2, fill)
    hole = (0, 0, 0, 0)
    # barbell
    box(10, 14.5, 90, 18.5, 2, c("#d9dbe8"))
    for x in (8, 87): box(x, 4, x + 5, 29, 2, c("#ff8fb1"))
    for x in (14, 81.5): box(x, 7.5, x + 4.5, 25.5, 2, c("#ffd166"))
    # arms with real biceps
    for s in (-1, 1):
        p = lambda x: 50 + s * x
        limb([(p(19), 80), (p(33), 62), (p(26), 40), (p(24), 18)], 10, c(DEEP))
        oval(p(33), 58, 9.5, 11, c(DEEP))
        limb([(p(19), 80), (p(33), 62), (p(26), 40), (p(24), 18)], 8, c(GREEN))
        oval(p(33), 58, 8.4, 9.9, c(GREEN))
        oval(p(24), 16.5, 5.6, 5.2, c(GREEN))
    # chest
    d.pieslice([24 * u, 74 * u, 76 * u, 124 * u], 180, 360, fill=c(DEEP)); d.pieslice([25.2 * u, 75.2 * u, 74.8 * u, 124 * u], 180, 360, fill=c(GREEN))
    # ears and head
    for s in (-1, 1):
        oval(50 + s * 23, 56, 8, 9.5, c(LILAC)); oval(50 + s * 23.5, 56, 4.8, 6, hole if mono else PALE)
    oval(50, 57, 24.2, 24.2, hole if mono else DEEP); oval(50, 57, 23, 23, c(GREEN))
    for s in (-1, 1):
        x = 50 + s * 9.5
        oval(x, 53.5, 8, 8.8, hole if mono else "white")
        oval(x - s * .8, 54.2, 4.8, 5.4, c("#2a1b52"))
        if not mono: oval(x - s * .8 + 1.7, 52, 1.6, 1.6, "white")
        limb([(50 + s * 4, 45.6), (50 + s * 16, 42.6)], 2.4, hole if mono else "#2f7d48")   # determined eyebrows
        if not mono: oval(50 + s * 16.5, 64.5, 3.6, 2.7, "#f3b6c8")
    oval(50, 64, 3.6, 2.6, hole if mono else DEEP)
    d.arc([43 * u, 62 * u, 57 * u, 73 * u], 20, 160, fill=hole if mono else "#2f7d48", width=int(1.6 * u))
    return im


ART, MONO = monkey(), monkey(True)


def place(art, size, share, background=None, shape=None):
    big = size * 4; im = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    if background:
        d = ImageDraw.Draw(im); m = big * .04
        if shape == "round": d.ellipse([m, m, big - m, big - m], fill=background)
        elif shape == "square": d.rounded_rectangle([m, m, big - m, big - m], big * .2, fill=background)
        else: im.paste(background, [0, 0, big, big])
    if art:
        n = int(big * share); a = art.resize((n, n), Image.LANCZOS); im.alpha_composite(a, ((big - n) // 2, (big - n) // 2))
    return im.resize((size, size), Image.LANCZOS)


def save(im, path):
    path = os.path.join(OUT, path); os.makedirs(os.path.dirname(path), exist_ok=True); im.save(path, optimize=True)


for name, scale in (("mdpi", 1), ("hdpi", 1.5), ("xhdpi", 2), ("xxhdpi", 3), ("xxxhdpi", 4)):
    folder = RES + "mipmap-%s/" % name; full, small = int(108 * scale), int(48 * scale)
    # An adaptive icon only surely shows its middle 66 of 108.
    save(place(ART, full, .56), folder + "bare_icon_v5_foreground.png"); save(place(MONO, full, .56), folder + "bare_icon_v5_monochrome.png")
    save(place(ART, small, .74, NIGHT, "square"), folder + "bare_icon_v5.png"); save(place(ART, small, .66, NIGHT, "round"), folder + "bare_icon_v5_round.png")
    save(place(ART, small, .74, NIGHT, "square"), folder + "app_icon.png")
    save(place(ART, full, .56), folder + "layered_app_icon.png"); save(place(None, full, 1, NIGHT), folder + "layered_app_icon_background.png")
    save(place(MONO, full, .56), folder + "layered_app_icon_monochrome.png")

save(place(ART, 512, .96), "chrome/android/java/res/drawable-nodpi/bare_welcome_logo.png")

random.seed(4)
b = Image.new("RGBA", (1280, 720), NIGHT); d = ImageDraw.Draw(b)
for _ in range(90):
    x, y, r = random.randrange(1280), random.randrange(720), random.choice((1.5, 2, 3)); d.ellipse([x - r, y - r, x + r, y + r], fill=random.choice(("#ffffff", "#c9a2ee", "#8c80c0")))
b.alpha_composite(ART.resize((620, 620), Image.LANCZOS), (20, 60))
font = lambda n: ImageFont.truetype("/System/Library/Fonts/Supplemental/Arial Rounded Bold.ttf", n)
d.text((650, 235), "Hefty", font=font(200), fill="#7ef7a4"); d.text((660, 455), "PanGalactic Monkey", font=font(56), fill="#e3cdf8")
save(b.resize((640, 360), Image.LANCZOS), RES + "drawable-xhdpi/bare_tv_banner.png")

if len(sys.argv) > 1:   # every file except the new banner has to replace one of Bare's, at the same size
    for folder, _, files in os.walk(OUT):
        for f in files:
            mine = os.path.join(folder, f); theirs = os.path.join(sys.argv[1], os.path.relpath(mine, OUT))
            if not os.path.exists(theirs): print("new file:", os.path.relpath(mine, OUT)); continue
            a, z = Image.open(mine).size, Image.open(theirs).size
            if a != z: print("size", os.path.relpath(mine, OUT), a, "Bare's", z)
