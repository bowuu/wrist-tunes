package io.github.wristtunes.data.api

import io.github.wristtunes.data.api.dto.DirectoryDto
import io.github.wristtunes.data.api.dto.MediaContainerEnvelopeDto
import io.github.wristtunes.data.api.dto.MetadataDto
import io.github.wristtunes.data.api.dto.PinResponseDto
import io.github.wristtunes.data.api.dto.ServerResourceDto
import io.github.wristtunes.data.model.LibrarySection
import io.github.wristtunes.data.model.MediaAlbum
import io.github.wristtunes.data.model.MediaArtist
import io.github.wristtunes.data.model.MediaPlaylist
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.model.PinChallenge
import io.github.wristtunes.data.model.SavedServer
import io.github.wristtunes.data.model.SavedServerConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class MediaServerApiException(
    val statusCode: Int,
    override val message: String
) : IOException(message)

/**
 * Stateless REST client for personal media server discovery, PIN auth, and music browsing.
 */
class MediaServerApi(
    private val httpClient: OkHttpClient,
    private val accountBaseUrl: String = "https://plex.tv",
    private val json: Json = DefaultJson
) {
    private val probeClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .connectTimeout(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    suspend fun createPin(): PinChallenge {
        val url = "${MediaUrlBuilder.normalizeBaseUrl(accountBaseUrl)}/api/v2/pins?strong=false"
        val request = Request.Builder()
            .url(url)
            .header(ProtocolHeaders.ACCEPT, ProtocolHeaders.ACCEPT_JSON)
            .post(ByteArray(0).toRequestBody("application/x-www-form-urlencoded".toMediaType()))
            .build()

        val body = executeString(httpClient, request)
        val dto = json.decodeFromString<PinResponseDto>(body)
        return PinChallenge(id = dto.id, code = dto.code, expiresAt = dto.expiresAt)
    }

    suspend fun pollPin(pinId: Long): PinResponseDto {
        val url = "${MediaUrlBuilder.normalizeBaseUrl(accountBaseUrl)}/api/v2/pins/$pinId"
        val request = Request.Builder()
            .url(url)
            .header(ProtocolHeaders.ACCEPT, ProtocolHeaders.ACCEPT_JSON)
            .get()
            .build()

        val body = executeString(httpClient, request)
        return json.decodeFromString<PinResponseDto>(body)
    }

    suspend fun fetchResources(accountToken: String): List<ServerResourceDto> {
        val url = "${MediaUrlBuilder.normalizeBaseUrl(accountBaseUrl)}/api/v2/resources?includeHttps=1&includeRelay=1"
        val request = Request.Builder()
            .url(url)
            .header(ProtocolHeaders.ACCEPT, ProtocolHeaders.ACCEPT_JSON)
            .header(ProtocolHeaders.TOKEN, accountToken)
            .get()
            .build()

        val body = executeString(httpClient, request)
        return json.decodeFromString<List<ServerResourceDto>>(body)
            .filter { resource ->
                resource.provides
                    .split(',')
                    .any { it.trim().equals("server", ignoreCase = true) }
            }
    }

    /**
     * Tests candidate server connections concurrently with a 3-second timeout per endpoint.
     * Prefers reachable direct HTTPS, then reachable direct HTTP, then reachable relay connections.
     */
    suspend fun discoverReachableServers(accountToken: String): List<SavedServer> {
        val resources = fetchResources(accountToken)
        return coroutineScope {
            resources.map { resource ->
                async(Dispatchers.IO) {
                    val token = resource.accessToken?.takeIf { it.isNotBlank() } ?: accountToken
                    val probedConnections = resource.connections.map { connection ->
                        async(Dispatchers.IO) {
                            val startNanos = System.nanoTime()
                            val reachable = probeConnection(connection.uri, token)
                            val elapsedMs = if (reachable) {
                                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos)
                            } else {
                                Long.MAX_VALUE
                            }
                            SavedServerConnection(
                                uri = MediaUrlBuilder.normalizeBaseUrl(connection.uri),
                                local = connection.local,
                                relay = connection.relay,
                                reachable = reachable,
                                latencyMs = elapsedMs
                            )
                        }
                    }.awaitAll()

                    val sortedConnections = probedConnections.sortedWith(ConnectionComparator)
                    SavedServer(
                        clientIdentifier = resource.clientIdentifier,
                        name = resource.name.ifBlank { "Media Server" },
                        accessToken = token,
                        owned = resource.owned,
                        connections = sortedConnections
                    )
                }
            }.awaitAll()
        }
    }

    suspend fun probeConnection(baseUrl: String, token: String): Boolean =
        withContext(Dispatchers.IO) {
            val normalized = MediaUrlBuilder.normalizeBaseUrl(baseUrl)
            if (normalized.isBlank()) return@withContext false
            val request = Request.Builder()
                .url("$normalized/library/sections")
                .header(ProtocolHeaders.ACCEPT, ProtocolHeaders.ACCEPT_JSON)
                .header(ProtocolHeaders.TOKEN, token)
                .get()
                .build()

            runCatching {
                probeClient.newCall(request).execute().use { response ->
                    response.isSuccessful
                }
            }.getOrDefault(false)
        }

    suspend fun getMusicSections(baseUrl: String, token: String): List<LibrarySection> {
        val envelope = getContainer("$baseUrl/library/sections", token)
        return envelope.mediaContainer.directories
            .filter { it.type == "artist" }
            .map { it.toLibrarySection() }
    }

    suspend fun getPlaylists(baseUrl: String, token: String): List<MediaPlaylist> {
        val envelope = getContainer("$baseUrl/playlists?playlistType=audio", token)
        return envelope.mediaContainer.metadata
            .filter { it.playlistType == null || it.playlistType == "audio" }
            .map { it.toMediaPlaylist() }
    }

    suspend fun getPlaylistTracks(
        baseUrl: String,
        token: String,
        playlistRatingKey: String
    ): List<MediaTrack> {
        val envelope = getContainer("$baseUrl/playlists/$playlistRatingKey/items", token)
        return envelope.mediaContainer.metadata.map { it.toMediaTrack() }
    }

    suspend fun getRecentlyAddedAlbums(
        baseUrl: String,
        token: String,
        sectionId: String
    ): List<MediaAlbum> {
        val envelope = getContainer("$baseUrl/library/sections/$sectionId/recentlyAdded?type=9", token)
        return envelope.mediaContainer.metadata.map { it.toMediaAlbum() }
    }

    suspend fun getArtists(
        baseUrl: String,
        token: String,
        sectionId: String
    ): List<MediaArtist> {
        val envelope = getContainer("$baseUrl/library/sections/$sectionId/all?type=8", token)
        return envelope.mediaContainer.metadata.map { it.toMediaArtist() }
    }

    suspend fun getArtistAlbums(
        baseUrl: String,
        token: String,
        artistKey: String
    ): List<MediaAlbum> {
        val envelope = getContainer("$baseUrl/library/metadata/$artistKey/children", token)
        return envelope.mediaContainer.metadata.map { it.toMediaAlbum() }
    }

    suspend fun getAlbumTracks(
        baseUrl: String,
        token: String,
        albumKey: String
    ): List<MediaTrack> {
        val envelope = getContainer("$baseUrl/library/metadata/$albumKey/children", token)
        return envelope.mediaContainer.metadata.map { it.toMediaTrack() }
    }

    suspend fun getTrackMetadata(
        baseUrl: String,
        token: String,
        ratingKey: String
    ): MediaTrack? {
        val envelope = getContainer("$baseUrl/library/metadata/$ratingKey", token)
        return envelope.mediaContainer.metadata.firstOrNull()?.toMediaTrack()
    }

    private suspend fun getContainer(rawUrl: String, token: String): MediaContainerEnvelopeDto {
        val request = Request.Builder()
            .url(normalizeEndpoint(rawUrl))
            .header(ProtocolHeaders.ACCEPT, ProtocolHeaders.ACCEPT_JSON)
            .header(ProtocolHeaders.TOKEN, token)
            .get()
            .build()
        val body = executeString(httpClient, request)
        return json.decodeFromString<MediaContainerEnvelopeDto>(body)
    }

    private suspend fun executeString(client: OkHttpClient, request: Request): String =
        withContext(Dispatchers.IO) {
            client.newCall(request).execute().use { response ->
                val payload = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw MediaServerApiException(
                        statusCode = response.code,
                        message = "Server returned HTTP ${response.code} for ${request.url.encodedPath}"
                    )
                }
                payload
            }
        }

    private fun normalizeEndpoint(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        return trimmed.replace(Regex("(?<!:)/{2,}"), "/")
    }

    companion object {
        const val PROBE_TIMEOUT_MS = 3_000L

        val DefaultJson: Json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            isLenient = true
        }

        val ConnectionComparator: Comparator<SavedServerConnection> = compareBy<SavedServerConnection>(
            { !it.reachable },
            { it.relay },
            { !it.uri.startsWith("https://", ignoreCase = true) },
            { it.latencyMs }
        )

        fun DirectoryDto.toLibrarySection(): LibrarySection = LibrarySection(
            id = key,
            title = title.ifBlank { "Music" },
            type = type
        )

        fun MetadataDto.toMediaArtist(): MediaArtist = MediaArtist(
            ratingKey = ratingKey,
            title = title.ifBlank { "Unknown Artist" },
            thumbPath = thumb ?: art,
            summary = summary
        )

        fun MetadataDto.toMediaAlbum(): MediaAlbum = MediaAlbum(
            ratingKey = ratingKey,
            title = title.ifBlank { "Unknown Album" },
            artistName = parentTitle ?: grandparentTitle ?: "Unknown Artist",
            artistRatingKey = parentRatingKey ?: grandparentRatingKey,
            year = year,
            thumbPath = thumb ?: parentThumb ?: art,
            trackCount = leafCount ?: 0
        )

        fun MetadataDto.toMediaPlaylist(): MediaPlaylist = MediaPlaylist(
            ratingKey = ratingKey,
            title = title.ifBlank { "Untitled Playlist" },
            thumbPath = thumb ?: art,
            trackCount = leafCount ?: 0,
            durationMs = duration ?: 0L
        )

        fun MetadataDto.toMediaTrack(): MediaTrack {
            val firstMedia = media.firstOrNull()
            val firstPart = firstMedia?.parts?.firstOrNull()
            return MediaTrack(
                ratingKey = ratingKey,
                title = title.ifBlank { "Untitled Track" },
                artist = originalTitle?.takeIf { it.isNotBlank() }
                    ?: grandparentTitle?.takeIf { it.isNotBlank() }
                    ?: "Unknown Artist",
                album = parentTitle?.takeIf { it.isNotBlank() } ?: "Unknown Album",
                albumRatingKey = parentRatingKey,
                artistRatingKey = grandparentRatingKey,
                durationMs = duration ?: firstMedia?.duration ?: firstPart?.duration ?: 0L,
                trackNumber = index,
                thumbPath = thumb ?: parentThumb ?: grandparentThumb,
                partKey = firstPart?.key.orEmpty(),
                container = firstPart?.container ?: firstMedia?.container,
                sizeBytes = firstPart?.size,
                bitrateKbps = firstMedia?.bitrate
            )
        }
    }
}
