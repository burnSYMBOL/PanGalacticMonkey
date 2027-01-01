#!/usr/bin/env python3
"""Draws the icons and banners of Slim and Chunky and the pictures in metadata/ (needs Pillow). Hefty/tools/make_icons.py draws Hefty's."""
import os
from PIL import Image
import monkey as m

os.chdir(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))


def save(im, size, path, quality=None):
    os.makedirs(os.path.dirname(path), exist_ok=True); im = im.resize(size, Image.LANCZOS)
    if quality: im.save(path, quality=quality, method=6, alpha_quality=60)
    else: im.save(path, optimize=True)


for letter, edition, q in (("S", "Slim", 36), ("C", "Chunky", 80)):
    icon, head, banner = m.porthole(letter), m.head(letter), m.banner(letter).convert("RGB")
    small = m.banner(letter, 14).convert("RGB") if letter == "S" else banner   # every byte counts in Slim
    save(icon, (144, 144), f"{edition}/src/main/res/drawable-xhdpi/ic_launcher.webp", q); save(small, (320, 180), f"{edition}/src/main/res/drawable-xhdpi/ic_banner.webp", 18 if letter == "S" else q)
    save(head, (192, 192), f"{edition}/src/mobile/res/drawable-xxhdpi/ic_monkey.webp", q)
    for kind in ("", ".mobile"): save(icon, (192, 192), f"metadata/{edition.lower()}{kind}/en-US/images/icon.png")
    save(banner, (320, 180), f"metadata/{edition.lower()}/en-US/images/tvBanner.png")
save(m.porthole("H"), (192, 192), "metadata/hefty/en-US/images/icon.png"); save(m.banner("H").convert("RGB"), (320, 180), "metadata/hefty/en-US/images/tvBanner.png")
