package io.github.wristtunes.playback

import io.github.wristtunes.data.network.NetworkTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackDiagnosticsStoreTest {

    @Test
    fun `ring buffer caps at 15 entries and emits newest first`() {
        var now = 1_000L
        val store = PlaybackDiagnosticsStore(clockMs = { now })

        repeat(20) { idx ->
            now = 1_000L + idx * 100L
            store.record(DiagnosticTag.NET, "event-$idx")
        }

        val events = store.recentEvents.value
        assertEquals(15, events.size)
        assertEquals("event-19", events.first().message)
        assertEquals("event-5", events.last().message)
        assertEquals(1_000L + 19 * 100L, events.first().timestampMs)
        assertEquals(1_000L + 5 * 100L, events.last().timestampMs)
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

        store.updateAudioOffloadState(AudioOffloadRuntimeState.ACTIVE_DSP, logTransition = true)
        store.updateAudioOffloadState(AudioOffloadRuntimeState.ACTIVE_DSP, logTransition = true) // duplicate skipped
        store.updateAudioOffloadState(AudioOffloadRuntimeState.SLEEPING_OFFLOAD, logTransition = true)
        store.updateAudioOffloadState(AudioOffloadRuntimeState.OFF_BY_SETTING, logTransition = false)

        assertEquals(AudioOffloadRuntimeState.OFF_BY_SETTING, store.audioOffloadRuntimeState.value)
        assertEquals(2, store.recentEvents.value.size)
        assertEquals(DiagnosticTag.OFFLOAD, store.recentEvents.value[0].tag)
        assertTrue(store.recentEvents.value[0].message.contains("Sleeping"))
        assertTrue(store.recentEvents.value[1].message.contains("Active (DSP)"))

        store.updateTransport(NetworkTransport.BLUETOOTH)
        assertEquals(NetworkTransport.BLUETOOTH, store.activeTransport.value)
    }
}
