package io.github.wristtunes.tile

import io.github.wristtunes.complication.NowPlayingSnapshot
import io.github.wristtunes.playback.PlaybackUiState
import org.junit.Assert.assertEquals
import org.junit.Test

class TileHeaderTitleResolverTest {

    @Test
    fun `prefers active in-memory snapshot over live state and persisted title`() {
        val title = TileHeaderTitleResolver.resolveTitle(
            snapshot = NowPlayingSnapshot(
                hasActiveItem = true,
                title = "Snapshot Track",
                artist = "Artist",
                isPlaying = true
            ),
            livePlayback = PlaybackUiState(
                hasActiveItem = true,
                title = "Live Track"
            ),
            persistedTitle = "Persisted Track"
        )
        assertEquals("Snapshot Track", title)
    }

    @Test
    fun `falls back to active live playback when snapshot is missing or inactive`() {
        assertEquals(
            "Live Track",
            TileHeaderTitleResolver.resolveTitle(
                snapshot = null,
                livePlayback = PlaybackUiState(hasActiveItem = true, title = "Live Track"),
                persistedTitle = "Persisted Track"
            )
        )
        assertEquals(
            "Live Track",
            TileHeaderTitleResolver.resolveTitle(
                snapshot = NowPlayingSnapshot(
                    hasActiveItem = false,
                    title = "Stale Track",
                    artist = "",
                    isPlaying = false
                ),
                livePlayback = PlaybackUiState(hasActiveItem = true, title = "Live Track"),
                persistedTitle = "Persisted Track"
            )
        )
    }

    @Test
    fun `falls back to persisted title when snapshot and live playback are empty or inactive`() {
        assertEquals(
            "Persisted Track",
            TileHeaderTitleResolver.resolveTitle(
                snapshot = NowPlayingSnapshot(
                    hasActiveItem = true,
                    title = "   ",
                    artist = "",
                    isPlaying = false
                ),
                livePlayback = PlaybackUiState(hasActiveItem = false, title = "Nothing playing"),
                persistedTitle = "Persisted Track"
            )
        )
    }
}
