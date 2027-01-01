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
        // Visible when scrolling up a long queue away from top.
        assertTrue(
            QueueScrollHelper.shouldShowScrollToTop(
                queueSize = 100,
                centerItemIndex = 5,
                headerItemsCount = 2,
                isScrubbing = false,
                isRecentlyScrolling = true,
                scrollDirection = QueueScrollDirection.UP,
                canScrollBackward = true
            )
        )
        // Hidden when scrolling down or already at top.
        assertFalse(
            QueueScrollHelper.shouldShowScrollToTop(
                queueSize = 100,
                centerItemIndex = 30,
                headerItemsCount = 2,
                isScrubbing = false,
                isRecentlyScrolling = true,
                scrollDirection = QueueScrollDirection.DOWN,
                canScrollBackward = true
            )
        )
        assertFalse(
            QueueScrollHelper.shouldShowScrollToTop(
                queueSize = 100,
                centerItemIndex = 30,
                headerItemsCount = 2,
                isScrubbing = false,
                isRecentlyScrolling = true,
                scrollDirection = QueueScrollDirection.UP,
                canScrollBackward = false
            )
        )
    }

    @Test
    fun `scroll to bottom visibility is mutually exclusive with scroll to top and hides near end`() {
        // Shown only when scrolling DOWN, not at bottom, on a scrollable queue.
        assertTrue(
            QueueScrollHelper.shouldShowScrollToBottom(
                queueSize = 100,
                centerItemIndex = 20,
                headerItemsCount = 2,
                isScrubbing = false,
                isRecentlyScrolling = true,
                scrollDirection = QueueScrollDirection.DOWN,
                canScrollForward = true
            )
        )
        // Never shown simultaneously with scroll-to-top (direction UP).
        assertFalse(
            QueueScrollHelper.shouldShowScrollToBottom(
                queueSize = 100,
                centerItemIndex = 20,
                headerItemsCount = 2,
                isScrubbing = false,
                isRecentlyScrolling = true,
                scrollDirection = QueueScrollDirection.UP,
                canScrollForward = true
            )
        )
        // Hidden near bottom or when cannot scroll forward.
        assertFalse(
            QueueScrollHelper.shouldShowScrollToBottom(
                queueSize = 100,
                centerItemIndex = 99,
                headerItemsCount = 2,
                isScrubbing = false,
                isRecentlyScrolling = true,
                scrollDirection = QueueScrollDirection.DOWN,
                canScrollForward = true
            )
        )
        assertFalse(
            QueueScrollHelper.shouldShowScrollToBottom(
                queueSize = 100,
                centerItemIndex = 20,
                headerItemsCount = 2,
                isScrubbing = false,
                isRecentlyScrolling = true,
                scrollDirection = QueueScrollDirection.DOWN,
                canScrollForward = false
            )
        )
        // Hidden on short queue, idle timeout, or while scrubbing.
        assertFalse(
            QueueScrollHelper.shouldShowScrollToBottom(
                queueSize = 10,
                centerItemIndex = 2,
                headerItemsCount = 2,
                isScrubbing = false,
                isRecentlyScrolling = true,
                scrollDirection = QueueScrollDirection.DOWN,
                canScrollForward = true
            )
        )
        assertFalse(
            QueueScrollHelper.shouldShowScrollToBottom(
                queueSize = 100,
                centerItemIndex = 20,
                headerItemsCount = 2,
                isScrubbing = true,
                isRecentlyScrolling = true,
                scrollDirection = QueueScrollDirection.DOWN,
                canScrollForward = true
            )
        )
        assertFalse(
            QueueScrollHelper.shouldShowScrollToBottom(
                queueSize = 100,
                centerItemIndex = 20,
                headerItemsCount = 2,
                isScrubbing = false,
                isRecentlyScrolling = false,
                scrollDirection = QueueScrollDirection.DOWN,
                canScrollForward = true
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

    @Test
    fun `rotary booster preserves single detents and adds capped extra delta on sustained spins`() {
        val booster = QueueRotaryBooster()

        // Too-short queue stays purely native.
        assertEquals(0f, booster.computeExtraDelta(48f, eventTimeMs = 100L, queueSize = 10), 0.0001f)
        assertEquals(0f, booster.computeExtraDelta(48f, eventTimeMs = 140L, queueSize = 10), 0.0001f)

        // First detent on a long queue returns 0f (native precision).
        assertEquals(0f, booster.computeExtraDelta(48f, eventTimeMs = 200L, queueSize = 600), 0.0001f)
        // Sustained rapid spin accelerates smoothly without ever exceeding the single-event cap.
        var lastExtra = 0f
        var t = 200L
        repeat(6) {
            t += 28L
            lastExtra = booster.computeExtraDelta(48f, eventTimeMs = t, queueSize = 600)
        }
        assertTrue("Expected boosted extra delta > 0, got $lastExtra", lastExtra > 0f)
        assertTrue(lastExtra <= QueueScrollHelper.MAX_EVENT_EXTRA_DELTA_PX)

        // Huge raw delta is strictly clamped so it never jumps dozens of rows per event.
        val clamped = booster.computeExtraDelta(500f, eventTimeMs = t + 20L, queueSize = 1_000)
        assertEquals(QueueScrollHelper.MAX_EVENT_EXTRA_DELTA_PX, clamped, 0.0001f)

        // Negative direction flip resets cleanly to 0f.
        assertEquals(0f, booster.computeExtraDelta(-48f, eventTimeMs = t + 40L, queueSize = 600), 0.0001f)

        // Pause longer than reset window resets cleanly.
        assertEquals(0f, booster.computeExtraDelta(-48f, eventTimeMs = t + 500L, queueSize = 600), 0.0001f)

        // Non-finite inputs are ignored.
        assertEquals(0f, booster.computeExtraDelta(Float.NaN, eventTimeMs = t + 520L, queueSize = 600), 0.0001f)
    }
}
