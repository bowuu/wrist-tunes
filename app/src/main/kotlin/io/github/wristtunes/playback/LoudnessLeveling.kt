package io.github.wristtunes.playback

import kotlin.math.pow

/**
 * Attenuation-only ReplayGain / loudness leveling helper.
 * Caps volume strictly at [MAX_VOLUME] (1.0f) so quiet tracks are never boosted into clipping.
 */
object LoudnessLeveling {
    const val MIN_VOLUME = 0.05f
    const val MAX_VOLUME = 1.0f

    fun computeVolume(gainDb: Float?, enabled: Boolean): Float {
        if (!enabled || gainDb == null || !gainDb.isFinite()) return MAX_VOLUME
        if (gainDb >= 0f) return MAX_VOLUME
        return 10.0.pow(gainDb.toDouble() / 20.0).toFloat().coerceIn(MIN_VOLUME, MAX_VOLUME)
    }
}
