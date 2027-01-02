package io.github.wristtunes.ui.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class PlayerSeekDialHelperTest {

    @Test
    fun `dot angle starts at 12 o clock and sweeps clockwise`() {
        assertEquals(-PI / 2.0, PlayerSeekDialHelper.dotAngleRad(0f), 0.0001)
        assertEquals(0.0, PlayerSeekDialHelper.dotAngleRad(0.25f), 0.0001)
        assertEquals(PI / 2.0, PlayerSeekDialHelper.dotAngleRad(0.5f), 0.0001)
        assertEquals(PI, PlayerSeekDialHelper.dotAngleRad(0.75f), 0.0001)
        assertEquals(-PI / 2.0 + 2.0 * PI, PlayerSeekDialHelper.dotAngleRad(1f), 0.0001)
    }

    @Test
    fun `touch offsets map clockwise from top and guard dead center`() {
        assertEquals(0f, PlayerSeekDialHelper.fractionFromTouch(dx = 0f, dy = -40f, minRadiusPx = 10f)!!, 0.001f)
        assertEquals(0.25f, PlayerSeekDialHelper.fractionFromTouch(dx = 40f, dy = 0f, minRadiusPx = 10f)!!, 0.001f)
        assertEquals(0.5f, PlayerSeekDialHelper.fractionFromTouch(dx = 0f, dy = 40f, minRadiusPx = 10f)!!, 0.001f)
        assertEquals(0.75f, PlayerSeekDialHelper.fractionFromTouch(dx = -40f, dy = 0f, minRadiusPx = 10f)!!, 0.001f)

        // Inside dead-center radius returns null so angle never whips erratically.
        assertNull(PlayerSeekDialHelper.fractionFromTouch(dx = 3f, dy = 4f, minRadiusPx = 10f))
        assertNull(PlayerSeekDialHelper.fractionFromTouch(dx = Float.NaN, dy = 20f, minRadiusPx = 10f))
    }

    @Test
    fun `wrap around guard clamps crossing 12 o clock`() {
        // Near start dragging counter-clockwise slightly past 12 o'clock clamps to 0%.
        assertEquals(
            0f,
            PlayerSeekDialHelper.fractionFromTouch(dx = -8f, dy = -40f, minRadiusPx = 10f, previousFraction = 0.03f)!!,
            0.0001f
        )
        // Near end dragging clockwise slightly past 12 o'clock clamps to 100%.
        assertEquals(
            1f,
            PlayerSeekDialHelper.fractionFromTouch(dx = 8f, dy = -40f, minRadiusPx = 10f, previousFraction = 0.97f)!!,
            0.0001f
        )
    }

    @Test
    fun `hit radius position conversion and haptic bucket behave cleanly`() {
        assertTrue(PlayerSeekDialHelper.isWithinHitRadius(10f, 10f, 15f, 22f, hitRadiusPx = 20f))
        assertFalse(PlayerSeekDialHelper.isWithinHitRadius(10f, 10f, 40f, 40f, hitRadiusPx = 20f))
        assertEquals(90_000L, PlayerSeekDialHelper.positionMsFromFraction(0.5f, durationMs = 180_000L))
        assertEquals(0L, PlayerSeekDialHelper.positionMsFromFraction(0.5f, durationMs = 0L))
        assertEquals(180_000L, PlayerSeekDialHelper.positionMsFromFraction(1.4f, durationMs = 180_000L))
        assertEquals(0, PlayerSeekDialHelper.hapticBucket(0f))
        assertEquals(10, PlayerSeekDialHelper.hapticBucket(0.5f))
        assertEquals(20, PlayerSeekDialHelper.hapticBucket(1f))
    }

    @Test
    fun `wave ring renders non-empty played sweep immediately at early progress values`() {
        val fullGapDeg = 9.4f
        val zero = WaveRingGeometry.computeLayout(progress = 0f, fullGapDeg = fullGapDeg)
        assertEquals(0f, zero.playedSweepDeg, 0.0001f)
        assertEquals(0f, zero.playedGapDeg, 0.0001f)
        assertEquals(0f, zero.waveAmplitudeScale, 0.0001f)

        val tiny = WaveRingGeometry.computeLayout(progress = 0.005f, fullGapDeg = fullGapDeg)
        val onePct = WaveRingGeometry.computeLayout(progress = 0.01f, fullGapDeg = fullGapDeg)
        val twoPct = WaveRingGeometry.computeLayout(progress = 0.02f, fullGapDeg = fullGapDeg)
        val full = WaveRingGeometry.computeLayout(progress = 0.5f, fullGapDeg = fullGapDeg)

        assertTrue("Expected positive sweep at 0.5%, got ${tiny.playedSweepDeg}", tiny.playedSweepDeg > 1.5f)
        assertTrue("Expected positive sweep at 1%, got ${onePct.playedSweepDeg}", onePct.playedSweepDeg > 3.0f)
        assertTrue("Expected positive sweep at 2%, got ${twoPct.playedSweepDeg}", twoPct.playedSweepDeg > 5.0f)
        assertEquals(0f, tiny.waveAmplitudeScale, 0.0001f)
        assertEquals(0f, onePct.waveAmplitudeScale, 0.0001f)
        assertEquals(0f, twoPct.waveAmplitudeScale, 0.0001f)
        assertEquals(fullGapDeg, full.playedGapDeg, 0.0001f)
        assertEquals(1f, full.waveAmplitudeScale, 0.0001f)

        var prevSweep = -1f
        for (i in 0..200) {
            val p = i / 200f
            val layout = WaveRingGeometry.computeLayout(progress = p, fullGapDeg = fullGapDeg)
            assertTrue(
                "Expected monotonic playedSweepDeg at p=$p: ${layout.playedSweepDeg} < $prevSweep",
                layout.playedSweepDeg >= prevSweep
            )
            prevSweep = layout.playedSweepDeg
        }
    }

    @Test
    fun `wave ring is mirror symmetric around 12 o clock keeps uniform peak amplitude and preserves ticker clearance`() {
        val fullGapDeg = 10.2f
        val baseAmp = 3.2f
        val cycleDeg = 360f / WaveRingGeometry.WAVE_CYCLES
        assertEquals(12, WaveRingGeometry.WAVE_CYCLES)
        assertEquals(0f, 360f % cycleDeg, 0.0001f)

        // 1. Bilateral mirror symmetry around 12 o'clock: radialOffset(360 - deg) == radialOffset(deg).
        for (step in 0..360) {
            val deg = step.toFloat()
            val mirrored = 360f - deg
            assertEquals(
                "Expected bilateral symmetry at $deg° vs $mirrored°",
                WaveRingGeometry.radialOffset(deg, 360f, baseAmp),
                WaveRingGeometry.radialOffset(mirrored, 360f, baseAmp),
                0.0001f
            )
        }
        // Explicitly verify 11:55 / 12:05 (351° / 9°) and 12 o'clock trough (-cos(0) = -1).
        assertEquals(-baseAmp, WaveRingGeometry.radialOffset(0f, 360f, baseAmp), 0.0001f)
        assertEquals(-baseAmp, WaveRingGeometry.radialOffset(360f, 360f, baseAmp), 0.0001f)
        assertEquals(
            WaveRingGeometry.radialOffset(9f, 360f, baseAmp),
            WaveRingGeometry.radialOffset(351f, 360f, baseAmp),
            0.0001f
        )

        // 2. Uniform peak/trough amplitude across every cycle around all 360 degrees (zero taper).
        for (cycle in 0 until WaveRingGeometry.WAVE_CYCLES) {
            val troughDeg = cycle * cycleDeg
            val crestDeg = cycle * cycleDeg + cycleDeg * 0.5f
            assertEquals(
                "Expected uniform trough at $troughDeg°",
                -baseAmp,
                WaveRingGeometry.radialOffset(troughDeg, 360f, baseAmp),
                0.0001f
            )
            assertEquals(
                "Expected uniform crest at $crestDeg°",
                baseAmp,
                WaveRingGeometry.radialOffset(crestDeg, 360f, baseAmp),
                0.0001f
            )
        }

        // 3. Guaranteed angular clearance around the ticker bar across 0%, 10%, 50%, 95%, 99%, and 100%.
        val zero = WaveRingGeometry.computeLayout(progress = 0f, fullGapDeg = fullGapDeg)
        val unplayedStartFromTop = zero.unplayedStartDeg + 90f
        assertEquals(fullGapDeg, unplayedStartFromTop, 0.001f)
        assertEquals(fullGapDeg, 360f - (unplayedStartFromTop + zero.unplayedSweepDeg), 0.001f)

        val clearedSamples = listOf(0.10f, 0.25f, 0.50f, 0.75f, 0.90f, 0.95f, 0.98f, 0.99f, 1.0f)
        for (progress in clearedSamples) {
            val layout = WaveRingGeometry.computeLayout(progress = progress, fullGapDeg = fullGapDeg)
            val tickerDeg = layout.sweepDeg
            val playedStart = layout.playedStartDeg
            val playedEnd = layout.playedStartDeg + layout.playedSweepDeg
            val trailingClearance = tickerDeg - playedEnd
            val wrapLeadingClearance = (playedStart + 360f) - tickerDeg
            assertTrue(
                "Trailing ticker clearance too small at p=$progress: $trailingClearance < $fullGapDeg",
                trailingClearance >= fullGapDeg - 0.001f
            )
            assertTrue(
                "Leading wrap clearance to 12 o'clock wave start too small at p=$progress: $wrapLeadingClearance < $fullGapDeg",
                wrapLeadingClearance >= fullGapDeg - 0.001f
            )
            if (layout.unplayedSweepDeg > 0f) {
                val greyStart = layout.unplayedStartDeg + 90f
                assertTrue(
                    "Leading grey track clearance too small at p=$progress: ${greyStart - tickerDeg} < $fullGapDeg",
                    (greyStart - tickerDeg) >= fullGapDeg - 0.001f
                )
            }
        }

        // At 99% and 100%, playedStartDeg advances cleanly past 12 o'clock so wave never hits ticker.
        val at99 = WaveRingGeometry.computeLayout(progress = 0.99f, fullGapDeg = fullGapDeg)
        assertEquals(fullGapDeg - (360f - 0.99f * 360f), at99.playedStartDeg, 0.001f)
        assertEquals(fullGapDeg, (at99.playedStartDeg + 360f) - at99.sweepDeg, 0.001f)
        val at100 = WaveRingGeometry.computeLayout(progress = 1f, fullGapDeg = fullGapDeg)
        assertEquals(fullGapDeg, at100.playedStartDeg, 0.001f)
        assertEquals(360f - fullGapDeg, at100.playedStartDeg + at100.playedSweepDeg, 0.001f)
        // Symmetrical start & end radii around 12 o'clock at 100%.
        assertEquals(
            WaveRingGeometry.radialOffset(at100.playedStartDeg, 360f, baseAmp),
            WaveRingGeometry.radialOffset(at100.playedStartDeg + at100.playedSweepDeg, 360f, baseAmp),
            0.0001f
        )
    }
}
