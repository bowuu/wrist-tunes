package io.github.wristtunes.data.offline

import android.content.Context
import android.os.StatFs
import io.github.wristtunes.data.model.MediaTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

data class StorageStats(
    val usedByDownloadsBytes: Long,
    val availableDeviceBytes: Long
)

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
                LocalTrackRecord(it.localFilePath, it.localThumbPath)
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

    suspend fun getTrack(ratingKey: String): OfflineTrackEntity? =
        dao.getTrack(ratingKey)

    fun readAvailableBytes(): Long = runCatching {
        StatFs(context.filesDir.absolutePath).availableBytes
    }.getOrDefault(0L)

    suspend fun saveDownloadedTrack(
        entity: OfflineTrackEntity,
        collectionKey: String?,
        position: Int
    ) {
        dao.upsertTrack(entity)
        if (!collectionKey.isNullOrBlank()) {
            dao.upsertCollectionTrack(
                OfflineCollectionTrackCrossRef(
                    collectionKey = collectionKey,
                    ratingKey = entity.ratingKey,
                    position = position
                )
            )
        }
    }

    suspend fun upsertCollection(collection: OfflineCollectionEntity) {
        dao.upsertCollection(collection)
    }

    suspend fun deleteCollectionAndOrphans(collectionKey: String) = withContext(Dispatchers.IO) {
        dao.deleteCollection(collectionKey)
        cleanupOrphanFiles()
    }

    suspend fun deleteSingleTrack(ratingKey: String) = withContext(Dispatchers.IO) {
        val track = dao.getTrack(ratingKey)
        dao.deleteTrack(ratingKey)
        dao.deleteCollection(OfflineCollectionEntity.trackKey(ratingKey))
        if (track != null) {
            deleteQuietly(track.localFilePath)
            track.localThumbPath?.let(::deleteQuietly)
        }
        cleanupOrphanFiles()
    }

    suspend fun deleteAllDownloads() = withContext(Dispatchers.IO) {
        dao.deleteAllCollections()
        dao.deleteAllTracks()
        musicDir.listFiles()?.forEach { it.delete() }
        artDir.listFiles()?.forEach { it.delete() }
    }

    private suspend fun cleanupOrphanFiles() {
        val orphans = dao.getOrphanTracks()
        orphans.forEach { entity ->
            dao.deleteTrack(entity.ratingKey)
            deleteQuietly(entity.localFilePath)
            entity.localThumbPath?.let(::deleteQuietly)
        }
    }

    private fun deleteQuietly(path: String) {
        runCatching { File(path).delete() }
    }
}
