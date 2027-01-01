package io.github.wristtunes.ui.state

import io.github.wristtunes.data.api.MediaServerApi
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.offline.DownloadController
import io.github.wristtunes.data.offline.OfflineRepository
import io.github.wristtunes.data.offline.PlaylistDiffSync
import io.github.wristtunes.data.offline.StorageGuard
import io.github.wristtunes.data.repository.ServerAuthRepository
import io.github.wristtunes.data.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal class OfflineDownloadCoordinator(
    private val scope: CoroutineScope,
    private val ensureInitialized: suspend () -> Unit,
    private val api: MediaServerApi,
    private val authRepository: ServerAuthRepository,
    private val settingsRepository: SettingsRepository,
    private val offlineRepository: OfflineRepository,
    private val downloadController: DownloadController,
    private val isOnWifi: () -> Boolean,
    private val isOnCellular: () -> Boolean,
    private val onPromptLteDownload: (PendingLteDownload) -> Unit,
    private val onToast: (String) -> Unit
) {
    private val autoSyncedCollectionKeys = mutableSetOf<String>()

    fun isAutoSynced(collectionKey: String): Boolean = collectionKey in autoSyncedCollectionKeys

    fun markAutoSynced(collectionKey: String) {
        autoSyncedCollectionKeys.add(collectionKey)
    }

    fun clearAutoSynced() {
        autoSyncedCollectionKeys.clear()
    }

    fun runWithDownloadGuardrails(
        tracksToDownload: List<MediaTrack>,
        bypassLtePrompt: Boolean = false,
        onAllowed: () -> Unit
    ) {
        if (tracksToDownload.isEmpty()) return
        scope.launch {
            ensureInitialized()
            val currentSettings = settingsRepository.settingsFlow.first()
            val onWifi = isOnWifi()
            val onCellular = isOnCellular()
            if (StorageGuard.isBlockedByWifiOnly(
                    isCellular = onCellular,
                    isWifi = onWifi,
                    wifiOnlyEnabled = currentSettings.downloadOnWifiOnly
                )
            ) {
                onToast("Wi-Fi only enabled. Connect to Wi-Fi or turn off in Settings.")
                return@launch
            }
            val usedBytes = offlineRepository.usedBytesFlow.first()
            val incomingEstimate = StorageGuard.estimateCollectionBytes(
                tracks = tracksToDownload,
                quality = currentSettings.downloadQuality
            )
            if (!StorageGuard.canDownload(usedBytes, incomingEstimate, currentSettings.offlineStorageLimit)) {
                onToast("Storage limit reached (${currentSettings.offlineStorageLimit.shortLabel})")
                return@launch
            }
            if (!bypassLtePrompt && StorageGuard.shouldWarnLargeLteDownload(
                    isCellular = onCellular,
                    trackCount = tracksToDownload.size,
                    warnEnabled = currentSettings.warnLargeLteDownloads
                )
            ) {
                onPromptLteDownload(
                    PendingLteDownload(
                        trackCount = tracksToDownload.size,
                        action = onAllowed
                    )
                )
                return@launch
            }
            onAllowed()
        }
    }

    suspend fun applyIncrementalDiffSync(
        collectionKey: String,
        collectionType: String,
        title: String,
        subtitle: String,
        remoteTracks: List<MediaTrack>,
        silent: Boolean = false
    ) {
        val localInCollection = offlineRepository.getTracksForCollection(collectionKey).map { it.ratingKey }
        val validLocalKeys = withContext(Dispatchers.IO) {
            offlineRepository.getAllOfflineTracks()
                .filter { track ->
                    val path = track.localFilePath
                    !path.isNullOrBlank() && File(path).let { it.exists() && it.length() > 0L }
                }
                .map { it.ratingKey }
                .toSet()
        }

        val diff = PlaylistDiffSync.compute(
            localCollectionKeys = localInCollection,
            allValidLocalTrackKeys = validLocalKeys,
            remoteTracks = remoteTracks
        )

        val positionsByKey = diff.orderedEntries.toMap()

        // Link existing local tracks + remove stale cross-refs atomically in Room without waking
        // OfflineDownloadService; newly downloaded tracks add their cross-refs as they finish.
        val existingOrdered = diff.orderedEntries.filter { (key, _) ->
            key in validLocalKeys
        }
        offlineRepository.syncCollectionCrossRefsAndPrune(
            collectionKey = collectionKey,
            collectionType = collectionType,
            newTitle = title,
            newSubtitle = subtitle,
            orderedKeys = existingOrdered,
            toRemoveKeys = diff.toRemoveKeys
        )

        if (diff.toDownload.isNotEmpty()) {
            val newWithPositions = diff.toDownload.mapNotNull { track ->
                positionsByKey[track.ratingKey]?.let { pos -> track to pos }
            }
            runWithDownloadGuardrails(diff.toDownload, bypassLtePrompt = silent) {
                downloadController.enqueueTracksWithPositions(
                    collectionKey = collectionKey,
                    collectionType = collectionType,
                    collectionTitle = title,
                    collectionSubtitle = subtitle,
                    collectionTrackCount = diff.orderedEntries.size,
                    tracksWithPositions = newWithPositions
                )
                if (!silent) {
                    onToast("+${diff.addedCount} added, -${diff.removedCount} removed")
                }
            }
        } else if (!silent && (diff.removedCount > 0 || diff.alreadyDownloadedElsewhere.isNotEmpty())) {
            onToast("Synced (-${diff.removedCount}, ${diff.alreadyDownloadedElsewhere.size} reused)")
        } else if (!silent) {
            onToast("Already in sync")
        }
    }

    suspend fun fetchAllPlaylistTracks(
        playlistKey: String,
        initial: List<MediaTrack>,
        totalHint: Int? = null
    ): List<MediaTrack> = PlaylistPaginationHelper.collectAllPages(
        initial = initial,
        totalHint = totalHint,
        pageSize = PlaylistPaginationHelper.DEFAULT_FULL_FETCH_PAGE_SIZE
    ) { start, size ->
        authRepository.executeWithFailover { url, token ->
            api.getPlaylistTracksPage(
                baseUrl = url,
                token = token,
                playlistRatingKey = playlistKey,
                start = start,
                size = size
            )
        }
    }
}
