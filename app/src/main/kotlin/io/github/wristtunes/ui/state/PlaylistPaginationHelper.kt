package io.github.wristtunes.ui.state

import io.github.wristtunes.data.api.TrackPage
import io.github.wristtunes.data.model.MediaTrack

/**
 * Pure pagination helpers shared by playlist browsing, full-playlist Play/Shuffle queuing,
 * and full-playlist offline Downloads.
 */
object PlaylistPaginationHelper {

    const val DEFAULT_FULL_FETCH_PAGE_SIZE = 100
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
     * Fetches all remaining pages of a playlist starting after [initial].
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
