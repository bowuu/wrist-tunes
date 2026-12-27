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
}
