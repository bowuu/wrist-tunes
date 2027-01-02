package io.github.wristtunes.data.offline

import io.github.wristtunes.data.api.MediaServerApi
import io.github.wristtunes.data.api.MediaServerApiException
import io.github.wristtunes.data.model.TrackRatingHelper
import io.github.wristtunes.data.model.TrackRatingState
import io.github.wristtunes.data.repository.ServerAuthRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong

/**
 * Pure completion policy deciding when a played track should be scrobbled (>= 85% or ended).
 */
object ScrobbleCompletionTracker {
    const val COMPLETION_THRESHOLD_RATIO = 0.85
    const val MIN_SCROBBLE_DURATION_MS = 10_000L

    fun shouldScrobble(positionMs: Long, durationMs: Long, ended: Boolean = false): Boolean {
        if (durationMs < MIN_SCROBBLE_DURATION_MS) return ended && durationMs > 0L
        if (ended) return true
        return positionMs.toDouble() >= durationMs.toDouble() * COMPLETION_THRESHOLD_RATIO
    }

    fun remainingMsUntilThreshold(positionMs: Long, durationMs: Long): Long? {
        if (durationMs < MIN_SCROBBLE_DURATION_MS) return null
        val thresholdMs = (durationMs.toDouble() * COMPLETION_THRESHOLD_RATIO).toLong()
        return (thresholdMs - positionMs.coerceAtLeast(0L)).coerceAtLeast(0L)
    }
}

/**
 * Manages optimistic offline-safe star ratings and deferred scrobble mutations in Room,
 * opportunistically flushing to the Plex server when connectivity returns without waking
 * the cellular radio solely for offline playback.
 */
class SyncQueueManager(
    private val api: MediaServerApi,
    private val authRepository: ServerAuthRepository,
    private val offlineRepository: OfflineRepository,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val flushMutex = Mutex()
    private val lastRatingTimestamp = AtomicLong(0L)

    val pendingScrobbleCountFlow: Flow<Int> = offlineRepository.pendingScrobbleCountFlow
    val pendingRatingCountFlow: Flow<Int> = offlineRepository.pendingRatingCountFlow

    internal fun nextRatingTimestampMs(): Long =
        nextMonotonicTimestampMs(lastRatingTimestamp, clockMs())

    suspend fun setTrackRatingValue(
        ratingKey: String,
        rating: Float?,
        isOnline: Boolean
    ): Float {
        val storedLocalRating = TrackRatingHelper.normalize(rating)
        val targetWireRating = TrackRatingHelper.wireRatingFor(storedLocalRating)
        val now = nextRatingTimestampMs()
        offlineRepository.updateTrackUserRating(ratingKey, storedLocalRating)
        offlineRepository.upsertPendingRating(ratingKey, targetWireRating, now)

        if (isOnline) {
            try {
                authRepository.executeWithFailover { url, token ->
                    api.setTrackRating(url, token, ratingKey, targetWireRating)
                }
                offlineRepository.deletePendingRatingIfUnchanged(ratingKey, now)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep mutation queued for opportunistic flush on next online request.
            }
        }
        return storedLocalRating ?: 0f
    }

    suspend fun setTrackRatingAndQueue(
        ratingKey: String,
        targetState: TrackRatingState,
        isOnline: Boolean
    ): Float = setTrackRatingValue(
        ratingKey = ratingKey,
        rating = targetState.localRating,
        isOnline = isOnline
    )

    suspend fun toggleFavoriteAndQueue(
        ratingKey: String,
        targetFavorited: Boolean,
        isOnline: Boolean
    ): Float = setTrackRatingAndQueue(
        ratingKey = ratingKey,
        targetState = if (targetFavorited) TrackRatingState.LIKED else TrackRatingState.UNRATED,
        isOnline = isOnline
    )

    suspend fun recordScrobble(
        ratingKey: String,
        isOnline: Boolean,
        playedAtEpochMs: Long = System.currentTimeMillis()
    ) {
        if (ratingKey.isBlank()) return
        if (!isOnline) {
            offlineRepository.enqueuePendingScrobble(ratingKey, playedAtEpochMs)
            return
        }
        try {
            authRepository.executeWithFailover { url, token ->
                api.scrobbleTrack(url, token, ratingKey)
            }
            flushPendingMutations()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            offlineRepository.enqueuePendingScrobble(ratingKey, playedAtEpochMs)
        }
    }

    suspend fun flushPendingMutations(): Int = flushMutex.withLock {
        var flushed = 0
        val ratings = offlineRepository.getPendingRatings()
        for (item in ratings) {
            try {
                authRepository.executeWithFailover { url, token ->
                    api.setTrackRating(url, token, item.ratingKey, item.rating)
                }
                offlineRepository.deletePendingRatingIfUnchanged(item.ratingKey, item.updatedAtEpochMs)
                flushed++
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (err: MediaServerApiException) {
                if (err.statusCode in TERMINAL_DROP_STATUS_CODES) {
                    offlineRepository.deletePendingRatingIfUnchanged(item.ratingKey, item.updatedAtEpochMs)
                } else {
                    // Stop early on auth/server failures so we don't wake the radio for scrobbles too.
                    return@withLock flushed
                }
            } catch (_: Exception) {
                // Connectivity issue — stop early and keep remaining mutations queued.
                return@withLock flushed
            }
        }

        val scrobbles = offlineRepository.getPendingScrobbles()
        for (item in scrobbles) {
            try {
                authRepository.executeWithFailover { url, token ->
                    api.scrobbleTrack(url, token, item.ratingKey)
                }
                offlineRepository.deletePendingScrobble(item.id)
                flushed++
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (err: MediaServerApiException) {
                if (err.statusCode in TERMINAL_DROP_STATUS_CODES) {
                    offlineRepository.deletePendingScrobble(item.id)
                } else {
                    break
                }
            } catch (_: Exception) {
                break
            }
        }
        flushed
    }

    companion object {
        private val TERMINAL_DROP_STATUS_CODES = setOf(400, 404, 410)

        internal fun nextMonotonicTimestampMs(lastRef: AtomicLong, nowMs: Long): Long =
            lastRef.updateAndGet { prev -> maxOf(nowMs, prev + 1L) }
    }
}
