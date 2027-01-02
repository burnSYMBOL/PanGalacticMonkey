# Making a release without any help

GitHub does the work. You need a browser, and a Fire TV or phone to try the result.

## When a new engine comes out

Nothing to start. **New engines** looks every morning for a newer Firefox engine (Chunky) and Chrome engine (Hefty), builds it, and makes a draft release. You then get an issue, which GitHub also sends you by e-mail:

- **"Version 3.2.1 is ready to publish"**: open Releases, try a file or two from the draft, then press Edit and **Publish release**.
- **"... doesn't build" or "... don't fit"**: the engine changed in a way that needs a programmer. The published apps keep working with the engine they have.

A new Chrome engine takes about 12 hours to build, a new Firefox engine about 15 minutes.

## When you want one yourself

1. Open **Actions → Make a release → Run workflow**.
2. Write in a sentence what is new. Leave the version empty for the next number.
3. After about 15 minutes the issue arrives.

Slim, Chunky and Hefty always have the same version. If Hefty didn't change, the last one comes out again under the new number, without a new build.

Nobody is asked to download an app that only got a new number. A hidden line in the release notes, `<!-- changed Slim=3.4.0 ... -->`, says for each file since which version it is the same, and the apps look there before they tell anyone about an update. **Make a release** writes that line by itself, so leave it in when you change the text. For a release made by hand, `tools/changed.py` writes it. Name a file after the command to keep quiet about a change that isn't worth a download. Apps older than 3.4.0 don't know the line and announce every release.

For a new Hefty, first run **Actions → Build Hefty** twice, once with `arm` and once with `arm64`, on the branch with your change. When both are done, run **Make a release** with that branch as *hefty_branch*.

## The signing key

Android only updates an app when the new file has the same signature as the installed one. The key for it is the file `.android/debug.keystore` in the home folder of the owner's Mac.

- **Keep a copy somewhere safe.** Without it nobody can ever update an installed PanGalactic Monkey.
- For the automatic releases GitHub needs it too, as a secret named `MONKEY_KEY`. This repository's workflows can use a secret, but nobody can read it back. On the Mac:

```bash
base64 -i ~/.android/debug.keystore | gh secret set MONKEY_KEY -R burnSYMBOL/PanGalacticMonkey
```

Without the secret everything still builds, but without your signature, and the issue says so.

## The F-Droid catalog

Nothing to do. Once you press **Publish release**, **After a release** makes the catalog, signs it and puts it online, in about five minutes. An app that only got a new number stays at the release in which it last changed, so nobody is offered an update for nothing.

- If it goes wrong, you get an issue, and F-Droid keeps offering the version before. **Actions → After a release → Run workflow** tries again.
- Its key is not the one of the apps. It is on the owner's Mac (`.android/pangalacticmonkey-catalog.p12` and `.pass`; keep a copy of those as well) and on GitHub as the secrets `CATALOG_KEY` and `CATALOG_PASS`. Losing it means everyone has to add the catalog again.
- By hand, on the Mac: `uv tool install fdroidserver`, `tools/catalog-auto.sh`, then commit `catalog` and push.
