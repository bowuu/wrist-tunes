# WristTunes

A clean, native, standalone open-source music client and offline sync player for round Android smartwatches (minSdk 30 / Wear OS 3+, targetSdk 35), compatible with personal media server REST APIs.

> **Disclaimer:** *WristTunes is an independent, unofficial open-source third-party client compatible with Plex Media Server. It is not affiliated with, endorsed by, or sponsored by Plex, Inc., Google LLC, or Samsung Electronics.*

## Features

- **100% Standalone Playback:** Runs directly on your watch over Wi-Fi or LTE with no companion phone app required.
- **True Airplane-Mode Offline Sync:** Downloads individual tracks, full albums, or full playlists into app-private storage indexed by Room. When playing from **Downloaded** (or whenever a queued track exists locally on disk), WristTunes resolves the local `file://` URI directly with **zero network requests**.
- **LTE Data-Saver Mode:** Toggle between `128 kbps LTE` transcoded MP3 streaming/downloads and `Original` direct play.
- **Header-Only Auth Security:** Authentication tokens (`X-Plex-Token`) are injected strictly via an OkHttp header interceptor shared across REST calls, Media3 `OkHttpDataSource.Factory`, and Coil 3 image loading—never appended to URL query strings.
- **Speaker Blast Protection:** Uses Horologist `SystemAudioRepository` plus `AudioManager` output checks to prompt before blasting audio through the watch speaker when no Bluetooth headset is paired (with a one-time speaker override).
- **Round-Screen UX & Rotary Volume:** Built with Horologist `AppScaffold`, `ScreenScaffold`, `ScalingLazyColumn`, `PlayerScreen`, and `VolumePositionIndicator`. Turning the bezel or crown on the Player screen adjusts media volume directly.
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
│   └── settings/                   # Jetpack DataStore preferences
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
4. WristTunes discovers owned and shared media servers on the account, tests all connection endpoints concurrently (3-second local, 5-second remote/relay timeout), prefers reachable main Plex remote access (direct HTTPS → direct HTTP → Plex Relay) with local IP endpoints as backup, automatically fails over between saved endpoints on connectivity errors for smooth Wi-Fi ↔ LTE handoff, and falls back to the **Servers** picker if needed.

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
3. Install the debug APK:
   ```bash
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

## Privacy & Security

- `X-Plex-Product` is set to `WristTunes`.
- `X-Plex-Device-Name` is resolved dynamically from `android.os.Build.MODEL` (fallback: `Smartwatch`).
- `X-Plex-Client-Identifier` is a persistent random UUID stored locally in DataStore.
- No analytics, telemetry, ads, or token query parameters are used.

## License

Released under the [MIT License](LICENSE).
