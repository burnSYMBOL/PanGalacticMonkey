<div align="center">

<img src="docs/art/hero.svg" width="100%" alt="PanGalactic Monkey: browse the whole galaxy from your couch"/>

[![Download](https://img.shields.io/github/v/release/burnSYMBOL/PanGalacticMonkey?style=for-the-badge&label=Download&color=03c95a&logo=android&logoColor=white)](https://github.com/burnSYMBOL/PanGalacticMonkey/releases/latest)
![Platform](https://img.shields.io/badge/Platform-Fire%20TV%20%7C%20Android%20TV-6a0dad?style=for-the-badge&logo=androidtv&logoColor=white)
![Core](https://img.shields.io/badge/Core-WebView%20%7C%20GeckoView-1a1a2e?style=for-the-badge&logo=googlechrome&logoColor=white)

</div>

#  PanGalactic Monkey 👽🐵
A remote‑friendly, full‑featured web browser built specifically for **Amazon Fire TV** and **Android TV**. No mouse. No keyboard. Just a remote — and the whole internet.

<div align="center"><img src="docs/art/demo.gif" width="80%" alt="The start page, a tile and a web page, all controlled with a TV remote"/></div>

# 📺 New in 2.1.0

<img src="docs/art/youtube-2.1.0.svg" width="100%" alt="Wait before the first YouTube video: about 21 seconds with ads, about 2 seconds in 2.1.0"/>

- **YouTube without ads**, built into Slim and Chunky and on by default  
- **Google and YouTube sign‑in** no longer stops at "This browser or app may not be secure"  

# 🚀 New in 2.0.0

<img src="docs/art/features.svg" width="100%" alt="Start page, user agent switcher, search engines, bookmark folders, backup and restore, extension settings"/>

Both editions were rewritten from scratch.

<img src="docs/art/numbers.svg" width="100%" alt="2.0.0 compared with 1.4.3"/>

| Lower is better | Slim 1.4.3 | Slim 2.0.0 | Change | Chunky 1.4.3 | Chunky 2.0.0 | Change |
|:--|--:|--:|--:|--:|--:|--:|
| Start time | 1.11 s | 0.56 s | **−50%** | 1.11 s | 0.43 s | **−61%** |
| Memory | 162 MB | 132 MB | **−19%** | 530 MB | 345 MB | **−35%** |
| Processor time, 4 s of scrolling | 3,090 ms | 2,115 ms | **−32%** | 5,605 ms | 4,325 ms | **−23%** |
| Download size | 3.9 MB | 0.2 MB | **−94%** | 103 MB | 94 MB | **−8%** |

<sub>Middle values of repeated runs on an Android TV emulator on a Mac, counting every process of the app. Chunky size is the ARM64 download. A real Fire TV will give different numbers.</sub>

<img src="docs/art/divider.svg" width="100%" alt=""/>

<img src="https://iili.io/C0Dfvgj.jpg" width="100%"/>

# *Introducing Slim & Chunky!*

The PanGalactic Monkey browser family now comes in **two editions**, each designed for different needs while sharing the same core experience.

## 🐒 PanGalactic Monkey Slim (WebView Edition ~0.2MB)
The original lightweight browser — now officially named **Slim**.

- Built on **Android WebView**
- Ultra‑tiny footprint (~0.2MB)
- Fast, simple, minimal
- Universal compatibility across all Android devices
- Ideal for users who want speed and minimal storage usage

## 🦍 PanGalactic Monkey Chunky (GeckoView Edition ~90MB)
The new heavyweight version — **Chunky** — powered by **GeckoView**.

- Full **Firefox extension (.xpi)** support  
  - uBlock Origin  
  - Tampermonkey  
  - Any compatible Firefox extension  
- More powerful rendering engine  
- Better standards support  
- Same familiar Monkey interface  
- Requires correct 32‑bit or 64‑bit build (download both if unsure)

---

# ✨ Unified Core Features (Slim + Chunky)

PanGalactic Monkey provides a complete TV‑optimized browsing experience across both Slim (WebView) and Chunky (GeckoView). All new features and improvements are fully merged below.

## 🖱️ Dual Navigation Modes
- **Cursor Mode** — on‑screen cursor controlled with the D‑pad  
- **Tab Navigation Mode** — highlight‑based navigation without a cursor  
- Instant toggle via **Play/Pause** or the top bar  
- Smooth GPU‑accelerated cursor movement with natural velocity ramping  
- Continuous movement system using `Choreographer.FrameCallback`  
- Cursor speed and scroll speed controls in the menu (Slim & Chunky)  
- Hold **OK** and move to drag; scroll any list or frame the cursor is over  
- Hold **Back** to type an address from anywhere  

## 🗂️ Multiple Tabs
- Unlimited independent tabs; older ones sleep to save memory and reload when opened  
- Tab switcher with close, switch, and new tab options  
- Tabs respect dynamic JavaScript settings  

## 🔖 Bookmarks
- One‑tap star icon  
- Full bookmark manager with folders you can name  
- Rename, reorder, or change the address of any bookmark  
- Add from menu or top bar  

## 🕘 History
- Tracks your last 20 pages  
- Delete individual entries or clear all  

## 🕵️ Private Browsing
- No cookies  
- No history  
- Auto‑clears on exit  

## ⬇️ Download Manager
- Confirm downloads before saving  
- Shows full file path  
- Install / Open / Delete actions  
- Custom download location support  
- Works identically in Slim & Chunky  

## 📸 Long‑Press Save
- Hold **OK** for ~0.5s  
- Save images, videos, audio, PDFs, and direct file links

## 🏠 Custom Homepage
- One‑tap home button  
- Use any website, or the built‑in **start page** (menu → Homepage…)  
- Start page: search bar, bookmark tiles and folders, works without internet  
- Hold **OK** on a tile to rename it, move it or change its picture  
- Hold **OK** on any picture on a website to use it for a tile  

## 🔎 Search Engines
- Google, DuckDuckGo, Bing, Brave, Startpage, Ecosia, Qwant, Yahoo, or your own  

## 📱 Type From Your Phone & Send to TV
- Menu → **Phone and Send to TV…**, then scan the code with your phone  
- Type addresses, searches or text on your phone and it appears on the TV  
- Save the **Send to TV** bookmark on your phone to open any page on the TV with one tap  
- Off until you turn it on, only works on your own Wi‑Fi while the browser is open, and needs the code shown on the TV  

## 🎯 Settings for Single Sites
- Menu → **Settings for this site…** remembers zoom, user agent, desktop mode and JavaScript for one site  

## 🧹 Clear Browsing Data
- History, cookies and site data, cached files, the download list and single‑site settings, each with its own switch  

## ⬆️ Update Notices
- Once a day the browser asks GitHub for a newer version, and nothing about you is sent. Menu → **Updates…** turns it off  

## 💙 Fix Blue Videos
- A December 2026 Fire TV update makes the first Fire TV Stick 4K Max show videos with blue faces  
- Chunky corrects it by itself on the updates known to do this. On any other device, use Menu → **Fix blue videos**  

## 🪶 Low‑Memory Mode
- Keeps one page loaded at a time, and gives Chunky's engine smaller caches  
- On by itself on devices with about 1 GB of memory  

## 🎭 User Agent Switcher
- **Amazon Silk** by default  
- Also Chrome, Firefox, Safari on iPad, the browser's own, or a custom one  
- Google's sign-in page always gets the engine's true name, because Google refuses Silk's  

## 💾 Backup & Restore
- Saves bookmarks, folders, tile pictures and settings to one file (Slim: also filter lists and userscripts)  
- Restore from the device, a file manager or a web address  

## 🔍 Zoom In / Out
- Quick access from the menu  

## ⚙️ JavaScript Toggle
- JavaScript ON/OFF switch with persistent storage  
- Loads JS preference before first tab opens  
- Tabs dynamically respect JS state  
- New menu item: **JavaScript: ON/OFF**  

## 🖥️ Request Desktop Site
- Toggle desktop user‑agent mode  
- Works together with the user agent switcher  
- Improves compatibility with desktop‑optimized websites  

## 📺 YouTube Without Ads
- Built into both editions and on by default  
- Videos start right away, with no blank wait where the ad would be  

## 🛡️ Ad‑Block Support (Slim Only)
- Enabled by default  
- Uses **EasyList**  
- Supports custom filter lists  
- Multiple presets including “annoyances”  
- Long‑press hyperlinks to copy filterlist URLs or `.txt` list URLs  

## ✔️ Whitelist Support (Slim Only)
- Per‑site ad whitelisting  
- Toggle ads on/off for individual domains  

## 📜 Userscript Support
### Slim (Built‑in)
- Install from `.js` links  
- Install from device  
- Install from URL  
- Full userscript manager  

### Chunky (Extension‑based)
- Use **Tampermonkey (.xpi)**  
- No built‑in engine (by design) 

## 🧩 Extension Support (Chunky Only)
- Works with any compatible Firefox extension  
- Install from `.xpi` links 
- Install from URL 
- Full extensions manager   
- Settings pages of extensions scroll and click with the remote  
- Takes the place of Slim's built‑in ad blocker and userscripts  

---

# ⚡ Moving from 1.x, and building it yourself

Both editions share one code base:

| Folder | What it is |
|--------|------------|
| `Core` | Remote control, cursor, top bar, menus, tabs, downloads, settings |
| `Slim` | WebView pages, ad blocker, userscripts |
| `Chunky` | GeckoView pages, Firefox extensions |

Version 2.0 has new app IDs: it installs next to 1.x instead of replacing it, and Slim and Chunky can both be installed. Bookmarks from 1.x don't carry over.

Build with JDK 21 and the Android SDK: `./gradlew :Slim:assembleRelease :Chunky:assembleRelease`

---

# 🆚 Slim vs Chunky — Comparison Table

| Feature | **Slim (WebView)** | **Chunky (GeckoView)** |
|--------|---------------------|-------------------------|
| Engine | WebView | GeckoView |
| Size | ~0.2MB | ~90MB |
| Extensions | ❌ None | ✅ Full Firefox (.xpi) |
| Ad‑Block | ✅ Built‑in (EasyList) | ✔️ Use uBlock Origin extension |
| YouTube without ads | ✅ Built‑in | ✅ Built‑in |
| Userscripts | ✅  Built‑in | ✔️ Use Standalone extension |
| Performance | Fast & lightweight | Heavy but powerful |
| Compatibility | Universal | Requires correct 32/64‑bit build |
| Ideal For | Minimalist users | Power users / extension lovers |

---

# 🎮 Remote Control Guide

<div align="center">

| Button | Action |
|:---:|:---|
| 🕹️ **D‑Pad** | Move cursor / navigate links |
| ✅ **OK (tap)** | Click |
| ✅ **OK (hold)** | Save media, edit a tile |
| ◀️ **Back (tap)** | Go back / exit |
| ◀️ **Back (hold)** | Jump to URL bar |
| ⏯️ **Play/Pause** | Toggle Cursor vs Tab Nav |
| ⏪⏩ **Rewind / Fast Forward** | Page back / forward |
| ☰ **Menu** | Open menu |

</div>

---

# 🧭 Top Bar

<div align="center">

`⌂ Home` · `URL Bar` · `★ Bookmark` · `◀ ▶ Back/Forward` · `↻ Reload` · `Scripts (Slim Only)` · `Cursor ON/OFF` · `Tabs (n)` · `☰ Menu`

</div>

---

# ☰ Menu Options

<div align="center">

`Phone and Send to TV` · `Bookmarks` · `History` · `Downloads` · `New tab` · `Ad blocker (Slim)` · `Allow ads on this site (Slim)` · `Userscripts (Slim)` · `Block YouTube ads (Chunky)` · `Extensions (Chunky)` · `Private browsing` · `Search engine` · `User agent` · `Desktop site` · `Zoom` · `Settings for this site` · `Cursor & Scroll speed` · `Hide idle cursor` · `JavaScript` · `Homepage` · `Fix blue videos` · `Low-memory mode` · `Download location` · `Clear browsing data` · `Backup and restore` · `Updates`

</div>

---

# ⚙️ Technical Notes

<details>
<summary><b>Click to expand engineering details 🔧</b></summary>
<br/>

### Slim (WebView)
- Native Android WebView with isolated per‑tab instances  

### Chunky (GeckoView)
- Full GeckoView integration  
- Extension manager for `.xpi` installs  

</details>

---

# 📦 Package Info

<div align="center">

| Key | Value |
|:---|:---|
| **Package** | `com.burnsymbol.pangalacticmonkey.slim` / `com.burnsymbol.pangalacticmonkey.chunky` |
| **Min Android** | Slim 5.0 (API 21) / Chunky 8.0 (API 26) |
| **Platform** | Fire TV / Android TV |

</div>

---

# 🏋️ Hefty (in the works)

A third edition, built on Chromium with **Chrome extensions**, is being made in the [`Hefty`](Hefty) folder. There is nothing to install yet. It has its own license (BSD 3‑Clause).

---

# 📜 License

PanGalacticMonkey is free software, released under the [GNU General Public License v3.0](LICENSE). You may use, study, share and change it; if you share a modified version, its source code must be available under the same license.

Libraries it uses keep their own licenses: GeckoView (Mozilla Public License 2.0), AndroidX (Apache License 2.0) and ZXing (Apache License 2.0).

---

<img src="docs/art/footer.svg" width="100%" alt="Made for exploring the galaxy, one webpage at a time."/>
