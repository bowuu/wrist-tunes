package io.github.wristtunes.data.offline

import android.content.Context
import android.os.StatFs
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.playback.SavedPlaybackSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

data class StorageStats(
    val usedByDownloadsBytes: Long,
    val availableDeviceBytes: Long
)

/**
 * Generates collision-free filenames constrained strictly inside the target offline directory
 * so untrusted server keys can never traverse parent directories.
 */
object OfflineFilePaths {
    private val SAFE_STEM_REGEX = Regex("^[A-Za-z0-9_-]{1,80}$")
    private val SAFE_EXT_REGEX = Regex("[^a-z0-9]")

    fun sanitizeExtension(container: String?, fallback: String = "mp3"): String =
        container?.lowercase()?.replace(SAFE_EXT_REGEX, "")?.takeIf { it.isNotBlank() } ?: fallback

    fun safeStem(rawKey: String): String {
        val trimmed = rawKey.trim()
        if (SAFE_STEM_REGEX.matches(trimmed)) return trimmed
        val digest = MessageDigest.getInstance("SHA-256").digest(trimmed.toByteArray(Charsets.UTF_8))
        return "k_" + digest.take(16).joinToString("") { "%02x".format(it) }
    }

    fun resolveContainedFile(dir: File, rawKey: String, extension: String): File {
        val cleanExt = sanitizeExtension(extension)
        val candidate = File(dir, "${safeStem(rawKey)}.$cleanExt")
        val rootPath = dir.canonicalFile.path + File.separator
        val candidatePath = candidate.canonicalFile.path
        require(candidatePath.startsWith(rootPath)) {
            "Resolved offline path escaped target directory."
        }
        return candidate
    }
}

class OfflineRepository(
    private val context: Context,
    private val dao: OfflineDao
) {
    val musicDir: File by lazy {
        File(context.filesDir, "offline_music").apply { mkdirs() }
    }

    val artDir: File by lazy {
        File(context.filesDir, "offline_art").apply { mkdirs() }
    }

    val resolver: OfflineTrackResolver = OfflineTrackResolver(
        lookup = OfflineTrackLookup { ratingKey ->
            dao.getTrack(ratingKey)?.let {
                LocalTrackRecord(it.localFilePath, it.localThumbPath, it.gainDb)
            }
        }
    )

    val collectionsFlow: Flow<List<OfflineCollectionEntity>> = dao.observeAllCollections()

    val downloadedTracksFlow: Flow<List<MediaTrack>> = dao.observeAllTracks().map { list ->
        list.map { it.toMediaTrack() }
    }

    val downloadedKeysFlow: Flow<Set<String>> = dao.observeDownloadedTrackKeys().map { it.toSet() }

    val usedBytesFlow: Flow<Long> = dao.observeTotalBytesUsed()

    fun observeTracksForCollection(collectionKey: String): Flow<List<MediaTrack>> =
        dao.observeTracksForCollection(collectionKey).map { list ->
            list.map { it.toMediaTrack() }
        }

    suspend fun getTracksForCollection(collectionKey: String): List<MediaTrack> =
        dao.getTracksForCollection(collectionKey).map { it.toMediaTrack() }

    suspend fun getAllOfflineTracks(): List<MediaTrack> =
        dao.getAllTracks().map { it.toMediaTrack() }

    suspend fun getDownloadedPlaylistKeys(): Set<String> =
        dao.getDownloadedPlaylistCollectionKeys()
            .map { it.removePrefix("playlist:") }
            .filter { it.isNotBlank() }
            .toSet()

    suspend fun getTrack(ratingKey: String): OfflineTrackEntity? =
        dao.getTrack(ratingKey)

    suspend fun getLocalTrackRecords(ratingKeys: Collection<String>): Map<String, LocalTrackRecord> {
        if (ratingKeys.isEmpty()) return emptyMap()
        val unique = ratingKeys.distinct()
        val result = HashMap<String, LocalTrackRecord>(unique.size)
        unique.chunked(SQL_IN_CLAUSE_CHUNK_SIZE).forEach { chunk ->
            dao.getTracksByKeys(chunk).forEach { entity ->
                result[entity.ratingKey] = LocalTrackRecord(
                    localFilePath = entity.localFilePath,
                    localThumbPath = entity.localThumbPath,
                    gainDb = entity.gainDb
                )
            }
        }
        return result
    }

    suspend fun readAvailableBytes(): Long = withContext(Dispatchers.IO) {
        runCatching {
            StatFs(context.filesDir.absolutePath).availableBytes
        }.getOrDefault(0L)
    }

    suspend fun saveDownloadedTrack(
        entity: OfflineTrackEntity,
        collection: OfflineCollectionEntity?,
        position: Int
    ) {
        dao.saveTrackAndSyncCollection(entity, collection, position)
    }

    suspend fun upsertCollection(collection: OfflineCollectionEntity) {
        dao.upsertCollection(collection)
    }

    suspend fun deleteCollectionAndOrphans(collectionKey: String) = withContext(Dispatchers.IO) {
        val collectionThumb = dao.getCollection(collectionKey)?.localThumbPath
        dao.deleteCollection(collectionKey)
        cleanupOrphanFiles()
        collectionThumb?.let { deleteThumbIfUnreferenced(it) }
    }

    suspend fun deleteSingleTrack(ratingKey: String) = withContext(Dispatchers.IO) {
        val track = dao.getTrack(ratingKey)
        val parentCollections = dao.getCollectionKeysForTrack(ratingKey)
        val candidateThumbs = mutableSetOf<String>()
        track?.localThumbPath?.let(candidateThumbs::add)

        dao.deleteTrack(ratingKey)
        val singleTrackKey = OfflineCollectionEntity.trackKey(ratingKey)
        dao.getCollection(singleTrackKey)?.localThumbPath?.let(candidateThumbs::add)
        dao.deleteCollection(singleTrackKey)

        parentCollections.filterNot { it == singleTrackKey }.forEach { colKey ->
            val remaining = dao.countTracksInCollection(colKey)
            if (remaining <= 0) {
                dao.getCollection(colKey)?.localThumbPath?.let(candidateThumbs::add)
                dao.deleteCollection(colKey)
            } else {
                dao.updateCollectionTrackCount(colKey, remaining)
            }
        }

        if (track != null) {
            deleteQuietly(track.localFilePath)
        }
        cleanupOrphanFiles()
        candidateThumbs.forEach { deleteThumbIfUnreferenced(it) }
    }

    suspend fun savePlaybackSnapshot(snapshot: SavedPlaybackSnapshot) = withContext(Dispatchers.IO) {
        val entities = snapshot.items.mapIndexed { index, track ->
            SavedQueueItemEntity.fromMediaTrack(index, track)
        }
        val stateEntity = SavedPlaybackStateEntity(
            id = SavedPlaybackStateEntity.SINGLETON_ID,
            currentIndex = snapshot.currentIndex.coerceAtLeast(0),
            positionMs = snapshot.positionMs.coerceAtLeast(0L),
            shuffleMode = snapshot.shuffleMode,
            repeatMode = snapshot.repeatMode,
            offlineOnly = snapshot.offlineOnly,
            updatedAtEpochMs = System.currentTimeMillis()
        )
        dao.savePlaybackSnapshot(entities, stateEntity)
    }

    suspend fun updateSavedPlaybackState(
        currentIndex: Int,
        positionMs: Long,
        shuffleMode: Boolean,
        repeatMode: Int,
        offlineOnly: Boolean
    ) = withContext(Dispatchers.IO) {
        dao.upsertSavedPlaybackState(
            SavedPlaybackStateEntity(
                id = SavedPlaybackStateEntity.SINGLETON_ID,
                currentIndex = currentIndex.coerceAtLeast(0),
                positionMs = positionMs.coerceAtLeast(0L),
                shuffleMode = shuffleMode,
                repeatMode = repeatMode,
                offlineOnly = offlineOnly,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun loadPlaybackSnapshot(): SavedPlaybackSnapshot? = withContext(Dispatchers.IO) {
        val state = dao.getSavedPlaybackState() ?: return@withContext null
        val items = dao.getSavedQueueItems().map { it.toMediaTrack() }
        if (items.isEmpty()) return@withContext null
        SavedPlaybackSnapshot(
            items = items,
            currentIndex = state.currentIndex,
            positionMs = state.positionMs,
            shuffleMode = state.shuffleMode,
            repeatMode = state.repeatMode,
            offlineOnly = state.offlineOnly
        )
    }

    suspend fun updateTrackUserRating(ratingKey: String, rating: Float?) = withContext(Dispatchers.IO) {
        dao.updateTrackUserRating(ratingKey, rating)
    }

    val pendingScrobbleCountFlow: Flow<Int> = dao.observePendingScrobbleCount()
    val pendingRatingCountFlow: Flow<Int> = dao.observePendingRatingCount()

    suspend fun enqueuePendingScrobble(ratingKey: String, playedAtEpochMs: Long, dedupWindowMs: Long = SCROBBLE_DEDUP_WINDOW_MS) =
        withContext(Dispatchers.IO) {
            dao.enqueuePendingScrobbleDeduped(ratingKey, playedAtEpochMs, dedupWindowMs)
        }

    suspend fun getPendingScrobbles(): List<PendingScrobbleEntity> = withContext(Dispatchers.IO) {
        dao.getPendingScrobbles()
    }

    suspend fun deletePendingScrobble(id: Long) = withContext(Dispatchers.IO) {
        dao.deletePendingScrobble(id)
    }

    suspend fun upsertPendingRating(ratingKey: String, rating: Float, updatedAtEpochMs: Long = System.currentTimeMillis()) =
        withContext(Dispatchers.IO) {
            dao.upsertPendingRating(
                PendingRatingEntity(
                    ratingKey = ratingKey,
                    rating = rating,
                    updatedAtEpochMs = updatedAtEpochMs
                )
            )
        }

    suspend fun getPendingRatings(): List<PendingRatingEntity> = withContext(Dispatchers.IO) {
        dao.getPendingRatings()
    }

    suspend fun deletePendingRatingIfUnchanged(ratingKey: String, expectedTimestamp: Long) =
        withContext(Dispatchers.IO) {
            dao.deletePendingRatingIfUnchanged(ratingKey, expectedTimestamp)
        }

    val recentPlayedFlow: Flow<List<MediaTrack>> = dao.observeRecentPlayedTracks().map { list ->
        list.map { it.toMediaTrack() }
    }

    suspend fun getRecentPlayedTracks(limit: Int = 50): List<MediaTrack> = withContext(Dispatchers.IO) {
        dao.getRecentPlayedTracks(limit).map { it.toMediaTrack() }
    }

    suspend fun recordRecentPlayed(track: MediaTrack, playedAtEpochMs: Long = System.currentTimeMillis()) =
        withContext(Dispatchers.IO) {
            if (track.ratingKey.isBlank()) return@withContext
            dao.recordRecentPlayed(
                entity = RecentPlayedTrackEntity.fromMediaTrack(track, playedAtEpochMs),
                keepCount = MAX_RECENT_PLAYED_HISTORY
            )
        }

    suspend fun syncCollectionCrossRefsAndPrune(
        collectionKey: String,
        collectionType: String,
        newTitle: String,
        newSubtitle: String,
        orderedKeys: List<Pair<String, Int>>,
        toRemoveKeys: List<String>
    ) = withContext(Dispatchers.IO) {
        val crossRefs = orderedKeys.map { (ratingKey, pos) ->
            OfflineCollectionTrackCrossRef(
                collectionKey = collectionKey,
                ratingKey = ratingKey,
                position = pos
            )
        }
        dao.syncCollectionCrossRefsAtomically(
            collectionKey = collectionKey,
            collectionType = collectionType,
            newTitle = newTitle,
            newSubtitle = newSubtitle,
            crossRefs = crossRefs,
            toRemoveKeys = toRemoveKeys,
            chunkSize = SQL_IN_CLAUSE_CHUNK_SIZE
        )
        cleanupOrphanFiles()
    }

    suspend fun cleanupStalePartFiles() = withContext(Dispatchers.IO) {
        runCatching {
            musicDir.listFiles()?.forEach { file ->
                if (file.isFile && file.name.endsWith(".part")) file.delete()
            }
            artDir.listFiles()?.forEach { file ->
                if (file.isFile && file.name.endsWith(".part")) file.delete()
            }
        }
    }

    suspend fun deleteAllDownloads() = withContext(Dispatchers.IO) {
        dao.deleteAllCollections()
        dao.deleteAllTracks()
        musicDir.listFiles()?.forEach { it.delete() }
        artDir.listFiles()?.forEach { it.delete() }
    }

    private suspend fun cleanupOrphanFiles() {
        val orphans = dao.getOrphanTracks()
        val candidateThumbs = mutableSetOf<String>()
        orphans.forEach { entity ->
            dao.deleteTrack(entity.ratingKey)
            deleteQuietly(entity.localFilePath)
            entity.localThumbPath?.let(candidateThumbs::add)
        }
        candidateThumbs.forEach { deleteThumbIfUnreferenced(it) }
    }

    private suspend fun deleteThumbIfUnreferenced(thumbPath: String) {
        val trackRefs = dao.countTracksUsingThumb(thumbPath)
        val collectionRefs = dao.countCollectionsUsingThumb(thumbPath)
        if (trackRefs == 0 && collectionRefs == 0) {
            deleteQuietly(thumbPath)
        }
    }

    private fun deleteQuietly(path: String) {
        try {
            File(path).delete()
        } catch (_: Exception) {
            // Ignore filesystem deletion failure during best-effort cleanup.
        }
    }

    companion object {
        private const val SQL_IN_CLAUSE_CHUNK_SIZE = 500
        private const val MAX_RECENT_PLAYED_HISTORY = 50
        const val SCROBBLE_DEDUP_WINDOW_MS = 60_000L
    }
}
