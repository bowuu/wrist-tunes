package io.github.wristtunes.playback

import io.github.wristtunes.data.network.NetworkTransport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AudioOffloadRuntimeState(val label: String) {
    OFF_BY_SETTING("Off"),
    ENABLED_WAITING("Waiting"),
    ACTIVE_DSP("Active (DSP)"),
    SLEEPING_OFFLOAD("Sleeping"),
    SOFTWARE("Software");

    companion object {
        fun resolve(
            settingEnabled: Boolean,
            offloadedPlayback: Boolean?,
            sleepingForOffload: Boolean
        ): AudioOffloadRuntimeState = when {
            !settingEnabled -> OFF_BY_SETTING
            sleepingForOffload -> SLEEPING_OFFLOAD
            offloadedPlayback == true -> ACTIVE_DSP
            offloadedPlayback == false -> SOFTWARE
            else -> ENABLED_WAITING
        }
    }
}

enum class DiagnosticTag(val label: String) {
    NET("NET"),
    URL("URL"),
    FOCUS("FOCUS"),
    OFFLOAD("OFFLOAD"),
    BUF("BUF"),
    ERR("ERR"),
    OTA("OTA")
}

data class DiagnosticEvent(
    val timestampMs: Long,
    val tag: DiagnosticTag,
    val message: String
)

/**
 * Lightweight, zero-disk-I/O in-memory diagnostics store exposed via `AppContainer`.
 * Every recorded event passes through [PlaybackErrorDiagnostics.sanitizeLogMessage] so tokens
 * and URL query strings can never enter the ring buffer.
 */
class PlaybackDiagnosticsStore(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val maxEvents: Int = MAX_EVENTS
) {
    private val _activeTransport = MutableStateFlow(NetworkTransport.OFFLINE)
    val activeTransport: StateFlow<NetworkTransport> = _activeTransport.asStateFlow()

    private val _audioOffloadRuntimeState = MutableStateFlow(AudioOffloadRuntimeState.ENABLED_WAITING)
    val audioOffloadRuntimeState: StateFlow<AudioOffloadRuntimeState> =
        _audioOffloadRuntimeState.asStateFlow()

    private val eventsLock = Any()
    private val eventsRing = ArrayDeque<DiagnosticEvent>(maxEvents.coerceAtLeast(1))
    private val _recentEvents = MutableStateFlow<List<DiagnosticEvent>>(emptyList())
    val recentEvents: StateFlow<List<DiagnosticEvent>> = _recentEvents.asStateFlow()

    fun updateTransport(transport: NetworkTransport) {
        _activeTransport.value = transport
    }

    fun updateAudioOffloadState(
        state: AudioOffloadRuntimeState,
        logTransition: Boolean = true
    ) {
        val previous = _audioOffloadRuntimeState.value
        _audioOffloadRuntimeState.value = state
        if (logTransition && previous != state) {
            record(DiagnosticTag.OFFLOAD, "Offload: ${state.label}")
        }
    }

    fun record(tag: DiagnosticTag, rawMessage: String) {
        val sanitized = PlaybackErrorDiagnostics.sanitizeLogMessage(rawMessage)
        if (sanitized.isEmpty()) return
        val event = DiagnosticEvent(
            timestampMs = clockMs(),
            tag = tag,
            message = sanitized
        )
        synchronized(eventsLock) {
            if (eventsRing.size >= maxEvents) {
                eventsRing.removeFirst()
            }
            eventsRing.addLast(event)
            _recentEvents.value = eventsRing.asReversed().toList()
        }
    }

    fun recordUrlChange(label: String, fromUrl: String?, toUrl: String) {
        val toHost = PlaybackErrorDiagnostics.safeHostForLog(toUrl)
        val summary = if (!fromUrl.isNullOrBlank()) {
            val fromHost = PlaybackErrorDiagnostics.safeHostForLog(fromUrl)
            "$label $fromHost -> $toHost"
        } else {
            "$label $toHost"
        }
        record(DiagnosticTag.URL, summary)
    }

    companion object {
        const val MAX_EVENTS = 15
    }
}
