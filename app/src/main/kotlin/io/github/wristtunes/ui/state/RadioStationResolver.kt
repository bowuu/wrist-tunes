package io.github.wristtunes.ui.state

import io.github.wristtunes.data.api.MediaServerApi
import io.github.wristtunes.data.api.SonicRadioHelper
import io.github.wristtunes.data.model.AppSettings
import io.github.wristtunes.data.model.MediaAlbum
import io.github.wristtunes.data.model.MediaStation
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.repository.ServerAuthRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

internal class RadioStationResolver(
    private val api: MediaServerApi,
    private val authRepository: ServerAuthRepository
) {
    private inline fun <T> runCatchingCancellable(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (t: Throwable) {
        Result.failure(t)
    }

    suspend fun resolveLibraryRadioTracks(
        current: AppSettings,
        ensureMusicSectionId: suspend (AppSettings, String, String) -> String
    ): List<MediaTrack> = runCatchingCancellable {
        authRepository.executeWithFailover { url, token ->
            val sectionId = ensureMusicSectionId(current, url, token)
            val stations = runCatchingCancellable {
                api.getLibraryStations(url, token, sectionId)
            }.getOrDefault(emptyList())
            val libraryStation = stations.firstOrNull {
                it.title.contains("library", ignoreCase = true)
            } ?: stations.firstOrNull()
            val fromStation = if (libraryStation != null) {
                val queueUri = SonicRadioHelper.buildStationPlayQueueUri(
                    current.activeServerId,
                    libraryStation
                )
                runCatchingCancellable {
                    api.getTracksFromPlayQueue(url, token, queueUri, shuffle = true, includeRelated = true)
                }.getOrNull()?.takeIf { it.isNotEmpty() }
                    ?: if (SonicRadioHelper.isSafeRelativePlexPath(libraryStation.key)) {
                        runCatchingCancellable {
                            api.getTracksByRelativePath(url, token, libraryStation.key)
                        }.getOrNull()?.takeIf { it.isNotEmpty() }
                    } else {
                        null
                    }
            } else {
                null
            }
            fromStation ?: api.getRandomLibraryTracks(url, token, sectionId, limit = 100)
        }
    }.getOrDefault(emptyList())

    suspend fun resolveStationTracks(
        current: AppSettings,
        station: MediaStation,
        ensureMusicSectionId: suspend (AppSettings, String, String) -> String
    ): List<MediaTrack> = runCatchingCancellable {
        authRepository.executeWithFailover { url, token ->
            val queueUri = SonicRadioHelper.buildStationPlayQueueUri(current.activeServerId, station)
            val queueTracks = runCatchingCancellable {
                api.getTracksFromPlayQueue(url, token, queueUri, shuffle = false, includeRelated = true)
            }.getOrNull()?.takeIf { it.isNotEmpty() }
            if (queueTracks != null) return@executeWithFailover queueTracks

            if (SonicRadioHelper.isSafeRelativePlexPath(station.key)) {
                val direct = runCatchingCancellable {
                    api.getTracksByRelativePath(url, token, station.key)
                }.getOrNull()?.takeIf { it.isNotEmpty() }
                if (direct != null) return@executeWithFailover direct
            }
            val sectionId = ensureMusicSectionId(current, url, token)
            api.getRandomLibraryTracks(url, token, sectionId, limit = 100)
        }
    }.getOrDefault(emptyList())

    suspend fun resolveTrackRadioTracks(
        current: AppSettings,
        ratingKey: String,
        ensureMusicSectionId: suspend (AppSettings, String, String) -> String
    ): List<MediaTrack> = runCatchingCancellable {
        authRepository.executeWithFailover { url, token ->
            val uri = SonicRadioHelper.buildTrackRadioUri(current.activeServerId, ratingKey)
            val fromPlayQueue = runCatchingCancellable {
                api.getTracksFromPlayQueue(url, token, uri, shuffle = false, includeRelated = true)
            }.getOrNull()?.takeIf { it.size > 1 }
            if (fromPlayQueue != null) return@executeWithFailover fromPlayQueue

            val similar = runCatchingCancellable {
                api.getSonicallySimilarTracks(url, token, ratingKey, limit = 50, maxDistance = 0.25f)
            }.getOrDefault(emptyList())
            if (similar.isNotEmpty()) {
                val seed = runCatchingCancellable { api.getTrackMetadata(url, token, ratingKey) }.getOrNull()
                return@executeWithFailover if (seed != null && similar.none { it.ratingKey == seed.ratingKey }) {
                    listOf(seed) + similar
                } else {
                    similar
                }
            }
            val sectionId = ensureMusicSectionId(current, url, token)
            api.getRandomLibraryTracks(url, token, sectionId, limit = 50)
        }
    }.getOrDefault(emptyList())

    suspend fun resolveArtistTracks(artistKey: String): List<MediaTrack> = runCatchingCancellable {
        authRepository.executeWithFailover { url, token ->
            val leaves = runCatchingCancellable {
                api.getArtistTracks(url, token, artistKey)
            }.getOrDefault(emptyList())
            if (leaves.isNotEmpty()) return@executeWithFailover leaves
            val albums = api.getArtistAlbums(url, token, artistKey)
            coroutineScope {
                albums.map { album ->
                    async {
                        runCatchingCancellable { api.getAlbumTracks(url, token, album.ratingKey) }
                            .getOrDefault(emptyList())
                    }
                }.awaitAll().flatten()
            }
        }
    }.getOrDefault(emptyList())

    suspend fun resolveRecentlyAddedTracks(
        current: AppSettings,
        loadedAlbums: List<MediaAlbum>,
        ensureMusicSectionId: suspend (AppSettings, String, String) -> String
    ): List<MediaTrack> = runCatchingCancellable {
        authRepository.executeWithFailover { url, token ->
            val sectionId = ensureMusicSectionId(current, url, token)
            val recentTracks = runCatchingCancellable {
                api.getRecentlyAddedTracks(url, token, sectionId, limit = 100)
            }.getOrDefault(emptyList())
            if (recentTracks.isNotEmpty()) return@executeWithFailover recentTracks
            coroutineScope {
                loadedAlbums.take(10).map { album ->
                    async {
                        runCatchingCancellable { api.getAlbumTracks(url, token, album.ratingKey) }
                            .getOrDefault(emptyList())
                    }
                }.awaitAll().flatten()
            }
        }
    }.getOrDefault(emptyList())
}
