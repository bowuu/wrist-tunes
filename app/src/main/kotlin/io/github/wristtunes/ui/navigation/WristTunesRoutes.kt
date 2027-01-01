package io.github.wristtunes.ui.navigation

import android.net.Uri
import android.os.Bundle

internal object Routes {
    const val HOME = "home"
    const val AUTH = "auth"
    const val MANUAL_AUTH = "manual_auth"
    const val SERVERS = "servers"
    const val DOWNLOADED = "downloaded"
    const val RADIOS = "radios"
    const val SONIC_TRACKS = "sonic_tracks/{trackKey}/{title}"
    const val SONIC_ALBUMS = "sonic_albums/{albumKey}/{title}"
    const val PLAYLISTS = "playlists"
    const val RECENTLY_PLAYED = "recently_played"
    const val RECENTLY_ADDED = "recently_added"
    const val ARTISTS = "artists"
    const val SEARCH = "search"
    const val QUEUE = "queue"
    const val ARTIST_ALBUMS = "artist_albums/{artistKey}/{artistTitle}"
    const val ALBUM_TRACKS = "album_tracks/{albumKey}/{albumTitle}"
    const val PLAYLIST_TRACKS = "playlist_tracks/{playlistKey}/{playlistTitle}"
    const val OFFLINE_COLLECTION = "offline_collection/{collectionKey}/{title}"
    const val PLAYER = "player"
    const val SETTINGS = "settings"
    const val SETTINGS_PLAYBACK = "settings_playback"
    const val SETTINGS_APPEARANCE = "settings_appearance"
    const val SETTINGS_STORAGE = "settings_storage"
    const val SETTINGS_UPDATES = "settings_updates"
    const val SETTINGS_SERVER = "settings_server"
    const val STORAGE_LIMIT = "storage_limit"
    const val STREAM_QUALITY = "stream_quality"
    const val DOWNLOAD_QUALITY = "download_quality"
    const val ACCENT_COLOR = "accent_color"
    const val PLAYER_BACKGROUND = "player_background"
    const val PROGRESS_RING = "progress_ring"
    const val RATING_CONTROL = "rating_control"
    const val MUSIC_LIBRARY = "music_library"
    const val DIAGNOSTICS = "diagnostics"
    const val WALK_LOG_EXPORT = "walk_log_export"
    const val ABOUT = "about"

    fun artistAlbums(key: String, title: String) =
        "artist_albums/${Uri.encode(key)}/${Uri.encode(title.ifBlank { "Albums" })}"

    fun albumTracks(key: String, title: String) =
        "album_tracks/${Uri.encode(key)}/${Uri.encode(title.ifBlank { "Album" })}"

    fun playlistTracks(key: String, title: String) =
        "playlist_tracks/${Uri.encode(key)}/${Uri.encode(title.ifBlank { "Playlist" })}"

    fun offlineCollection(key: String, title: String) =
        "offline_collection/${Uri.encode(key)}/${Uri.encode(title.ifBlank { "Offline" })}"

    fun sonicTracks(key: String, title: String) =
        "sonic_tracks/${Uri.encode(key)}/${Uri.encode(title.ifBlank { "Similar" })}"

    fun sonicAlbums(key: String, title: String) =
        "sonic_albums/${Uri.encode(key)}/${Uri.encode(title.ifBlank { "Similar Albums" })}"
}

data class TileLaunchRequest(
    val action: String,
    val playlistKey: String? = null,
    val nonce: Long = 0L
)

internal fun resolveConcreteRoute(pattern: String?, args: Bundle?): String {
    if (pattern.isNullOrBlank()) return ""
    if (!pattern.contains('{')) return pattern
    return ROUTE_ARG_REGEX.replace(pattern) { match ->
        val key = match.groupValues[1]
        Uri.encode(args?.getString(key).orEmpty())
    }
}

private val ROUTE_ARG_REGEX = Regex("\\{([^}]+)\\}")
