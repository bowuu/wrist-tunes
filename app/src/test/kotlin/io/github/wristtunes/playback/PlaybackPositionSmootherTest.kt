package io.github.wristtunes.playback

import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackPositionSmootherTest {

    @Test
    fun `steady 1x advancement follows monotonic clock accurately`() {
        var nowMs = 1_000L
        val smoother = PlaybackPositionSmoother(clockMs = { nowMs })
        val durationMs = 200_000L

        assertEquals(0L, smoother.update("t1", rawPositionMs = 0L, durationMs = durationMs, isAdvancing = true))

        val expected = listOf(500L, 1_000L, 1_500L, 2_000L, 2_500L)
        for (raw in expected) {
            nowMs += 500L
            assertEquals(raw, smoother.update("t1", rawPositionMs = raw, durationMs = durationMs, isAdvancing = true))
        }
    }

    @Test
    fun `stalled offload DSP timestamp with 2s catch-up advances smoothly without jumps`() {
        var nowMs = 5_000L
        val smoother = PlaybackPositionSmoother(clockMs = { nowMs })
        val durationMs = 240_000L
        val samples = mutableListOf<Long>()

        var current = smoother.update("t1", rawPositionMs = 10_000L, durationMs = durationMs, isAdvancing = true)
        samples.add(current)

        // DSP freezes at 10_000 ms for 1.5 s (three 500 ms ticks)
        repeat(3) {
            nowMs += 500L
            current = smoother.update("t1", rawPositionMs = 10_000L, durationMs = durationMs, isAdvancing = true)
            samples.add(current)
        }
        // DSP leaps forward by 2_000 ms to catch up to wall clock
        nowMs += 500L
        current = smoother.update("t1", rawPositionMs = 12_000L, durationMs = durationMs, isAdvancing = true)
        samples.add(current)

        // Continue normal ticks while converging
        for (raw in listOf(12_500L, 13_000L, 13_500L, 14_000L)) {
            nowMs += 500L
            current = smoother.update("t1", rawPositionMs = raw, durationMs = durationMs, isAdvancing = true)
            samples.add(current)
        }

        // Every step must strictly progress forward and never leap 2x (1_000 ms) in a 500 ms tick.
        for (i in 1 until samples.size) {
            val step = samples[i] - samples[i - 1]
            assertTrue("Expected forward step at index $i, got $step ($samples)", step > 0L)
            assertTrue("Expected smooth step (< 800 ms) at index $i, got $step ($samples)", step < 800L)
        }
        assertTrue(
            "Expected smoother to converge close to 14_000 ms, got ${samples.last()}",
            kotlin.math.abs(samples.last() - 14_000L) <= 250L
        )
    }

    @Test
    fun `small backward DSP jitter never moves position backward`() {
        var nowMs = 10_000L
        val smoother = PlaybackPositionSmoother(clockMs = { nowMs })
        val durationMs = 180_000L

        var prev = smoother.update("t1", rawPositionMs = 30_000L, durationMs = durationMs, isAdvancing = true)
        for (raw in listOf(29_800L, 29_500L, 29_900L, 30_400L)) {
            nowMs += 500L
            val next = smoother.update("t1", rawPositionMs = raw, durationMs = durationMs, isAdvancing = true)
            assertTrue("Position moved backward from $prev to $next for raw=$raw", next >= prev)
            prev = next
        }
    }

    @Test
    fun `genuine discontinuity snaps immediately forward and backward at threshold`() {
        var nowMs = 0L
        val smoother = PlaybackPositionSmoother(clockMs = { nowMs })
        val durationMs = 200_000L

        assertEquals(20_000L, smoother.update("t1", 20_000L, durationMs, isAdvancing = true))

        // Just under threshold (2_499 ms ahead of predicted 20_500): smooth blend, no snap.
        nowMs += 500L
        val blended = smoother.update("t1", 22_999L, durationMs, isAdvancing = true)
        assertTrue("Expected blended value < 22_999, got $blended", blended in 20_501L..20_800L)

        // Exact forward discontinuity (+2_500 ms vs predicted): snap immediately.
        nowMs += 500L
        val predictedForward = blended + 500L
        val forwardTarget = predictedForward + PlaybackPositionSmoother.DISCONTINUITY_THRESHOLD_MS
        assertEquals(forwardTarget, smoother.update("t1", forwardTarget, durationMs, isAdvancing = true))

        // Exact backward discontinuity (-2_500 ms vs predicted): snap immediately.
        nowMs += 500L
        val predictedBackward = forwardTarget + 500L
        val backwardTarget = predictedBackward - PlaybackPositionSmoother.DISCONTINUITY_THRESHOLD_MS
        assertEquals(backwardTarget, smoother.update("t1", backwardTarget, durationMs, isAdvancing = true))
    }

    @Test
    fun `user seek reset snaps immediately even for small deltas`() {
        var nowMs = 2_000L
        val smoother = PlaybackPositionSmoother(clockMs = { nowMs })
        val durationMs = 150_000L

        assertEquals(40_000L, smoother.update("t1", 40_000L, durationMs, isAdvancing = true))
        nowMs += 500L
        assertEquals(41_200L, smoother.reset("t1", positionMs = 41_200L, durationMs = durationMs, isAdvancing = true))
        nowMs += 500L
        assertEquals(41_700L, smoother.update("t1", 41_700L, durationMs, isAdvancing = true))

        // invalidate() also snaps next sample immediately regardless of delta size.
        smoother.invalidate()
        nowMs += 500L
        assertEquals(41_100L, smoother.update("t1", 41_100L, durationMs, isAdvancing = true))
    }

    @Test
    fun `pause freezes position and buffering or resume transitions snap cleanly`() {
        var nowMs = 0L
        val smoother = PlaybackPositionSmoother(clockMs = { nowMs })
        val durationMs = 180_000L

        assertEquals(15_000L, smoother.update("t1", 15_000L, durationMs, isAdvancing = true))
        // Pause while raw stays at 15_100 ms; advancing time must NOT drift position forward.
        nowMs += 500L
        assertEquals(15_100L, smoother.update("t1", 15_100L, durationMs, isAdvancing = false))
        nowMs += 5_000L
        assertEquals(15_100L, smoother.update("t1", 15_100L, durationMs, isAdvancing = false))

        // Resume at raw 15_100 ms anchors clock to nowMs with zero jump.
        assertEquals(15_100L, smoother.update("t1", 15_100L, durationMs, isAdvancing = true))
        nowMs += 500L
        assertEquals(15_600L, smoother.update("t1", 15_600L, durationMs, isAdvancing = true))
    }

    @Test
    fun `track change resets immediately and clamps to duration bounds`() {
        var nowMs = 0L
        val smoother = PlaybackPositionSmoother(clockMs = { nowMs })

        assertEquals(95_000L, smoother.update("track-a", 95_000L, durationMs = 100_000L, isAdvancing = true))
        nowMs += 500L
        // Track change with small raw position snaps straight to 0 ms.
        assertEquals(0L, smoother.update("track-b", 0L, durationMs = 210_000L, isAdvancing = true))
        // Duration overflow and negative input clamp safely.
        nowMs += 500L
        assertEquals(5_000L, smoother.update("track-b", 9_999L, durationMs = 5_000L, isAdvancing = true))
        assertEquals(0L, smoother.reset("track-c", -250L, durationMs = C.TIME_UNSET, isAdvancing = true))
    }
}
