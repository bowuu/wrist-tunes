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
import io.github.wristtunes.data.model.MediaStation
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.model.PinChallenge
import io.github.wristtunes.data.model.SavedServer
import io.github.wristtunes.data.model.SavedServerConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class MediaServerApiException(
    val statusCode: Int,
    override val message: String
) : IOException(message)

data class TrackPage(
    val tracks: List<MediaTrack>,
    val totalSize: Int?,
    val offset: Int
)

data class SearchResults(
    val tracks: List<MediaTrack> = emptyList(),
    val artists: List<MediaArtist> = emptyList(),
    val albums: List<MediaAlbum> = emptyList()
) {
    val isEmpty: Boolean
        get() = tracks.isEmpty() && artists.isEmpty() && albums.isEmpty()
}

/**
 * Stateless REST client for personal media server discovery, PIN auth, and music browsing.
 */
class MediaServerApi(
    private val httpClient: OkHttpClient,
    private val accountBaseUrl: String = "https://plex.tv",
    private val json: Json = DefaultJson
) {
    private val localProbeClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .connectTimeout(LOCAL_PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(LOCAL_PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(LOCAL_PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(LOCAL_PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    private val remoteProbeClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .connectTimeout(REMOTE_PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(REMOTE_PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(REMOTE_PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(REMOTE_PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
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
     * Tests candidate server connections concurrently (3s local, 5s remote/relay).
     * Prefers reachable main Plex remote access (direct HTTPS → direct HTTP → relay),
     * keeping local LAN endpoints as backup so Wi-Fi → LTE handoff works by default.
     */
    suspend fun discoverReachableServers(accountToken: String): List<SavedServer> {
        val resources = fetchResources(accountToken)
        return coroutineScope {
            resources.map { resource ->
                async(Dispatchers.IO) {
                    val token = resource.accessToken?.takeIf { it.isNotBlank() } ?: accountToken
                    val probedConnections = resource.connections
                        .distinctBy { MediaUrlBuilder.normalizeBaseUrl(it.uri) }
                        .map { connection ->
                        async(Dispatchers.IO) {
                            val isRemote = !connection.local || connection.relay
                            val startNanos = System.nanoTime()
                            val reachable = probeConnection(connection.uri, token, isRemote = isRemote)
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

    suspend fun probeConnection(
        baseUrl: String,
        token: String,
        isRemote: Boolean = false
    ): Boolean {
        val parsed = MediaUrlBuilder.normalizeBaseUrl(baseUrl).toHttpUrlOrNull() ?: return false
        if (parsed.scheme != "http" && parsed.scheme != "https") return false
        val url = parsed.newBuilder()
            .addPathSegment("library")
            .addPathSegment("sections")
            .build()
        val request = Request.Builder()
            .url(url)
            .header(ProtocolHeaders.ACCEPT, ProtocolHeaders.ACCEPT_JSON)
            .header(ProtocolHeaders.TOKEN, token)
            .get()
            .build()

        val client = if (isRemote) remoteProbeClient else localProbeClient
        return try {
            executeCancellable(client, request) { response ->
                if (!response.isSuccessful) return@executeCancellable false
                val snippet = response.peekBody(PROBE_PEEK_BYTES).string()
                snippet.contains("MediaContainer")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }

    suspend fun getMusicSections(baseUrl: String, token: String): List<LibrarySection> {
        val envelope = getContainer(
            url = buildEndpointUrl(baseUrl, listOf("library", "sections")),
            token = token
        )
        return envelope.mediaContainer.directories
            .filter { it.type == "artist" }
            .map { it.toLibrarySection() }
    }

    suspend fun getPlaylists(baseUrl: String, token: String): List<MediaPlaylist> {
        val envelope = getContainer(
            url = buildEndpointUrl(baseUrl, listOf("playlists"), listOf("playlistType" to "audio")),
            token = token
        )
        return envelope.mediaContainer.metadata
            .filter { it.playlistType == null || it.playlistType == "audio" }
            .map { it.toMediaPlaylist() }
    }

    suspend fun getPlaylistTracksPage(
        baseUrl: String,
        token: String,
        playlistRatingKey: String,
        start: Int = 0,
        size: Int = DEFAULT_PLAYLIST_PAGE_SIZE,
        sort: String? = null
    ): TrackPage {
        val safeStart = start.coerceAtLeast(0)
        val safeSize = size.coerceAtLeast(1)
        val params = buildList {
            if (!sort.isNullOrBlank()) {
                add("sort" to sort)
            }
            add("X-Plex-Container-Start" to safeStart.toString())
            add("X-Plex-Container-Size" to safeSize.toString())
        }
        val envelope = getContainer(
            url = buildEndpointUrl(
                baseUrl = baseUrl,
                segments = listOf("playlists", playlistRatingKey, "items"),
                queryParams = params
            ),
            token = token
        )
        val container = envelope.mediaContainer
        return TrackPage(
            tracks = container.metadata.map { it.toMediaTrack() },
            totalSize = container.totalSize,
            offset = safeStart
        )
    }

    suspend fun getRecentlyAddedAlbums(
        baseUrl: String,
        token: String,
        sectionId: String
    ): List<MediaAlbum> {
        val envelope = getContainer(
            url = buildEndpointUrl(
                baseUrl = baseUrl,
                segments = listOf("library", "sections", sectionId, "recentlyAdded"),
                queryParams = listOf("type" to "9")
            ),
            token = token
        )
        return envelope.mediaContainer.metadata.map { it.toMediaAlbum() }
    }

    suspend fun getArtists(
        baseUrl: String,
        token: String,
        sectionId: String
    ): List<MediaArtist> {
        val envelope = getContainer(
            url = buildEndpointUrl(
                baseUrl = baseUrl,
                segments = listOf("library", "sections", sectionId, "all"),
                queryParams = listOf("type" to "8")
            ),
            token = token
        )
        return envelope.mediaContainer.metadata.map { it.toMediaArtist() }
    }

    suspend fun getArtistAlbums(
        baseUrl: String,
        token: String,
        artistKey: String
    ): List<MediaAlbum> {
        val envelope = getContainer(
            url = buildEndpointUrl(baseUrl, listOf("library", "metadata", artistKey, "children")),
            token = token
        )
        return envelope.mediaContainer.metadata.map { it.toMediaAlbum() }
    }

    suspend fun getAlbumTracks(
        baseUrl: String,
        token: String,
        albumKey: String
    ): List<MediaTrack> {
        val envelope = getContainer(
            url = buildEndpointUrl(baseUrl, listOf("library", "metadata", albumKey, "children")),
            token = token
        )
        return envelope.mediaContainer.metadata.map { it.toMediaTrack() }
    }

    suspend fun getArtistTracks(
        baseUrl: String,
        token: String,
        artistKey: String
    ): List<MediaTrack> {
        val envelope = getContainer(
            url = buildEndpointUrl(baseUrl, listOf("library", "metadata", artistKey, "allLeaves")),
            token = token
        )
        return envelope.mediaContainer.metadata.map { it.toMediaTrack() }
    }

    suspend fun getRecentlyAddedTracks(
        baseUrl: String,
        token: String,
        sectionId: String,
        limit: Int = 100
    ): List<MediaTrack> {
        val envelope = getContainer(
            url = buildEndpointUrl(
                baseUrl = baseUrl,
                segments = listOf("library", "sections", sectionId, "recentlyAdded"),
                queryParams = listOf(
                    "type" to "10",
                    "X-Plex-Container-Size" to limit.coerceAtLeast(1).toString()
                )
            ),
            token = token
        )
        return envelope.mediaContainer.metadata.map { it.toMediaTrack() }
    }

    suspend fun getRecentlyPlayedTracks(
        baseUrl: String,
        token: String,
        sectionId: String,
        limit: Int = 50
    ): List<MediaTrack> {
        val envelope = getContainer(
            url = buildEndpointUrl(
                baseUrl = baseUrl,
                segments = listOf("library", "sections", sectionId, "all"),
                queryParams = listOf(
                    "type" to "10",
                    "sort" to "lastViewedAt:desc",
                    "lastViewedAt>>" to "0",
                    "X-Plex-Container-Start" to "0",
                    "X-Plex-Container-Size" to limit.coerceAtLeast(1).toString()
                )
            ),
            token = token
        )
        return envelope.mediaContainer.metadata.map { it.toMediaTrack() }
    }

    suspend fun searchLibrary(
        baseUrl: String,
        token: String,
        sectionId: String,
        query: String,
        limit: Int = 25
    ): SearchResults {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return SearchResults()
        val params = buildList {
            add("query" to cleanQuery)
            add("limit" to limit.coerceAtLeast(1).toString())
            if (sectionId.isNotBlank()) add("sectionId" to sectionId)
        }
        val envelope = getContainer(
            url = buildEndpointUrl(
                baseUrl = baseUrl,
                segments = listOf("hubs", "search"),
                queryParams = params
            ),
            token = token
        )
        val tracks = ArrayList<MediaTrack>()
        val artists = ArrayList<MediaArtist>()
        val albums = ArrayList<MediaAlbum>()
        envelope.mediaContainer.hubs.forEach { hub ->
            val hubType = hub.type?.lowercase().orEmpty()
            when (hubType) {
                "track" -> hub.metadata.forEach { tracks.add(it.toMediaTrack()) }
                "artist" -> hub.metadata.forEach { artists.add(it.toMediaArtist()) }
                "album" -> hub.metadata.forEach { albums.add(it.toMediaAlbum()) }
            }
        }
        return SearchResults(
            tracks = tracks.distinctBy { it.ratingKey },
            artists = artists.distinctBy { it.ratingKey },
            albums = albums.distinctBy { it.ratingKey }
        )
    }

    suspend fun getTrackMetadata(
        baseUrl: String,
        token: String,
        ratingKey: String
    ): MediaTrack? {
        val envelope = getContainer(
            url = buildEndpointUrl(baseUrl, listOf("library", "metadata", ratingKey)),
            token = token
        )
        return envelope.mediaContainer.metadata.firstOrNull()?.toMediaTrack()
    }

    // --- Plex Pass Sonic Analysis, Radio Stations, Ratings, Timeline & Scrobble ---

    suspend fun getSonicallySimilarTracks(
        baseUrl: String,
        token: String,
        ratingKey: String,
        limit: Int = 50,
        maxDistance: Float = 0.25f
    ): List<MediaTrack> {
        val envelope = getContainer(
            url = buildEndpointUrl(
                baseUrl = baseUrl,
                segments = listOf("library", "metadata", ratingKey, "nearest"),
                queryParams = listOf(
                    "limit" to limit.coerceAtLeast(1).toString(),
                    "maxDistance" to maxDistance.toString()
                )
            ),
            token = token
        )
        return envelope.mediaContainer.metadata.map { it.toMediaTrack() }
    }

    suspend fun getSonicallySimilarAlbums(
        baseUrl: String,
        token: String,
        albumRatingKey: String,
        limit: Int = 20
    ): List<MediaAlbum> {
        val envelope = getContainer(
            url = buildEndpointUrl(
                baseUrl = baseUrl,
                segments = listOf("library", "metadata", albumRatingKey, "nearest"),
                queryParams = listOf(
                    "limit" to limit.coerceAtLeast(1).toString()
                )
            ),
            token = token
        )
        return envelope.mediaContainer.metadata.map { it.toMediaAlbum() }
    }

    suspend fun getLibraryStations(
        baseUrl: String,
        token: String,
        sectionId: String
    ): List<MediaStation> {
        val directStations = try {
            val envelope = getContainer(
                url = buildEndpointUrl(
                    baseUrl = baseUrl,
                    segments = listOf("library", "sections", sectionId, "stations")
                ),
                token = token
            )
            SonicRadioHelper.extractStationsFromMetadata(envelope.mediaContainer.metadata)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (err: MediaServerApiException) {
            if (err.statusCode in STATION_FALLBACK_STATUS_CODES) emptyList() else throw err
        }
        if (directStations.isNotEmpty()) return directStations

        val hubsEnvelope = getContainer(
            url = buildEndpointUrl(
                baseUrl = baseUrl,
                segments = listOf("hubs", "sections", sectionId),
                queryParams = listOf("includeStations" to "1")
            ),
            token = token
        )
        return SonicRadioHelper.extractStationsFromHubs(hubsEnvelope.mediaContainer.hubs)
    }

    suspend fun getTracksFromPlayQueue(
        baseUrl: String,
        token: String,
        uri: String,
        shuffle: Boolean = false,
        includeRelated: Boolean = true
    ): List<MediaTrack> {
        val url = buildEndpointUrl(
            baseUrl = baseUrl,
            segments = listOf("playQueues"),
            queryParams = listOf(
                "type" to "audio",
                "own" to "1",
                "repeat" to "0",
                "includeRelated" to if (includeRelated) "1" else "0",
                "shuffle" to if (shuffle) "1" else "0",
                "uri" to uri
            )
        )
        val request = Request.Builder()
            .url(url)
            .header(ProtocolHeaders.ACCEPT, ProtocolHeaders.ACCEPT_JSON)
            .header(ProtocolHeaders.TOKEN, token)
            .post(ByteArray(0).toRequestBody("application/x-www-form-urlencoded".toMediaType()))
            .build()
        val body = executeString(httpClient, request)
        val envelope = json.decodeFromString<MediaContainerEnvelopeDto>(body)
        return envelope.mediaContainer.metadata.map { it.toMediaTrack() }
    }

    suspend fun getRandomLibraryTracks(
        baseUrl: String,
        token: String,
        sectionId: String,
        limit: Int = 100
    ): List<MediaTrack> {
        val envelope = getContainer(
            url = buildEndpointUrl(
                baseUrl = baseUrl,
                segments = listOf("library", "sections", sectionId, "all"),
                queryParams = listOf(
                    "type" to "10",
                    "sort" to "random",
                    "X-Plex-Container-Start" to "0",
                    "X-Plex-Container-Size" to limit.coerceAtLeast(1).toString()
                )
            ),
            token = token
        )
        return envelope.mediaContainer.metadata.map { it.toMediaTrack() }
    }

    suspend fun getTracksByRelativePath(
        baseUrl: String,
        token: String,
        relativePath: String,
        size: Int = 100
    ): List<MediaTrack> {
        val trimmedPath = relativePath.trim()
        require(SonicRadioHelper.isSafeRelativePlexPath(trimmedPath)) {
            "Unsafe station path rejected."
        }
        val base = MediaUrlBuilder.normalizeBaseUrl(baseUrl).toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Invalid server URL")
        val target = "$base$trimmedPath".toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Invalid station path")
        require(ProtocolHeaders.isTokenAllowedForTarget(base, target)) {
            "Station path escaped server origin."
        }
        val withSize = if (target.queryParameter("X-Plex-Container-Size") == null) {
            target.newBuilder()
                .addQueryParameter("X-Plex-Container-Size", size.coerceAtLeast(1).toString())
                .build()
        } else {
            target
        }
        val envelope = getContainer(withSize, token)
        return envelope.mediaContainer.metadata.map { it.toMediaTrack() }
    }

    suspend fun setTrackRating(
        baseUrl: String,
        token: String,
        ratingKey: String,
        rating: Float
    ) {
        val url = buildEndpointUrl(
            baseUrl = baseUrl,
            segments = listOf(":", "rate"),
            queryParams = listOf(
                "key" to ratingKey,
                "identifier" to PLEX_LIBRARY_IDENTIFIER,
                "rating" to rating.toString()
            )
        )
        val request = Request.Builder()
            .url(url)
            .header(ProtocolHeaders.ACCEPT, ProtocolHeaders.ACCEPT_JSON)
            .header(ProtocolHeaders.TOKEN, token)
            .put(ByteArray(0).toRequestBody("application/x-www-form-urlencoded".toMediaType()))
            .build()
        executeString(httpClient, request)
    }

    suspend fun reportTimeline(
        baseUrl: String,
        token: String,
        ratingKey: String,
        state: String,
        timeMs: Long,
        durationMs: Long
    ) {
        val url = buildEndpointUrl(
            baseUrl = baseUrl,
            segments = listOf(":", "timeline"),
            queryParams = listOf(
                "ratingKey" to ratingKey,
                "key" to "/library/metadata/$ratingKey",
                "identifier" to PLEX_LIBRARY_IDENTIFIER,
                "state" to state,
                "time" to timeMs.coerceAtLeast(0L).toString(),
                "duration" to durationMs.coerceAtLeast(0L).toString()
            )
        )
        val request = Request.Builder()
            .url(url)
            .header(ProtocolHeaders.ACCEPT, ProtocolHeaders.ACCEPT_JSON)
            .header(ProtocolHeaders.TOKEN, token)
            .get()
            .build()
        executeString(httpClient, request)
    }

    suspend fun scrobbleTrack(
        baseUrl: String,
        token: String,
        ratingKey: String
    ) {
        val url = buildEndpointUrl(
            baseUrl = baseUrl,
            segments = listOf(":", "scrobble"),
            queryParams = listOf(
                "key" to ratingKey,
                "identifier" to PLEX_LIBRARY_IDENTIFIER
            )
        )
        val request = Request.Builder()
            .url(url)
            .header(ProtocolHeaders.ACCEPT, ProtocolHeaders.ACCEPT_JSON)
            .header(ProtocolHeaders.TOKEN, token)
            .get()
            .build()
        executeString(httpClient, request)
    }

    private suspend fun getContainer(url: HttpUrl, token: String): MediaContainerEnvelopeDto {
        val request = Request.Builder()
            .url(url)
            .header(ProtocolHeaders.ACCEPT, ProtocolHeaders.ACCEPT_JSON)
            .header(ProtocolHeaders.TOKEN, token)
            .get()
            .build()
        val body = executeString(httpClient, request)
        return json.decodeFromString<MediaContainerEnvelopeDto>(body)
    }

    private fun buildEndpointUrl(
        baseUrl: String,
        segments: List<String>,
        queryParams: List<Pair<String, String>> = emptyList()
    ): HttpUrl {
        val parsed = MediaUrlBuilder.normalizeBaseUrl(baseUrl).toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Invalid server URL")
        require(parsed.scheme == "http" || parsed.scheme == "https") {
            "Server URL must start with http:// or https://"
        }
        return parsed.newBuilder().apply {
            segments.forEach { addPathSegment(it) }
            queryParams.forEach { (name, value) -> addQueryParameter(name, value) }
        }.build()
    }

    private suspend fun executeString(client: OkHttpClient, request: Request): String =
        executeCancellable(client, request) { response ->
            val payload = response.body.string()
            if (!response.isSuccessful) {
                val message = when (response.code) {
                    401, 403 -> "Session expired or unauthorized (HTTP ${response.code}). Sign in again."
                    else -> "Server returned HTTP ${response.code} for ${request.url.encodedPath}"
                }
                throw MediaServerApiException(
                    statusCode = response.code,
                    message = message
                )
            }
            payload
        }

    private suspend fun <T> executeCancellable(
        client: OkHttpClient,
        request: Request,
        transform: (Response) -> T
    ): T = suspendCancellableCoroutine { cont ->
        val call = client.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) {
                    cont.resumeWithException(e)
                }
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val result = response.use(transform)
                    if (cont.isActive) {
                        cont.resume(result)
                    }
                } catch (t: Throwable) {
                    if (cont.isActive) {
                        cont.resumeWithException(t)
                    }
                }
            }
        })
    }

    companion object {
        const val DEFAULT_PLAYLIST_PAGE_SIZE = 50
        const val LOCAL_PROBE_TIMEOUT_MS = 3_000L
        const val REMOTE_PROBE_TIMEOUT_MS = 5_000L
        private const val PROBE_PEEK_BYTES = 4_096L
        private const val PLEX_LIBRARY_IDENTIFIER = "com.plexapp.plugins.library"
        private val STATION_FALLBACK_STATUS_CODES = setOf(400, 404, 405, 501)

        val DefaultJson: Json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            isLenient = true
        }

        /**
         * Ordering used during failover (ignores stale reachability flags from prior networks):
         * direct remote HTTPS (`plex.direct`) first, then direct remote HTTP, LAN HTTPS/HTTP,
         * with throttled Plex Relay strictly last.
         */
        val FailoverConnectionComparator: Comparator<SavedServerConnection> = compareBy<SavedServerConnection>(
            { ConnectionHealth.priorityRank(it) },
            { !it.reachable },
            { it.latencyMs }
        )

        val ConnectionComparator: Comparator<SavedServerConnection> = compareBy<SavedServerConnection>(
            { !it.reachable }
        ).thenComparing(FailoverConnectionComparator)

        fun DirectoryDto.toLibrarySection(): LibrarySection = LibrarySection(
            id = key,
            title = TextSanitizer.sanitize(title).ifBlank { "Music" },
            type = type
        )

        fun MetadataDto.toMediaArtist(): MediaArtist = MediaArtist(
            ratingKey = ratingKey,
            title = TextSanitizer.sanitize(title).ifBlank { "Unknown Artist" },
            thumbPath = thumb ?: art,
            summary = summary?.let { TextSanitizer.sanitize(it).takeIf { s -> s.isNotEmpty() } }
        )

        fun MetadataDto.toMediaAlbum(): MediaAlbum = MediaAlbum(
            ratingKey = ratingKey,
            title = TextSanitizer.sanitize(title).ifBlank { "Unknown Album" },
            artistName = TextSanitizer.sanitize(parentTitle ?: grandparentTitle).ifBlank { "Unknown Artist" },
            artistRatingKey = parentRatingKey ?: grandparentRatingKey,
            year = year,
            thumbPath = thumb ?: parentThumb ?: art,
            trackCount = leafCount ?: 0
        )

        fun MetadataDto.toMediaPlaylist(): MediaPlaylist = MediaPlaylist(
            ratingKey = ratingKey,
            title = TextSanitizer.sanitize(title).ifBlank { "Untitled Playlist" },
            thumbPath = thumb ?: art,
            trackCount = leafCount ?: 0,
            durationMs = duration ?: 0L
        )

        fun MetadataDto.toMediaTrack(): MediaTrack {
            val firstMedia = media.firstOrNull()
            val firstPart = firstMedia?.parts?.firstOrNull()
            val audioStream = firstPart?.streams?.firstOrNull { it.streamType == 2 }
                ?: firstPart?.streams?.firstOrNull()
            val container = firstPart?.container?.takeIf { it.isNotBlank() }?.lowercase()
                ?: firstMedia?.container?.takeIf { it.isNotBlank() }?.lowercase()
            val audioCodec = firstMedia?.audioCodec?.takeIf { it.isNotBlank() }?.lowercase()
                ?: audioStream?.codec?.takeIf { it.isNotBlank() }?.lowercase()
            val sanitizedTitle = TextSanitizer.sanitize(title).ifBlank { "Untitled Track" }
            val sanitizedArtist = TextSanitizer.sanitize(originalTitle).ifBlank {
                TextSanitizer.sanitize(grandparentTitle).ifBlank { "Unknown Artist" }
            }
            val sanitizedAlbum = TextSanitizer.sanitize(parentTitle).ifBlank { "Unknown Album" }
            return MediaTrack(
                ratingKey = ratingKey,
                title = sanitizedTitle,
                artist = sanitizedArtist,
                album = sanitizedAlbum,
                albumRatingKey = parentRatingKey,
                artistRatingKey = grandparentRatingKey,
                durationMs = duration ?: firstMedia?.duration ?: firstPart?.duration ?: 0L,
                trackNumber = index,
                thumbPath = thumb ?: parentThumb ?: grandparentThumb,
                partKey = firstPart?.key.orEmpty(),
                container = container,
                audioCodec = audioCodec,
                sizeBytes = firstPart?.size,
                bitrateKbps = firstMedia?.bitrate ?: audioStream?.bitrate,
                gainDb = audioStream?.parseGainDb(),
                userRating = userRating
            )
        }
    }
}

/**
 * Sanitizes Plex metadata strings: strips ASCII control chars, removes replacement boxes (`\uFFFD`),
 * and recovers Latin-1-misdecoded UTF-8 sequences without mutating genuine accented text.
 */
object TextSanitizer {
    private val CONTROL_CHARS = Regex("[\\u0000-\\u001F\\u007F]")
    private val REPLACEMENT_CHAR = "\uFFFD"
    private val MULTI_SPACE = Regex("\\s{2,}")

    fun sanitize(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        val withoutControl = raw.replace(CONTROL_CHARS, "")
        val recovered = tryRecoverUtf8FromLatin1(withoutControl)
        return recovered
            .replace(REPLACEMENT_CHAR, "")
            .replace(MULTI_SPACE, " ")
            .trim()
    }

    private fun tryRecoverUtf8FromLatin1(input: String): String {
        var hasHighLatin1 = false
        for (ch in input) {
            if (ch.code > 0xFF) return input
            if (ch.code >= 0x80) hasHighLatin1 = true
        }
        if (!hasHighLatin1) return input
        return try {
            val bytes = input.toByteArray(StandardCharsets.ISO_8859_1)
            val decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            val decoded = decoder.decode(ByteBuffer.wrap(bytes)).toString()
            if (decoded.length < input.length && !decoded.contains('\uFFFD')) {
                decoded
            } else {
                input
            }
        } catch (_: CharacterCodingException) {
            input
        }
    }
}
