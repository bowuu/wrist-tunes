package io.github.wristtunes.ui.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueScrollHelperTest {

    @Test
    fun `scrub fraction maps cleanly across 1000-track queue with header offset`() {
        assertEquals(0, QueueScrollHelper.mapScrubFractionToItemIndex(0f, queueSize = 1_000, headerItemsCount = 2))
        assertEquals(1_001, QueueScrollHelper.mapScrubFractionToItemIndex(1f, queueSize = 1_000, headerItemsCount = 2))
        assertEquals(0, QueueScrollHelper.mapScrubFractionToItemIndex(-0.5f, queueSize = 1_000, headerItemsCount = 2))
        assertEquals(1_001, QueueScrollHelper.mapScrubFractionToItemIndex(1.5f, queueSize = 1_000, headerItemsCount = 2))

        val midItem = QueueScrollHelper.mapScrubFractionToItemIndex(0.5f, queueSize = 1_000, headerItemsCount = 2)
        assertEquals(501, midItem)
        assertEquals(500, QueueScrollHelper.trackNumberForItemIndex(midItem, queueSize = 1_000, headerItemsCount = 2))
        assertEquals(1, QueueScrollHelper.trackNumberForItemIndex(0, queueSize = 1_000, headerItemsCount = 2))
        assertEquals(1_000, QueueScrollHelper.trackNumberForItemIndex(1_001, queueSize = 1_000, headerItemsCount = 2))

        assertEquals(0f, QueueScrollHelper.mapItemIndexToFraction(0, queueSize = 1_000, headerItemsCount = 2), 0.0001f)
        assertEquals(1f, QueueScrollHelper.mapItemIndexToFraction(1_001, queueSize = 1_000, headerItemsCount = 2), 0.0001f)
        assertEquals(0.5f, QueueScrollHelper.mapItemIndexToFraction(500, queueSize = 1_000, headerItemsCount = 1), 0.001f)
    }

    @Test
    fun `thumb sweep keeps huge queues grabbable and haptic bucket scales sensibly`() {
        assertEquals(
            QueueScrollHelper.MIN_ARC_SWEEP_DEG,
            QueueScrollHelper.computeThumbSweepDeg(visibleCount = 4, totalListItems = 10_000),
            0.001f
        )
        assertEquals(
            QueueScrollHelper.MAX_ARC_SWEEP_DEG,
            QueueScrollHelper.computeThumbSweepDeg(visibleCount = 10, totalListItems = 5),
            0.001f
        )
        assertEquals(1, QueueScrollHelper.hapticBucketSize(25))
        assertEquals(25, QueueScrollHelper.hapticBucketSize(1_000))
    }

    @Test
    fun `scroll to top visibility respects queue length scroll state and scrubbing`() {
        // Short list never shows scroll-to-top button.
        assertFalse(
            QueueScrollHelper.shouldShowScrollToTop(
                queueSize = 10,
                centerItemIndex = 8,
                headerItemsCount = 2,
                isScrubbing = false,
                isRecentlyScrolling = true
            )
        )
        // Near top stays hidden.
        assertFalse(
            QueueScrollHelper.shouldShowScrollToTop(
                queueSize = 100,
                centerItemIndex = 4,
                headerItemsCount = 2,
                isScrubbing = false,
                isRecentlyScrolling = true
            )
        )
        // Idle after scroll timeout hides button so row X buttons stay clear.
        assertFalse(
            QueueScrollHelper.shouldShowScrollToTop(
                queueSize = 100,
                centerItemIndex = 30,
                headerItemsCount = 2,
                isScrubbing = false,
                isRecentlyScrolling = false
            )
        )
        // Hidden while right-edge scrub pill owns the top slot.
        assertFalse(
            QueueScrollHelper.shouldShowScrollToTop(
                queueSize = 100,
                centerItemIndex = 30,
                headerItemsCount = 2,
                isScrubbing = true,
                isRecentlyScrolling = true
            )
        )
        // Visible when scrolling down a long queue.
        assertTrue(
            QueueScrollHelper.shouldShowScrollToTop(
                queueSize = 100,
                centerItemIndex = 5,
                headerItemsCount = 2,
                isScrubbing = false,
                isRecentlyScrolling = true
            )
        )
    }

    @Test
    fun `right edge scrub zone and vertical fraction math handle bounds cleanly`() {
        assertTrue(
            QueueScrollHelper.isInRightEdgeScrubZone(
                touchX = 215f,
                touchY = 110f,
                containerWidthPx = 220f,
                containerHeightPx = 220f,
                scrubZoneWidthPx = 30f
            )
        )
        assertFalse(
            QueueScrollHelper.isInRightEdgeScrubZone(
                touchX = 120f,
                touchY = 110f,
                containerWidthPx = 220f,
                containerHeightPx = 220f,
                scrubZoneWidthPx = 30f
            )
        )
        assertFalse(
            QueueScrollHelper.isInRightEdgeScrubZone(
                touchX = 215f,
                touchY = 10f,
                containerWidthPx = 220f,
                containerHeightPx = 220f,
                scrubZoneWidthPx = 30f
            )
        )
        assertEquals(0f, QueueScrollHelper.scrubFractionFromY(0f, 200f), 0.0001f)
        assertEquals(1f, QueueScrollHelper.scrubFractionFromY(200f, 200f), 0.0001f)
        assertEquals(0.5f, QueueScrollHelper.scrubFractionFromY(100f, 200f), 0.0001f)
        assertEquals(0f, QueueScrollHelper.scrubFractionFromY(Float.NaN, 200f), 0.0001f)
        assertTrue(QueueScrollHelper.shouldClaimVerticalScrub(dx = 4f, dy = 12f))
        assertFalse(QueueScrollHelper.shouldClaimVerticalScrub(dx = 16f, dy = 4f))
    }
}
