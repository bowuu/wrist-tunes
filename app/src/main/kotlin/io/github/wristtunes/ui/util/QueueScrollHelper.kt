package io.github.wristtunes.ui.util

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure math and velocity-acceleration helpers for navigating very long Up Next queues
 * (e.g., 1,000+ track shuffled playlists) on round Wear OS displays.
 */
object QueueScrollHelper {
    const val QUICK_SCROLL_THRESHOLD = 40
    const val MIN_ARC_SWEEP_DEG = 10f
    const val MAX_ARC_SWEEP_DEG = 68f
    const val ARC_START_DEG = -34f

    /**
     * Maps a normalized vertical scrub position (`0f` top .. `1f` bottom) to a LazyColumn item index.
     */
    fun mapScrubFractionToItemIndex(
        fraction: Float,
        queueSize: Int,
        headerItemsCount: Int
    ): Int {
        if (queueSize <= 0) return 0
        val safeFraction = fraction.coerceIn(0f, 1f)
        val maxIndex = (headerItemsCount + queueSize - 1).coerceAtLeast(0)
        return (safeFraction * maxIndex.toFloat()).roundToInt().coerceIn(0, maxIndex)
    }

    /**
     * Maps a LazyColumn item index back to a normalized indicator fraction (`0f`..`1f`).
     */
    fun mapItemIndexToFraction(
        firstVisibleIndex: Int,
        queueSize: Int,
        headerItemsCount: Int
    ): Float {
        if (queueSize <= 1) return 0f
        val maxIndex = (headerItemsCount + queueSize - 1).coerceAtLeast(1)
        return (firstVisibleIndex.toFloat() / maxIndex.toFloat()).coerceIn(0f, 1f)
    }

    /**
     * Computes a readable 1-based queue track number for the floating scrub/fast-scroll HUD.
     */
    fun trackNumberForItemIndex(
        itemIndex: Int,
        queueSize: Int,
        headerItemsCount: Int
    ): Int {
        if (queueSize <= 0) return 0
        return (itemIndex - headerItemsCount + 1).coerceIn(1, queueSize)
    }

    /**
     * Computes thumb sweep angle in degrees so even 10,000-track queues remain visible and grabbable.
     */
    fun computeThumbSweepDeg(
        visibleCount: Int,
        totalListItems: Int
    ): Float {
        if (totalListItems <= 0) return MAX_ARC_SWEEP_DEG
        val raw = MAX_ARC_SWEEP_DEG * (visibleCount.coerceAtLeast(1).toFloat() / totalListItems.toFloat())
        return raw.coerceIn(MIN_ARC_SWEEP_DEG, MAX_ARC_SWEEP_DEG)
    }

    /**
     * Computes haptic bucket step size so scrubbing across 1,000 items ticks ~40 times instead of
     * buzzing continuously on every row.
     */
    fun hapticBucketSize(queueSize: Int): Int =
        (queueSize / 40).coerceAtLeast(1)
}

/**
 * Velocity-aware rotary bezel/crown accelerator for long queues.
 *
 * - Slow single-detent turns return `null` so Horologist keeps its native detent feel and snap.
 * - Rapid continuous spins ramp smoothly up to a queue-size-scaled multiplier so 2-3 quick
 *   circular bezel sweeps cross a 1,000-track queue effortlessly.
 */
class QueueScrollAccelerator {
    private var lastEventTimeMs: Long = -1L
    private var lastDirection: Int = 0
    private var smoothedSpeedPxPerSec: Float = 0f

    fun reset() {
        lastEventTimeMs = -1L
        lastDirection = 0
        smoothedSpeedPxPerSec = 0f
    }

    /**
     * Returns a boosted scroll delta in pixels when turning quickly on a long queue, or `null`
     * when the caller should delegate back to default Horologist rotary scrolling.
     */
    fun computeAcceleratedDelta(
        deltaPx: Float,
        eventTimeMs: Long,
        queueSize: Int
    ): Float? {
        if (queueSize < QueueScrollHelper.QUICK_SCROLL_THRESHOLD || !deltaPx.isFinite() || deltaPx == 0f) {
            return null
        }

        val direction = if (deltaPx > 0f) 1 else -1
        val prevTime = lastEventTimeMs
        val dtMs = if (prevTime >= 0L) eventTimeMs - prevTime else -1L
        lastEventTimeMs = eventTimeMs

        if (prevTime < 0L || dtMs > RESET_WINDOW_MS || dtMs < 0L || direction != lastDirection) {
            lastDirection = direction
            smoothedSpeedPxPerSec = 0f
            return null
        }

        val clampedDtMs = dtMs.coerceIn(MIN_DT_MS, RESET_WINDOW_MS)
        val instantSpeed = (abs(deltaPx) / (clampedDtMs.toFloat() / 1_000f)).coerceAtMost(MAX_INPUT_SPEED_PX_PER_SEC)
        smoothedSpeedPxPerSec = if (smoothedSpeedPxPerSec == 0f) {
            instantSpeed
        } else {
            smoothedSpeedPxPerSec * (1f - SPEED_SMOOTHING) + instantSpeed * SPEED_SMOOTHING
        }

        if (smoothedSpeedPxPerSec < SLOW_SPEED_PX_PER_SEC) {
            return null
        }

        val maxMultiplier = when {
            queueSize >= 500 -> 28f
            queueSize >= 200 -> 16f
            else -> 8f
        }
        val normalized = ((smoothedSpeedPxPerSec - SLOW_SPEED_PX_PER_SEC) /
            (FAST_SPEED_PX_PER_SEC - SLOW_SPEED_PX_PER_SEC)).coerceIn(0f, 1f)
        // Quadratic curve keeps medium turns controllable while fast spins fly across 1K+ tracks.
        val multiplier = 1f + (maxMultiplier - 1f) * normalized * normalized
        if (multiplier <= 1.15f) {
            return null
        }
        return (deltaPx * multiplier).coerceIn(-MAX_SINGLE_DELTA_PX, MAX_SINGLE_DELTA_PX)
    }

    companion object {
        private const val RESET_WINDOW_MS = 220L
        private const val MIN_DT_MS = 8L
        private const val SPEED_SMOOTHING = 0.45f
        private const val SLOW_SPEED_PX_PER_SEC = 280f
        private const val FAST_SPEED_PX_PER_SEC = 1_400f
        private const val MAX_INPUT_SPEED_PX_PER_SEC = 4_000f
        private const val MAX_SINGLE_DELTA_PX = 6_000f
    }
}
