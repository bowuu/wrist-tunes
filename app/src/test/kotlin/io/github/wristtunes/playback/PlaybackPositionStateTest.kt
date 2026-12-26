package io.github.wristtunes.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackPositionStateTest {

    @Test
    fun `progress handles zero negative mid-track and overflow cleanly`() {
        assertEquals(0f, PlaybackPositionState(positionMs = 10_000L, durationMs = 0L).progress, 0.0001f)
        assertEquals(0f, PlaybackPositionState(positionMs = 10_000L, durationMs = C.TIME_UNSET).progress, 0.0001f)
        assertEquals(0f, PlaybackPositionState(positionMs = -5_000L, durationMs = 100_000L).progress, 0.0001f)
        assertEquals(0.25f, PlaybackPositionState(positionMs = 25_000L, durationMs = 100_000L).progress, 0.0001f)
        assertEquals(1f, PlaybackPositionState(positionMs = 120_000L, durationMs = 100_000L).progress, 0.0001f)
    }

    @Test
    fun `duration resolver falls back to metadata duration when player reports TIME_UNSET`() {
        assertEquals(240_000L, PlaybackDurationResolver.resolveDurationMs(C.TIME_UNSET, 240_000L))
        assertEquals(240_000L, PlaybackDurationResolver.resolveDurationMs(0L, 240_000L))
        assertEquals(240_000L, PlaybackDurationResolver.resolveDurationMs(-100L, 240_000L))
        assertEquals(195_000L, PlaybackDurationResolver.resolveDurationMs(195_000L, 240_000L))
        assertEquals(0L, PlaybackDurationResolver.resolveDurationMs(C.TIME_UNSET, -50L))

        val effective = PlaybackDurationResolver.resolveDurationMs(C.TIME_UNSET, 200_000L)
        assertEquals(0.5f, PlaybackPositionState(positionMs = 100_000L, durationMs = effective).progress, 0.0001f)
    }

    @OptIn(UnstableApi::class)
    @Test
    fun `shuffle order places start track first and near-EOF detection uses metadata fallback`() {
        val shuffleOrder = PlaybackServiceHelpers.createShuffleOrderWithFirst(size = 10, firstIndex = 3, seed = 42L)
        assertEquals(10, shuffleOrder.length)
        assertEquals(3, shuffleOrder.firstIndex)
        var current = shuffleOrder.firstIndex
        val visited = mutableSetOf<Int>()
        while (current != C.INDEX_UNSET) {
            assertTrue("Duplicate shuffle index $current", visited.add(current))
            current = shuffleOrder.getNextIndex(current)
        }
        assertEquals((0 until 10).toSet(), visited)

        assertTrue(PlaybackServiceHelpers.isNearEndOfTrack(196_000L, C.TIME_UNSET, 200_000L))
        assertFalse(PlaybackServiceHelpers.isNearEndOfTrack(50_000L, C.TIME_UNSET, 200_000L))
        assertFalse(PlaybackServiceHelpers.isNearEndOfTrack(10_000L, C.TIME_UNSET, 0L))
    }
}
