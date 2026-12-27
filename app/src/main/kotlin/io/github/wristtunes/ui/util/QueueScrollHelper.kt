package io.github.wristtunes.ui.util

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure math helpers for navigating long Up Next queues (e.g., 1,000+ track shuffled playlists)
 * on round Wear OS displays without bogging down the watch CPU/GPU.
 */
object QueueScrollHelper {
    const val QUICK_SCROLL_THRESHOLD = 40
    const val SCROLL_TO_TOP_THRESHOLD = 15
    const val SCROLL_TO_TOP_MIN_INDEX_OFFSET = 3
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
     * Shows the floating scroll-to-top button only on long queues, away from the header,
     * during/right after scrolling, and never while the right-edge scrub pill is visible.
     */
    fun shouldShowScrollToTop(
        queueSize: Int,
        centerItemIndex: Int,
        headerItemsCount: Int,
        isScrubbing: Boolean,
        isRecentlyScrolling: Boolean
    ): Boolean =
        queueSize >= SCROLL_TO_TOP_THRESHOLD &&
            !isScrubbing &&
            isRecentlyScrolling &&
            centerItemIndex >= headerItemsCount + SCROLL_TO_TOP_MIN_INDEX_OFFSET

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
