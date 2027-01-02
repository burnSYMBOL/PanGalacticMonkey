# Hefty

<img src="assets/overlay/chrome/android/java/res_chromium_base/drawable-xhdpi/bare_tv_banner.png" width="480" alt="Hefty, by PanGalactic Monkey">

A Chromium browser for Fire TV that runs Chrome extensions. The big sibling of PanGalactic Monkey's Slim and Chunky.

**[Download Hefty](https://github.com/burnSYMBOL/PanGalacticMonkey/releases/latest).** The ARM64 file was checked on a real tablet and in an Android emulator, and the ARM32 file in an emulator with Android 11 for TVs, where web pages, a video and an extension from the Chrome Web Store worked. That emulator only runs a [slightly changed copy](../.github/arm32-test-copy.py) of the ARM32 file. A real Fire TV is still to be tried.

## What it is

- Chromium 159.0.8154.112 with its "desktop Android" setting, which is what brings Chrome extensions to Android.
- [Bare Browser](https://github.com/BareBrowser/bare-browser) 2.3.0's 524 changes: installing extensions from the Chrome Web Store, uBlock Origin included, no Google tracking.
- Fire TV support: an entry on the home screen, moving between links with the remote, and a pointer that is there from the start (hold OK to go from link to link instead). By liRONCO11, from Bare's pull request 336.
- Its own name, icons, app id (`com.burnsymbol.pangalacticmonkey.hefty`) and update address.

## Which Fire TVs

Chromium 159 needs Android 10 or newer, and Hefty needs about 2 GB of memory: Fire TV Stick 4K (2nd gen, 2023), 4K Max (2nd gen, 2023) and 4K Plus (2025). Older sticks, the Cubes and the newest Vega OS sticks cannot run it; Slim and Chunky remain for the older ones.

## Building

Chromium for Android only builds on 64-bit Intel/AMD Linux.

| Where | How |
| --- | --- |
| A Linux machine: Ubuntu 22.04 or 24.04, 32 GB of memory, 150 GB of disk | `./build.sh arm` |
| GitHub's free machines | Actions → Build Hefty → Run workflow. Runs as a chain of jobs of up to 6 hours each |

Then, on the Mac: `./sign.sh Hefty-arm-unsigned.apk`. The signing key never leaves it.

`arm` is for Fire TV. `arm64` is for phones and for the emulator on an Apple Mac.

## Releasing

Hefty comes out together with Slim and Chunky, in the same release (`V3.5.0`) and with the same version. If Hefty didn't change, `./sign.sh Hefty-arm-unsigned.apk 3.5.1` gives the last one the new number without a new build. Any signed Hefty works too, once its name ends in `-unsigned.apk`.

Then run `tools/catalog.sh` from the top folder and push what it changes, so that the F-Droid catalog offers the new version too.

## Files

- `patches/bare` Bare's changes, untouched. `patches/hefty` Hefty's own.
- `ci/rename.py` changes the name in every text and keeps the translations attached.
- `ci/since` names what changed since a saved build, so that a build which resumes from it only compiles that.
- `extension` is Hefty Monkey, the built-in extension: start page, userscripts, passwords, colors and backup. `tools/pack_extension.sh` packs it.
- `ci/check-patches.sh` proves in under a minute that everything still applies, without the 50 GB source.
- `tools/make_icons.py` draws the icons. `tools/fix_pointer.py` put the pointer right in the finished 3.3.0 files; newer builds have `patches/hefty/0008` instead.

## Licenses

BSD 3-Clause ([LICENSE](LICENSE)), like Chromium and Bare. uBlock Origin is included unchanged and stays GPL-3.0. See [NOTICE](NOTICE) and `licenses/`. Not affiliated with Google, Amazon or Bare.
