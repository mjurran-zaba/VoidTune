<p align="center">
  <img src="assets/voidtune-logo-transparent.gif" alt="VoidTune" width="360" />
</p>

VoidTune is the music player I use every day on my phone. It plays music from YouTube Music, can pull in your Spotify playlists, and works fine without an account if you just want to hit play and listen.

I forked ArchiveTune after getting tired of playback buffering on my own connection, then kept fixing the small things I ran into daily. Some changes are tiny. Some are not. This repo is where they ended up.

<table align="center" border="0" cellspacing="14" cellpadding="6">
  <tr>
    <td rowspan="2" valign="middle" align="center">
      <b>LATEST RELEASE</b><br /><br />
      <a href="https://github.com/mjurran-zaba/VoidTune/releases"><img src="https://img.shields.io/github/v/release/mjurran-zaba/VoidTune?style=flat-square&label=RELEASE&labelColor=23262B&color=0DA58C" alt="Latest release" height="38" /></a><br /><br />
      <img src="assets/built-with-kotlin.svg" alt="Built with Kotlin" height="34" />
    </td>
    <td align="center">
      <a href="LICENSE"><img src="https://img.shields.io/github/license/mjurran-zaba/VoidTune?style=flat-square&label=LICENSE&labelColor=23262B&color=0DA58C" alt="License: GPL-3.0" height="28" /></a>
    </td>
    <td align="center">
      <img src="https://img.shields.io/badge/46%20LANGUAGES-0DA58C?style=flat-square&labelColor=23262B" alt="46 languages" height="28" />
    </td>
  </tr>
  <tr>
    <td align="center">
      <img src="https://img.shields.io/badge/ANDROID-8.0%2B-0DA58C?style=flat-square&labelColor=23262B" alt="Requires Android 8.0 or higher" height="28" />
    </td>
    <td align="center">
      <a href="https://github.com/mjurran-zaba/VoidTune/pulls"><img src="https://img.shields.io/badge/PRs%20WELCOME-0DA58C?style=flat-square&labelColor=23262B" alt="Pull requests welcome" height="28" /></a>
    </td>
  </tr>
  <tr>
    <td align="center">
      <img src="https://img.shields.io/badge/NO%20ADS-0DA58C?style=flat-square&labelColor=23262B" alt="No ads" height="32" />
    </td>
    <td align="center">
      <img src="https://img.shields.io/badge/NO%20LOGIN-0DA58C?style=flat-square&labelColor=23262B" alt="No login required, guest mode works" height="32" />
    </td>
    <td align="center">
      <img src="https://img.shields.io/badge/OFFLINE%20DOWNLOADS-0DA58C?style=flat-square&labelColor=23262B" alt="Offline downloads" height="32" />
    </td>
  </tr>
  <tr>
    <td colspan="3" align="center">
      <b>TECH STACK</b><br />
      <img src="https://img.shields.io/badge/Jetpack%20Compose-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" height="24" />&nbsp;
      <img src="https://img.shields.io/badge/C%2B%2B-00599C?style=flat-square&logo=cplusplus&logoColor=white" alt="C++" height="24" />&nbsp;
      <img src="https://img.shields.io/badge/Python-3776AB?style=flat-square&logo=python&logoColor=white" alt="Python" height="24" />&nbsp;
      <img src="https://img.shields.io/badge/JavaScript-F7DF1E?style=flat-square&logo=javascript&logoColor=black" alt="JavaScript" height="24" />
    </td>
  </tr>
</table>

<p align="center">
  <a href="https://www.youtube.com/watch?v=pPS2NO2RRt4"><img src="assets/voidtune-promo-poster-yt.jpg" alt="Watch the VoidTune promo video on YouTube" width="720" /></a><br />
  <sub><a href="https://www.youtube.com/watch?v=pPS2NO2RRt4">Watch the promo video on YouTube</a></sub>
</p>

## Preview

<table align="center">
  <tr>
    <td align="center"><img src="assets/preview/01-home-quick-picks.png" alt="Home screen with Quick picks" width="220" /><br /><sub>Home · Quick picks</sub></td>
    <td align="center"><img src="assets/preview/02-now-playing.png" alt="Now playing screen" width="220" /><br /><sub>Now playing</sub></td>
    <td align="center"><img src="assets/preview/03-library.png" alt="Library screen" width="220" /><br /><sub>Library</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="assets/preview/04-spotify-playlists.png" alt="Spotify playlists in the library" width="220" /><br /><sub>Spotify playlists</sub></td>
    <td align="center"><img src="assets/preview/05-artist-page.png" alt="Artist page" width="220" /><br /><sub>Artist page</sub></td>
    <td align="center"><img src="assets/preview/06-music-recognition.png" alt="Music recognition screen" width="220" /><br /><sub>Music recognition</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="assets/preview/07-news-from-developers.png" alt="News from developers feed" width="220" /><br /><sub>News feed</sub></td>
    <td align="center"><img src="assets/preview/08-new-releases-youtube-music.png" alt="New releases from YouTube Music" width="220" /><br /><sub>New releases · YouTube Music</sub></td>
    <td align="center"><img src="assets/preview/09-new-releases-spotify.png" alt="New releases from Spotify" width="220" /><br /><sub>New releases · Spotify</sub></td>
  </tr>
</table>

## Features

- **Playback** — Music comes from YouTube Music and usually starts fast. You do not need an account; guest mode works. Sign in if you want your liked songs, playlists, and history.
- **Spotify playlists** — Your Spotify playlists, liked songs, and followed artists show up in the library. VoidTune finds the matching track on YouTube and plays that. Occasionally it picks the wrong version, so there is a button to flag the match and fix it.
- **Downloads** — Songs, albums, and playlists can be downloaded for offline listening. The storage screen shows how much space everything takes, and you can move downloads to an SD card when internal storage gets tight.
- **Lyrics and artwork** — Lyrics come from several providers, so one of them being down is usually not the end of the world. Animated canvas artwork shows up when a song has it.
- **Stuff to discover** — Quick picks and trending playlists on Home, new releases from artists you follow, and a small news feed. Nothing fancy. Just things to tap when you do not know what to play next.
- **Music recognition** — There is a screen for identifying a song playing around you. The floating bubble version is only in the GMS flavor.
- **Library bits** — Liked songs, downloaded music, cached songs, local files, Listen Later, your top 50, listening stats, and a Year in Music recap you can share. It adds up over time.
- **Making it yours** — Themes and player layouts can be changed quite a bit. There are widgets, Android Auto support, and TV builds too, plus translations for a bunch of languages.
- **Backup** — Settings and library data can be backed up and restored. The audio files themselves are not inside the backup, so downloaded songs are downloaded again after a restore.

<p align="center">
  <img src="assets/voidtune-localization-candles.png" alt="Localization coverage by language" width="720" />
</p>

## Download

New builds are posted on [GitHub Releases](https://github.com/mjurran-zaba/VoidTune/releases). There are two flavors:

| Flavor | Good for | Notes |
| --- | --- | --- |
| **GMS** | Most Android phones | Adds Chromecast, the floating music-recognition bubble, and installing updates from inside the app. |
| **FOSS** | Phones without Google Play services | No Google Play services libraries. Listening works the same; you update by downloading a new APK yourself. |

If your phone is a normal Android phone, the GMS universal APK is the safe pick. Installing a newer build over the old one keeps your downloads, settings, and logins.

## Build from source

You will need JDK 21 and the Android SDK 37 to compile. The app itself runs on Android 8.0 and newer.

VoidTune uses Git submodules, so clone it recursively:

```bash
git clone --recurse-submodules https://github.com/mjurran-zaba/VoidTune.git
cd VoidTune
python3 scripts/patch_core.py
./gradlew :core:test
./gradlew :app:assembleGmsMobileUniversalRelease
```

The patch script applies the same tweaks CI uses to the core module. Running the core tests first tends to save surprises later. Use `Foss` instead of `Gms` in the last command if you want the FOSS flavor.

## Credits & license

VoidTune would not exist without [ArchiveTune](https://github.com/rukamori/ArchiveTune) by [Rukamori](https://github.com/rukamori). I forked that project, changed a lot of small things along the way, and tried to keep the original code easy to find next to the changes. Thanks also to everyone behind the libraries in [MODULES.md](MODULES.md).

Released under the **GNU General Public License v3.0** — see [LICENSE](LICENSE).

<p align="center">
  <img src="assets/voidtune-wordmark-dark.png#gh-light-mode-only" alt="VoidTune" width="320" />
  <img src="assets/voidtune-wordmark-light.png#gh-dark-mode-only" alt="VoidTune" width="320" /><br />
  <img src="assets/voidtune-dance.gif" alt="Animated chibi dancers celebrating" width="320" /><br />
  <sub>Thanks for stopping by.</sub>
</p>
