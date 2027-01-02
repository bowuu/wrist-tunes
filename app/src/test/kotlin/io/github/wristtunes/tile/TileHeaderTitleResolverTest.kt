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

    @Test
    fun `truncates tile labels on unicode code point boundaries without splitting surrogate pairs`() {
        val emojis = "\uD83C\uDFB5\uD83C\uDFB6\uD83C\uDFA7\uD83D\uDD25\uD83C\uDF0A"
        val truncated = WristTunesTileService.truncateLabel(emojis, maxChars = 4)
        assertEquals("\uD83C\uDFB5\uD83C\uDFB6\uD83C\uDFA7…", truncated)
        assertEquals(truncated.codePointCount(0, truncated.length), 4)
        assertEquals("Short", WristTunesTileService.truncateLabel("  Short  ", maxChars = 10))
        assertEquals("", WristTunesTileService.truncateLabel("", maxChars = 10))
        assertEquals("…", WristTunesTileService.truncateLabel("Hello", maxChars = 1))
    }

    @Test
    fun `formats tile header label cleanly for blank compact and large round watches`() {
        assertEquals("WristTunes", WristTunesTileService.formatHeaderLabel("   ", screenWidthDp = 192))
        assertEquals(
            "Resume: Midnight R…",
            WristTunesTileService.formatHeaderLabel("Midnight Runner Anthem", screenWidthDp = 192)
        )
        assertEquals(
            "Resume: Midnight Runn…",
            WristTunesTileService.formatHeaderLabel("Midnight Runner Anthem", screenWidthDp = 227)
        )
    }
}
