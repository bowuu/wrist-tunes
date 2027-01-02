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
    fun `wave ring starts at base radius at 12 o clock and keeps uniform peak amplitude around full circle`() {
        val fullGapDeg = 9.4f
        val baseAmp = 3.2f
        val cycleDeg = 360f / WaveRingGeometry.WAVE_CYCLES
        assertEquals(0f, 360f % cycleDeg, 0.0001f)

        val samples = listOf(0f, 0.005f, 0.01f, 0.02f, 0.05f, 0.12f, 0.25f, 0.5f, 0.75f, 0.90f, 0.95f, 0.98f, 0.99f, 1f)
        for (progress in samples) {
            val layout = WaveRingGeometry.computeLayout(progress = progress, fullGapDeg = fullGapDeg)
            val amp = baseAmp * layout.waveAmplitudeScale
            // r == baseRadius strictly at 12 o'clock (sin(0) = 0) with zero taper.
            assertEquals(
                "Expected y=0 at 12 o'clock for p=$progress",
                0f,
                WaveRingGeometry.radialOffset(0f, layout.playedSweepDeg, amp),
                0.0001f
            )
            if (progress >= 0.15f) {
                assertEquals(1f, layout.waveAmplitudeScale, 0.0001f)
                // Every crest and trough across the entire played arc must hit identical ±baseAmp,
                // including the 11-1 o'clock region (near 0° and 330°-360°).
                for (cycle in 0 until WaveRingGeometry.WAVE_CYCLES) {
                    val crestDeg = cycle * cycleDeg + cycleDeg * 0.25f
                    val troughDeg = cycle * cycleDeg + cycleDeg * 0.75f
                    if (crestDeg <= layout.playedSweepDeg) {
                        assertEquals(
                            "Expected uniform crest at $crestDeg° for p=$progress",
                            baseAmp,
                            WaveRingGeometry.radialOffset(crestDeg, layout.playedSweepDeg, amp),
                            0.0001f
                        )
                    }
                    if (troughDeg <= layout.playedSweepDeg) {
                        assertEquals(
                            "Expected uniform trough at $troughDeg° for p=$progress",
                            -baseAmp,
                            WaveRingGeometry.radialOffset(troughDeg, layout.playedSweepDeg, amp),
                            0.0001f
                        )
                    }
                }
            }
        }

        // Explicitly confirm 11-1 o'clock peaks/valleys at 99% and 100% match 3-6 o'clock identically.
        val nearEnd = WaveRingGeometry.computeLayout(progress = 0.99f, fullGapDeg = fullGapDeg)
        assertEquals(baseAmp, WaveRingGeometry.radialOffset(9f, nearEnd.playedSweepDeg, baseAmp), 0.0001f)
        assertEquals(-baseAmp, WaveRingGeometry.radialOffset(27f, nearEnd.playedSweepDeg, baseAmp), 0.0001f)
        assertEquals(baseAmp, WaveRingGeometry.radialOffset(333f, nearEnd.playedSweepDeg, baseAmp), 0.0001f)
        val fullCircle = WaveRingGeometry.computeLayout(progress = 1f, fullGapDeg = 0f)
        assertEquals(-baseAmp, WaveRingGeometry.radialOffset(351f, fullCircle.playedSweepDeg, baseAmp), 0.0001f)
        assertEquals(0f, WaveRingGeometry.radialOffset(360f, fullCircle.playedSweepDeg, baseAmp), 0.001f)
    }
}
