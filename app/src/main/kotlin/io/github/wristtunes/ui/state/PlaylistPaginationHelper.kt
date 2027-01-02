package io.github.wristtunes.ui.state

import io.github.wristtunes.data.api.TrackPage
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.playback.WatchQueuePolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.random.Random

enum class RandomSliceSource(val label: String) {
    LOCAL("local"),
    SERVER_RANDOM("server random"),
    PARALLEL_SLICES("parallel slices"),
    FALLBACK("fallback")
}

data class RandomSliceResult(
    val tracks: List<MediaTrack>,
    val source: RandomSliceSource
)

/**
 * Pure pagination helpers shared by playlist browsing, bounded watch-safe Play/Shuffle queuing,
 * and full-playlist offline Downloads.
 */
object PlaylistPaginationHelper {

    private inline fun <T> runCatchingCancellable(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (t: Throwable) {
        Result.failure(t)
    }

    const val DEFAULT_FULL_FETCH_PAGE_SIZE = 100
    const val RANDOM_SLICE_SIZE = 20
    const val RANDOM_SLICE_COUNT = 5
    private const val SORT_CHECK_PREFIX = 10
    private const val MAX_PAGES = 300

    /**
     * Detects when a server ignores `X-Plex-Container-Start` and repeats tracks from index 0
     * instead of advancing through the playlist.
     */
    fun isServerIgnoringOffset(
        accumulated: List<MediaTrack>,
        pageTracks: List<MediaTrack>,
        requestedStart: Int
    ): Boolean {
        if (requestedStart <= 0 || accumulated.isEmpty() || pageTracks.isEmpty()) {
            return false
        }
        return if (pageTracks.size >= accumulated.size) {
            accumulated.indices.all { i -> pageTracks[i].ratingKey == accumulated[i].ratingKey }
        } else {
            pageTracks.size >= minOf(accumulated.size, 10) &&
                pageTracks.indices.all { i -> pageTracks[i].ratingKey == accumulated[i].ratingKey }
        }
    }

    /**
     * Detects when a server ignores `sort=random` on `/playlists/{id}/items` by comparing the
     * leading track keys against the unshuffled first page.
     */
    fun isServerIgnoringSort(
        referenceKeys: List<String>,
        sortedPage: List<MediaTrack>
    ): Boolean {
        val compareCount = minOf(SORT_CHECK_PREFIX, referenceKeys.size, sortedPage.size)
        if (compareCount < 2) return false
        return (0 until compareCount).all { i -> sortedPage[i].ratingKey == referenceKeys[i] }
    }

    /**
     * Computes disjoint stratified `(start, size)` windows across `[0, totalSize)` whose sizes
     * sum strictly to at most [maxSize] so large playlists (1,261 or 20,000+ tracks) yield a
     * uniform random sample without downloading the whole playlist.
     */
    fun computeStratifiedRandomOffsets(
        totalSize: Int,
        maxSize: Int = WatchQueuePolicy.MAX_WATCH_QUEUE_SIZE,
        sliceSize: Int = RANDOM_SLICE_SIZE,
        random: Random = Random.Default
    ): List<Pair<Int, Int>> {
        val safeMax = maxSize.coerceAtLeast(1)
        if (totalSize <= 0) return emptyList()
        if (totalSize <= safeMax) return listOf(0 to totalSize)

        val safeSlice = sliceSize.coerceIn(1, safeMax)
        val targetSlices = ((safeMax + safeSlice - 1) / safeSlice).coerceIn(1, RANDOM_SLICE_COUNT)
        val actualSlices = minOf(targetSlices, totalSize / safeSlice).coerceAtLeast(1)
        val bucketWidth = totalSize / actualSlices
        val offsets = ArrayList<Pair<Int, Int>>(actualSlices)
        var remaining = safeMax

        for (bucket in 0 until actualSlices) {
            if (remaining <= 0) break
            val take = minOf(safeSlice, remaining)
            val bucketStart = bucket * bucketWidth
            val bucketEndExclusive = if (bucket == actualSlices - 1) totalSize else (bucket + 1) * bucketWidth
            val maxStart = (bucketEndExclusive - take).coerceAtLeast(bucketStart)
            val start = if (maxStart > bucketStart) {
                random.nextInt(bucketStart, maxStart + 1)
            } else {
                bucketStart
            }
            offsets.add(start to take)
            remaining -= take
        }
        return offsets
    }

    /**
     * Builds a truly randomized, watch-safe playlist slice capped at [maxSize] tracks WITHOUT
     * ever fetching all pages of a 1,261- or 20,000-track playlist:
     * - If `totalSize <= maxSize`, keeps all tracks intact and shuffles them (skipping network if
     *   already loaded in [referenceTracks]).
     * - Otherwise tries one `sort=random` request of size [maxSize]; if the server ignores
     *   `sort=random`, falls back to parallel stratified disjoint random page slices totaling
     *   at most [maxSize] with deduplication by `ratingKey`.
     */
    suspend fun fetchBoundedRandomSlice(
        totalSize: Int?,
        referenceTracks: List<MediaTrack>,
        maxSize: Int = WatchQueuePolicy.MAX_WATCH_QUEUE_SIZE,
        random: Random = Random.Default,
        sliceDispatcher: CoroutineDispatcher = Dispatchers.IO,
        fetchPage: suspend (start: Int, size: Int, sort: String?) -> TrackPage
    ): List<MediaTrack> = fetchBoundedRandomSliceWithMeta(
        totalSize = totalSize,
        referenceTracks = referenceTracks,
        maxSize = maxSize,
        random = random,
        sliceDispatcher = sliceDispatcher,
        fetchPage = fetchPage
    ).tracks

    suspend fun fetchBoundedRandomSliceWithMeta(
        totalSize: Int?,
        referenceTracks: List<MediaTrack>,
        maxSize: Int = WatchQueuePolicy.MAX_WATCH_QUEUE_SIZE,
        random: Random = Random.Default,
        sliceDispatcher: CoroutineDispatcher = Dispatchers.IO,
        fetchPage: suspend (start: Int, size: Int, sort: String?) -> TrackPage
    ): RandomSliceResult {
        val safeMax = maxSize.coerceAtLeast(1)
        if (totalSize != null && totalSize <= safeMax) {
            val complete = if (referenceTracks.size >= totalSize) {
                referenceTracks
            } else {
                fetchPage(0, totalSize, null).tracks.ifEmpty { referenceTracks }
            }
            return RandomSliceResult(
                tracks = complete.distinctBy { it.ratingKey }.take(safeMax).shuffled(random),
                source = RandomSliceSource.LOCAL
            )
        }

        val sortedPage = runCatchingCancellable { fetchPage(0, safeMax, "random") }.getOrNull()
        val referenceKeys = referenceTracks.map { it.ratingKey }
        val sortedUsable = sortedPage != null &&
            sortedPage.tracks.isNotEmpty() &&
            !isServerIgnoringSort(referenceKeys, sortedPage.tracks)
        if (sortedUsable) {
            return RandomSliceResult(
                tracks = sortedPage.tracks.distinctBy { it.ratingKey }.take(safeMax).shuffled(random),
                source = RandomSliceSource.SERVER_RANDOM
            )
        }

        val effectiveTotal = sortedPage?.totalSize ?: totalSize
        if (effectiveTotal != null && effectiveTotal > safeMax) {
            val windows = computeStratifiedRandomOffsets(
                totalSize = effectiveTotal,
                maxSize = safeMax,
                random = random
            )
            val pages = coroutineScope {
                windows.map { (start, size) ->
                    async(sliceDispatcher) {
                        runCatchingCancellable { fetchPage(start, size, null) }.getOrNull()
                    }
                }.awaitAll()
            }
            val seen = HashSet<String>(safeMax * 2)
            val sampled = ArrayList<MediaTrack>(safeMax)
            for (page in pages) {
                if (page == null || page.tracks.isEmpty()) continue
                for (track in page.tracks) {
                    if (sampled.size >= safeMax) break
                    if (seen.add(track.ratingKey)) {
                        sampled.add(track)
                    }
                }
                if (sampled.size >= safeMax) break
            }
            if (sampled.isNotEmpty()) {
                return RandomSliceResult(
                    tracks = sampled.shuffled(random),
                    source = RandomSliceSource.PARALLEL_SLICES
                )
            }
        }

        val fallback = sortedPage?.tracks?.takeIf { it.isNotEmpty() } ?: referenceTracks
        return RandomSliceResult(
            tracks = WatchQueuePolicy.capShuffledSample(fallback.distinctBy { it.ratingKey }, safeMax, random),
            source = RandomSliceSource.FALLBACK
        )
    }

    /**
     * Fetches at most ONE bounded tail page so a sequential play window starting at a tapped
     * track tops up cleanly to [maxSize] without looping over the rest of a huge playlist.
     */
    suspend fun fetchBoundedSequentialTail(
        alreadyLoadedAfterStart: List<MediaTrack>,
        nextOffset: Int,
        totalHint: Int?,
        maxSize: Int = WatchQueuePolicy.MAX_WATCH_QUEUE_SIZE,
        fetchPage: suspend (start: Int, size: Int) -> TrackPage
    ): List<MediaTrack> {
        val remainingNeeded = (maxSize.coerceAtLeast(1) - alreadyLoadedAfterStart.size).coerceAtLeast(0)
        if (remainingNeeded <= 0) return emptyList()
        if (totalHint != null && nextOffset >= totalHint) return emptyList()
        val page = runCatchingCancellable { fetchPage(nextOffset, remainingNeeded) }.getOrNull() ?: return emptyList()
        if (page.tracks.isEmpty()) return emptyList()
        return page.tracks.take(remainingNeeded)
    }

    /**
     * Fetches all remaining pages of a playlist starting after [initial] (for explicit offline
     * downloads and diff-sync only — never used for playback/shuffle queuing).
     * Preserves legitimate duplicate track entries while protecting against empty pages,
     * servers that ignore pagination offsets, and runaway loops.
     */
    suspend fun collectAllPages(
        initial: List<MediaTrack>,
        totalHint: Int? = null,
        pageSize: Int = DEFAULT_FULL_FETCH_PAGE_SIZE,
        maxPages: Int = MAX_PAGES,
        fetchPage: suspend (start: Int, size: Int) -> TrackPage
    ): List<MediaTrack> {
        val acc = initial.toMutableList()
        var knownTotal = totalHint
        var pagesFetched = 0
        while (pagesFetched < maxPages) {
            if (knownTotal != null && acc.size >= knownTotal) break
            val start = acc.size
            val page = fetchPage(start, pageSize)
            pagesFetched++
            if (page.tracks.isEmpty()) break
            if (isServerIgnoringOffset(acc, page.tracks, start)) break
            acc.addAll(page.tracks)
            knownTotal = page.totalSize ?: knownTotal
            if (knownTotal != null && acc.size >= knownTotal) break
            if (page.tracks.size < pageSize) break
        }
        return acc
    }

    /**
     * Returns all tracks outside the already-queued initial window `[windowStart, windowStart + windowCount)`,
     * preserving duplicate playlist entries that appear elsewhere in the playlist.
     */
    fun remainingTracksOutsideWindow(
        allTracks: List<MediaTrack>,
        windowStart: Int,
        windowCount: Int
    ): List<MediaTrack> {
        if (allTracks.isEmpty() || windowCount <= 0) return allTracks
        val clampedStart = windowStart.coerceIn(0, allTracks.size)
        val clampedEnd = (clampedStart + windowCount).coerceIn(clampedStart, allTracks.size)
        if (clampedStart == 0 && clampedEnd == allTracks.size) return emptyList()
        return buildList(allTracks.size - (clampedEnd - clampedStart)) {
            if (clampedStart > 0) {
                addAll(allTracks.subList(0, clampedStart))
            }
            if (clampedEnd < allTracks.size) {
                addAll(allTracks.subList(clampedEnd, allTracks.size))
            }
        }
    }
}
