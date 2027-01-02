package io.github.wristtunes.ui.state

import io.github.wristtunes.data.api.TrackPage
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.playback.WatchQueuePolicy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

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

    @Test
    fun `fetchBoundedRandomSlice keeps small 25 track playlist intact`() = runTest {
        val small = (0 until 25).map(::fakeTrack)
        var calls = 0
        val result = PlaylistPaginationHelper.fetchBoundedRandomSlice(
            totalSize = 25,
            referenceTracks = small,
            maxSize = WatchQueuePolicy.MAX_WATCH_QUEUE_SIZE,
            random = Random(7)
        ) { start, size, _ ->
            calls++
            TrackPage(tracks = small.subList(start, (start + size).coerceAtMost(small.size)), totalSize = 25, offset = start)
        }
        assertEquals(0, calls)
        assertEquals(25, result.size)
        assertEquals(small.map { it.ratingKey }.toSet(), result.map { it.ratingKey }.toSet())
    }

    @Test
    fun `fetchBoundedRandomSlice caps 1261 and 20000 track playlists to 100 in one random query`() = runTest {
        for (total in listOf(1_261, 20_000)) {
            val reference = (0 until 50).map(::fakeTrack)
            var calls = 0
            var totalFetched = 0
            val result = PlaylistPaginationHelper.fetchBoundedRandomSlice(
                totalSize = total,
                referenceTracks = reference,
                maxSize = WatchQueuePolicy.MAX_WATCH_QUEUE_SIZE,
                random = Random(123)
            ) { start, size, sort ->
                calls++
                assertEquals("random", sort)
                assertEquals(0, start)
                assertEquals(100, size)
                val step = total / size
                val slice = (0 until size).map { i -> fakeTrack((i * step + 7) % total) }
                totalFetched += slice.size
                TrackPage(tracks = slice, totalSize = total, offset = start)
            }
            assertEquals(1, calls)
            assertEquals(100, totalFetched)
            assertEquals(WatchQueuePolicy.MAX_WATCH_QUEUE_SIZE, result.size)
        }
    }

    @Test
    fun `fetchBoundedRandomSlice falls back to stratified disjoint slices when sort=random is ignored`() = runTest {
        for (total in listOf(1_261, 20_000)) {
            val reference = (0 until 50).map(::fakeTrack)
            val requests = Collections.synchronizedList(mutableListOf<Triple<Int, Int, String?>>())
            val totalFetched = AtomicInteger(0)
            val result = PlaylistPaginationHelper.fetchBoundedRandomSlice(
                totalSize = total,
                referenceTracks = reference,
                maxSize = WatchQueuePolicy.MAX_WATCH_QUEUE_SIZE,
                random = Random(99)
            ) { start, size, sort ->
                requests.add(Triple(start, size, sort))
                val slice = if (sort == "random") {
                    // Simulate PMS ignoring sort=random and returning items 0..99 in order.
                    (0 until size).map(::fakeTrack)
                } else {
                    totalFetched.addAndGet(size)
                    (start until (start + size).coerceAtMost(total)).map(::fakeTrack)
                }
                TrackPage(tracks = slice, totalSize = total, offset = start)
            }
            // 1 ignored random probe + 5 stratified slices of 20 = 100 tracks sampled uniformly.
            assertEquals(6, requests.size)
            assertEquals(100, totalFetched.get())
            assertEquals(WatchQueuePolicy.MAX_WATCH_QUEUE_SIZE, result.size)
            assertEquals(100, result.map { it.ratingKey }.toSet().size)
            // Confirm slices span across the entire playlist rather than just the start.
            val indices = result.map { it.ratingKey.removePrefix("t").toInt() }
            assertTrue("Expected max index in upper half of $total, got ${indices.max()}", indices.max() > total / 2)
        }
    }

    @Test
    fun `fetchBoundedSequentialTail fetches at most one page capped to 100 total`() = runTest {
        val loadedAfterStart = (10 until 50).map(::fakeTrack) // 40 tracks
        var calls = 0
        val tail = PlaylistPaginationHelper.fetchBoundedSequentialTail(
            alreadyLoadedAfterStart = loadedAfterStart,
            nextOffset = 50,
            totalHint = 20_000,
            maxSize = WatchQueuePolicy.MAX_WATCH_QUEUE_SIZE
        ) { start, size ->
            calls++
            assertEquals(50, start)
            assertEquals(60, size)
            TrackPage(tracks = (start until start + size).map(::fakeTrack), totalSize = 20_000, offset = start)
        }
        assertEquals(1, calls)
        assertEquals(60, tail.size)
        assertEquals(100, loadedAfterStart.size + tail.size)
    }

    @Test
    fun `fetchBoundedRandomSliceWithMeta runs stratified slices in parallel deduplicates and caps at 100`() = runTest {
        val total = 1_500
        val reference = (0 until 50).map(::fakeTrack)
        val inFlight = AtomicInteger(0)
        val maxConcurrent = AtomicInteger(0)
        val allStarted = CompletableDeferred<Unit>()
        val startedSlices = AtomicInteger(0)

        val result = PlaylistPaginationHelper.fetchBoundedRandomSliceWithMeta(
            totalSize = total,
            referenceTracks = reference,
            maxSize = WatchQueuePolicy.MAX_WATCH_QUEUE_SIZE,
            random = Random(42),
            sliceDispatcher = Dispatchers.IO
        ) { start, size, sort ->
            if (sort == "random") {
                TrackPage(tracks = (0 until size).map(::fakeTrack), totalSize = total, offset = 0)
            } else {
                val nowActive = inFlight.incrementAndGet()
                maxConcurrent.accumulateAndGet(nowActive, ::maxOf)
                if (startedSlices.incrementAndGet() >= 5) {
                    allStarted.complete(Unit)
                }
                allStarted.await()
                inFlight.decrementAndGet()
                // Inject intentional overlapping duplicate keys across slices to verify deduplication.
                val tracks = (0 until size).map { i ->
                    if (i < 3) fakeTrack(9999 + i) else fakeTrack((start + i) % total)
                }
                TrackPage(tracks = tracks, totalSize = total, offset = start)
            }
        }

        assertEquals(RandomSliceSource.PARALLEL_SLICES, result.source)
        assertTrue("Expected parallel execution (>=2 concurrent slices), got ${maxConcurrent.get()}", maxConcurrent.get() >= 2)
        assertEquals(result.tracks.map { it.ratingKey }.toSet().size, result.tracks.size)
        assertTrue("Expected <= 100 unique tracks, got ${result.tracks.size}", result.tracks.size <= WatchQueuePolicy.MAX_WATCH_QUEUE_SIZE)
        assertTrue(result.tracks.size >= 85)
    }
}
