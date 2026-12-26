# WristTunes

A clean, native, standalone open-source music client and offline sync player for round Android smartwatches (minSdk 30 / Wear OS 3+, targetSdk 35), compatible with personal media server REST APIs.

> **Disclaimer:** *WristTunes is an independent, unofficial open-source third-party client compatible with Plex Media Server. It is not affiliated with, endorsed by, or sponsored by Plex, Inc., Google LLC, or Samsung Electronics.*

## Features

- **100% Standalone Playback:** Runs directly on your watch over Wi-Fi or LTE with no companion phone app required.
- **True Airplane-Mode Offline Sync:** Downloads individual tracks, full albums, or full playlists into app-private storage indexed by Room. When playing from **Downloaded** (or whenever a queued track exists locally on disk), WristTunes resolves the local `file://` URI directly with **zero network requests**.
- **Opus 192k + Smart Direct Play Audio Engine (v0.3.0):**
  - Offers 3 quality presets for both streaming and offline downloads: **Efficient** (`128 kbps Opus`), **High** (`192 kbps Opus` default), and **Original** (direct file).
  - **Smart Direct Play Bypass:** Automatically streams/downloads raw source files whenever the track is already an ExoPlayer-native lossy format (`opus`, `aac`, `mp3`, `ogg`/`vorbis`) within the tier's bitrate headroom (`<= 160 kbps` on Efficient, `<= 256 kbps` on High) to eliminate lossy-to-lossy generation loss and server CPU overhead.
  - **Resilient Transcode Fallback:** Lossless (`flac`, `alac`, `wav`, `aiff`, `dsd`) and high-bitrate sources transcode via the Plex Universal Music Transcoder to Ogg/Opus (`X-Plex-Client-Profile-Extra`), automatically retrying once with a safe MP3 transcode profile (and direct raw file fallback) if an edge-case server config rejects Opus.
  - **Loudness Leveling:** Parses Plex `Stream` loudness `gain` (dB) and applies optional attenuation-only ReplayGain scaling (`min(1.0, 10^(gain/20))`, default ON in Settings) so loud tracks never clip or blast Bluetooth earbuds.
  - **LTE-First Streaming & Smooth Handoff:** Prioritizes remote `plex.direct` HTTPS endpoints over local LAN IPs for smooth Wi-Fi → LTE driveway handoffs, uses burst-friendly ExoPlayer buffering (`LoadControl` up to 180s / 6 MB) so the cellular modem drops back to idle between bursts, releases wake locks immediately when paused/idle or on LTE, and recovers automatically across network interface switches.
- **OTA Self-Updates (GitHub Releases):** Checks `bowuu/wrist-tunes` GitHub Releases via a separate unauthenticated `OkHttpClient` (media server tokens are never sent to GitHub). Zero-idle-drain auto-checks piggyback once per 24 hours on foreground app open only when a validated internet connection is already active (no background `WorkManager` jobs or idle radio wakeups) to cache and badge new releases only; manual checks and installs work directly over LTE using Android's `PackageInstaller` session API with SHA-256 verification.
- **Header-Only Auth Security:** Authentication tokens (`X-Plex-Token`) are injected strictly via an OkHttp header interceptor shared across REST calls, Media3 `OkHttpDataSource.Factory`, and Coil 3 image loading—never appended to URL query strings.
- **Speaker Blast Protection:** Uses Horologist `SystemAudioRepository` plus `AudioManager` output checks to prompt before blasting audio through the watch speaker when no Bluetooth headset is paired (with a one-time speaker override).
- **Wear OS UI/UX & Up Next Queue (v0.3.0):** Built with Horologist `AppScaffold`, `ScreenScaffold`, `ScalingLazyColumn`, `PlayerScreen`, and `VolumePositionIndicator`. Now Playing adds a downsampled (`128x128`) ambient album-art scrim backdrop, bold edge-fading marquee title (paused when inactive/paused), subtle format badge (`OPUS 192`, `DIRECT AAC`, `FLAC`, `OFFLINE`), hero Play/Pause button with progress ring and buffering spinner, the preserved 4-button bottom bar with active-state pills, rotary bezel/crown volume with tick haptics, and a 2-page `HorizontalPager` swipe to **Up Next** (plus a Now Playing mini-art top card and `40dp` rounded library thumbnails).
- **Rolling 64 MB LTE Streaming Cache & Lookahead Pre-Cacher (v0.4.0):**
  - Process-wide singleton Media3 `SimpleCache` (`64 MB` LRU) keyed by `"plex_stream_${ratingKey}_${qualityTier}"` so rotating auth tokens or `plex.direct` hosts still hit cached bytes, while local offline `file://` tracks bypass the cache entirely.
  - **LTE Burst Lookahead Pre-Caching:** Uses Media3 `CacheWriter` when an online track starts playing to pre-fetch the next 1–2 queued tracks (up to 8 MB each) while the cellular modem is already awake, bridging LTE dead spots.
  - **Zero-Re-Download Cache Promotion:** Downloading a track for permanent offline storage promotes its bytes directly from `SimpleCache` when fully cached instead of re-fetching over LTE.
- **Cold-Boot Earbud Resume (v0.4.0):** Persists the active queue, index, position, shuffle, and repeat state atomically in Room v3 (debounced on transitions and flushed on pause/`onTaskRemoved`/`onDestroy`). Registers `MediaButtonReceiver` and overrides `MediaLibrarySession.Callback.onPlaybackResumption(...)` so tapping Play on Bluetooth earbuds after process kill or reboot reconstructs the queue (offline `file://` first with zero network) and resumes at the exact saved millisecond.
- **Plex Pass Sonic Analysis, Radios & Offline Sync Queue (v0.4.0):**
  - New **Radios & Mixes** hub on Home plus **Track Actions** (long-press any track or tap Now Playing title/artist) with **Track Radio**, **Sonically Similar Tracks** (`/nearest?limit=50&maxDistance=0.25`), **Similar Albums**, and graceful fallbacks when stations are absent.
  - **1-Tap Star / Favorite Toggle:** `PUT /:/rate` with optimistic local updates and Room-backed offline mutation queueing.
  - **Two-Way Timeline & Offline Scrobble Queue:** Sends `/:/timeline` updates only while actively streaming online tracks (never waking the radio for offline `file://` playback). Offline tracks crossing `>= 85%` completion queue `PendingScrobbleEntity` entries in Room and flush opportunistically when online.
- **Incremental Smart Playlist Diff-Sync & Offline Guardrails (v0.4.0):**
  - 1-tap **Sync** action diffs downloaded playlists/albums by `ratingKey`, downloads only newly added tracks, links already-stored shared tracks without re-downloading, and prunes removed entries only when unreferenced by other collections.
  - **Offline Storage Limit** (`1 GB`, `2 GB`, `4 GB` default, `8 GB`, `Unlimited`), live usage readout, 1-tap **Clear Stream Cache**, and a **Warn Large LTE Downloads** toggle (default ON, confirms downloads `> 15` tracks on cellular).
- **Wear OS M3 Quick Walk Launch Tile & Watchface Complication (v0.4.0):**
  - Material 3 Expressive `WristTunesTileService` featuring `"Resume: <Title>"`, 1-tap `[Shuffle Offline]`, `[Library Radio]`, and your top 2 downloaded playlists (throttled binder updates).
  - Push-updated `NowPlayingComplicationService` (`SHORT_TEXT`, `LONG_TEXT`, `SMALL_IMAGE`, `MONOCHROMATIC_IMAGE`) deep-linking straight to Now Playing.
- **Connection Health & Plex Relay Diagnostics (v0.4.0):** Ranks unthrottled direct connections ahead of throttled Plex Relay (`Remote Direct HTTPS > Remote Direct HTTP > LAN HTTPS > LAN HTTP > Relay`), surfaces a Relay throttling warning banner with a 1-tap **Re-test Direct Connections** button, and displays a compact read-only **Diagnostics Card** at the bottom of Settings.

## Architecture

Single-module Kotlin (`:app`, package `io.github.wristtunes`) using MVVM + Repository with a lightweight manual DI container (`AppContainer`):

```text
app/src/main/kotlin/io/github/wristtunes/
├── WristTunesApp.kt                # Application + Coil 3 authenticated ImageLoader
├── MainActivity.kt                 # Splash screen + Compose entry point
├── di/AppContainer.kt              # Manual DI wiring (zero Hilt/KSP bloat)
├── data/
│   ├── api/                        # MediaServerApi, AuthHeaderInterceptor, MediaUrlBuilder, SonicRadioHelper, ConnectionHealth, DTOs
│   ├── model/                      # Domain models & settings enums
│   ├── offline/                    # Room v3 DB, DAO, OfflineTrackResolver, SyncQueueManager, PlaylistDiffSync, OfflineDownloadService
│   ├── repository/                 # ServerAuthRepository (PIN polling & server discovery)
│   ├── settings/                   # Jetpack DataStore preferences
│   └── update/                     # GitHubReleaseChecker, AppSelfUpdater, UpdateInstallReceiver
├── playback/
│   ├── PlaybackService.kt          # Foreground MediaLibraryService + ExoPlayer (dynamic wake mode, pre-cache, resumption, scrobble/timeline)
│   ├── PlaybackController.kt       # MediaController bridge with strict offline-first resolution
│   ├── StreamCache.kt              # Singleton 64 MB SimpleCache, lookahead pre-cacher, and cache promoter
│   ├── PlaybackResumption.kt       # Pure cold-boot queue/position resumption planner
│   ├── MediaItemFactory.kt         # Shared MediaItem <-> MediaTrack converter (no tokens stored)
│   └── AudioRoutingGuard.kt        # Horologist audio output / rotary volume wrapper
├── complication/
│   └── NowPlayingComplicationService.kt # Push-updated Watchface Complication
├── tile/
│   ├── WristTunesTileService.kt    # ProtoLayout M3 Quick Walk Launch watch tile
│   └── SurfaceUpdateThrottler.kt   # Rate-limited Tile & Complication updater
└── ui/
    ├── navigation/                 # SwipeDismissableNavHost route graph
    ├── screens/                    # Home, Auth, Manual Server, Servers, Library, Downloaded, Player, Settings, About
    ├── state/                      # WristTunesViewModel
    ├── theme/                      # OLED true-black Material theme
    └── util/                       # Duration & byte formatting helpers
```

## Setup

### Prerequisites
- JDK 17 (e.g., Android Studio embedded JBR)
- Android SDK Platform 36 & Build-Tools 35/36

### Optional Dev Fast Path (`local.properties`)
Copy `local.properties.example` to `local.properties` (gitignored):

```properties
sdk.dir=C:\\Users\\YOUR_USER\\AppData\\Local\\Android\\Sdk
MEDIA_SERVER_URL=http://192.168.1.50:32400
MEDIA_SERVER_TOKEN=your-dev-token
```

If provided, debug builds seed these credentials into DataStore on first launch (signing out in Settings prevents automatic re-seeding). You can also enter or override a server URL and token directly on the watch under **Settings → Manual Server**.

### 4-Character PIN Linking
1. Open **Connect Server** on the watch (or **Settings → Media Server**).
2. WristTunes displays a 4-character code and polls every 2.5 seconds.
3. Visit `plex.tv/link` in any browser and enter the code.
4. WristTunes discovers owned and shared media servers on the account, tests all connection endpoints concurrently (3-second local, 5-second remote/relay timeout), strictly prioritizes unthrottled direct endpoints ahead of throttled Plex Relay (`Remote Direct HTTPS` → `Remote Direct HTTP` → `LAN HTTPS` → `LAN HTTP` → `Plex Relay`) so `plex.direct` remote HTTPS wins for Wi-Fi → LTE handoffs without clinging to local IPs or getting throttled on Relay when direct access is available, automatically fails over between saved endpoints on connectivity errors, and falls back to the **Servers** picker if needed.

## Build & Verify

```bash
./gradlew assembleDebug testDebugUnitTest lintDebug
```

## Sideloading to a Smartwatch via Wireless Debugging

1. On your watch, enable **Developer options** → **ADB debugging** → **Wireless debugging**.
2. Pair and connect from your computer:
   ```bash
   adb pair <watch-ip>:<pairing-port>
   adb connect <watch-ip>:<connect-port>
   ```
3. Install the signed GitHub release APK once and grant the one-time Wear OS self-update permission (Wear OS omits the "Install unknown apps" Settings screen):
   ```bash
   adb install -r wrist-tunes-vX.Y.Z.apk
   adb shell appops set io.github.wristtunes REQUEST_INSTALL_PACKAGES allow
   ```
   After this one-time setup, future releases can be installed directly from **Settings → App Updates** on the watch (including over LTE).

   *(For local development builds, you can install `app/build/outputs/apk/debug/app-debug.apk` instead; note that switching between a local debug key and the signed GitHub release key requires uninstalling the old build once.)*

## Automated Releases (GitHub Actions)

CI runs `./gradlew assembleDebug testDebugUnitTest lintDebug` on every push to `main` and pull request.

To publish signed GitHub Releases automatically with `.github/workflows/release.yml`, configure these 4 repository secrets under **Settings → Secrets and variables → Actions**:

- `RELEASE_KEYSTORE_BASE64` — base64-encoded `.jks` release keystore
- `RELEASE_KEYSTORE_PASSWORD` — keystore password
- `RELEASE_KEY_ALIAS` — signing key alias
- `RELEASE_KEY_PASSWORD` — signing key password

Then tag and push a semantic release:

```bash
git tag vX.Y.Z && git push origin vX.Y.Z
```

The release workflow builds the signed release APK in a single cached Gradle invocation (`assembleRelease --build-cache --parallel`) with a monotonic `versionCode`, generates a `.sha256` checksum, and publishes both assets to GitHub Releases.

## Privacy & Security

- `X-Plex-Product` is set to `WristTunes`.
- `X-Plex-Device-Name` is resolved dynamically from `android.os.Build.MODEL` (fallback: `Smartwatch`).
- `X-Plex-Client-Identifier` is a persistent random UUID stored locally in DataStore.
- No analytics, telemetry, ads, or token query parameters are used.

## License

Released under the [MIT License](LICENSE).
