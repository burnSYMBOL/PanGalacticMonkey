#!/usr/bin/env python3
"""Draws Hefty's icons and home screen banner into assets/overlay (needs Pillow). Usage: make_icons.py [path/to/patched/chromium/src]"""
import os, sys
from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__))); sys.path.insert(0, os.path.join(ROOT, "../tools"))
import monkey
OUT = os.path.join(ROOT, "assets/overlay"); RES = "chrome/android/java/res_chromium_base/"
NIGHT, ART, MONO, ICON = monkey.NIGHT, monkey.head("H"), monkey.outline("H"), monkey.porthole("H")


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
    save(place(ART, full, .6), folder + "bare_icon_v5_foreground.png"); save(place(MONO, full, .6), folder + "bare_icon_v5_monochrome.png")
    save(place(ICON, small, .98), folder + "bare_icon_v5.png"); save(place(ICON, small, .98), folder + "bare_icon_v5_round.png")
    save(place(ICON, small, .98), folder + "app_icon.png")
    save(place(ART, full, .6), folder + "layered_app_icon.png"); save(place(None, full, 1, NIGHT), folder + "layered_app_icon_background.png")
    save(place(MONO, full, .6), folder + "layered_app_icon_monochrome.png")

save(place(ICON, 512, .98), "chrome/android/java/res/drawable-nodpi/bare_welcome_logo.png"); save(place(ICON, 384, .98), "chrome/browser/ui/android/logo/java/res/drawable-nodpi/hefty_monkey.png")
save(monkey.banner("H").resize((640, 360), Image.LANCZOS), RES + "drawable-xhdpi/bare_tv_banner.png")
# The tab of a page of the browser's own.
for name, scale in (("mdpi", 1), ("hdpi", 1.5), ("xhdpi", 2), ("xxhdpi", 3), ("xxxhdpi", 4)):
    folder = "chrome/browser/ui/android/favicon/java/res/drawable-%s/" % name; n = int(16 * scale)
    save(place(ART, n, 1.1), folder + "bare_logo_favicon16.png"); black = place(MONO, n, 1.1); save(Image.merge("RGBA", (*[Image.new("L", (n, n))] * 3, black.getchannel("A"))), folder + "bare_logo_mono16.png")
ICON.resize((128, 128), Image.LANCZOS).save(os.path.join(ROOT, "extension/icon.png"), optimize=True)

if len(sys.argv) > 1:   # every file except the new banner has to replace one of Bare's, at the same size
    for folder, _, files in os.walk(OUT):
        for f in files:
            mine = os.path.join(folder, f); theirs = os.path.join(sys.argv[1], os.path.relpath(mine, OUT))
            if not os.path.exists(theirs): print("new file:", os.path.relpath(mine, OUT)); continue
            a, z = Image.open(mine).size, Image.open(theirs).size
            if a != z: print("size", os.path.relpath(mine, OUT), a, "Bare's", z)
