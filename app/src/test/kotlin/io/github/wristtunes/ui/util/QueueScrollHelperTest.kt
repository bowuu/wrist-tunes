package io.github.wristtunes.ui.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
    fun `rotary accelerator preserves slow detents and accelerates fast spins on long queues`() {
        val accelerator = QueueScrollAccelerator()

        // Short queue never accelerates.
        assertNull(accelerator.computeAcceleratedDelta(deltaPx = 40f, eventTimeMs = 100L, queueSize = 20))
        assertNull(accelerator.computeAcceleratedDelta(deltaPx = 40f, eventTimeMs = 116L, queueSize = 20))

        // First event seeds baseline without jumping.
        accelerator.reset()
        assertNull(accelerator.computeAcceleratedDelta(deltaPx = 20f, eventTimeMs = 100L, queueSize = 1_000))

        // Slow turns (10 px / 120 ms = 83 px/s) delegate to Horologist.
        assertNull(accelerator.computeAcceleratedDelta(deltaPx = 10f, eventTimeMs = 220L, queueSize = 1_000))
        assertNull(accelerator.computeAcceleratedDelta(deltaPx = 10f, eventTimeMs = 340L, queueSize = 1_000))

        // Fast continuous bezel spin accelerates strongly.
        accelerator.reset()
        var lastBoosted: Float? = null
        for (i in 0..8) {
            lastBoosted = accelerator.computeAcceleratedDelta(
                deltaPx = 30f,
                eventTimeMs = 1_000L + i * 16L,
                queueSize = 1_000
            )
        }
        assertNotNull(lastBoosted)
        assertTrue("Expected boosted delta >> 30px, got $lastBoosted", lastBoosted!! > 300f)

        // Direction reversal resets velocity cleanly.
        assertNull(accelerator.computeAcceleratedDelta(deltaPx = -30f, eventTimeMs = 1_144L, queueSize = 1_000))

        // Idle pause (>220ms) resets velocity cleanly.
        accelerator.computeAcceleratedDelta(deltaPx = 30f, eventTimeMs = 1_160L, queueSize = 1_000)
        assertNull(accelerator.computeAcceleratedDelta(deltaPx = 30f, eventTimeMs = 2_000L, queueSize = 1_000))

        // Non-finite input never propagates.
        assertNull(accelerator.computeAcceleratedDelta(deltaPx = Float.NaN, eventTimeMs = 2_016L, queueSize = 1_000))
    }
}
