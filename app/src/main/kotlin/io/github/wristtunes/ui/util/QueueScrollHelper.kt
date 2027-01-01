package io.github.wristtunes.ui.util

import kotlin.math.abs
import kotlin.math.roundToInt

enum class QueueScrollDirection {
    NONE,
    UP,
    DOWN
}

/**
 * Pure math helpers for navigating Up Next queues on round Wear OS displays without bogging
 * down the watch CPU/GPU.
 */
object QueueScrollHelper {
    const val QUICK_SCROLL_THRESHOLD = 40
    const val ROTARY_BOOST_THRESHOLD = 15
    const val SCROLL_TO_TOP_THRESHOLD = 15
    const val SCROLL_TO_TOP_MIN_INDEX_OFFSET = 3
    const val SCROLL_TO_BOTTOM_MIN_REMAINING = 3
    const val MAX_EVENT_EXTRA_DELTA_PX = 240f
    const val MAX_FRAME_EXTRA_DELTA_PX = 360f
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
     * Computes a readable 1-based queue track number for the floating scrub HUD.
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

    /**
     * Shows the floating scroll-to-top button only on scrollable queues, when scrolling UP,
     * away from the top edge, and never while the right-edge scrub pill is visible.
     */
    fun shouldShowScrollToTop(
        queueSize: Int,
        centerItemIndex: Int,
        headerItemsCount: Int,
        isScrubbing: Boolean,
        isRecentlyScrolling: Boolean,
        scrollDirection: QueueScrollDirection = QueueScrollDirection.UP,
        canScrollBackward: Boolean = true
    ): Boolean =
        queueSize >= SCROLL_TO_TOP_THRESHOLD &&
            !isScrubbing &&
            isRecentlyScrolling &&
            scrollDirection == QueueScrollDirection.UP &&
            canScrollBackward &&
            centerItemIndex >= headerItemsCount + SCROLL_TO_TOP_MIN_INDEX_OFFSET

    /**
     * Shows the floating scroll-to-bottom button only on scrollable queues, when scrolling DOWN,
     * away from the bottom edge, and never simultaneously with scroll-to-top or scrubbing.
     */
    fun shouldShowScrollToBottom(
        queueSize: Int,
        centerItemIndex: Int,
        headerItemsCount: Int,
        isScrubbing: Boolean,
        isRecentlyScrolling: Boolean,
        scrollDirection: QueueScrollDirection,
        canScrollForward: Boolean
    ): Boolean {
        val lastItemIndex = (headerItemsCount + queueSize - 1).coerceAtLeast(0)
        return queueSize >= SCROLL_TO_TOP_THRESHOLD &&
            !isScrubbing &&
            isRecentlyScrolling &&
            scrollDirection == QueueScrollDirection.DOWN &&
            canScrollForward &&
            centerItemIndex <= lastItemIndex - SCROLL_TO_BOTTOM_MIN_REMAINING
    }

    /**
     * Returns true when a touch-down coordinate lands inside the right-edge scrollbar strip.
     */
    fun isInRightEdgeScrubZone(
        touchX: Float,
        touchY: Float,
        containerWidthPx: Float,
        containerHeightPx: Float,
        scrubZoneWidthPx: Float,
        activeHeightFraction: Float = 0.64f
    ): Boolean {
        if (containerWidthPx <= 0f || containerHeightPx <= 0f) return false
        val clampedFraction = activeHeightFraction.coerceIn(0.1f, 1f)
        val zoneTop = containerHeightPx * ((1f - clampedFraction) / 2f)
        val zoneBottom = containerHeightPx - zoneTop
        return touchX >= (containerWidthPx - scrubZoneWidthPx) &&
            touchX <= containerWidthPx &&
            touchY in zoneTop..zoneBottom
    }

    /**
     * Normalizes a pointer Y coordinate inside the right-edge scrub zone to `[0f, 1f]`.
     */
    fun scrubFractionFromY(
        touchY: Float,
        containerHeightPx: Float,
        activeHeightFraction: Float = 0.64f,
        innerPaddingFraction: Float = 0.10f
    ): Float {
        if (containerHeightPx <= 0f || !touchY.isFinite()) return 0f
        val clampedFraction = activeHeightFraction.coerceIn(0.1f, 1f)
        val zoneTop = containerHeightPx * ((1f - clampedFraction) / 2f)
        val zoneHeight = (containerHeightPx * clampedFraction).coerceAtLeast(1f)
        val pad = zoneHeight * innerPaddingFraction.coerceIn(0f, 0.3f)
        val usable = (zoneHeight - pad * 2f).coerceAtLeast(1f)
        return ((touchY - zoneTop - pad) / usable).coerceIn(0f, 1f)
    }

    /**
     * True when a drag vector has moved past touch slop and is primarily vertical.
     */
    fun shouldClaimVerticalScrub(dx: Float, dy: Float): Boolean =
        abs(dy) >= abs(dx)
}

/**
 * Lightweight, bounded rotary accelerator for Up Next queues.
 *
 * Returns only the **extra** scroll pixels to apply on top of Wear Compose's native
 * `RotaryInputNode` scrolling (draining at most once per vsync frame via `withFrameNanos`)
 * so single detents stay exact, spring/fling momentum stays intact, and high-rate bezel
 * spins feel noticeably quicker without jumping dozens of rows per event.
 */
class QueueRotaryBooster {
    private var lastEventTimeMs: Long = -1L
    private var lastDirection: Int = 0
    private var consecutiveEvents: Int = 0

    fun reset() {
        lastEventTimeMs = -1L
        lastDirection = 0
        consecutiveEvents = 0
    }

    fun computeExtraDelta(
        deltaPx: Float,
        eventTimeMs: Long,
        queueSize: Int
    ): Float {
        if (queueSize < QueueScrollHelper.ROTARY_BOOST_THRESHOLD || !deltaPx.isFinite() || deltaPx == 0f) {
            return 0f
        }
        val direction = if (deltaPx > 0f) 1 else -1
        val prevTime = lastEventTimeMs
        val dtMs = if (prevTime >= 0L) eventTimeMs - prevTime else -1L
        lastEventTimeMs = eventTimeMs

        if (prevTime < 0L || dtMs < 0L || dtMs > RESET_WINDOW_MS || direction != lastDirection) {
            lastDirection = direction
            consecutiveEvents = 1
            return 0f
        }

        consecutiveEvents = (consecutiveEvents + 1).coerceAtMost(RAMP_EVENTS)
        val ramp = ((consecutiveEvents - 1).toFloat() / (RAMP_EVENTS - 1).toFloat()).coerceIn(0f, 1f)
        val maxTotalMultiplier = when {
            queueSize >= 500 -> 4.0f
            queueSize >= 100 -> 3.0f
            else -> 2.0f
        }
        val extraMultiplier = (maxTotalMultiplier - 1f) * ramp
        if (extraMultiplier <= 0.05f) return 0f
        return (deltaPx * extraMultiplier).coerceIn(
            -QueueScrollHelper.MAX_EVENT_EXTRA_DELTA_PX,
            QueueScrollHelper.MAX_EVENT_EXTRA_DELTA_PX
        )
    }

    companion object {
        private const val RESET_WINDOW_MS = 240L
        private const val RAMP_EVENTS = 6
    }
}
