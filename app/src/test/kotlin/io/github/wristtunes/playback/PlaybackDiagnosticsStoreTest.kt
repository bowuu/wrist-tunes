package io.github.wristtunes.playback

import io.github.wristtunes.data.api.EndpointHealth
import io.github.wristtunes.data.api.EndpointType
import io.github.wristtunes.data.network.DataUsageSnapshot
import io.github.wristtunes.data.network.NetworkTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackDiagnosticsStoreTest {

    @Test
    fun `ring buffer caps at 120 entries and exposes newest-first and chronological views`() {
        var now = 1_000L
        val store = PlaybackDiagnosticsStore(clockMs = { now })

        repeat(150) { idx ->
            now = 1_000L + idx * 100L
            store.record(DiagnosticTag.NET, "event-$idx")
        }

        val newestFirst = store.recentEvents.value
        assertEquals(120, newestFirst.size)
        assertEquals("event-149", newestFirst.first().message)
        assertEquals("event-30", newestFirst.last().message)
        assertEquals(1_000L + 149 * 100L, newestFirst.first().timestampMs)
        assertEquals(1_000L + 30 * 100L, newestFirst.last().timestampMs)

        val chronological = store.eventsChronological()
        assertEquals(120, chronological.size)
        assertEquals("event-30", chronological.first().message)
        assertEquals("event-149", chronological.last().message)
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
                "direct_offset_retry ERROR_CODE_IO_NETWORK_CONNECTION_FAILED"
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
            chronologicalEvents = store.eventsChronological()
        )

        assertTrue(report.contains("App Version: v1.1.5 (1010501)"))
        assertTrue(report.contains("Transport: Wi-Fi"))
        assertTrue(report.contains("Server: Direct (https://direct.example.test:32400)"))
        assertTrue(report.contains("Stream Quality: 128 kbps Opus"))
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

        store.updateAudioOffloadState(AudioOffloadRuntimeState.ACTIVE_DSP, logTransition = true)
        store.updateAudioOffloadState(AudioOffloadRuntimeState.ACTIVE_DSP, logTransition = true) // duplicate skipped
        store.updateAudioOffloadState(AudioOffloadRuntimeState.SLEEPING_OFFLOAD, logTransition = true)
        store.updateAudioOffloadState(AudioOffloadRuntimeState.OFF_BY_SETTING, logTransition = false)

        assertEquals(AudioOffloadRuntimeState.OFF_BY_SETTING, store.audioOffloadRuntimeState.value)
        assertEquals(2, store.recentEvents.value.size)
        assertEquals(DiagnosticTag.OFFLOAD, store.recentEvents.value[0].tag)
        assertEquals("Offload: Sleeping", store.recentEvents.value[0].message)
        assertEquals("Low power: sleeping", store.recentEvents.value[0].displayMessage)
        assertEquals("Offload: Active", store.recentEvents.value[1].message)
        assertEquals("Low power: active", store.recentEvents.value[1].displayMessage)

        store.updateTransport(NetworkTransport.BLUETOOTH)
        assertEquals(NetworkTransport.BLUETOOTH, store.activeTransport.value)
    }
}
