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
        // After offset retry, remaining player.duration must NOT trigger false near-EOF advance.
        assertFalse(
            PlaybackServiceHelpers.isNearEndOfTrack(
                positionMs = 130_000L,
                playerDurationMs = 115_000L,
                metadataDurationMs = 240_000L,
                streamOffsetMs = 125_000L
            )
        )
    }

    @Test
    fun `offset-aware duration and position stay accurate across single and multiple direct_offset_retry events`() {
        val fullDurationMs = 240_000L
        val tracker = PlaybackOffsetTracker()

        // 1. Initial live transcode at 0:00 (no offset yet).
        val dur0 = PlaybackDurationResolver.resolveDurationMs(fullDurationMs, fullDurationMs, streamOffsetMs = 0L)
        assertEquals(fullDurationMs, dur0)
        val (pos0, changed0) = tracker.resolvePositionMs("t1", playerPositionMs = 125_400L, streamOffsetMs = 0L, durationMs = dur0, isReady = true)
        assertFalse(changed0)
        assertEquals(125_400L, pos0)
        assertEquals(125_400f / 240_000f, PlaybackPositionState(pos0, dur0).progress, 0.0001f)

        // 2. First direct_offset_retry at 125s while server reports only remaining 115s duration
        // and player.currentPosition briefly holds stale pre-seek 125_400ms while buffering.
        val dur1 = PlaybackDurationResolver.resolveDurationMs(115_000L, fullDurationMs, streamOffsetMs = 125_000L)
        assertEquals(fullDurationMs, dur1)
        val (pos1Buf, changed1) = tracker.resolvePositionMs("t1", playerPositionMs = 125_400L, streamOffsetMs = 125_000L, durationMs = dur1, isReady = false)
        assertTrue(changed1)
        assertEquals(125_000L, pos1Buf)
        assertEquals(125_000f / 240_000f, PlaybackPositionState(pos1Buf, dur1).progress, 0.0001f)

        // Still buffering on subsequent tick before STATE_READY: must NOT double-add stale position.
        val (pos1Buf2, changed1b) = tracker.resolvePositionMs("t1", playerPositionMs = 125_400L, streamOffsetMs = 125_000L, durationMs = dur1, isReady = false)
        assertFalse(changed1b)
        assertEquals(125_000L, pos1Buf2)

        // STATE_READY resumes at 0ms -> plays 35_200ms into offset stream (effective 160_200ms).
        val (pos1Ready, _) = tracker.resolvePositionMs("t1", playerPositionMs = 35_200L, streamOffsetMs = 125_000L, durationMs = dur1, isReady = true)
        assertEquals(160_200L, pos1Ready)
        assertEquals(160_200f / 240_000f, PlaybackPositionState(pos1Ready, dur1).progress, 0.0001f)

        // 3. Second direct_offset_retry on the same track at 160s (remaining player.duration = 80s).
        val dur2 = PlaybackDurationResolver.resolveDurationMs(80_000L, fullDurationMs, streamOffsetMs = 160_000L)
        assertEquals(fullDurationMs, dur2)
        val (pos2Buf, changed2) = tracker.resolvePositionMs("t1", playerPositionMs = 35_200L, streamOffsetMs = 160_000L, durationMs = dur2, isReady = false)
        assertTrue(changed2)
        assertEquals(160_000L, pos2Buf)

        // Pause/resume after retry at +15s (effective 175_000ms) stays locked on full duration.
        val (pos2Paused, _) = tracker.resolvePositionMs("t1", playerPositionMs = 15_000L, streamOffsetMs = 160_000L, durationMs = dur2, isReady = true)
        assertEquals(175_000L, pos2Paused)
        assertEquals(175_000f / 240_000f, PlaybackPositionState(pos2Paused, dur2).progress, 0.0001f)

        // 4. Overflow past metadata duration clamps safely to [0, fullDurationMs].
        assertEquals(fullDurationMs, PlaybackPositionResolver.effectivePositionMs(playerPositionMs = 95_000L, streamOffsetMs = 160_000L, durationMs = fullDurationMs))

        // 5. Advancing to next track resets offset cleanly to 0ms.
        val durNext = PlaybackDurationResolver.resolveDurationMs(180_000L, 180_000L, streamOffsetMs = 0L)
        val (posNext, changedNext) = tracker.resolvePositionMs("t2", playerPositionMs = 0L, streamOffsetMs = 0L, durationMs = durNext, isReady = false)
        assertFalse(changedNext)
        assertEquals(0L, posNext)
        assertEquals(0f, PlaybackPositionState(posNext, durNext).progress, 0.0001f)
    }

    @Test
    fun `duration resolver keeps fallback behavior when metadata duration is missing on offset stream`() {
        assertEquals(95_000L, PlaybackDurationResolver.resolveDurationMs(95_000L, 0L, streamOffsetMs = 120_000L))
        assertEquals(0L, PlaybackDurationResolver.resolveDurationMs(C.TIME_UNSET, 0L, streamOffsetMs = 120_000L))
    }
}
