package io.github.wristtunes.playback

import io.github.wristtunes.data.api.EndpointHealth
import io.github.wristtunes.data.api.EndpointType
import io.github.wristtunes.data.network.DataUsageSnapshot
import io.github.wristtunes.data.network.NetworkTransport
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackDiagnosticsStoreTest {

    @Test
    fun `ring buffer caps at 200 entries and exposes newest-first and chronological views`() {
        var now = 1_000L
        val store = PlaybackDiagnosticsStore(clockMs = { now })

        repeat(230) { idx ->
            now = 1_000L + idx * 100L
            store.record(DiagnosticTag.NET, "event-$idx")
        }

        val newestFirst = store.recentEvents.value
        assertEquals(200, newestFirst.size)
        assertEquals("event-229", newestFirst.first().message)
        assertEquals("event-30", newestFirst.last().message)
        assertEquals(1_000L + 229 * 100L, newestFirst.first().timestampMs)
        assertEquals(1_000L + 30 * 100L, newestFirst.last().timestampMs)

        val chronological = store.eventsChronological()
        assertEquals(200, chronological.size)
        assertEquals("event-30", chronological.first().message)
        assertEquals("event-229", chronological.last().message)
    }

    @Test
    fun `sanitizes tokens and query strings out of events and url changes`() {
        val store = PlaybackDiagnosticsStore(clockMs = { 5_000L })

        store.record(
            DiagnosticTag.ERR,
            "GET https://192-168-1-5.abc.plex.direct:32400/library/parts/1/file.flac?session=abc&X-Plex-Token=TOPSECRET123 failed"
        )
        store.recordUrlChange(
            label = "Failover",
            fromUrl = "https://relay.plex.services:443/music/:/transcode/universal/start.ogg?X-Plex-Token=RELAYSECRET",
            toUrl = "https://direct.example.test:32400/music/:/transcode/universal/start.ogg?session=s1&token=DIRECTSECRET"
        )
        store.record(DiagnosticTag.OTA, "Header X-Plex-Token: HEADERSECRET")
        store.record(DiagnosticTag.BUF, "   ") // blank must be ignored

        val events = store.recentEvents.value
        assertEquals(3, events.size)
        for (evt in events) {
            assertFalse(evt.message.contains("TOPSECRET123"))
            assertFalse(evt.message.contains("RELAYSECRET"))
            assertFalse(evt.message.contains("DIRECTSECRET"))
            assertFalse(evt.message.contains("HEADERSECRET"))
            assertFalse(evt.message.contains("session=abc"))
            assertFalse(evt.message.contains("session=s1"))
        }
        assertEquals("Failover https://relay.plex.services:443 -> https://direct.example.test:32400", events[1].message)
        assertEquals("Switched server", events[1].displayMessage)
    }

    @Test
    fun `human readable event formatter covers network offload focus buffer and error strings`() {
        assertEquals(
            "Switched LTE -> Wi-Fi",
            DiagnosticEventFormatter.toDisplayMessage(DiagnosticTag.NET, "Switch LTE -> Wi-Fi; evictAll")
        )
        assertEquals(
            "Lost Wi-Fi",
            DiagnosticEventFormatter.toDisplayMessage(DiagnosticTag.NET, "Lost Wi-Fi -> Offline")
        )
        assertEquals(
            "Connected via BT",
            DiagnosticEventFormatter.toDisplayMessage(DiagnosticTag.NET, "VALIDATED gained (BT); evictAll")
        )
        assertEquals(
            "Low power: sleeping",
            DiagnosticEventFormatter.toDisplayMessage(DiagnosticTag.OFFLOAD, "Offload: Sleeping")
        )
        assertEquals(
            "Low power: standby",
            DiagnosticEventFormatter.toDisplayMessage(DiagnosticTag.OFFLOAD, "Offload: Waiting")
        )
        assertEquals(
            "Low power: active",
            DiagnosticEventFormatter.toDisplayMessage(DiagnosticTag.OFFLOAD, "Offload: Active (DSP)")
        )
        assertEquals(
            "Paused by you",
            DiagnosticEventFormatter.toDisplayMessage(DiagnosticTag.FOCUS, "pause (user)")
        )
        assertEquals(
            "Paused (audio unplugged)",
            DiagnosticEventFormatter.toDisplayMessage(DiagnosticTag.FOCUS, "pause (noisy)")
        )
        assertEquals(
            "Retry failed (no connection)",
            DiagnosticEventFormatter.toDisplayMessage(
                DiagnosticTag.ERR,
                "direct_offset_retry ERROR_CODE_IO_NETWORK_CONNECTION_FAILED (BT, online=true)"
            )
        )
        assertEquals(
            "Low power: sleeping (3 flaps)",
            DiagnosticEventFormatter.toDisplayMessage(
                DiagnosticTag.OFFLOAD,
                "Offload: Sleeping (collapsed 3 flaps)"
            )
        )
        assertEquals(
            "Stream quality: Original -> 192 kbps Opus (rebuilt 5 tracks)",
            DiagnosticEventFormatter.toDisplayMessage(
                DiagnosticTag.CFG,
                "Stream quality: Original -> 192 kbps Opus (rebuilt 5 tracks)"
            )
        )
        assertEquals(
            "Shuffle loaded 100 tracks in 1.2s (parallel slices)",
            DiagnosticEventFormatter.toDisplayMessage(
                DiagnosticTag.QUEUE,
                "Shuffle loaded 100 tracks in 1.2s (parallel slices)"
            )
        )
        assertEquals(
            "req=192k Opus Transcode OPUS 192k 48kHz 2ch",
            DiagnosticEventFormatter.toDisplayMessage(
                DiagnosticTag.TRACK,
                "req=192k Opus Transcode OPUS 192k 48kHz 2ch"
            )
        )
        assertEquals(
            "Stalled (1.4s)",
            DiagnosticEventFormatter.toDisplayMessage(DiagnosticTag.BUF, "Buffering stall 1400ms")
        )
    }

    @Test
    fun `walk log export includes metadata chronological events and strips secrets`() {
        val store = PlaybackDiagnosticsStore(clockMs = { 10_000L })
        store.record(DiagnosticTag.NET, "Switch LTE -> Wi-Fi; evictAll")
        store.record(
            DiagnosticTag.ERR,
            "direct_offset_retry ERROR_CODE_IO_NETWORK_CONNECTION_FAILED"
        )
        store.record(
            DiagnosticTag.URL,
            "GET https://host.example:32400/track?X-Plex-Token=LEAKEDTOKEN&offset=12"
        )

        val report = WalkLogExportFormatter.formatWalkLogExport(
            versionName = "1.1.5",
            versionCode = 1010501,
            exportedAtMs = 1_700_000_000_000L,
            activeTransport = NetworkTransport.WIFI,
            endpointHealth = EndpointHealth(
                type = EndpointType.DIRECT_REMOTE_HTTPS,
                activeUrl = "https://direct.example.test:32400/library/parts/1?X-Plex-Token=URLSECRET"
            ),
            streamQualityLabel = "128 kbps Opus",
            audioOffloadSettingEnabled = true,
            audioOffloadRuntimeState = AudioOffloadRuntimeState.SLEEPING_OFFLOAD,
            dataUsage = DataUsageSnapshot(
                wifiBytes = 2L * 1024L * 1024L,
                cellularBytes = 27L * 1024L * 1024L,
                otherBytes = 25L * 1024L * 1024L
            ),
            streamCacheBytes = 0L,
            pendingScrobbleCount = 2,
            pendingRatingCount = 1,
            chronologicalEvents = store.eventsChronological(),
            activeStream = ActiveStreamInfo(
                requestedQualityLabel = "Original",
                playbackSource = "Direct",
                codec = "MP3",
                bitrateKbps = 320,
                sampleRateHz = 44_100,
                channelCount = 2,
                cacheStatus = "Cached"
            )
        )

        assertTrue(report.contains("App Version: v1.1.5 (1010501)"))
        assertTrue(report.contains("Transport: Wi-Fi"))
        assertTrue(report.contains("Server: Direct (https://direct.example.test:32400)"))
        assertTrue(report.contains("Stream Quality: 128 kbps Opus"))
        assertTrue(report.contains("Active Stream: Direct · MP3 · 320 kbps · 44.1 kHz (Cached)"))
        assertTrue(report.contains("Low Power Setting: On"))
        assertTrue(report.contains("Low Power State: Sleeping"))
        assertTrue(report.contains("Direct Cache: 0 B / 64.0 MB (Direct Play only)"))
        assertTrue(report.contains("Pending Sync: 3 (2 plays / 1 ratings)"))
        assertTrue(report.contains("Events (3, oldest first):"))
        assertTrue(report.contains("Switched LTE -> Wi-Fi | Switch LTE -> Wi-Fi; evictAll"))
        assertTrue(report.contains("Retry failed (no connection) | direct_offset_retry ERROR_CODE_IO_NETWORK_CONNECTION_FAILED"))

        val switchIdx = report.indexOf("Switched LTE -> Wi-Fi")
        val retryIdx = report.indexOf("Retry failed (no connection)")
        assertTrue(switchIdx in 0 until retryIdx)

        assertFalse(report.contains("LEAKEDTOKEN"))
        assertFalse(report.contains("URLSECRET"))
        assertFalse(report.contains("offset=12"))
        assertFalse(report.contains("X-Plex-Token="))
    }

    @Test
    fun `audio offload runtime state resolves and logs only meaningful transitions`() {
        val store = PlaybackDiagnosticsStore(clockMs = { 2_000L })
        assertEquals(
            AudioOffloadRuntimeState.OFF_BY_SETTING,
            AudioOffloadRuntimeState.resolve(settingEnabled = false, offloadedPlayback = true, sleepingForOffload = true)
        )
        assertEquals(
            AudioOffloadRuntimeState.ENABLED_WAITING,
            AudioOffloadRuntimeState.resolve(settingEnabled = true, offloadedPlayback = null, sleepingForOffload = false)
        )
        assertEquals(
            AudioOffloadRuntimeState.ACTIVE_DSP,
            AudioOffloadRuntimeState.resolve(settingEnabled = true, offloadedPlayback = true, sleepingForOffload = false)
        )
        assertEquals(
            AudioOffloadRuntimeState.SLEEPING_OFFLOAD,
            AudioOffloadRuntimeState.resolve(settingEnabled = true, offloadedPlayback = true, sleepingForOffload = true)
        )
        assertEquals(
            AudioOffloadRuntimeState.SOFTWARE,
            AudioOffloadRuntimeState.resolve(settingEnabled = true, offloadedPlayback = false, sleepingForOffload = false)
        )

        assertEquals("Off", AudioOffloadRuntimeState.OFF_BY_SETTING.label)
        assertEquals("Standby", AudioOffloadRuntimeState.ENABLED_WAITING.label)
        assertEquals("Active", AudioOffloadRuntimeState.ACTIVE_DSP.label)
        assertEquals("Sleeping", AudioOffloadRuntimeState.SLEEPING_OFFLOAD.label)
        assertEquals("Software", AudioOffloadRuntimeState.SOFTWARE.label)

        var nowMs = 2_000L
        val debouncedStore = PlaybackDiagnosticsStore(clockMs = { nowMs })
        debouncedStore.updateAudioOffloadState(AudioOffloadRuntimeState.ACTIVE_DSP, logTransition = true)
        debouncedStore.updateAudioOffloadState(AudioOffloadRuntimeState.ACTIVE_DSP, logTransition = true) // duplicate skipped
        nowMs = 2_005L
        debouncedStore.updateAudioOffloadState(AudioOffloadRuntimeState.SLEEPING_OFFLOAD, logTransition = true) // sub-2s flap suppressed
        nowMs = 2_010L
        debouncedStore.updateAudioOffloadState(AudioOffloadRuntimeState.ACTIVE_DSP, logTransition = true) // flapped back
        nowMs = 5_000L
        debouncedStore.updateAudioOffloadState(AudioOffloadRuntimeState.SLEEPING_OFFLOAD, logTransition = true)
        debouncedStore.updateAudioOffloadState(AudioOffloadRuntimeState.OFF_BY_SETTING, logTransition = false)

        assertEquals(AudioOffloadRuntimeState.OFF_BY_SETTING, debouncedStore.audioOffloadRuntimeState.value)
        assertEquals(2, debouncedStore.recentEvents.value.size)
        assertEquals(DiagnosticTag.OFFLOAD, debouncedStore.recentEvents.value[0].tag)
        assertEquals("Offload: Sleeping (collapsed 2 flaps)", debouncedStore.recentEvents.value[0].message)
        assertEquals("Low power: sleeping (2 flaps)", debouncedStore.recentEvents.value[0].displayMessage)
        assertEquals("Offload: Active", debouncedStore.recentEvents.value[1].message)
        assertEquals("Low power: active", debouncedStore.recentEvents.value[1].displayMessage)

        debouncedStore.updateTransport(NetworkTransport.BLUETOOTH)
        assertEquals(NetworkTransport.BLUETOOTH, debouncedStore.activeTransport.value)
    }

    @Test
    fun `offload single shot debounce collapses rapid flaps and logs sustained transition`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        var nowMs = 1_000L
        val store = PlaybackDiagnosticsStore(
            clockMs = { nowMs },
            offloadDebounceMs = 2_000L,
            offloadScope = scope
        )

        store.updateAudioOffloadState(AudioOffloadRuntimeState.ACTIVE_DSP, logTransition = true)
        assertEquals(1, store.recentEvents.value.size)
        assertEquals("Offload: Active", store.recentEvents.value.first().message)

        // Rapid Standby <-> Sleeping flaps 1ms apart must update live UI state without spamming logs.
        nowMs += 1L
        store.updateAudioOffloadState(AudioOffloadRuntimeState.SLEEPING_OFFLOAD, logTransition = true)
        assertEquals(AudioOffloadRuntimeState.SLEEPING_OFFLOAD, store.audioOffloadRuntimeState.value)
        nowMs += 1L
        store.updateAudioOffloadState(AudioOffloadRuntimeState.ACTIVE_DSP, logTransition = true)
        advanceTimeBy(3_000L)
        runCurrent()
        assertEquals(1, store.recentEvents.value.size)

        // Sustained transition for >= 2s logs once with collapsed flap count.
        nowMs += 3_000L
        store.updateAudioOffloadState(AudioOffloadRuntimeState.SLEEPING_OFFLOAD, logTransition = true)
        advanceTimeBy(1_999L)
        runCurrent()
        assertEquals(1, store.recentEvents.value.size)
        advanceTimeBy(1L)
        runCurrent()
        assertEquals(2, store.recentEvents.value.size)
        assertEquals("Offload: Sleeping (collapsed 1 flap)", store.recentEvents.value.first().message)
    }

    @Test
    fun `stream telemetry formatter handles idle direct transcode offline and redacts tokens`() {
        assertEquals("Idle", StreamTelemetryFormatter.formatHeaderSummary(null))
        assertEquals("Idle", StreamTelemetryFormatter.formatHeaderSummary(ActiveStreamInfo()))
        assertEquals(
            "Direct · MP3 · 320 kbps · 44.1 kHz (Cached)",
            StreamTelemetryFormatter.formatHeaderSummary(
                ActiveStreamInfo(
                    requestedQualityLabel = "Original",
                    playbackSource = "Direct",
                    codec = "MP3",
                    bitrateKbps = 320,
                    sampleRateHz = 44_100,
                    channelCount = 2,
                    cacheStatus = "Cached"
                )
            )
        )
        assertEquals(
            "Transcode · OPUS · 192 kbps · 48 kHz (offset 45s)",
            StreamTelemetryFormatter.formatHeaderSummary(
                ActiveStreamInfo(
                    requestedQualityLabel = "192k Opus",
                    playbackSource = "Transcode",
                    codec = "OPUS",
                    bitrateKbps = 192,
                    sampleRateHz = 48_000,
                    channelCount = 2,
                    offsetSeconds = 45L
                )
            )
        )
        assertEquals(
            "req=192k Opus Transcode OPUS 192k 48kHz 2ch offset=45s",
            StreamTelemetryFormatter.formatTrackEvent(
                ActiveStreamInfo(
                    requestedQualityLabel = "192k Opus",
                    playbackSource = "Transcode",
                    codec = "OPUS",
                    bitrateKbps = 192,
                    sampleRateHz = 48_000,
                    channelCount = 2,
                    offsetSeconds = 45L
                )
            )
        )
        assertEquals("OPUS", StreamTelemetryFormatter.formatMimeToCodec("audio/opus"))
        assertEquals("MP3", StreamTelemetryFormatter.formatMimeToCodec("audio/mpeg"))
        assertEquals("AAC", StreamTelemetryFormatter.formatMimeToCodec("audio/mp4a-latm"))
        assertEquals("FLAC", StreamTelemetryFormatter.formatMimeToCodec("audio/flac"))
        val redacted = StreamTelemetryFormatter.formatTrackEvent(
            ActiveStreamInfo(
                requestedQualityLabel = "Original",
                playbackSource = "Direct?X-Plex-Token=SECRET999",
                codec = "FLAC"
            )
        )
        assertFalse(redacted.contains("SECRET999"))
    }

    @Test
    fun `resolveActiveStreamInfo avoids bogus silent-frame bitrates on live transcodes while preserving real codec`() {
        val opusUrl = "https://host.example.test:32400/music/:/transcode/universal/start.ogg?path=%2Flibrary%2Fmetadata%2F1&musicBitrate=192&maxAudioBitrate=192&session=s1"

        // Healthy Opus transcode with Format.NO_VALUE bitrate reports target ~192k + OPUS 48kHz.
        val healthyOpus = StreamTelemetryFormatter.resolveActiveStreamInfo(
            uriString = opusUrl,
            isOffline = false,
            formatLabel = "OPUS 192",
            isFallback = false,
            decodedMimeType = "audio/opus",
            decodedBitrateKbps = null,
            decodedSampleRateHz = 48_000,
            decodedChannelCount = 2,
            extraAudioCodec = "flac",
            extraContainer = "flac",
            extraBitrateKbps = 980,
            offsetSeconds = 0L,
            fallbackRequestedQualityLabel = "128k Opus", // settings already switched for next track
            fallbackTargetBitrateKbps = 128
        )
        assertEquals("192k Opus", healthyOpus.requestedQualityLabel)
        assertEquals("Transcode", healthyOpus.playbackSource)
        assertEquals("OPUS", healthyOpus.codec)
        assertEquals(192, healthyOpus.bitrateKbps)
        assertTrue(healthyOpus.isTargetBitrate)
        assertEquals(48_000, healthyOpus.sampleRateHz)
        assertFalse(healthyOpus.isFallback)
        assertEquals("Transcode · OPUS · ~192 kbps · 48 kHz", StreamTelemetryFormatter.formatHeaderSummary(healthyOpus))
        assertEquals("req=192k Opus Transcode OPUS ~192k 48kHz 2ch", StreamTelemetryFormatter.formatTrackEvent(healthyOpus))

        // Unexpected server MP3 transcode reporting silent-intro 32k frame 1 or mid-track 160k frame:
        // NEVER emit bogus 32k / 160k; STILL expose genuine MP3 44.1kHz decoded codec!
        val unexpectedMp3Intro = StreamTelemetryFormatter.resolveActiveStreamInfo(
            uriString = opusUrl,
            isOffline = false,
            formatLabel = "OPUS 192",
            isFallback = false,
            decodedMimeType = "audio/mpeg",
            decodedBitrateKbps = 32,
            decodedSampleRateHz = 44_100,
            decodedChannelCount = 2,
            extraAudioCodec = "mp3",
            extraContainer = "mp3",
            extraBitrateKbps = 320,
            offsetSeconds = 0L
        )
        val unexpectedMp3MidResolved = StreamTelemetryFormatter.resolveActiveStreamInfo(
            uriString = opusUrl,
            isOffline = false,
            formatLabel = "OPUS 192",
            isFallback = false,
            decodedMimeType = "audio/mpeg",
            decodedBitrateKbps = 160,
            decodedSampleRateHz = 44_100,
            decodedChannelCount = 2,
            extraAudioCodec = "mp3",
            extraContainer = "mp3",
            extraBitrateKbps = 320,
            offsetSeconds = 0L
        )
        assertEquals("MP3", unexpectedMp3Intro.codec)
        assertEquals(192, unexpectedMp3Intro.bitrateKbps)
        assertTrue(unexpectedMp3Intro.isTargetBitrate)
        assertEquals(44_100, unexpectedMp3Intro.sampleRateHz)
        assertEquals(unexpectedMp3Intro.signature(), unexpectedMp3MidResolved.signature())
        assertEquals("req=192k Opus Transcode MP3 ~192k 44.1kHz 2ch", StreamTelemetryFormatter.formatTrackEvent(unexpectedMp3Intro))
        assertFalse(StreamTelemetryFormatter.formatTrackEvent(unexpectedMp3Intro).contains("32k"))

        // Explicit Stage-1 MP3 fallback marks fallback clearly while keeping target bitrate.
        val mp3FallbackUrl = "https://host.example.test:32400/music/:/transcode/universal/start.mp3?path=%2Flibrary%2Fmetadata%2F1&musicBitrate=128&session=s1-fb"
        val fallbackInfo = StreamTelemetryFormatter.resolveActiveStreamInfo(
            uriString = mp3FallbackUrl,
            isOffline = false,
            formatLabel = "MP3 128",
            isFallback = true,
            decodedMimeType = "audio/mpeg",
            decodedBitrateKbps = 32,
            decodedSampleRateHz = 44_100,
            decodedChannelCount = 2,
            extraAudioCodec = "flac",
            extraContainer = "flac",
            extraBitrateKbps = 980,
            offsetSeconds = 0L
        )
        assertTrue(fallbackInfo.isFallback)
        assertEquals("Transcode · MP3 · ~128 kbps · 44.1 kHz (fallback)", StreamTelemetryFormatter.formatHeaderSummary(fallbackInfo))
        assertEquals("req=128k Opus Transcode MP3 ~128k 44.1kHz 2ch fallback", StreamTelemetryFormatter.formatTrackEvent(fallbackInfo))

        // Before Media3 decodes output format on a FLAC->Opus transcode, never claim source FLAC as output codec.
        val pendingDecode = StreamTelemetryFormatter.resolveActiveStreamInfo(
            uriString = opusUrl,
            isOffline = false,
            formatLabel = "OPUS 192",
            isFallback = false,
            decodedMimeType = null,
            decodedBitrateKbps = null,
            decodedSampleRateHz = null,
            decodedChannelCount = null,
            extraAudioCodec = "flac",
            extraContainer = "flac",
            extraBitrateKbps = 980,
            offsetSeconds = 0L
        )
        assertEquals("", pendingDecode.codec)
        assertEquals(192, pendingDecode.bitrateKbps)
        assertTrue(pendingDecode.isTargetBitrate)

        // Transcode with no target bitrate in URL or fallback omits bitrate cleanly.
        val unknownTarget = StreamTelemetryFormatter.resolveActiveStreamInfo(
            uriString = "https://host.example.test:32400/music/:/transcode/universal/start.ogg?session=s1",
            isOffline = false,
            formatLabel = null,
            isFallback = false,
            decodedMimeType = "audio/opus",
            decodedBitrateKbps = 32,
            decodedSampleRateHz = 48_000,
            decodedChannelCount = 2,
            extraAudioCodec = "flac",
            extraContainer = "flac",
            extraBitrateKbps = 980,
            offsetSeconds = 0L
        )
        assertEquals(null, unknownTarget.bitrateKbps)
        assertFalse(unknownTarget.isTargetBitrate)
        assertEquals("Transcode OPUS 48kHz 2ch", StreamTelemetryFormatter.formatTrackEvent(unknownTarget))

        // Direct Play MP3 & FLAC keep real exact bitrates untouched.
        val directMp3 = StreamTelemetryFormatter.resolveActiveStreamInfo(
            uriString = "https://host.example.test:32400/library/parts/1/file.mp3",
            isOffline = false,
            formatLabel = "DIRECT MP3",
            isFallback = false,
            decodedMimeType = "audio/mpeg",
            decodedBitrateKbps = 320,
            decodedSampleRateHz = 44_100,
            decodedChannelCount = 2,
            extraAudioCodec = "mp3",
            extraContainer = "mp3",
            extraBitrateKbps = 320,
            offsetSeconds = 0L,
            fallbackRequestedQualityLabel = "Original",
            cacheStatus = "Cached"
        )
        assertFalse(directMp3.isTargetBitrate)
        assertEquals(320, directMp3.bitrateKbps)
        assertEquals("Direct · MP3 · 320 kbps · 44.1 kHz (Cached)", StreamTelemetryFormatter.formatHeaderSummary(directMp3))

        val directFlac = StreamTelemetryFormatter.resolveActiveStreamInfo(
            uriString = "https://host.example.test:32400/library/parts/2/file.flac",
            isOffline = false,
            formatLabel = "FLAC",
            isFallback = false,
            decodedMimeType = "audio/flac",
            decodedBitrateKbps = null,
            decodedSampleRateHz = 44_100,
            decodedChannelCount = 2,
            extraAudioCodec = "flac",
            extraContainer = "flac",
            extraBitrateKbps = 980,
            offsetSeconds = 0L,
            fallbackRequestedQualityLabel = "Original"
        )
        assertFalse(directFlac.isTargetBitrate)
        assertEquals(980, directFlac.bitrateKbps)
        assertEquals("FLAC", directFlac.codec)
    }
}
