#!/usr/bin/env python3
"""Fills in the devices on catalog/choose.html ("Which one is right for my device?").

To add a device, add a line below and run: python3 tools/devices.py
Amazon lists each device's system and memory at https://developer.amazon.com/docs/device-specs/device-specifications
"""
import json, pathlib, re

# What runs on what. The value is the start of the name of the file to take, * in the table means little memory.
OLD = "It needs Android 8, which is Fire OS 7. This device has an older system."
OLDER = "It needs Android 10, which is Fire OS 8. This device has an older system."
SMALL = "It needs about 2 GB of memory."
TIGHT = {"chunky": "This device has little memory for it, so expect fewer open tabs and slower pages."}
OR64 = "If it won't install, take the one that starts with ARM64-."
ANDROID8, ANDROID10 = "It needs Android 8 or newer.", "It needs Android 10 or newer."
KINDS = {
    "vega": {"why": "This stick runs Vega OS, Amazon's own system. It isn't Android, so no Android app from outside Amazon's store can be installed on it, whichever browser you pick."},
    "old": {"best": "slim", "slim": "Slim", "not": {"chunky": OLD, "hefty": OLDER}},
    "seven1": {"best": "slim", "slim": "Slim", "chunky": "ARM32-Chunky", "note": TIGHT, "not": {"hefty": OLDER}},
    "seven": {"best": "chunky", "slim": "Slim", "chunky": "ARM32-Chunky", "not": {"hefty": OLDER}},
    "eight1": {"best": "slim", "slim": "Slim", "chunky": "ARM32-Chunky", "note": TIGHT, "not": {"hefty": SMALL}},
    "eight": {"best": "chunky", "slim": "Slim", "chunky": "ARM32-Chunky", "hefty": "ARM32-Hefty"},
    "tv5": {"best": "slim", "slim": "Slim", "not": {"chunky": ANDROID8, "hefty": ANDROID10}},
    "tv8": {"best": "chunky", "slim": "Slim", "chunky": "ARM32-Chunky", "note": {"chunky": OR64}, "not": {"hefty": ANDROID10}},
    "tv10": {"best": "chunky", "slim": "Slim", "chunky": "ARM32-Chunky", "hefty": "ARM32-Hefty", "note": {"chunky": OR64, "hefty": OR64}},
    "tv1": {"best": "slim", "slim": "Slim", "chunky": "ARM32-Chunky", "note": TIGHT, "not": {"hefty": SMALL}},
    "phone5": {"best": "slim", "slim": "Mobile-Slim", "not": {"chunky": ANDROID8, "hefty": ANDROID10}},
    "phone8": {"best": "chunky", "slim": "Mobile-Slim", "chunky": "Mobile-ARM64-Chunky", "not": {"hefty": ANDROID10},
               "note": {"chunky": "If it won't install, take the one that starts with Mobile-ARM32-."}},
    "phone10": {"best": "chunky", "slim": "Mobile-Slim", "chunky": "Mobile-ARM64-Chunky", "hefty": "ARM64-Hefty",
                "note": {"chunky": "If it won't install, take the one that starts with Mobile-ARM32-.", "hefty": "If it won't install, take the one that starts with ARM32-."}},
}
# name, system, memory in GB
STICKS = """
Fire TV Stick 4K, 3rd gen (2026)|Vega OS|1
Fire TV Stick HD (2026)|Vega OS|1
Fire TV Stick 4K Plus (2025)|Fire OS 8|2
Fire TV Stick 4K Select (2025)|Vega OS|1
Fire TV Stick HD (2024)|Fire OS 7|1
Fire TV Stick 4K Max, 2nd gen (2023)|Fire OS 8|2
Fire TV Stick 4K, 2nd gen (2023)|Fire OS 8|2
Fire TV Stick 4K Max, 1st gen (2021)|Fire OS 7|2
Fire TV Stick, 3rd gen (2020)|Fire OS 7|1
Fire TV Stick Lite (2020)|Fire OS 7|1
Fire TV Stick 4K, 1st gen (2018)|Fire OS 6|1.5
Fire TV Stick Basic Edition (2017)|Fire OS 5|1
Fire TV Stick, 2nd gen (2016 to 2019)|Fire OS 5|1
Fire TV Stick, 1st gen (2014)|Fire OS 5|1"""
BOXES = """
Fire TV Cube, 3rd gen (2022)|Fire OS 7|2
Fire TV Cube, 2nd gen (2019)|Fire OS 7|2
Fire TV Cube, 1st gen (2018)|Fire OS 6|2
Fire TV, 3rd gen (2017)|Fire OS 6|2
Fire TV, 2nd gen (2015)|Fire OS 5|2
Fire TV, 1st gen (2014)|Fire OS 5|2"""
TVS = """
TV with Fire OS 14 and 2 GB or more|Fire OS 14|2
TV with Fire OS 14 and 1.5 GB|Fire OS 14|1.5
TV with Fire OS 8, such as Amazon's 2-Series and 4-Series from 2025|Fire OS 8|2
TV with Fire OS 7 and 2 GB, such as Amazon's Omni and 4-Series from 2021|Fire OS 7|2
TV with Fire OS 7 and 1.5 GB, such as small HD models|Fire OS 7|1.5
TV with Fire OS 5 or 6, such as Toshiba and Insignia from 2018|Fire OS 5 or 6|1"""
OTHER = [
    ("Google TV and Android TV", [
        ("Android 10 or newer, 2 GB of memory or more", "tv10"), ("Android 8 or 9", "tv8"),
        ("Android 8 or newer, less than 2 GB of memory", "tv1"), ("Android 5, 6 or 7", "tv5")]),
    ("Phones and tablets", [
        ("Android 10 or newer", "phone10"), ("Android 8 or 9", "phone8"), ("Android 5, 6 or 7", "phone5")]),
]


def kind(system, memory):
    if system == "Vega OS": return "vega"
    version = int(re.search(r"\d+", system).group())
    return "old" if version < 7 else ("seven" if version == 7 else "eight") + ("" if memory >= 2 else "1")


groups, rows = [], []
for title, lines in (("Fire TV Sticks", STICKS), ("Fire TV Cubes and boxes", BOXES), ("TVs with Fire TV built in", TVS)):
    group = []
    for line in lines.strip().splitlines():
        name, system, memory = line.split("|")
        k = kind(system, float(memory)); group.append((name, k))
        does = ["Yes*" if id == "chunky" and k.endswith("1") else "Yes" if KINDS[k].get(id) else "No" for id in ("slim", "chunky", "hefty")]
        gb = "1 to 3 GB" if "5 or 6" in system else memory + (" GB or more" if lines is TVS and memory == "2" and system != "Fire OS 7" else " GB")
        rows.append("<tr>" + "".join(f"<td>{x}</td>" for x in (name, system, gb, *does)) + "</tr>")
    groups.append((title, group))

page = pathlib.Path(__file__).resolve().parent.parent / "catalog/choose.html"
html = page.read_text()
for start, end, new in (("<tbody>\n", "\n</tbody>", "\n".join(rows)),
                        ("<script>\n", "\nconst FILES", f"const KINDS = {json.dumps(KINDS)};\nconst GROUPS = {json.dumps(groups + OTHER)};")):
    before, rest = html.split(start, 1)
    html = before + start + new + end + rest.split(end, 1)[1]
page.write_text(html)
print(len(rows), "rows")
