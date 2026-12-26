package io.github.wristtunes.playback

import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.net.toUri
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
                            Bundle().apply {
                                putBoolean(PlaybackService.EXTRA_IS_OFFLINE, true)
                                putBoolean(PlaybackService.EXTRA_OFFLINE_ONLY_QUEUE, offlineOnlyQueue)
                                putString(PlaybackService.EXTRA_LOCAL_THUMB_PATH, resolved.localThumbPath)
                                putString(PlaybackService.EXTRA_PLAYBACK_FORMAT_LABEL, resolved.formatBadge)
                                putLong(PlaybackService.EXTRA_DURATION_MS, track.durationMs)
                                putString(PlaybackService.EXTRA_ALBUM_RATING_KEY, track.albumRatingKey)
                                putString(PlaybackService.EXTRA_ARTIST_RATING_KEY, track.artistRatingKey)
                                putString(PlaybackService.EXTRA_THUMB_PATH, track.thumbPath)
                                putString(PlaybackService.EXTRA_PART_KEY, track.partKey)
                                putString(PlaybackService.EXTRA_CONTAINER, track.container)
                                putString(PlaybackService.EXTRA_AUDIO_CODEC, track.audioCodec)
                                putString(PlaybackService.EXTRA_LOCAL_FILE_PATH, resolved.path)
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
                            Bundle().apply {
                                putBoolean(PlaybackService.EXTRA_IS_OFFLINE, false)
                                putBoolean(PlaybackService.EXTRA_OFFLINE_ONLY_QUEUE, offlineOnlyQueue)
                                putString(PlaybackService.EXTRA_PLAYBACK_FORMAT_LABEL, resolved.formatBadge)
                                putString(PlaybackService.EXTRA_CACHE_KEY, resolved.cacheKey)
                                putString(PlaybackService.EXTRA_TRANSCODE_FALLBACK_URL, resolved.transcodeFallbackUrl)
                                putString(PlaybackService.EXTRA_TRANSCODE_FALLBACK_BADGE, resolved.transcodeFallbackBadge)
                                putString(PlaybackService.EXTRA_TRANSCODE_FALLBACK_CACHE_KEY, resolved.transcodeFallbackCacheKey)
                                putString(PlaybackService.EXTRA_DIRECT_FALLBACK_URL, resolved.directFallbackUrl)
                                putString(PlaybackService.EXTRA_DIRECT_FALLBACK_BADGE, resolved.directFallbackBadge)
                                putString(PlaybackService.EXTRA_DIRECT_FALLBACK_CACHE_KEY, resolved.directFallbackCacheKey)
                                putString(PlaybackService.EXTRA_ARTWORK_URL, artworkUrl)
                                putLong(PlaybackService.EXTRA_DURATION_MS, track.durationMs)
                                putString(PlaybackService.EXTRA_ALBUM_RATING_KEY, track.albumRatingKey)
                                putString(PlaybackService.EXTRA_ARTIST_RATING_KEY, track.artistRatingKey)
                                putString(PlaybackService.EXTRA_THUMB_PATH, track.thumbPath)
                                putString(PlaybackService.EXTRA_PART_KEY, track.partKey)
                                putString(PlaybackService.EXTRA_CONTAINER, track.container)
                                putString(PlaybackService.EXTRA_AUDIO_CODEC, track.audioCodec)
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
