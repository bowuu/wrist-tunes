package io.github.wristtunes.data.offline

import io.github.wristtunes.data.model.DownloadQuality
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.model.OfflineStorageLimit

data class PlaylistSyncDiff(
    val toDownload: List<MediaTrack>,
    val toRemoveKeys: List<String>,
    val orderedEntries: List<Pair<String, Int>>,
    val unchangedKeys: Set<String>,
    val alreadyDownloadedElsewhere: List<Pair<MediaTrack, Int>>
) {
    val addedCount: Int get() = toDownload.size
    val removedCount: Int get() = toRemoveKeys.size
    val unchangedCount: Int get() = unchangedKeys.size
    val hasChanges: Boolean
        get() = toDownload.isNotEmpty() ||
            toRemoveKeys.isNotEmpty() ||
            alreadyDownloadedElsewhere.isNotEmpty()
}

/**
 * Pure diff engine for incremental playlist/album `"Sync Changes"` operations.
 * Diffs by `ratingKey`, downloads only newly added tracks, links already-stored shared
 * tracks without re-downloading, and marks removed keys for cross-ref removal (actual
 * file deletion is handled safely via orphan checks so shared tracks stay intact).
 */
object PlaylistDiffSync {

    fun compute(
        localCollectionKeys: Collection<String>,
        allValidLocalTrackKeys: Set<String>,
        remoteTracks: List<MediaTrack>
    ): PlaylistSyncDiff {
        val localSet = localCollectionKeys.toSet()
        val seenRemote = LinkedHashSet<String>()
        val orderedEntries = ArrayList<Pair<String, Int>>(remoteTracks.size)
        val toDownload = ArrayList<MediaTrack>()
        val unchanged = LinkedHashSet<String>()
        val linkExisting = ArrayList<Pair<MediaTrack, Int>>()

        remoteTracks.forEachIndexed { index, track ->
            val key = track.ratingKey
            if (key.isBlank() || !seenRemote.add(key)) return@forEachIndexed
            val pos = orderedEntries.size
            orderedEntries.add(key to pos)

            val existsLocally = key in allValidLocalTrackKeys
            when {
                key in localSet && existsLocally -> unchanged.add(key)
                existsLocally -> linkExisting.add(track to pos)
                else -> toDownload.add(track)
            }
        }

        val toRemove = localSet.filter { it !in seenRemote }
        return PlaylistSyncDiff(
            toDownload = toDownload,
            toRemoveKeys = toRemove,
            orderedEntries = orderedEntries,
            unchangedKeys = unchanged,
            alreadyDownloadedElsewhere = linkExisting
        )
    }
}

/**
 * Pure offline storage cap and cellular bulk-download guardrails.
 */
object StorageGuard {
    const val LTE_LARGE_DOWNLOAD_THRESHOLD = 15
    private const val FALLBACK_TRACK_BYTES = 4L * 1024L * 1024L
    private const val MIN_ESTIMATE_BYTES = 128L * 1024L

    fun estimateTrackBytes(track: MediaTrack, quality: DownloadQuality): Long {
        if (quality == DownloadQuality.ORIGINAL) {
            val exact = track.sizeBytes
            if (exact != null && exact > 0L) return exact
        }
        val bitrateKbps = quality.maxBitrateKbps ?: track.bitrateKbps
        if (track.durationMs > 0L && bitrateKbps != null && bitrateKbps > 0) {
            val bytes = (track.durationMs.toDouble() / 1000.0 * bitrateKbps * 1000.0 / 8.0).toLong()
            return bytes.coerceAtLeast(MIN_ESTIMATE_BYTES)
        }
        return FALLBACK_TRACK_BYTES
    }

    fun estimateCollectionBytes(tracks: List<MediaTrack>, quality: DownloadQuality): Long =
        tracks.sumOf { estimateTrackBytes(it, quality) }

    fun canDownload(
        usedBytes: Long,
        estimatedIncomingBytes: Long,
        limit: OfflineStorageLimit
    ): Boolean {
        val cap = limit.limitBytes ?: return true
        if (usedBytes >= cap) return false
        return (usedBytes + estimatedIncomingBytes.coerceAtLeast(0L)) <= cap
    }

    fun shouldWarnLargeLteDownload(
        isCellular: Boolean,
        trackCount: Int,
        warnEnabled: Boolean
    ): Boolean = warnEnabled && isCellular && trackCount > LTE_LARGE_DOWNLOAD_THRESHOLD

    /**
     * Blocks offline downloads on cellular connections when Wi-Fi-only protection is enabled.
     * Bluetooth-tethered proxy connections (`isCellular == false`) and Wi-Fi remain allowed.
     */
    fun isBlockedByWifiOnly(
        isCellular: Boolean,
        isWifi: Boolean,
        wifiOnlyEnabled: Boolean
    ): Boolean = wifiOnlyEnabled && isCellular && !isWifi
}
