package io.github.wristtunes.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackPositionStateTest {

    @Test
    fun `progress handles zero negative mid-track and overflow cleanly`() {
        assertEquals(0f, PlaybackPositionState(positionMs = 10_000L, durationMs = 0L).progress, 0.0001f)
        assertEquals(0f, PlaybackPositionState(positionMs = -5_000L, durationMs = 100_000L).progress, 0.0001f)
        assertEquals(0.25f, PlaybackPositionState(positionMs = 25_000L, durationMs = 100_000L).progress, 0.0001f)
        assertEquals(1f, PlaybackPositionState(positionMs = 120_000L, durationMs = 100_000L).progress, 0.0001f)
    }
}
