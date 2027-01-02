package io.github.wristtunes.ui.util

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToLong

/**
 * Pure circular geometry helpers for the draggable circular progress dot on the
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

/**
 * Pure-Kotlin geometry for the static Wave Ring progress indicator.
 *
 * Smoothly ramps the trailing gap before the radial playhead pill from `0` up to [fullGapDeg]
 * across early playback so positive progress values immediately render an active arc at
 * 12 o'clock without leaving a blank hole. Once enough sweep exists for a clean wave cycle,
 * renders an exact integer number of full inverted-cosine cycles ([WAVE_CYCLES]) locked to
 * clock-face angles around 360 degrees with zero start/end amplitude taper. Because `-cos` is
 * an even function, the wave is bilaterally mirror-symmetric across 12 o'clock
 * (`radialOffset(360 - deg) == radialOffset(deg)`), and [ArcLayout.playedStartDeg] smoothly
 * advances past 12 o'clock as progress nears 100% so the active arc never touches the ticker.
 */
object WaveRingGeometry {
    const val WAVE_CYCLES = 12
    const val MIN_WAVE_SWEEP_DEG = 18f
    const val FULL_WAVE_SWEEP_DEG = 36f
    const val GAP_RAMP_MULTIPLIER = 3f

    data class ArcLayout(
        val sweepDeg: Float,
        val playedGapDeg: Float,
        val playedStartDeg: Float = 0f,
        val playedSweepDeg: Float,
        val unplayedStartDeg: Float,
        val unplayedSweepDeg: Float,
        val waveAmplitudeScale: Float
    )

    fun computeLayout(progress: Float, fullGapDeg: Float): ArcLayout {
        val safeProgress = if (progress.isFinite()) progress.coerceIn(0f, 1f) else 0f
        val safeGap = if (fullGapDeg.isFinite()) fullGapDeg.coerceIn(0f, 30f) else 0f
        val sweepDeg = safeProgress * 360f
        val rampEndDeg = (safeGap * GAP_RAMP_MULTIPLIER).coerceAtLeast(0.001f)
        val gapT = (sweepDeg / rampEndDeg).coerceIn(0f, 1f)
        // Smoothstep scaled over 3 * fullGap keeps d(playedSweep)/d(sweep) >= 0.5 everywhere
        // while reaching full symmetric ticker clearance before 10% progress.
        val smoothGap = gapT * gapT * (3f - 2f * gapT)
        val playedGapDeg = if (safeProgress <= 0f) 0f else safeGap * smoothGap
        val distToEnd = 360f - sweepDeg
        val playedStartDeg = if (safeProgress <= 0f) 0f else (safeGap - distToEnd).coerceAtLeast(0f)
        val playedEndDeg = if (safeProgress <= 0f) 0f else (sweepDeg - playedGapDeg).coerceAtLeast(0f)
        val playedSweepDeg = if (safeProgress <= 0f) 0f else (playedEndDeg - playedStartDeg).coerceAtLeast(0f)
        val unplayedStartDeg = -90f + sweepDeg + safeGap
        val unplayedSweepDeg = (360f - sweepDeg - safeGap * 2f).coerceAtLeast(0f)
        val waveAmplitudeScale = if (playedSweepDeg <= MIN_WAVE_SWEEP_DEG) {
            0f
        } else {
            val t = ((playedSweepDeg - MIN_WAVE_SWEEP_DEG) / (FULL_WAVE_SWEEP_DEG - MIN_WAVE_SWEEP_DEG))
                .coerceIn(0f, 1f)
            0.5f * (1f - cos(PI * t).toFloat())
        }
        return ArcLayout(
            sweepDeg = sweepDeg,
            playedGapDeg = playedGapDeg,
            playedStartDeg = playedStartDeg,
            playedSweepDeg = playedSweepDeg,
            unplayedStartDeg = unplayedStartDeg,
            unplayedSweepDeg = unplayedSweepDeg,
            waveAmplitudeScale = waveAmplitudeScale
        )
    }

    /**
     * Untapered radial displacement relative to the base ring radius at [degFromStart] degrees
     * clockwise from 12 o'clock on the watch face. Uses `-cos(WAVE_CYCLES * rad)` so the curve
     * is strictly mirror-symmetric across 12 o'clock (`f(360 - deg) == f(deg)`) with uniform
     * peak amplitude across all [WAVE_CYCLES] cycles.
     */
    fun radialOffset(
        degFromStart: Float,
        playedSweepDeg: Float,
        effectiveAmpPx: Float
    ): Float {
        if (playedSweepDeg <= 0f || effectiveAmpPx <= 0f || !degFromStart.isFinite()) return 0f
        val waveAngle = (degFromStart / 360.0) * 2.0 * PI * WAVE_CYCLES
        return (effectiveAmpPx * -cos(waveAngle)).toFloat()
    }
}
