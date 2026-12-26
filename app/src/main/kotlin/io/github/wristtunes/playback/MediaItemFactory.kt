package io.github.wristtunes.playback

import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.core.os.bundleOf
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import io.github.wristtunes.data.api.MediaUrlBuilder
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.offline.ResolvedPlaybackSource
import java.io.File

/**
 * Shared converter between [MediaTrack] + [ResolvedPlaybackSource] and Media3 [MediaItem]
 * so `PlaybackController` and cold-boot `PlaybackService.onPlaybackResumption` produce
 * identical metadata bundles (without ever storing auth tokens).
 */
object MediaItemFactory {

    @OptIn(UnstableApi::class)
    fun buildMediaItem(
        track: MediaTrack,
        resolved: ResolvedPlaybackSource,
        baseUrl: String,
        offlineOnlyQueue: Boolean = false
    ): MediaItem? = when (resolved) {
        is ResolvedPlaybackSource.LocalFile -> {
            val file = File(resolved.path)
            val artUri = resolved.localThumbPath?.let { Uri.fromFile(File(it)) }
            MediaItem.Builder()
                .setMediaId(track.ratingKey)
                .setUri(Uri.fromFile(file))
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(track.title)
                        .setArtist(track.artist)
                        .setAlbumTitle(track.album)
                        .setTrackNumber(track.trackNumber)
                        .setArtworkUri(artUri)
                        .setIsPlayable(true)
                        .setIsBrowsable(false)
                        .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                        .setExtras(
                            bundleOf(
                                PlaybackService.EXTRA_IS_OFFLINE to true,
                                PlaybackService.EXTRA_OFFLINE_ONLY_QUEUE to offlineOnlyQueue,
                                PlaybackService.EXTRA_LOCAL_THUMB_PATH to resolved.localThumbPath,
                                PlaybackService.EXTRA_PLAYBACK_FORMAT_LABEL to resolved.formatBadge,
                                PlaybackService.EXTRA_DURATION_MS to track.durationMs,
                                PlaybackService.EXTRA_ALBUM_RATING_KEY to track.albumRatingKey,
                                PlaybackService.EXTRA_ARTIST_RATING_KEY to track.artistRatingKey,
                                PlaybackService.EXTRA_THUMB_PATH to track.thumbPath,
                                PlaybackService.EXTRA_PART_KEY to track.partKey,
                                PlaybackService.EXTRA_CONTAINER to track.container,
                                PlaybackService.EXTRA_AUDIO_CODEC to track.audioCodec,
                                PlaybackService.EXTRA_LOCAL_FILE_PATH to resolved.path
                            ).apply {
                                track.bitrateKbps?.let { putInt(PlaybackService.EXTRA_BITRATE_KBPS, it) }
                                resolved.gainDb?.let { putFloat(PlaybackService.EXTRA_GAIN_DB, it) }
                                track.userRating?.let { putFloat(PlaybackService.EXTRA_USER_RATING, it) }
                            }
                        )
                        .build()
                )
                .build()
        }

        is ResolvedPlaybackSource.RemoteStream -> {
            val artworkUrl = MediaUrlBuilder.buildArtworkUrl(
                baseUrl = baseUrl,
                thumbPath = track.thumbPath,
                sizePx = MediaUrlBuilder.BACKDROP_ARTWORK_SIZE_PX
            )
            val artUri = artworkUrl?.toUri()
            MediaItem.Builder()
                .setMediaId(track.ratingKey)
                .setUri(resolved.url.toUri())
                .setCustomCacheKey(resolved.cacheKey)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(track.title)
                        .setArtist(track.artist)
                        .setAlbumTitle(track.album)
                        .setTrackNumber(track.trackNumber)
                        .setArtworkUri(artUri)
                        .setIsPlayable(true)
                        .setIsBrowsable(false)
                        .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                        .setExtras(
                            bundleOf(
                                PlaybackService.EXTRA_IS_OFFLINE to false,
                                PlaybackService.EXTRA_OFFLINE_ONLY_QUEUE to offlineOnlyQueue,
                                PlaybackService.EXTRA_PLAYBACK_FORMAT_LABEL to resolved.formatBadge,
                                PlaybackService.EXTRA_CACHE_KEY to resolved.cacheKey,
                                PlaybackService.EXTRA_TRANSCODE_FALLBACK_URL to resolved.transcodeFallbackUrl,
                                PlaybackService.EXTRA_TRANSCODE_FALLBACK_BADGE to resolved.transcodeFallbackBadge,
                                PlaybackService.EXTRA_TRANSCODE_FALLBACK_CACHE_KEY to resolved.transcodeFallbackCacheKey,
                                PlaybackService.EXTRA_DIRECT_FALLBACK_URL to resolved.directFallbackUrl,
                                PlaybackService.EXTRA_DIRECT_FALLBACK_BADGE to resolved.directFallbackBadge,
                                PlaybackService.EXTRA_DIRECT_FALLBACK_CACHE_KEY to resolved.directFallbackCacheKey,
                                PlaybackService.EXTRA_ARTWORK_URL to artworkUrl,
                                PlaybackService.EXTRA_DURATION_MS to track.durationMs,
                                PlaybackService.EXTRA_ALBUM_RATING_KEY to track.albumRatingKey,
                                PlaybackService.EXTRA_ARTIST_RATING_KEY to track.artistRatingKey,
                                PlaybackService.EXTRA_THUMB_PATH to track.thumbPath,
                                PlaybackService.EXTRA_PART_KEY to track.partKey,
                                PlaybackService.EXTRA_CONTAINER to track.container,
                                PlaybackService.EXTRA_AUDIO_CODEC to track.audioCodec
                            ).apply {
                                track.bitrateKbps?.let { putInt(PlaybackService.EXTRA_BITRATE_KBPS, it) }
                                resolved.gainDb?.let { putFloat(PlaybackService.EXTRA_GAIN_DB, it) }
                                track.userRating?.let { putFloat(PlaybackService.EXTRA_USER_RATING, it) }
                            }
                        )
                        .build()
                )
                .build()
        }

        is ResolvedPlaybackSource.UnavailableOffline -> null
    }

    fun toMediaTrack(item: MediaItem): MediaTrack {
        val meta = item.mediaMetadata
        val extras: Bundle? = meta.extras
        val bitrate = if (extras != null && extras.containsKey(PlaybackService.EXTRA_BITRATE_KBPS)) {
            extras.getInt(PlaybackService.EXTRA_BITRATE_KBPS)
        } else {
            null
        }
        val gainDb = if (extras != null && extras.containsKey(PlaybackService.EXTRA_GAIN_DB)) {
            extras.getFloat(PlaybackService.EXTRA_GAIN_DB)
        } else {
            null
        }
        val userRating = if (extras != null && extras.containsKey(PlaybackService.EXTRA_USER_RATING)) {
            extras.getFloat(PlaybackService.EXTRA_USER_RATING)
        } else {
            null
        }
        val localFile = extras?.getString(PlaybackService.EXTRA_LOCAL_FILE_PATH)
            ?: item.localConfiguration?.uri
                ?.takeIf { it.scheme == "file" }
                ?.path
        return MediaTrack(
            ratingKey = item.mediaId,
            title = meta.title?.toString().orEmpty().ifBlank { "Untitled Track" },
            artist = meta.artist?.toString().orEmpty().ifBlank { "Unknown Artist" },
            album = meta.albumTitle?.toString().orEmpty().ifBlank { "Unknown Album" },
            albumRatingKey = extras?.getString(PlaybackService.EXTRA_ALBUM_RATING_KEY),
            artistRatingKey = extras?.getString(PlaybackService.EXTRA_ARTIST_RATING_KEY),
            durationMs = extras?.getLong(PlaybackService.EXTRA_DURATION_MS, 0L) ?: 0L,
            trackNumber = meta.trackNumber,
            thumbPath = extras?.getString(PlaybackService.EXTRA_THUMB_PATH),
            partKey = extras?.getString(PlaybackService.EXTRA_PART_KEY).orEmpty(),
            container = extras?.getString(PlaybackService.EXTRA_CONTAINER),
            audioCodec = extras?.getString(PlaybackService.EXTRA_AUDIO_CODEC),
            bitrateKbps = bitrate,
            gainDb = gainDb,
            userRating = userRating,
            localFilePath = localFile,
            localThumbPath = extras?.getString(PlaybackService.EXTRA_LOCAL_THUMB_PATH)
        )
    }
}
