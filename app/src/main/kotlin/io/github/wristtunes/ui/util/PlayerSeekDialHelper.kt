package io.github.wristtunes.ui.util

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToLong

/**
 * Pure circular geometry helpers for the Spotify-style draggable progress dot on the
 * main Wear OS Now Playing screen.
 */
object PlayerSeekDialHelper {
    const val HAPTIC_BUCKETS = 20

    /**
     * Angle in radians clockwise from 12 o'clock (`0f` = `-PI/2`, `0.5f` = `+PI/2`).
     */
    fun dotAngleRad(fraction: Float): Double {
        val safe = if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else 0f
        return (-90.0 + safe.toDouble() * 360.0) * PI / 180.0
    }

    /**
     * Converts a touch offset relative to the circle center into a normalized `[0f, 1f]`
     * clockwise progress fraction with 12 o'clock wrap-around clamping and dead-center guard.
     */
    fun fractionFromTouch(
        dx: Float,
        dy: Float,
        minRadiusPx: Float,
        previousFraction: Float? = null
    ): Float? {
        if (!dx.isFinite() || !dy.isFinite()) return null
        if (hypot(dx, dy) < minRadiusPx.coerceAtLeast(0f)) return null
        val rawDeg = atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI
        val normalized = (((rawDeg + 90.0) % 360.0 + 360.0) % 360.0) / 360.0
        val rawFraction = normalized.toFloat().coerceIn(0f, 1f)
        if (previousFraction != null && previousFraction.isFinite()) {
            val prev = previousFraction.coerceIn(0f, 1f)
            // Hard stops at 0% and 100% so crossing 12 o'clock never whips between start and end.
            if (prev < 0.25f && rawFraction > 0.75f) return 0f
            if (prev > 0.75f && rawFraction < 0.25f) return 1f
        }
        return rawFraction
    }

    /**
     * True when a touch coordinate is close enough to the progress dot to initiate circular seek.
     */
    fun isWithinHitRadius(
        touchX: Float,
        touchY: Float,
        dotX: Float,
        dotY: Float,
        hitRadiusPx: Float
    ): Boolean {
        if (!touchX.isFinite() || !touchY.isFinite() || !dotX.isFinite() || !dotY.isFinite()) {
            return false
        }
        return hypot(touchX - dotX, touchY - dotY) <= hitRadiusPx.coerceAtLeast(0f)
    }

    fun positionMsFromFraction(fraction: Float, durationMs: Long): Long {
        if (durationMs <= 0L || !fraction.isFinite()) return 0L
        return (fraction.coerceIn(0f, 1f).toDouble() * durationMs.toDouble())
            .roundToLong()
            .coerceIn(0L, durationMs)
    }

    fun hapticBucket(fraction: Float, buckets: Int = HAPTIC_BUCKETS): Int {
        if (!fraction.isFinite() || buckets <= 0) return 0
        return (fraction.coerceIn(0f, 1f) * buckets).toInt().coerceIn(0, buckets)
    }
}
