<div align="center">

<img src="docs/art/hero.svg" width="100%" alt="PanGalactic Monkey: browse the whole galaxy from your couch"/>

[![Download](https://img.shields.io/github/v/release/burnSYMBOL/PanGalacticMonkey?style=for-the-badge&label=Download&color=03c95a&logo=android&logoColor=white)](https://github.com/burnSYMBOL/PanGalacticMonkey/releases/latest)
![Platform](https://img.shields.io/badge/Platform-Fire%20TV%20%7C%20Android%20TV-6a0dad?style=for-the-badge&logo=androidtv&logoColor=white)
![Core](https://img.shields.io/badge/Core-WebView%20%7C%20GeckoView%20%7C%20Chromium-1a1a2e?style=for-the-badge&logo=googlechrome&logoColor=white)

</div>

<div align="center">

# 🐒 The world's smallest modern Android TV web browser\*

**Slim is 113 KB, about 36 times smaller than TV Bro. It blocks ads, on YouTube too, and works with just your remote.**

🧩 **Also the first TV browser family with Firefox add‑ons (Chunky) and Chrome extensions ([Hefty](https://github.com/burnSYMBOL/PanGalacticMonkey/releases/tag/Hefty-v0.1.0), test version)\*\***

<sub>\* By APK size, as far as we know, comparing current versions of general‑purpose browsers made for TV. [What we compared](#how-the-sizes-compare). &nbsp; \*\* As far as we know. Both checked in December 2026.</sub>

</div>

**A web browser made for Fire TV and Android TV. No mouse, no keyboard. Just your remote.**

<img src="docs/art/slide-all.jpg" width="100%" alt="All features of PanGalactic Monkey Slim, Chunky and Hefty"/>

## Three editions. Three ways to power them.

| | 🐒 **Slim** | 🦍 **Chunky** | 🏋️ **Hefty** 🧪 |
|:--|:--|:--|:--|
| **Powered by** | Android WebView | Firefox's GeckoView | Our own Chromium build |
| **Add‑ons** | Userscripts | **Firefox add‑ons** | **Chrome extensions** |
| **Size** | **0.11 MB (113 KB)** | About 90 MB | About 175 MB |
| **Best for** | Any Fire TV | Add‑on fans | 2 GB sticks, Fire OS 8+ |
| | [**Download**](https://github.com/burnSYMBOL/PanGalacticMonkey/releases/latest) | [**Download**](https://github.com/burnSYMBOL/PanGalacticMonkey/releases/latest) | [**Test version**](https://github.com/burnSYMBOL/PanGalacticMonkey/releases/tag/Hefty-v0.1.0) |

**We know of no other browser today, on TV or anywhere else, that comes in all three.**

<div align="center"><img src="docs/art/demo.gif" width="80%" alt="The start page, a tile and a web page, all controlled with a TV remote"/></div>

## 🎨 New in 2.3.0

- **Smoother video in Chunky:** the blue video fix is now off until you turn it on, because it costs frames. When on, it is lighter and never searches the page. Chunky also skips 4K, 60 fps and AV1, and starts in low-memory mode. For 4K or 60 fps, turn off Menu → **Smoother videos**
- **Match TV to video and Frame counter in Chunky:** two new switches in the menu, both off at first  
- **Themes:** a light or dark address bar and menus, and any highlight color you like. Menu → **Theme…**

<details>
<summary><b>New in 2.2.0: true video colors, YouTube past one minute, typing from your phone</b></summary>
<br>

<img src="docs/art/new-2.2.0.svg" width="100%" alt="Fix blue videos, YouTube past one minute in Chunky, ad blocker ready 90% sooner in Slim, type from your phone, settings for each site, low-memory mode, update notices"/>

- **Blue videos** on some Fire TV sticks get their true colors back  
- **YouTube in Chunky** no longer stops after one minute  
- **Type from your phone**, and send pages to the TV  
- **Settings for each site**, clear browsing data, update notices and low‑memory mode  
- **Slim's ad blocker** is ready about 90% sooner after the app opens

</details>

<details>
<summary><b>New in 2.1.0: YouTube without ads, Google sign‑in</b></summary>
<br>

<img src="docs/art/youtube-2.1.0.svg" width="100%" alt="Wait before the first YouTube video: about 21 seconds with ads, about 2 seconds in 2.1.0"/>

- **YouTube without ads**, built into Slim and Chunky and on by default  
- **Google and YouTube sign‑in** no longer stops at "This browser or app may not be secure"

</details>

<details>
<summary><b>New in 2.0.0: rewritten from scratch, with measurements</b></summary>
<br>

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

</details>

## 🐒 Slim

**A whole TV browser in 113 KB**, down from 280 KB, with every feature kept: ad blocker, YouTube without ads, userscripts, tabs, themes, downloads and typing from your phone.

<img src="docs/art/slide-slim.jpg" width="100%" alt="PanGalactic Monkey Slim: 113 KB Android TV and Fire TV browser with ad blocker, userscripts and YouTube without ads"/>

### How the sizes compare

| Browser for Android TV, current version | APK size |
|:--|--:|
| **PanGalactic Monkey Slim** | **113 KB** |
| tv-translate 2.17 | 121 KB |
| viyiviyi tv-browser 1.1.2 | 126 KB |
| Beesh TV Browser 2.14 | 418 KB |
| Prism TV 7.1.0 | 2,050 KB |
| Sofa 1.3.3 | 2,435 KB |
| TV Bro 3.2.0, without its Gecko engine | 4,123 KB |
| mrowser 1.5.0 | 5,051 KB |

<sub>Files on each project's GitHub releases page, December 2026. All of them use the web engine that is already on the TV. Not counted: apps made for one site or service, unfinished prototypes, phone browsers that a TV remote can't control (TinyBrowser is 8 KB), and old versions. Prism TV 3.0.0 was 78 KB, and the versions after it are about 2 MB. Know a smaller one? [Tell us](https://github.com/burnSYMBOL/PanGalacticMonkey/issues) and we'll change this page.</sub>

## 🦍 Chunky

Firefox's engine and add‑ons such as uBlock Origin, Tampermonkey and Dark Reader, all usable with the remote. Pick the 32‑bit or 64‑bit download for your device; if unsure, try both.

<img src="docs/art/slide-chunky.jpg" width="100%" alt="Chunky: Firefox add-ons, YouTube without ads, fixes blue videos"/>

## 🏋️ Hefty

Chrome extensions on your TV, with uBlock Origin included. For Fire TV Stick 4K (2nd gen), 4K Max (2nd gen) and 4K Plus.

> 🧪 **[Get the test version](https://github.com/burnSYMBOL/PanGalacticMonkey/releases/tag/Hefty-v0.1.0).** It has not been tried on a real Fire TV yet. Please [tell us](https://github.com/burnSYMBOL/PanGalacticMonkey/issues) how it goes on yours.

<img src="docs/art/slide-hefty.jpg" width="100%" alt="Hefty: Chromium 159, Chrome extensions, uBlock Origin included"/>

## 🎮 Remote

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

## 📖 Everything else

<details>
<summary><b>All features of Slim and Chunky</b></summary>
<br>

**🎨 Themes**

- Light or dark address bar, menus and start page  
- Ten highlight colors, or mix your own with Left and Right, or type a color code  
- The highlight always stays easy to see, whatever color you pick  

**🖱️ Dual Navigation Modes**

- **Cursor Mode** — on‑screen cursor controlled with the D‑pad  
- **Tab Navigation Mode** — highlight‑based navigation without a cursor  
- Instant toggle via **Play/Pause** or the top bar  
- Smooth GPU‑accelerated cursor movement with natural velocity ramping  
- Continuous movement system using `Choreographer.FrameCallback`  
- Cursor speed and scroll speed controls in the menu (Slim & Chunky)  
- Hold **OK** and move to drag; scroll any list or frame the cursor is over  
- Hold **Back** to type an address from anywhere  

**🗂️ Multiple Tabs**

- Unlimited independent tabs; older ones sleep to save memory and reload when opened  
- Tab switcher with close, switch, and new tab options  
- Tabs respect dynamic JavaScript settings  

**🔖 Bookmarks**

- One‑tap star icon  
- Full bookmark manager with folders you can name  
- Rename, reorder, or change the address of any bookmark  
- Add from menu or top bar  

**🕘 History**

- Tracks your last 20 pages  
- Delete individual entries or clear all  

**🕵️ Private Browsing**

- No cookies  
- No history  
- Auto‑clears on exit  

**⬇️ Download Manager**

- Confirm downloads before saving  
- Shows full file path  
- Install / Open / Delete actions  
- Custom download location support  
- Works identically in Slim & Chunky  

**📸 Long‑Press Save**

- Hold **OK** for ~0.5s  
- Save images, videos, audio, PDFs, and direct file links

**🏠 Custom Homepage**

- One‑tap home button  
- Use any website, or the built‑in **start page** (menu → Homepage…)  
- Start page: search bar, bookmark tiles and folders, works without internet  
- Hold **OK** on a tile to rename it, move it or change its picture  
- Hold **OK** on any picture on a website to use it for a tile  

**🔎 Search Engines**

- Google, DuckDuckGo, Bing, Brave, Startpage, Ecosia, Qwant, Yahoo, or your own  

**📱 Type From Your Phone & Send to TV**

- Menu → **Phone and Send to TV…**, then scan the code with your phone  
- Type addresses, searches or text on your phone and it appears on the TV  
- Save the **Send to TV** bookmark on your phone to open any page on the TV with one tap  
- Off until you turn it on, only works on your own Wi‑Fi while the browser is open, and needs the code shown on the TV  

**🎯 Settings for Single Sites**

- Menu → **Settings for this site…** remembers zoom, user agent, desktop mode and JavaScript for one site  

**🧹 Clear Browsing Data**

- History, cookies and site data, cached files, the download list and single‑site settings, each with its own switch  

**⬆️ Update Notices**

- Once a day the browser asks GitHub for a newer version, and nothing about you is sent. Menu → **Updates…** turns it off  

**💙 Fix Blue Videos**

- A December 2026 Fire TV update makes the first Fire TV Stick 4K Max show videos with blue faces  
- Menu → **Fix blue videos** puts the colors right. It is off by default, because it makes video less smooth  
- In full screen, Chunky lets Android correct the colors, which is lighter. The colored parts of a player's buttons look different there  

**🪶 Low‑Memory Mode**

- Keeps one page loaded at a time, and gives Chunky's engine smaller caches  
- On at first in Chunky, off in Slim. Pages load again when you go back to their tab. Change it in Menu → **Low-memory mode**  

**🎭 User Agent Switcher**

- **Amazon Silk** by default  
- Also Chrome, Firefox, Safari on iPad, the browser's own, or a custom one  
- Google's sign-in page always gets the engine's true name, because Google refuses Silk's. In Chunky, so does YouTube  

**💾 Backup & Restore**

- Saves bookmarks, folders, tile pictures and settings to one file (Slim: also filter lists and userscripts)  
- Restore from the device, a file manager or a web address  

**🔍 Zoom In / Out**

- Quick access from the menu  

**⚙️ JavaScript Toggle**

- JavaScript ON/OFF switch with persistent storage  
- Loads JS preference before first tab opens  
- Tabs dynamically respect JS state  
- New menu item: **JavaScript: ON/OFF**  

**🖥️ Request Desktop Site**

- Toggle desktop user‑agent mode  
- Works together with the user agent switcher  
- Improves compatibility with desktop‑optimized websites  

**📺 YouTube Without Ads**

- Built into both editions and on by default  
- Videos start right away, with no blank wait where the ad would be  

**🛡️ Ad‑Block Support (Slim Only)**

- Enabled by default  
- Uses **EasyList**  
- Supports custom filter lists  
- Multiple presets including “annoyances”  
- Long‑press hyperlinks to copy filterlist URLs or `.txt` list URLs  

**✔️ Whitelist Support (Slim Only)**

- Per‑site ad whitelisting  
- Toggle ads on/off for individual domains  

**📜 Userscript Support**

*Slim, built in*

- Install from `.js` links  
- Install from device  
- Install from URL  
- Full userscript manager  

*Chunky, with an extension*

- Use **Tampermonkey (.xpi)**  
- No built‑in engine (by design) 

**🧩 Extension Support (Chunky Only)**

- Works with any compatible Firefox extension  
- Install from `.xpi` links 
- Install from URL 
- Full extensions manager   
- Settings pages of extensions scroll and click with the remote  
- Takes the place of Slim's built‑in ad blocker and userscripts

</details>

<details>
<summary><b>Slim, Chunky and Hefty compared</b></summary>
<br>

| Feature | **Slim (WebView)** | **Chunky (GeckoView)** | **Hefty (Chromium, test version)** |
|--------|---------------------|-------------------------|---|
| Engine | WebView | GeckoView | Chromium 159 |
| Size | ~0.3MB | ~90MB | ~175MB |
| Extensions | ❌ None | ✅ Full Firefox (.xpi) | ✅ Chrome extensions |
| Ad‑Block | ✅ Built‑in (EasyList) | ✔️ Use uBlock Origin extension | ✅ uBlock Origin included |
| YouTube without ads | ✅ Built‑in | ✅ Built‑in | 🧪 Through uBlock Origin |
| Userscripts | ✅  Built‑in | ✔️ Use Standalone extension | ✔️ With an extension, not tried yet |
| Performance | Fast & lightweight | Heavy but powerful | Not measured yet |
| Compatibility | Universal | Requires correct 32/64‑bit build | 2 GB sticks, Fire OS 8+ |

</details>

<details>
<summary><b>Moving from 1.x, and building it yourself</b></summary>
<br>

Slim and Chunky share one code base:

| Folder | What it is |
|--------|------------|
| `Core` | Remote control, cursor, top bar, menus, tabs, downloads, settings |
| `Slim` | WebView pages, ad blocker, userscripts |
| `Chunky` | GeckoView pages, Firefox extensions |
| `Hefty` | Patches and build scripts for the Chromium edition, separate from the shared code |

Version 2.0 has new app IDs: it installs next to 1.x instead of replacing it, and Slim and Chunky can both be installed. Bookmarks from 1.x don't carry over.

Build with JDK 21 and the Android SDK: `./gradlew :Slim:assembleRelease :Chunky:assembleRelease`

</details>

<details>
<summary><b>Package names and Android versions</b></summary>
<br>

| Key | Value |
|:---|:---|
| **Package** | `com.burnsymbol.pangalacticmonkey.slim` / `com.burnsymbol.pangalacticmonkey.chunky` / `com.burnsymbol.pangalacticmonkey.hefty` |
| **Min Android** | Slim 5.0 (API 21) / Chunky 8.0 (API 26) / Hefty 10 (API 29) |
| **Platform** | Fire TV / Android TV |

</details>

## ❓ Questions

<details>
<summary><b>Size, ads, YouTube, Fire TV Stick, and what makes it different</b></summary>
<br>

**What is the smallest web browser for Android TV and Fire TV?**
As far as we know, PanGalactic Monkey Slim. Its APK is 113 KB (0.11 MB), smaller than the current version of every other general‑purpose TV browser we found in December 2026. Versions 1.x were about 3 MB, so some older pages still give that size.

**Does it block ads? On YouTube too?**
Yes. Slim and Chunky block ads and trackers on web pages, and video ads on YouTube.

**Does it work with a Fire TV Stick remote?**
Yes. A pointer moves with the arrow buttons, or you can jump from link to link. You don't need a mouse, a keyboard or an air mouse.

**Can I use Firefox add‑ons or Chrome extensions on a TV?**
Yes. Chunky installs Firefox add‑ons such as uBlock Origin from addons.mozilla.org. Hefty, a test version, is for Chrome extensions.

**How can a whole browser fit in 113 KB?**
Slim shows pages with the web engine that is already on your TV, and uses no libraries. Its icons are drawn from a few lines of code, and its files are packed with a slower, tighter method.

**Is it free?**
Yes. It is free and open source under GPL‑3.0, needs no account, and the app collects nothing about you.

</details>

## 📜 License

[GPL‑3.0](LICENSE). The [`Hefty`](Hefty) folder is BSD 3‑Clause, like the Chromium code it changes. GeckoView (MPL 2.0), AndroidX and ZXing (Apache 2.0) keep their own licenses.

<img src="docs/art/footer.svg" width="100%" alt="Made for exploring the galaxy, one webpage at a time."/>
