# What is inside Slim and Chunky

Every part of the two browsers, what it does, when it runs, and why it is there. All of it was read line by line and measured for 3.3.0 in December 2026. Times and memory are from an Android emulator with the ARM64 files, so a real stick will differ.

## The processes

An app on Android can consist of several programs that run side by side. Each takes memory, so each needs a reason.

**Slim** has one of its own, about 75 MB. The page itself runs in a second one that belongs to Android's WebView. At rest Slim uses no processor time worth measuring.

**Chunky** brings a whole engine and has these:

| Process | Memory | What it does | Needed? |
| --- | --: | --- | --- |
| main | 151 MB | The screen, menus, settings, network, and Gecko's own center | Yes |
| `:gpu` | 36 MB | Draws pages and videos. If it crashes, the page stays | Yes |
| `:sandboxed_tab` | 47 MB | The page you look at, locked away from everything else | Yes. Low-memory mode keeps it at one |
| `:sandboxed_tab`, second | 88 MB | Firefox add-ons such as uBlock Origin | While an add-on works in the background |
| `:crashhelper` | 7 MB | Mozilla's crash reporter. It always ran, and its reports went nowhere | **No. Removed in 3.3.0** |

Gecko can start more for a moment, for example to play a protected video. They end when they are done.

## What runs by itself

| What | When | Can be turned off |
| --- | --- | --- |
| Look for a newer version | 8 seconds after the start, once a day | Updates… |
| Refresh the ad filters (Slim) | After the start, if a list is older than 3 days | Ad blocker |
| Read the ad filters (Slim) | At the start, 14 ms for 58,000 rules | Ad blocker |
| Web server for your phone | Only while the browser is on screen | Off until you turn it on |
| Sync (Chunky) | While the browser is on screen | Off until you turn it on |
| Write the history to disk | 5 seconds after a page, or when you leave | Private browsing |

Nothing else runs on its own, and nothing runs while the browser is closed.

## The shared part (`Core`)

| File | What it does |
| --- | --- |
| `BrowserActivity` | The browser around the page: tabs, remote control, menus, bookmarks, backup |
| `Tab` | What every page can do, whichever engine shows it |
| `Remote`, `CursorView` | Turn held D-pad keys into smooth pointer movement and scrolling |
| `TopBar`, `Panel`, `StartPage` | The bar, the list that every menu is made of, and the start page |
| `Ui`, `Theme`, `Icon`, `Edges` | Colors, button pictures, and room for the keyboard and the system's bars |
| `Store` | Settings, bookmarks and history |
| `Http`, `Downloads`, `FileShare` | Loading and saving files, and handing one to another app |
| `Pictures` | Tile pictures and site icons. Up to 24 MB in memory, given back when memory runs low |
| `Phone`, `Qr` | Typing from a phone, and the square code for it |
| `Show` | Photos and videos from a phone, shown by Android's own player and deleted afterwards. The phone keeps the list and sends each one when it is its turn. Chunky only; Hefty's `HeftyShow` is the same code |
| `Sync`, `Devices` | Bookmarks, tabs, sent pages, settings and sealed passwords between a person's devices. Chunky only |
| `Backup`, `BookmarkFile`, `PasswordFile` | Reading and writing backup, bookmark and password files |
| `Passwords`, `PasswordKeeper`, `Vault` | Saved passwords and their encryption. Chunky only |
| `Urls`, `Links`, `SearchEngines`, `UserAgents`, `Updates` | Addresses, links for other apps, search, and the names a browser can give |
| `VideoColors`, `RefreshRate` | Which devices show videos blue, and which TV rate fits a video |
| `page.js`, `reader.js`, `youtube.js`, `sponsor.js`, `colors.js` | The small programs that work inside pages |

## Slim

| File | What it does |
| --- | --- |
| `WebTab` | A page in Android's WebView |
| `AdBlocker`, `FilterEngine` | The ad filters. Each request is checked in about 0.02 ms |
| `UserScripts` | Installing and running userscripts |
| `Glue` | The few newer WebView functions, without the library that would be a sixth of the app |

## Chunky

| File | What it does |
| --- | --- |
| `Engine` | Starts Gecko and the built-in helpers |
| `GeckoTab`, `PageView`, `Prompts` | A page in Gecko, and what it may ask |
| `Extensions` | Firefox add-ons |
| `Translator` | Mozilla's translator on the device. Off until you turn it on |
| `EngineColors`, `Recolor` | Blue videos put right inside the engine, and the way out where that can't work |
| `TvRate` | Another refresh rate for the TV while a video fills the screen. Off until you turn it on |
| `bridge`, `youtube`, `smooth`, `match`, `counter`, `sponsor`, `colors` | Built-in helpers. Only those that are on get loaded |

## What changed in 3.3.0

| Change | Effect |
| --- | --- |
| **Gecko's scripts are stored so that they can be read in place.** Before, each process first unpacked all 15 MB into memory | Most of the memory and time saved below |
| The crash reporter is gone, with its two libraries | One process fewer, 4 MB less to download |
| Helpers that are off are no longer loaded at the start | Less to do before the first page |
| Our own packer now works on Chunky's big files too | 2.5 MB less to download |
| History is written to disk a little later, not while a page is still loading | Less work just when a page appears |
| Slim reads its scripts from the app once instead of for every tab | Less work for each new tab |
| Tile pictures and the start page are given back when memory runs low | Up to 24 MB |
| Slim writes ad filter lists straight to the disk. Before, a list was in memory several times over first | Several MB less for a moment, each time EasyList is refreshed |
| Buttons and the start page are only drawn again when something changed | Less work while pages load |
| Chunky hears about scrolling from the engine's drawing process. Before, the page itself had to report every step | 13% less processor time in the app and 23% less in the page while scrolling |
| Chunky connects to the first website while its helpers are still loading | The page appears about 0.1 s sooner, with a site that takes 0.15 s to connect |
| Links opened in the background no longer pile up in memory | At most 4 pages stay loaded, or 2 where memory is short |
| What a backup held for another edition is kept in a file of its own | Not read at every start, and not written again with every setting |
| If Android keeps closing an add-on's process, it is started again after a pause | No endless loop just when memory is short |

| Chunky, ARM64 | Before | Now | |
| --- | --: | --: | --: |
| Memory, with a page and one add-on | 384 MB | 320 MB | **−17%** |
| Download | 94.1 MB | 88.2 MB | **−6%** |
| From pressing the icon to the page, against 3.2.0 | 1.36 s | 1.15 s | **−15%** |

Slim was already lean. Its speed, memory and size stayed the same as in 3.2.0, with four more features.

## A second look

After that, another reviewer read both browsers from the start, without knowing what the first one had concluded. We reproduced each problem before fixing it, and tested it again after.

| Problem | Now |
| --- | --- |
| **Slim: ads on sites with a service worker** never reached the ad blocker. On our test page it stopped 0 of 4 requests | 4 of 4 |
| **Slim closed** when some menu entries were used on a tab whose page had been given up to save memory | Fixed |
| **Chunky's helpers stayed broken** when the first start after installing was cut short: no highlight mode and no YouTube ad blocking | The next start repairs them |
| **Chunky's tabs forgot how far they were scrolled** if you switched soon after, in low-memory mode | They come back where you left them |
| Pressing a direction while a new tab loaded turned Chunky's highlight mode off | It stays on |
| Helpers that took longer than 4 seconds were never heard by the first tab | They are |
| A late answer from the drawing process could fix blue videos twice, so they were blue again | It corrects itself |

## Looked at and left alone

- **Slim's ad filters:** 0.02 ms for each request, with every EasyList rule. Nothing to gain.
- **The engine's developer tools and remote control** in `omni.ja`: about 2 MB. Parts of the engine expect them, so taking them out could break pages for a small gain.
- **The second graphics library** (`ANGLE`), 1.5 MB: some chips need it.
- **`colors.js` and `Recolor`:** rarely used since the fix inside the engine, but the only help on a device where that one can't work.
- **Libraries stored unpacked in the app** would save room after installing, but double the download.

## Tips from other people, tried on our browsers

We looked up each part to see how others do it: the engines' own developers, ad blockers, community projects, and Android's and Amazon's advice. What sounded good was built and measured against what we had, old and new taking turns. Chunky ran 4 to 7 rounds of each, most with uBlock Origin installed.

| Tip | From | What happened here | |
| --- | --- | --- | --- |
| One page process, none kept waiting, small caches | [Mozilla support](https://support.mozilla.org/en-US/questions/1582032) | Chunky's low-memory mode does this already. Without it: 8% more memory and two more processes | **Already in** |
| Limited background threads, smaller pictures, giving memory back when asked | [Android](https://developer.android.com/topic/performance/graphics/load-bitmap), [Amazon](https://developer.amazon.com/apps-and-games/blogs/2023/05/optimize-background-memory-usage) | Slim keeps at most 4 pages, and 1 when memory runs out. After 12 more tabs nothing had leaked | **Already in** |
| Write downloads straight to the disk | General advice | Slim's ad lists did not. Now they do | **Added** |
| Wait 0.25 s before the first drawing | [An older default of the engine](https://bugzilla.mozilla.org/show_bug.cgi?id=1536781) | 5 to 12% less processor time, but on a slow website the first words came after 0.46 s instead of 0.23 s | No |
| Page processes that share a start ("app zygote") | [Mozilla](https://bugzilla.mozilla.org/show_bug.cgi?id=1804868), 33% less for each page process | 2% less in all, one more process, and [known trouble on Android 10](https://bugzilla.mozilla.org/show_bug.cgi?id=1991536) | No |
| Larger network, font and picture buffers | A popular list of settings | No difference beyond chance | No |
| Clean up JavaScript memory sooner | [Mozilla](https://bugzilla.mozilla.org/show_bug.cgi?id=1450787) tried it and took it back | Less memory at one moment, more at another | No |
| Fewer background services | A community project | No difference beyond chance | No |
| File each ad rule under its rarest word | Another ad blocker | Same ads blocked, but 9% slower than our way, with 115,996 rules and 9,165 addresses | No |
| Warm WebView up in the background | [Android](https://developer.android.com/develop/ui/views/layout/webapps/optimize-webview-startup), [Chromium](https://groups.google.com/a/chromium.org/g/android-webview-dev/c/hjn1h7dBlH8) | Quicker in only 11 of 30 starts | No |
| Make tabs' web pages only when they are looked at | Second look | Slim started no sooner beyond chance | No |
| Fewer, larger rules in the cookie pop-up style sheet | Second look | That part was 3 times faster, the whole script was not | No |
| A lighter YouTube hook | Second look | It costs 0.009 s for 40,000 changes to a page | No |
| No memory clean-up during full-screen video | Second look | The clean-up causes no stutter | No |
| Store the engine's settings another way | Second look | 0.007 s at most | No |
| Compile the app ahead of time ("baseline profile") | [Android](https://developer.android.com/baselineprofiles) | Slim starts as fast without | No |

The emulator has more memory and a faster processor than a Fire TV Stick, and it draws without a graphics chip. So tips about drawing video could not be judged and were left alone.
