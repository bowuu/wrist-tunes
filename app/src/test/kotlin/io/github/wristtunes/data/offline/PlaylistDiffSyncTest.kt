package io.github.wristtunes.data.offline

import io.github.wristtunes.data.model.DownloadQuality
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.model.OfflineStorageLimit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistDiffSyncTest {

    private fun track(key: String, durationMs: Long = 180_000L, sizeBytes: Long? = null) = MediaTrack(
        ratingKey = key,
        title = "Track $key",
        artist = "Artist",
        album = "Album",
        durationMs = durationMs,
        sizeBytes = sizeBytes
    )

    @Test
    fun `diff detects added removed unchanged shared tracks and duplicate remote keys`() {
        val localCollection = listOf("A", "B", "C")
        val allValidLocal = setOf("A", "B", "C", "SHARED_D")
        val remote = listOf(
            track("C"),
            track("A"),
            track("SHARED_D"),
            track("NEW_E"),
            track("NEW_E") // duplicate in playlist keeps first position
        )

        val diff = PlaylistDiffSync.compute(
            localCollectionKeys = localCollection,
            allValidLocalTrackKeys = allValidLocal,
            remoteTracks = remote
        )

        assertEquals(listOf("NEW_E"), diff.toDownload.map { it.ratingKey })
        assertEquals(listOf("B"), diff.toRemoveKeys)
        assertEquals(setOf("C", "A"), diff.unchangedKeys)
        assertEquals(listOf("SHARED_D" to 2), diff.alreadyDownloadedElsewhere.map { it.first.ratingKey to it.second })
        assertEquals(listOf("C" to 0, "A" to 1, "SHARED_D" to 2, "NEW_E" to 3), diff.orderedEntries)
        assertEquals(1, diff.addedCount)
        assertEquals(1, diff.removedCount)
        assertEquals(2, diff.unchangedCount)
        assertTrue(diff.hasChanges)
    }

    @Test
    fun `diff marks stale collection track missing from disk for re-download`() {
        val diff = PlaylistDiffSync.compute(
            localCollectionKeys = listOf("A"),
            allValidLocalTrackKeys = emptySet(),
            remoteTracks = listOf(track("A"))
        )
        assertEquals(listOf("A"), diff.toDownload.map { it.ratingKey })
        assertTrue(diff.toRemoveKeys.isEmpty())
        assertEquals(0, diff.unchangedCount)
    }

    @Test
    fun `storage guard enforces caps and warns above 15 tracks on cellular`() {
        val oneGb = OfflineStorageLimit.ONE_GB
        val cap = oneGb.limitBytes!!
        assertTrue(StorageGuard.canDownload(usedBytes = 100L, estimatedIncomingBytes = 500L, limit = oneGb))
        assertFalse(StorageGuard.canDownload(usedBytes = cap - 100L, estimatedIncomingBytes = 500L, limit = oneGb))
        assertFalse(StorageGuard.canDownload(usedBytes = cap, estimatedIncomingBytes = 1L, limit = oneGb))
        assertTrue(StorageGuard.canDownload(usedBytes = cap * 2, estimatedIncomingBytes = cap, limit = OfflineStorageLimit.UNLIMITED))

        // Bitrate estimate for 180s at 192 kbps = 4,320,000 bytes.
        assertEquals(4_320_000L, StorageGuard.estimateTrackBytes(track("1", durationMs = 180_000L), DownloadQuality.HIGH))
        // Exact size used when Original.
        assertEquals(25_000_000L, StorageGuard.estimateTrackBytes(track("1", sizeBytes = 25_000_000L), DownloadQuality.ORIGINAL))

        assertFalse(StorageGuard.shouldWarnLargeLteDownload(isCellular = false, trackCount = 100, warnEnabled = true))
        assertFalse(StorageGuard.shouldWarnLargeLteDownload(isCellular = true, trackCount = 15, warnEnabled = true))
        assertTrue(StorageGuard.shouldWarnLargeLteDownload(isCellular = true, trackCount = 16, warnEnabled = true))
        assertFalse(StorageGuard.shouldWarnLargeLteDownload(isCellular = true, trackCount = 50, warnEnabled = false))

        assertEquals(OfflineStorageLimit.FOUR_GB, OfflineStorageLimit.fromStored(null))
        assertEquals(OfflineStorageLimit.UNLIMITED, OfflineStorageLimit.fromStored("UNLIMITED"))
    }
}
