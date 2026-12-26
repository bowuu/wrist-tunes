package io.github.wristtunes.playback

import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.model.StreamQuality
import io.github.wristtunes.data.offline.OfflineTrackResolver
import io.github.wristtunes.data.offline.ResolvedPlaybackSource

data class SavedPlaybackSnapshot(
    val items: List<MediaTrack>,
    val currentIndex: Int,
    val positionMs: Long,
    val shuffleMode: Boolean,
    val repeatMode: Int,
    val offlineOnly: Boolean
)

data class ResumptionPlan(
    val resolvedItems: List<Pair<MediaTrack, ResolvedPlaybackSource>>,
    val startIndex: Int,
    val positionMs: Long,
    val shuffleMode: Boolean,
    val repeatMode: Int,
    val offlineOnly: Boolean
)

/**
 * Pure planner that reconstructs a playable queue and clamped timestamp on cold-boot
 * Bluetooth earbud resumption (`onPlaybackResumption`), preferring local `file://` URIs
 * immediately with zero network requests and falling back to offline tracks when needed.
 */
object PlaybackResumptionPlanner {

    suspend fun buildPlan(
        snapshot: SavedPlaybackSnapshot?,
        fallbackOfflineTracks: List<MediaTrack>,
        resolver: OfflineTrackResolver,
        baseUrl: String,
        streamQuality: StreamQuality,
        clientIdentifier: String
    ): ResumptionPlan? {
        if (snapshot != null && snapshot.items.isNotEmpty()) {
            val resolved = ArrayList<Pair<MediaTrack, ResolvedPlaybackSource>>(snapshot.items.size)
            val targetIndex = snapshot.currentIndex.coerceIn(0, snapshot.items.lastIndex)
            var mappedStartIndex: Int? = null
            var exactStartPreserved = false

            snapshot.items.forEachIndexed { idx, track ->
                val source = resolver.resolve(
                    track = track,
                    offlineOnly = snapshot.offlineOnly,
                    baseUrl = baseUrl,
                    streamQuality = streamQuality,
                    clientIdentifier = clientIdentifier
                )
                if (source !is ResolvedPlaybackSource.UnavailableOffline) {
                    if (idx == targetIndex) {
                        mappedStartIndex = resolved.size
                        exactStartPreserved = true
                    } else if (mappedStartIndex == null && idx > targetIndex) {
                        mappedStartIndex = resolved.size
                    }
                    resolved.add(track to source)
                }
            }

            if (resolved.isNotEmpty()) {
                val safeStart = (mappedStartIndex ?: 0).coerceIn(0, resolved.lastIndex)
                val startTrackDuration = resolved[safeStart].first.durationMs
                val clampedPosition = if (exactStartPreserved) {
                    clampResumePosition(snapshot.positionMs, startTrackDuration)
                } else {
                    0L
                }
                return ResumptionPlan(
                    resolvedItems = resolved,
                    startIndex = safeStart,
                    positionMs = clampedPosition,
                    shuffleMode = snapshot.shuffleMode,
                    repeatMode = snapshot.repeatMode,
                    offlineOnly = snapshot.offlineOnly
                )
            }
        }

        if (fallbackOfflineTracks.isEmpty()) return null
        val offlineResolved = ArrayList<Pair<MediaTrack, ResolvedPlaybackSource>>(fallbackOfflineTracks.size)
        for (track in fallbackOfflineTracks) {
            val source = resolver.resolve(
                track = track,
                offlineOnly = true,
                baseUrl = "",
                streamQuality = streamQuality,
                clientIdentifier = clientIdentifier
            )
            if (source is ResolvedPlaybackSource.LocalFile) {
                offlineResolved.add(track to source)
            }
        }
        if (offlineResolved.isEmpty()) return null
        return ResumptionPlan(
            resolvedItems = offlineResolved,
            startIndex = 0,
            positionMs = 0L,
            shuffleMode = false,
            repeatMode = 0,
            offlineOnly = true
        )
    }

    fun clampResumePosition(positionMs: Long, durationMs: Long): Long {
        if (positionMs <= 0L) return 0L
        if (durationMs <= 0L) return positionMs
        // Avoid resuming into the very last millisecond of an ended track.
        return if (positionMs >= durationMs) 0L else positionMs
    }
}
