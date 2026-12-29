# Contributing to VoidTune

Thanks for taking an interest. VoidTune is a small project with a small team, so clear bug reports and small, well-explained pull requests help a lot more than perfect code. You do not need to know everything about the codebase to contribute something useful.

## Building the app

You will need JDK 21, the Android SDK 37, and Git. Android Studio works, but any editor is fine.

VoidTune uses Git submodules, so clone recursively:

```bash
git clone --recurse-submodules https://github.com/mjurran-zaba/VoidTune.git
cd VoidTune
python3 scripts/patch_core.py
./gradlew :core:test
./gradlew :app:assembleGmsMobileUniversalRelease
```

Use `Foss` instead of `Gms` in the last command if you want the FOSS flavor.

A few repo-specific things worth knowing:

- `:core` is a separate repository (the InnerTube layer). VoidTune pins one specific commit of it, so changes there usually need to land in that repo first.
- `scripts/patch_core.py` applies VoidTune-specific tweaks before CI builds. Running it locally keeps your build closer to CI.
- Please do not commit `local.properties`, keystores, APKs, or generated files.

## Reporting a bug

A report with the following details gets fixed much faster:

- Phone model and Android version
- Flavor (GMS or FOSS) and app version
- Whether you were logged in or using guest mode (this matters a lot for playback issues)
- Steps to reproduce, and what you expected to happen
- A logcat, screenshot, or video if the app crashes or freezes

One bug per issue keeps things manageable. And a quick check that saves everyone time: if a song will not play, try opening the same link in the official YouTube Music app first. If it does not play there either, the source video may be deleted, private, or region-locked — that is not really a VoidTune bug.

## Suggesting a feature

Tell us the problem you are trying to solve, not just the solution you have in mind. Keep the scope realistic for a small project. Maintainers may say “not planned” or “later” — that is not personal, it is just limited time.

## Making changes

- Work on a branch and open a pull request with a short explanation of *why* the change exists.
- Keep pull requests reasonably small, and follow the style of the code around your change. Please avoid unrelated reformatting.
- Run the checks that match your change — for example `:core:test` when you touch the core module, or an app build when you touch UI/playback code.
- If you are unsure whether a change fits, opening an issue to discuss it first is usually faster than opening a large pull request.

## Reviews

Reviews can take a while because this is not a big team. Thanks for your patience. If your pull request sits quietly for a while, a polite ping is fine.
