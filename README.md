# <img src="docs/wristtunes-icon.svg" width="32" height="32" alt="WristTunes icon" align="absmiddle" /> WristTunes

A standalone, native Wear OS music client and offline sync player compatible with Plex Media Server—no companion phone app required.

[![Latest Release](https://img.shields.io/github/v/release/bowuu/wrist-tunes?style=flat-square&color=FF7A00)](https://github.com/bowuu/wrist-tunes/releases/latest)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue?style=flat-square)](LICENSE)

<p align="center">
  <img src="docs/screenshots/home.png" width="156" alt="Material 3 Expressive Home screen with Coral default accent and color-coded navigation pills" />
  <img src="docs/screenshots/playlist.png" width="156" alt="Compact 4-circle Playlist detail header with first track visible" />
  <img src="docs/screenshots/player.png" width="156" alt="Now Playing screen with Coral symmetric 12-cycle Wave Ring and tightened bottom controls" />
  <img src="docs/screenshots/player_ambient.png" width="156" alt="Now Playing screen in Ambient Glow mode showing early-second Coral Wave Ring progress" />
</p>
<p align="center">
  <img src="docs/screenshots/queue.png" width="156" alt="Up Next queue with stacked position header and 4 quick-control buttons" />
  <img src="docs/screenshots/settings.png" width="156" alt="Material 3 Expressive Settings hub with live summaries" />
  <img src="docs/screenshots/backgrounds.png" width="156" alt="Player Background radio picker with OLED Black, Ambient Glow, and Album Art" />
  <img src="docs/screenshots/diagnostics.png" width="156" alt="Diagnostics App and Cache card showing Direct Cache usage and Share Walk Log QR button" />
</p>

## Key Features

- **Smart Direct Play & Opus Transcoding:** Streams/downloads raw native lossy tracks when within bitrate headroom and transcodes lossless/high-bitrate sources to `128`/`192 kbps` Opus (with MP3/direct fallback, optional hardware audio offload toggle, and attenuation-only loudness leveling).
- **True Airplane-Mode Offline Downloads:** Saves tracks, albums, and diff-synced playlists to app-private Room storage with Wi-Fi-only defaults, storage limits (`1 GB`–`Unlimited`), and large-LTE confirmation prompts.
- **Walk Reliability, Live Handoffs & Diagnostics:** Rolling `64 MB` Media3 `SimpleCache` with lookahead pre-caching, clean LTE/Wi-Fi/BT transport handoffs with pooled-socket eviction and offset-aware live-transcode recovery, automatic direct-over-Relay endpoint failover and retesting, cold-boot earbud resume, offline favorite/scrobble mutation queueing, and a built-in **Diagnostics & Data** screen (connection mode, LTE/Wi-Fi data usage, cache usage, audio offload status, and recent event log).
- **Quick Walk Tile & Watchface Complication:** Material 3 Launch Tile (`Resume`, `Shuffle Offline`, `Library Radio`, pinned playlists) and push-updated Now Playing watchface complication.
- **Hardware & Audio Safety:** Rotating bezel/crown media volume with tick haptics and speaker-blast protection when no Bluetooth headset is paired.
- **Wear OS Material 3 Expressive UI (`v1.1.0`):** Built purely on `androidx.wear.compose:compose-material3:1.7.2` with zero legacy Material 2.5 or Horologist UI dependencies—featuring `AppScaffold`/`ScreenScaffold`, edge-morphing `TransformingLazyColumn` lists, `HorizontalPagerScaffold` + `AnimatedPage` player/queue paging, interactive `ButtonGroup` action rows, curved `EdgeButton` primary actions, native `SwitchButton`/`RadioButton` controls, `LevelIndicator` rotary volume feedback, and organic `AlertDialog` confirmations.
- **Compact Settings Hub & Ambient OLED UI:** Streamlined 6-hub Settings (**Playback**, **Appearance**, **Storage**, **Diagnostics**, **App Updates** on GitHub builds, and **Server**, plus version/About footer) with live summaries. Choose between zero-cost **OLED Black** (`#000000`), luminance-aware **Ambient Glow** (soft saturated blur), and crisp **Album Art** with bezel vignette, plus customizable seekable progress ring styles (**Classic Dot**, **Classic Flat**, **Minimal Ring**, **Wave Ring**), **5-Star / Half-Star / Thumbs** rating controls, and static low-bit-safe Wear OS 6 Ambient Mode. Includes **Coral** default accent (+ 5 optional accents) with harmonious M3 tonal schemes, chord-safe round padding (`192dp`–Watch 8), and a 2-page player pager (**Now Playing** + **Up Next** queue with rotary booster, right-edge fast scrub, and quick controls). Tap **Title/Artist** for Track Actions, Radio, Sonic similarity, and album/artist navigation.
- **Header-Only Auth & OTA Updates:** Sends `X-Plex-Token` strictly via HTTP headers (never query strings, including Media3 notification artwork), links via 4-character `plex.tv/link` PIN or manual URL, and supports SHA-256-verified GitHub Releases self-updates over a separate unauthenticated client.

## Install

**Requirements:** Wear OS 3+ round watch (`minSdk 30`, `targetSdk 36`) and a Plex Media Server.

1. Download the latest signed APK (e.g., `wrist-tunes-v1.2.3.apk`) from [GitHub Releases](https://github.com/bowuu/wrist-tunes/releases/latest).
2. Enable **Developer options → ADB / Wireless debugging** on the watch, connect, and install:
   ```bash
   adb install -r wrist-tunes-v1.2.3.apk
   adb shell appops set io.github.wristtunes REQUEST_INSTALL_PACKAGES allow
   ```
   *(The one-time `appops` grant enables in-app updates under **Settings → App Updates** on Wear OS.)*
3. Link your account via **Connect Server** (`plex.tv/link`) or enter a server URL and token under **Manual Server**.

## Build from Source

Requires **JDK 25** (e.g., Android Studio's embedded JBR), **Android SDK Platform `37.2`**, and **Build-Tools `37.0.0`** (uses Gradle `9.9.4`, AGP `9.5.3` built-in Kotlin, Kotlin `2.5.0`, KSP `2.3.16`; bytecode target remains Java 17).

```bash
# Optionally copy local.properties.example -> local.properties for debug dev server seeding

# Dual-flavor unit tests and release lint
./gradlew testGithubDebugUnitTest testPlayDebugUnitTest lintGithubRelease lintPlayRelease

# GitHub sideload APK (includes optional in-app self-updater)
./gradlew assembleGithubRelease

# Google Play App Bundle (omits self-updater and REQUEST_INSTALL_PACKAGES)
./gradlew bundlePlayRelease
```

Signed GitHub Releases publish automatically via `.github/workflows/release.yml` when pushing a `vX.Y.Z` tag (configure `RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, and `RELEASE_KEY_PASSWORD` secrets).

## License & Disclaimer

Released under the [MIT License](LICENSE).

*WristTunes is an independent, unofficial open-source client compatible with Plex Media Server. It is not affiliated with, endorsed by, or sponsored by Plex, Inc., Google LLC, or Samsung Electronics.*
