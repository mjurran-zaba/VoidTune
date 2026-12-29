# VoidTune

A friendly Android music player for everyday listening. VoidTune streams from YouTube Music, plays nicely with your Spotify library, and keeps your offline songs, lyrics, and listening habits in one place — no account required to just press play.

<p align="center">
  <a href="https://github.com/mjurran-zaba/VoidTune/releases"><img src="https://img.shields.io/github/v/release/mjurran-zaba/VoidTune?style=for-the-badge" alt="Latest release" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/mjurran-zaba/VoidTune?style=for-the-badge" alt="License: GPL-3.0" /></a>
  <img src="https://img.shields.io/badge/Android%208.0%2B-3DDC84?style=for-the-badge&logo=android&logoColor=black" alt="Requires Android 8.0 or higher" />
  <img src="https://img.shields.io/badge/Kotlin-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin" />
  <img src="https://img.shields.io/badge/C%2B%2B-00599C?style=for-the-badge&logo=cplusplus&logoColor=white" alt="C++" />
  <img src="https://img.shields.io/badge/Python-3776AB?style=for-the-badge&logo=python&logoColor=white" alt="Python" />
  <img src="https://img.shields.io/badge/JavaScript-F7DF1E?style=for-the-badge&logo=javascript&logoColor=black" alt="JavaScript" />
</p>

VoidTune started life as a personal fork of [ArchiveTune](https://github.com/rukamori/ArchiveTune) and grew into the app we use every day — faster playback, fewer buffering headaches, a tidier library, and Spotify support that doesn't get in the way. The code below is the result of a lot of small fixes, polish, and listening.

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

- **Streaming that just works** — songs from YouTube Music with fast starts, and guest mode works without signing in. Logged in? Your likes, playlists, and history follow you.
- **Spotify, the friendly way** — browse your Spotify playlists, liked songs, and followed artists right inside VoidTune. Tracks are matched to YouTube audio automatically (with ISRC-based matching to avoid wrong versions), and any playlist can be cloned into a local one.
- **Offline downloads** — download songs, albums, and playlists for offline listening. A storage manager shows exactly what's taking space, and downloads can live on internal storage or an SD card.
- **Lyrics and artwork** — synced lyrics from multiple providers, plus animated canvas artwork when it's available.
- **Discover what's new** — new releases from artists you follow on YouTube Music and Spotify, a music news feed, and charts/trending playlists on the home screen.
- **Recognize what's playing** — tap to identify songs around you (floating recognition bubble available on the GMS flavor).
- **Your library, your way** — liked songs, downloaded and cached music, local files, Listen Later, your top 50, stats, and a Year in Music recap you can share.
- **Made to fit your phone** — many player designs and themes, widgets, Android Auto, TV and automotive builds, and translations for a lot of languages.
- **Backup & restore** — take your settings and library with you; downloaded tracks are re-downloaded automatically after a restore.

## Download

Grab the latest build from [GitHub Releases](https://github.com/mjurran-zaba/VoidTune/releases). There are two flavors:

| Flavor | Good for | Notes |
| --- | --- | --- |
| **GMS** | Most Android phones | Includes Chromecast support, the floating music-recognition bubble, and in-app update installation. |
| **FOSS** | De-Googled phones | No Google Play services libraries. Core listening features are identical; updates are installed manually. |

For most phones, the GMS universal APK is the one to pick. Installing a newer release over the old one keeps your downloads, settings, and logins — no need to uninstall first.

## Build from source

You'll need JDK 21 and the Android SDK (compile SDK 37). VoidTune uses Git submodules (`:core` and friends), so clone recursively:

```bash
git clone --recurse-submodules https://github.com/mjurran-zaba/VoidTune.git
cd VoidTune
python3 scripts/patch_core.py
./gradlew :core:test
./gradlew :app:assembleGmsMobileUniversalRelease
```

Swap `Gms` for `Foss` in the last command if you want the FOSS flavor.

## Credits & license

VoidTune is built on top of **[ArchiveTune](https://github.com/rukamori/ArchiveTune)** by **[Rukamori](https://github.com/rukamori)** — thank you for the foundation this project stands on. It also leans on a bunch of open-source libraries and modules; see [MODULES.md](MODULES.md) for the full list.

Released under the **GNU General Public License v3.0** — see [LICENSE](LICENSE).

<p align="center">
  <img src="assets/voidtune-icon.png" alt="VoidTune app icon" width="120" /><br />
  <b>VoidTune</b><br />
  <sub>Press play. Enjoy the music.</sub>
</p>
