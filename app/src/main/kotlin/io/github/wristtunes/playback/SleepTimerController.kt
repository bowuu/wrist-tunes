package io.github.wristtunes.playback

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

enum class SleepTimerPreset(
    val label: String,
    val durationMs: Long?
) {
    OFF("Off", null),
    MIN_15("15 min", 15L * 60L * 1_000L),
    MIN_30("30 min", 30L * 60L * 1_000L),
    MIN_60("60 min", 60L * 60L * 1_000L),
    END_OF_TRACK("End of Track", -1L)
}

data class SleepTimerState(
    val preset: SleepTimerPreset = SleepTimerPreset.OFF,
    val remainingMs: Long = 0L
) {
    val isActive: Boolean
        get() = preset != SleepTimerPreset.OFF

    fun formattedBadge(): String = when (preset) {
        SleepTimerPreset.OFF -> "Off"
        SleepTimerPreset.END_OF_TRACK -> "End of track"
        else -> formatRemaining(remainingMs)
    }

    companion object {
        fun formatRemaining(remainingMs: Long): String {
            val totalSeconds = ((remainingMs.coerceAtLeast(0L) + 999L) / 1000L)
            val minutes = totalSeconds / 60L
            val seconds = totalSeconds % 60L
            return "%d:%02d".format(Locale.US, minutes, seconds)
        }
    }
}

/**
 * Lightweight, wakelock-free sleep timer living in [io.github.wristtunes.di.AppContainer].
 * Uses a monotonic clock (`elapsedRealtime`) so wall-clock jumps never distort countdowns,
 * and cleans up its single coroutine job immediately on cancel, expiry, or service pause.
 */
class SleepTimerController(
    private val scope: CoroutineScope,
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() },
    private val tickIntervalMs: Long = 1_000L
) {
    private val _state = MutableStateFlow(SleepTimerState())
    val state: StateFlow<SleepTimerState> = _state.asStateFlow()

    private var timerJob: Job? = null
    private var endElapsedMs: Long = 0L
    private var generation: Long = 0L
    @Volatile
    private var onExpireCallback: (() -> Unit)? = null

    fun setOnExpireListener(listener: (() -> Unit)?) {
        onExpireCallback = listener
    }

    fun start(preset: SleepTimerPreset) {
        cancel()
        when (preset) {
            SleepTimerPreset.OFF -> return
            SleepTimerPreset.END_OF_TRACK -> {
                _state.value = SleepTimerState(preset = SleepTimerPreset.END_OF_TRACK, remainingMs = 0L)
            }
            else -> {
                val duration = preset.durationMs ?: return
                val now = clockMs()
                val myGen = ++generation
                endElapsedMs = now + duration
                _state.value = SleepTimerState(preset = preset, remainingMs = duration)
                timerJob = scope.launch {
                    while (generation == myGen) {
                        val remaining = endElapsedMs - clockMs()
                        if (remaining <= 0L) {
                            expire(expectedGeneration = myGen)
                            break
                        }
                        _state.value = SleepTimerState(preset = preset, remainingMs = remaining)
                        if (_state.subscriptionCount.value > 0) {
                            delay(minOf(tickIntervalMs, remaining).coerceAtLeast(50L))
                        } else {
                            // Sleep until expiry when no UI observer is subscribed; wake immediately
                            // if an observer attaches so 1-second countdown emissions resume cleanly.
                            withTimeoutOrNull(remaining.coerceAtLeast(1L)) {
                                _state.subscriptionCount.first { it > 0 }
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Checks expiry against the current monotonic clock (useful both for deterministic tests
     * and after OS sleep/resume windows).
     */
    fun checkExpiryNow(): Boolean {
        val current = _state.value
        if (current.preset == SleepTimerPreset.OFF || current.preset == SleepTimerPreset.END_OF_TRACK) {
            return false
        }
        val remaining = endElapsedMs - clockMs()
        if (remaining <= 0L) {
            expire(expectedGeneration = generation)
            return true
        }
        _state.value = current.copy(remainingMs = remaining)
        return false
    }

    /**
     * Called by `PlaybackService` on automatic track transitions or `STATE_ENDED`.
     * Returns `true` if `END_OF_TRACK` was armed and playback should be paused now.
     */
    fun onTrackBoundary(): Boolean {
        if (_state.value.preset != SleepTimerPreset.END_OF_TRACK) return false
        cancel()
        onExpireCallback?.invoke()
        return true
    }

    fun cancel() {
        generation++
        timerJob?.cancel()
        timerJob = null
        endElapsedMs = 0L
        _state.value = SleepTimerState()
    }

    private fun expire(expectedGeneration: Long) {
        if (generation != expectedGeneration) return
        generation++
        val activeJob = timerJob
        timerJob = null
        activeJob?.cancel()
        endElapsedMs = 0L
        _state.value = SleepTimerState()
        onExpireCallback?.invoke()
    }
}
