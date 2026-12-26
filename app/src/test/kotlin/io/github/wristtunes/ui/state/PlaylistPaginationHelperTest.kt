package io.github.wristtunes.ui.state

import io.github.wristtunes.data.api.TrackPage
import io.github.wristtunes.data.model.MediaTrack
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistPaginationHelperTest {

    private fun fakeTrack(id: Int): MediaTrack = MediaTrack(
        ratingKey = "t$id",
        title = "Track $id",
        artist = "Artist",
        album = "Album",
        durationMs = 180_000L
    )

    @Test
    fun `collectAllPages gathers all remaining tracks across multiple pages`() = runTest {
        val all = (0 until 135).map(::fakeTrack)
        val requestedOffsets = mutableListOf<Int>()

        val result = PlaylistPaginationHelper.collectAllPages(
            initial = all.subList(0, 50),
            totalHint = all.size,
            pageSize = 50
        ) { start, size ->
            requestedOffsets.add(start)
            val end = (start + size).coerceAtMost(all.size)
            val slice = if (start < all.size) all.subList(start, end) else emptyList()
            TrackPage(tracks = slice, totalSize = all.size, offset = start)
        }

        assertEquals(listOf(50, 100), requestedOffsets)
        assertEquals(135, result.size)
        assertEquals("t0", result.first().ratingKey)
        assertEquals("t134", result.last().ratingKey)
    }

    @Test
    fun `collectAllPages stops cleanly when server ignores pagination offset`() = runTest {
        val page0 = (0 until 50).map(::fakeTrack)
        var calls = 0

        val result = PlaylistPaginationHelper.collectAllPages(
            initial = page0,
            totalHint = 200,
            pageSize = 50
        ) { start, _ ->
            calls++
            TrackPage(tracks = page0, totalSize = 200, offset = start)
        }

        assertEquals(1, calls)
        assertEquals(50, result.size)
    }

    @Test
    fun `collectAllPages detects full-list dump when server returns larger page from index 0`() {
        val initial = (0 until 50).map(::fakeTrack)
        val fullDump = (0 until 120).map(::fakeTrack)

        assertTrue(PlaylistPaginationHelper.isServerIgnoringOffset(initial, fullDump, requestedStart = 50))
        assertFalse(
            PlaylistPaginationHelper.isServerIgnoringOffset(
                accumulated = initial,
                pageTracks = (50 until 100).map(::fakeTrack),
                requestedStart = 50
            )
        )
        assertFalse(PlaylistPaginationHelper.isServerIgnoringOffset(initial, initial, requestedStart = 0))
    }

    @Test
    fun `collectAllPages stops on empty page or short final page without totalSize`() = runTest {
        val all = (0 until 75).map(::fakeTrack)
        var calls = 0

        val result = PlaylistPaginationHelper.collectAllPages(
            initial = emptyList(),
            totalHint = null,
            pageSize = 50
        ) { start, size ->
            calls++
            val end = (start + size).coerceAtMost(all.size)
            TrackPage(tracks = all.subList(start, end), totalSize = null, offset = start)
        }

        assertEquals(2, calls)
        assertEquals(75, result.size)
    }

    @Test
    fun `remainingTracksOutsideWindow excludes only initial random window and keeps duplicates elsewhere`() {
        val dup = fakeTrack(1)
        val all = listOf(fakeTrack(0), dup, fakeTrack(2), fakeTrack(3), dup, fakeTrack(5))

        val remaining = PlaylistPaginationHelper.remainingTracksOutsideWindow(
            allTracks = all,
            windowStart = 1,
            windowCount = 2
        )

        assertEquals(listOf("t0", "t3", "t1", "t5"), remaining.map { it.ratingKey })
        assertTrue(
            PlaylistPaginationHelper.remainingTracksOutsideWindow(
                allTracks = all,
                windowStart = 0,
                windowCount = all.size
            ).isEmpty()
        )
    }

    @Test
    fun `collectAllPages handles 20500 track playlist without truncating at 20000`() = runTest {
        val total = 20_500
        var calls = 0
        val result = PlaylistPaginationHelper.collectAllPages(
            initial = emptyList(),
            totalHint = total,
            pageSize = PlaylistPaginationHelper.DEFAULT_FULL_FETCH_PAGE_SIZE
        ) { start, size ->
            calls++
            val end = (start + size).coerceAtMost(total)
            val slice = (start until end).map(::fakeTrack)
            TrackPage(tracks = slice, totalSize = total, offset = start)
        }

        assertEquals(205, calls)
        assertEquals(total, result.size)
        assertEquals("t0", result.first().ratingKey)
        assertEquals("t20499", result.last().ratingKey)
    }
}
