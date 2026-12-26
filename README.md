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
- **Quick Resume Tile:** Includes a watch tile showing your last played track and offline status with one-tap launch into the Player.

## Architecture

Single-module Kotlin (`:app`, package `io.github.wristtunes`) using MVVM + Repository with a lightweight manual DI container (`AppContainer`):

```text
app/src/main/kotlin/io/github/wristtunes/
├── WristTunesApp.kt                # Application + Coil 3 authenticated ImageLoader
├── MainActivity.kt                 # Splash screen + Compose entry point
├── di/AppContainer.kt              # Manual DI wiring (zero Hilt/KSP bloat)
├── data/
│   ├── api/                        # MediaServerApi, AuthHeaderInterceptor, MediaUrlBuilder, DTOs
│   ├── model/                      # Domain models & settings enums
│   ├── offline/                    # Room DB, DAO, OfflineTrackResolver, OfflineDownloadService
│   ├── repository/                 # ServerAuthRepository (PIN polling & server discovery)
│   ├── settings/                   # Jetpack DataStore preferences
│   └── update/                     # GitHubReleaseChecker, AppSelfUpdater, UpdateInstallReceiver
├── playback/
│   ├── PlaybackService.kt          # Foreground MediaLibraryService + ExoPlayer (dynamic wake mode)
│   ├── PlaybackController.kt       # MediaController bridge with strict offline-first resolution
│   └── AudioRoutingGuard.kt        # Horologist audio output / rotary volume wrapper
├── tile/
│   └── QuickResumeTileService.kt   # ProtoLayout Quick Resume watch tile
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
4. WristTunes discovers owned and shared media servers on the account, tests all connection endpoints concurrently (3-second local, 5-second remote/relay timeout), strictly prioritizes reachable remote `plex.direct` HTTPS endpoints over local LAN IPs (direct HTTPS → direct HTTP → Plex Relay → local backup) for smooth Wi-Fi → LTE driveway handoffs without clinging to local IPs, automatically fails over between saved endpoints on connectivity errors, and falls back to the **Servers** picker if needed.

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
