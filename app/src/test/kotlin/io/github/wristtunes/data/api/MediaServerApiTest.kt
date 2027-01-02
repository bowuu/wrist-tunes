package io.github.wristtunes.data.api

import io.github.wristtunes.data.model.AppSettings
import io.github.wristtunes.data.model.DownloadQuality
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.model.SavedServer
import io.github.wristtunes.data.model.SavedServerConnection
import io.github.wristtunes.data.model.StreamQuality
import io.github.wristtunes.data.repository.ServerAuthRepository
import java.io.IOException
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MediaServerApiTest {

    private lateinit var server: MockWebServer
    private lateinit var api: MediaServerApi

    private fun readFixture(name: String): String =
        requireNotNull(javaClass.classLoader?.getResource("fixtures/$name")) {
            "Missing test fixture: $name"
        }.readText()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val interceptor = AuthHeaderInterceptor(
            clientIdentifierProvider = { "test-client-uuid" },
            tokenProvider = { "header-token-xyz" },
            deviceNameProvider = { "Smartwatch" },
            versionProvider = { "0.1.0" }
        )
        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .build()
        api = MediaServerApi(
            httpClient = client,
            accountBaseUrl = server.url("/").toString().trimEnd('/')
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `createPin and pollPin parse fixtures and send neutral protocol headers`() = runTest {
        server.enqueue(MockResponse().setBody(readFixture("pin_pending.json")).setResponseCode(200))
        server.enqueue(MockResponse().setBody(readFixture("pin_claimed.json")).setResponseCode(200))

        val challenge = api.createPin()
        assertEquals(987654321L, challenge.id)
        assertEquals("K7QM", challenge.code)

        val pinReq = server.takeRequest()
        assertEquals("POST", pinReq.method)
        assertEquals("/api/v2/pins?strong=false", pinReq.path)
        assertEquals("application/json", pinReq.getHeader(ProtocolHeaders.ACCEPT))
        assertEquals("WristTunes", pinReq.getHeader(ProtocolHeaders.PRODUCT))
        assertEquals("Android", pinReq.getHeader(ProtocolHeaders.PLATFORM))
        assertEquals("Smartwatch", pinReq.getHeader(ProtocolHeaders.DEVICE_NAME))
        assertEquals("test-client-uuid", pinReq.getHeader(ProtocolHeaders.CLIENT_IDENTIFIER))

        val poll = api.pollPin(challenge.id)
        assertEquals("sample-account-token-abc", poll.authToken)
        val pollReq = server.takeRequest()
        assertEquals("GET", pollReq.method)
        assertEquals("/api/v2/pins/987654321", pollReq.path)
    }

    @Test
    fun `fetchResources filters to server providers only`() = runTest {
        server.enqueue(MockResponse().setBody(readFixture("resources.json")).setResponseCode(200))

        val resources = api.fetchResources("acct-token")
        assertEquals(2, resources.size)
        assertEquals("srv-owned-001", resources[0].clientIdentifier)
        assertEquals("srv-token-001", resources[0].accessToken)
        assertTrue(resources[0].owned)
        assertEquals("srv-shared-003", resources[1].clientIdentifier)
        assertFalse(resources[1].owned)

        val req = server.takeRequest()
        assertEquals("acct-token", req.getHeader(ProtocolHeaders.TOKEN))
        assertFalse(req.path.orEmpty().contains("acct-token"))
    }

    @Test
    fun `music sections albums and tracks parse cleanly`() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/library/sections" -> MockResponse().setBody(readFixture("sections.json"))
                    "/library/sections/4/recentlyAdded?type=9" -> MockResponse().setBody(readFixture("albums.json"))
                    "/library/metadata/50/children" -> MockResponse().setBody(readFixture("tracks.json"))
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val base = server.url("/").toString().trimEnd('/')
        val sections = api.getMusicSections(base, "srv-token")
        assertEquals(1, sections.size)
        assertEquals("4", sections.first().id)
        assertEquals("Music", sections.first().title)

        val albums = api.getRecentlyAddedAlbums(base, "srv-token", "4")
        assertEquals(1, albums.size)
        assertEquals("Night Drive", albums.first().title)
        assertEquals("Echo Harbor", albums.first().artistName)
        assertEquals(2025, albums.first().year)

        val tracks = api.getAlbumTracks(base, "srv-token", "50")
        assertEquals(2, tracks.size)
        assertEquals("Signal Dawn", tracks[0].title)
        assertEquals("Echo Harbor", tracks[0].artist)
        assertEquals("/library/parts/8001/1700000001/file.flac", tracks[0].partKey)
        assertEquals("flac", tracks[0].container)
        assertEquals("flac", tracks[0].audioCodec)
        assertEquals(980, tracks[0].bitrateKbps)
        assertEquals(-5.25f, tracks[0].gainDb!!, 0.001f)
        assertEquals("Echo Harbor (Live)", tracks[1].artist)
        assertEquals("mp3", tracks[1].audioCodec)
        assertEquals(320, tracks[1].bitrateKbps)
        assertEquals(2.4f, tracks[1].gainDb!!, 0.001f)
    }

    @Test
    fun `url builder never leaks tokens in query string`() {
        val track = MediaTrack(
            ratingKey = "101",
            title = "Signal Dawn",
            artist = "Echo Harbor",
            album = "Night Drive",
            partKey = "/library/parts/8001/1700000001/file.flac",
            container = "flac",
            audioCodec = "flac",
            bitrateKbps = 980
        )

        val transcodeUrl = MediaUrlBuilder.buildStreamUrl(
            baseUrl = "https://media.example.test:32400/",
            track = track,
            quality = StreamQuality.HIGH,
            sessionId = "sess-1",
            clientIdentifier = "client-abc"
        )
        assertTrue(transcodeUrl.startsWith("https://media.example.test:32400/music/:/transcode/universal/start.ogg?"))
        assertTrue(transcodeUrl.contains("maxAudioBitrate=192"))
        assertTrue(transcodeUrl.contains("musicBitrate=192"))
        assertTrue(transcodeUrl.contains("directPlay=0"))
        assertTrue(transcodeUrl.contains("directStream=0"))
        assertTrue(transcodeUrl.contains("hasMDE=1"))
        assertTrue(transcodeUrl.contains("X-Plex-Client-Identifier=client-abc"))
        assertTrue(transcodeUrl.contains("X-Plex-Product=WristTunes"))
        assertTrue(transcodeUrl.contains("X-Plex-Platform=Android"))
        assertTrue(transcodeUrl.contains("X-Plex-Client-Profile-Extra="))
        assertFalse(transcodeUrl.contains("X-Plex-Token"))

        val directUrl = MediaUrlBuilder.buildStreamUrl(
            baseUrl = "https://media.example.test:32400/",
            track = track,
            quality = StreamQuality.ORIGINAL
        )
        assertEquals(
            "https://media.example.test:32400/library/parts/8001/1700000001/file.flac",
            directUrl
        )

        val downloadUrl = MediaUrlBuilder.buildDownloadUrl(
            baseUrl = "http://192.168.1.50:32400",
            track = track,
            quality = DownloadQuality.EFFICIENT,
            sessionId = "dl-1",
            clientIdentifier = "client-abc"
        )
        assertTrue(downloadUrl.startsWith("http://192.168.1.50:32400/music/:/transcode/universal/start.ogg?"))
        assertTrue(downloadUrl.contains("maxAudioBitrate=128"))
        assertFalse(downloadUrl.contains("Token"))

        val artUrl = MediaUrlBuilder.buildArtworkUrl(
            baseUrl = "http://192.168.1.50:32400",
            thumbPath = "/library/metadata/50/thumb/123"
        )
        assertNotNull(artUrl)
        assertTrue(artUrl!!.contains("/photo/:/transcode"))
        assertTrue(artUrl.contains("width=${MediaUrlBuilder.DEFAULT_ARTWORK_SIZE_PX}"))
        assertTrue(artUrl.contains("height=${MediaUrlBuilder.DEFAULT_ARTWORK_SIZE_PX}"))
        assertFalse(artUrl.contains("X-Plex-Token"))

        val backdropUrl = MediaUrlBuilder.buildArtworkUrl(
            baseUrl = "https://1-2-3-4.abc.plex.direct:32400/",
            thumbPath = "  library/metadata/99/thumb/456  ",
            sizePx = MediaUrlBuilder.BACKDROP_ARTWORK_SIZE_PX
        )
        assertEquals(
            "https://1-2-3-4.abc.plex.direct:32400/photo/:/transcode?width=${MediaUrlBuilder.BACKDROP_ARTWORK_SIZE_PX}&height=${MediaUrlBuilder.BACKDROP_ARTWORK_SIZE_PX}&minSize=1&upscale=1&url=%2Flibrary%2Fmetadata%2F99%2Fthumb%2F456",
            backdropUrl
        )
        assertFalse(backdropUrl!!.contains("X-Plex-Token"))
        assertEquals(
            "https://cdn.example.test/cover.jpg",
            MediaUrlBuilder.buildArtworkUrl("https://1-2-3-4.abc.plex.direct:32400", " https://cdn.example.test/cover.jpg ")
        )
        assertNull(MediaUrlBuilder.buildArtworkUrl("http://192.168.1.50:32400", "   "))
        assertNull(MediaUrlBuilder.buildArtworkUrl("http://192.168.1.50:32400", null))
    }

    @Test
    fun `connection comparator prefers direct remote then lan then throttled relay`() {
        val unreachable = SavedServerConnection(
            uri = "https://down.example.test:32400", local = false, relay = false, reachable = false, latencyMs = 1
        )
        val lanHttp = SavedServerConnection(
            uri = "http://192.168.1.50:32400", local = true, relay = false, reachable = true, latencyMs = 2
        )
        val lanHttps = SavedServerConnection(
            uri = "https://192-168-1-50.example.test:32400", local = true, relay = false, reachable = true, latencyMs = 3
        )
        val relay = SavedServerConnection(
            uri = "https://relay.example.test:443", local = false, relay = true, reachable = true, latencyMs = 50
        )
        val remoteHttp = SavedServerConnection(
            uri = "http://remote.example.test:32400", local = false, relay = false, reachable = true, latencyMs = 40
        )
        val remoteHttps = SavedServerConnection(
            uri = "https://direct.example.test:32400", local = false, relay = false, reachable = true, latencyMs = 60
        )

        val sorted = listOf(unreachable, lanHttp, lanHttps, relay, remoteHttp, remoteHttps)
            .sortedWith(MediaServerApi.ConnectionComparator)
        assertEquals(remoteHttps.uri, sorted[0].uri)
        assertEquals(remoteHttp.uri, sorted[1].uri)
        assertEquals(lanHttps.uri, sorted[2].uri)
        assertEquals(lanHttp.uri, sorted[3].uri)
        assertEquals(relay.uri, sorted[4].uri)
        assertEquals(unreachable.uri, sorted[5].uri)
    }

    @Test
    fun `failover helpers order remote first regardless of stale reachability and skip 4xx`() {
        val lan = SavedServerConnection(
            uri = "http://192.168.1.50:32400", local = true, relay = false, reachable = true, latencyMs = 2
        )
        val relay = SavedServerConnection(
            uri = "https://relay.example.test:443", local = false, relay = true, reachable = false, latencyMs = Long.MAX_VALUE
        )
        val remoteHttps = SavedServerConnection(
            uri = "https://direct.example.test:32400", local = false, relay = false, reachable = false, latencyMs = Long.MAX_VALUE
        )
        val settings = AppSettings(
            activeServerId = "srv-1",
            activeBaseUrl = "http://192.168.1.50:32400",
            activeToken = "tok",
            savedServers = listOf(
                SavedServer(
                    clientIdentifier = "srv-1",
                    name = "Home",
                    accessToken = "tok",
                    owned = true,
                    connections = listOf(lan, relay, remoteHttps)
                )
            )
        )

        val candidates = ServerAuthRepository.orderedFailoverCandidates(
            settings = settings,
            excludeBaseUrls = setOf("http://192.168.1.50:32400")
        )
        assertEquals(listOf(remoteHttps.uri, relay.uri), candidates.map { it.uri })

        assertTrue(ServerAuthRepository.isFailoverEligible(IOException("timeout")))
        assertTrue(ServerAuthRepository.isFailoverEligible(MediaServerApiException(502, "bad gateway")))
        assertFalse(ServerAuthRepository.isFailoverEligible(MediaServerApiException(401, "unauthorized")))
        assertFalse(ServerAuthRepository.isFailoverEligible(MediaServerApiException(404, "not found")))
    }

    @Test
    fun `executeAcrossCandidates fails over on IO error and stops immediately on 401`() = runTest {
        val calls = mutableListOf<String>()
        val (value, winningUrl) = ServerAuthRepository.executeAcrossCandidates(
            candidates = listOf("https://dead.example.test:32400", "http://192.168.1.50:32400"),
            token = "tok"
        ) { url, _ ->
            calls.add(url)
            if (url.startsWith("https://dead")) throw IOException("unreachable")
            "ok"
        }
        assertEquals("ok", value)
        assertEquals("http://192.168.1.50:32400", winningUrl)
        assertEquals(2, calls.size)

        val authCalls = mutableListOf<String>()
        val authErr = runCatching {
            ServerAuthRepository.executeAcrossCandidates(
                candidates = listOf("https://primary.example.test:32400", "http://192.168.1.50:32400"),
                token = "tok"
            ) { url, _ ->
                authCalls.add(url)
                throw MediaServerApiException(401, "unauthorized")
            }
        }.exceptionOrNull()
        assertTrue(authErr is MediaServerApiException)
        assertEquals(1, authCalls.size)
    }

    @Test
    fun `findBestReachableCandidate prefers direct remote over faster local and local over relay`() = runTest {
        val backupServer = MockWebServer()
        backupServer.start()
        try {
            server.enqueue(MockResponse().setBody(readFixture("sections.json")).setResponseCode(200))
            backupServer.enqueue(MockResponse().setBody(readFixture("sections.json")).setResponseCode(200))

            val localBackup = SavedServerConnection(
                uri = backupServer.url("/").toString().trimEnd('/'),
                local = true,
                relay = false
            )
            val remoteDirect = SavedServerConnection(
                uri = server.url("/").toString().trimEnd('/'),
                local = false,
                relay = false
            )
            val winner = ServerAuthRepository.findBestReachableCandidate(
                candidates = listOf(localBackup, remoteDirect),
                token = "srv-token",
                api = api
            )
            assertNotNull(winner)
            assertEquals(remoteDirect.uri, winner!!.uri)

            server.enqueue(MockResponse().setBody(readFixture("sections.json")).setResponseCode(200))
            backupServer.enqueue(MockResponse().setBody(readFixture("sections.json")).setResponseCode(200))
            val relayFallback = SavedServerConnection(
                uri = server.url("/").toString().trimEnd('/'),
                local = false,
                relay = true
            )
            val directVsRelay = ServerAuthRepository.findBestReachableCandidate(
                candidates = listOf(relayFallback, localBackup),
                token = "srv-token",
                api = api
            )
            assertNotNull(directVsRelay)
            assertEquals(localBackup.uri, directVsRelay!!.uri)
        } finally {
            backupServer.shutdown()
        }
    }

    @Test
    fun `sameOrigin and rebaseUrl normalize default ports and ignore file uris`() {
        assertTrue(MediaUrlBuilder.sameOrigin("https://relay.example.test:443", "https://relay.example.test/"))
        assertFalse(MediaUrlBuilder.sameOrigin("https://relay.example.test:443", "http://relay.example.test:80"))
        assertEquals(
            "https://relay.example.test/music/:/transcode/universal/start.mp3?path=%2Flibrary%2Fmetadata%2F101&session=s1",
            MediaUrlBuilder.rebaseUrl(
                "http://192.168.1.50:32400/music/:/transcode/universal/start.mp3?path=%2Flibrary%2Fmetadata%2F101&session=s1",
                "https://relay.example.test:443/"
            )
        )
        assertNull(MediaUrlBuilder.rebaseUrl("file:///data/user/0/app/music/101.mp3", "https://relay.example.test"))
    }

    @Test
    fun `resolveDeviceName falls back to Smartwatch when blank`() {
        assertEquals("Smartwatch", ProtocolHeaders.resolveDeviceName(null))
        assertEquals("Smartwatch", ProtocolHeaders.resolveDeviceName("   "))
        assertEquals("Watch Model 7", ProtocolHeaders.resolveDeviceName("Watch Model 7"))
    }

    @Test
    fun `token origin scoping blocks cross-origin and https downgrade`() {
        val serverHttp = "http://192.168.1.50:32400".toHttpUrl()
        val serverHttpDefault = "http://192.168.1.50".toHttpUrl()
        val serverHttps = "https://media.example.test:32400".toHttpUrl()
        assertTrue(ProtocolHeaders.isTokenAllowedForTarget(serverHttp, "http://192.168.1.50:32400/library/sections".toHttpUrl()))
        assertTrue(ProtocolHeaders.isTokenAllowedForTarget(serverHttp, "https://192.168.1.50/library/sections".toHttpUrl()))
        assertTrue(ProtocolHeaders.isTokenAllowedForTarget(serverHttp, "https://192.168.1.50:32400/library/sections".toHttpUrl()))
        assertFalse(ProtocolHeaders.isTokenAllowedForTarget(serverHttp, "https://192.168.1.50:8443/library/sections".toHttpUrl()))
        assertTrue(ProtocolHeaders.isTokenAllowedForTarget(serverHttpDefault, "https://192.168.1.50:443/library/sections".toHttpUrl()))
        assertFalse(ProtocolHeaders.isTokenAllowedForTarget(serverHttpDefault, "https://192.168.1.50:8443/library/sections".toHttpUrl()))
        assertFalse(ProtocolHeaders.isTokenAllowedForTarget(serverHttps, "http://media.example.test:32400/library/sections".toHttpUrl()))
        assertFalse(ProtocolHeaders.isTokenAllowedForTarget(serverHttps, "https://media.example.test:8443/library/sections".toHttpUrl()))
        assertFalse(ProtocolHeaders.isTokenAllowedForTarget(serverHttps, "https://other.example.test:32400/library/sections".toHttpUrl()))
    }

    @Test
    fun `ambient token is attached only to active server origin and stripped on cross-origin redirect`() {
        val otherServer = MockWebServer()
        otherServer.start()
        try {
            val interceptor = AuthHeaderInterceptor(
                clientIdentifierProvider = { "test-client-uuid" },
                tokenProvider = { "secret-ambient-token" },
                activeBaseUrlProvider = { server.url("/").toString().trimEnd('/') },
                deviceNameProvider = { "Smartwatch" },
                versionProvider = { "0.1.0" }
            )
            val scopedClient = OkHttpClient.Builder()
                .addInterceptor(interceptor)
                .addNetworkInterceptor(CrossOriginRedirectTokenGuard())
                .build()

            // 1. Direct request to active server origin receives token.
            server.enqueue(MockResponse().setBody("{}").setResponseCode(200))
            scopedClient.newCall(Request.Builder().url(server.url("/library/sections")).build()).execute().use {}
            assertEquals("secret-ambient-token", server.takeRequest().getHeader(ProtocolHeaders.TOKEN))

            // 2. Direct request to another origin (e.g. external artwork or plex.tv PIN) must NOT receive ambient token.
            otherServer.enqueue(MockResponse().setBody("{}").setResponseCode(200))
            scopedClient.newCall(Request.Builder().url(otherServer.url("/art.jpg")).build()).execute().use {}
            assertNull(otherServer.takeRequest().getHeader(ProtocolHeaders.TOKEN))

            // 3. Cross-origin redirect from active server must strip X-Plex-Token.
            server.enqueue(
                MockResponse()
                    .setResponseCode(302)
                    .addHeader("Location", otherServer.url("/redirected.mp3").toString())
            )
            otherServer.enqueue(MockResponse().setBody("ok").setResponseCode(200))
            scopedClient.newCall(Request.Builder().url(server.url("/start")).build()).execute().use {}
            assertEquals("secret-ambient-token", server.takeRequest().getHeader(ProtocolHeaders.TOKEN))
            assertNull(otherServer.takeRequest().getHeader(ProtocolHeaders.TOKEN))
        } finally {
            otherServer.shutdown()
        }
    }

    @Test
    fun `probeConnection rejects captive portal html and malformed urls safely`() = runTest {
        server.enqueue(MockResponse().setBody("<html>Wi-Fi Login</html>").setResponseCode(200))
        server.enqueue(MockResponse().setBody(readFixture("sections.json")).setResponseCode(200))

        val base = server.url("/").toString().trimEnd('/')
        assertFalse(api.probeConnection(base, "srv-token"))
        assertTrue(api.probeConnection(base, "srv-token"))
        assertFalse(api.probeConnection("not-a-valid-url", "srv-token"))
        assertFalse(api.probeConnection("ftp://example.test:21", "srv-token"))
    }

    @Test
    fun `album tracks encodes path segments with reserved characters`() = runTest {
        server.enqueue(MockResponse().setBody(readFixture("tracks.json")).setResponseCode(200))
        val base = server.url("/").toString().trimEnd('/')

        api.getAlbumTracks(base, "srv-token", "50/extra?x=1")
        val req = server.takeRequest()
        assertEquals("/library/metadata/50%2Fextra%3Fx=1/children", req.requestUrl?.encodedPath)
    }

    @Test
    fun `getPlaylistTracksPage sends pagination query params and reads totalSize`() = runTest {
        val body = """
            {
              "MediaContainer": {
                "size": 2,
                "totalSize": 420,
                "Metadata": [
                  {
                    "ratingKey": "101",
                    "title": "Koe",
                    "grandparentTitle": "yutori",
                    "parentTitle": "Single",
                    "duration": 180000
                  },
                  {
                    "ratingKey": "102",
                    "title": "answer",
                    "grandparentTitle": "yutori",
                    "parentTitle": "Single",
                    "duration": 200000
                  }
                ]
              }
            }
        """.trimIndent()
        server.enqueue(MockResponse().setBody(body).setResponseCode(200))
        val base = server.url("/").toString().trimEnd('/')

        val page = api.getPlaylistTracksPage(base, "srv-token", "99", start = 50, size = 50)
        assertEquals(2, page.tracks.size)
        assertEquals(420, page.totalSize)
        assertEquals(50, page.offset)
        assertEquals("Koe", page.tracks[0].title)
        assertEquals("yutori", page.tracks[0].artist)

        val req = server.takeRequest()
        assertEquals("/playlists/99/items", req.requestUrl?.encodedPath)
        assertEquals("50", req.requestUrl?.queryParameter("X-Plex-Container-Start"))
        assertEquals("50", req.requestUrl?.queryParameter("X-Plex-Container-Size"))
    }

    @Test
    fun `verified origin allowlist permits only active server origins and blocks untrusted hosts ports and github`() {
        val activeServer = SavedServer(
            clientIdentifier = "srv-active",
            name = "Home",
            accessToken = "tok-active",
            owned = true,
            connections = listOf(
                SavedServerConnection("https://98-45-12-10.abc.plex.direct:32400", local = false, relay = false),
                SavedServerConnection("https://relay-xyz.plex.services:443", local = false, relay = true),
                SavedServerConnection("http://192.168.1.50:32400", local = true, relay = false)
            )
        )
        val otherServer = SavedServer(
            clientIdentifier = "srv-other",
            name = "Friend",
            accessToken = "tok-other",
            owned = false,
            connections = listOf(
                SavedServerConnection("https://203-0-113-5.other.plex.direct:32400", local = false, relay = false)
            )
        )
        val origins = ProtocolHeaders.buildVerifiedOrigins(
            activeBaseUrl = "https://98-45-12-10.abc.plex.direct:32400",
            activeServerId = "srv-active",
            savedServers = listOf(activeServer, otherServer)
        )
        val activeBase = "https://98-45-12-10.abc.plex.direct:32400".toHttpUrl()

        // Active origin + previous verified connections of same server are allowed.
        assertTrue(ProtocolHeaders.isTokenAllowedForTarget("https://98-45-12-10.abc.plex.direct:32400/library/sections".toHttpUrl(), activeBase, origins))
        assertTrue(ProtocolHeaders.isTokenAllowedForTarget("https://relay-xyz.plex.services/music/start.ogg".toHttpUrl(), activeBase, origins))
        assertTrue(ProtocolHeaders.isTokenAllowedForTarget("http://192.168.1.50:32400/library/parts/1/file.flac".toHttpUrl(), activeBase, origins))

        // Untrusted hosts, other servers, port mismatches, scheme downgrades, and GitHub are strictly blocked.
        assertFalse(ProtocolHeaders.isTokenAllowedForTarget("https://203-0-113-5.other.plex.direct:32400/library/sections".toHttpUrl(), activeBase, origins))
        assertFalse(ProtocolHeaders.isTokenAllowedForTarget("https://api.github.com/repos/bowuu/wrist-tunes/releases".toHttpUrl(), activeBase, origins))
        assertFalse(ProtocolHeaders.isTokenAllowedForTarget("https://github.com/bowuu/wrist-tunes".toHttpUrl(), activeBase, origins))
        assertFalse(ProtocolHeaders.isTokenAllowedForTarget("https://evil.example.test/steal".toHttpUrl(), activeBase, origins))
        assertFalse(ProtocolHeaders.isTokenAllowedForTarget("https://98-45-12-10.abc.plex.direct:8443/library/sections".toHttpUrl(), activeBase, origins))
        assertFalse(ProtocolHeaders.isTokenAllowedForTarget("http://98-45-12-10.abc.plex.direct:32400/library/sections".toHttpUrl(), activeBase, origins))
        assertFalse(ProtocolHeaders.isTokenAllowedForTarget("https://relay-xyz.plex.services:8443/music/start.ogg".toHttpUrl(), activeBase, origins))
        assertFalse(ProtocolHeaders.isTokenAllowedForTarget("http://relay-xyz.plex.services/music/start.ogg".toHttpUrl(), activeBase, origins))
        assertFalse(ProtocolHeaders.isTokenAllowedForTarget("https://plex.tv/api/v2/pins".toHttpUrl(), activeBase, origins))

        // Cleared on sign-out (blank activeBaseUrl).
        assertTrue(ProtocolHeaders.buildVerifiedOrigins("", "srv-active", listOf(activeServer)).isEmpty())
        assertFalse(ProtocolHeaders.isTokenAllowedForTarget("https://relay-xyz.plex.services/music/start.ogg".toHttpUrl(), null, origins))
    }

    @Test
    fun `auth interceptor attaches token to previous verified origin during handoff and strips on unexpected redirect`() {
        val relayServer = MockWebServer()
        val thirdPartyServer = MockWebServer()
        relayServer.start()
        thirdPartyServer.start()
        try {
            val activeOrigin = server.url("/").toString().trimEnd('/')
            val relayOrigin = relayServer.url("/").toString().trimEnd('/')
            var signedIn = true
            val interceptor = AuthHeaderInterceptor(
                clientIdentifierProvider = { "test-client-uuid" },
                tokenProvider = { if (signedIn) "active-secret" else "" },
                activeBaseUrlProvider = { if (signedIn) activeOrigin else "" },
                allowedOriginsProvider = {
                    if (signedIn) setOf(
                        requireNotNull(ProtocolHeaders.normalizeOrigin(activeOrigin)),
                        requireNotNull(ProtocolHeaders.normalizeOrigin(relayOrigin))
                    ) else emptySet()
                },
                deviceNameProvider = { "Smartwatch" },
                versionProvider = { "0.9.10" }
            )
            val scopedClient = OkHttpClient.Builder()
                .addInterceptor(interceptor)
                .addNetworkInterceptor(CrossOriginRedirectTokenGuard())
                .build()

            // Active origin allowed.
            server.enqueue(MockResponse().setBody("{}").setResponseCode(200))
            scopedClient.newCall(Request.Builder().url(server.url("/library/sections")).build()).execute().use {}
            assertEquals("active-secret", server.takeRequest().getHeader(ProtocolHeaders.TOKEN))

            // Previous verified origin (e.g. Relay finishing current song after Retest Direct) allowed.
            relayServer.enqueue(MockResponse().setBody("audio").setResponseCode(200))
            scopedClient.newCall(Request.Builder().url(relayServer.url("/music/stream")).build()).execute().use {}
            assertEquals("active-secret", relayServer.takeRequest().getHeader(ProtocolHeaders.TOKEN))

            // Third-party host blocked.
            thirdPartyServer.enqueue(MockResponse().setBody("{}").setResponseCode(200))
            scopedClient.newCall(Request.Builder().url(thirdPartyServer.url("/repos")).build()).execute().use {}
            assertNull(thirdPartyServer.takeRequest().getHeader(ProtocolHeaders.TOKEN))

            // Redirect from previous verified origin to third-party host strips token.
            relayServer.enqueue(
                MockResponse()
                    .setResponseCode(302)
                    .addHeader("Location", thirdPartyServer.url("/leak").toString())
            )
            thirdPartyServer.enqueue(MockResponse().setBody("ok").setResponseCode(200))
            scopedClient.newCall(Request.Builder().url(relayServer.url("/music/start")).build()).execute().use {}
            assertEquals("active-secret", relayServer.takeRequest().getHeader(ProtocolHeaders.TOKEN))
            assertNull(thirdPartyServer.takeRequest().getHeader(ProtocolHeaders.TOKEN))

            // Signed out blocks previous verified origin too.
            signedIn = false
            relayServer.enqueue(MockResponse().setBody("audio").setResponseCode(200))
            scopedClient.newCall(Request.Builder().url(relayServer.url("/music/after-logout")).build()).execute().use {}
            assertNull(relayServer.takeRequest().getHeader(ProtocolHeaders.TOKEN))
        } finally {
            relayServer.shutdown()
            thirdPartyServer.shutdown()
        }
    }

    @Test
    fun `orderedFailoverCandidates skips private RFC1918 link-local and dot local hosts on cellular only`() {
        val lan192 = SavedServerConnection("http://192.168.1.50:32400", local = true, relay = false)
        val lan10 = SavedServerConnection("http://10.0.0.8:32400", local = true, relay = false)
        val lan172 = SavedServerConnection("http://172.16.4.2:32400", local = true, relay = false)
        val linkLocal = SavedServerConnection("http://169.254.1.2:32400", local = true, relay = false)
        val mdns = SavedServerConnection("http://plex.local:32400", local = true, relay = false)
        val dashedLan = SavedServerConnection("https://192-168-1-50.abc.plex.direct:32400", local = true, relay = false)
        val publicDirect = SavedServerConnection("https://98-45-12-10.abc.plex.direct:32400", local = false, relay = false)
        val relay = SavedServerConnection("https://xyz.plex.services:443", local = false, relay = true)
        val settings = AppSettings(
            activeServerId = "srv-1",
            activeBaseUrl = relay.uri,
            activeToken = "tok",
            savedServers = listOf(
                SavedServer(
                    clientIdentifier = "srv-1",
                    name = "Home",
                    accessToken = "tok",
                    owned = true,
                    connections = listOf(lan192, lan10, lan172, linkLocal, mdns, dashedLan, publicDirect, relay)
                )
            )
        )

        val cellularCandidates = ServerAuthRepository.orderedFailoverCandidates(
            settings = settings,
            skipLanOnCellular = true
        )
        assertEquals(listOf(publicDirect.uri, relay.uri), cellularCandidates.map { it.uri })

        val wifiCandidates = ServerAuthRepository.orderedFailoverCandidates(
            settings = settings,
            skipLanOnCellular = false
        )
        assertEquals(8, wifiCandidates.size)
        assertTrue(wifiCandidates.any { it.uri == lan192.uri })
    }

    @Test
    fun `validateManualServerUrl normalizes valid urls and rejects query fragment or credentials`() {
        assertEquals(
            "https://media.example.test:32400",
            ServerAuthRepository.validateManualServerUrl("  https://media.example.test:32400/  ")
        )
        assertEquals(
            "http://192.168.1.50:32400/plex",
            ServerAuthRepository.validateManualServerUrl("http://192.168.1.50:32400/plex/")
        )
        val rejected = listOf(
            "",
            "ftp://media.example.test:21",
            "http://192.168.1.50:32400/?X-Plex-Token=leak",
            "https://media.example.test:32400/#section",
            "http://user:pass@192.168.1.50:32400"
        )
        rejected.forEach { raw ->
            assertTrue(
                "Expected rejection for '$raw'",
                runCatching { ServerAuthRepository.validateManualServerUrl(raw) }.isFailure
            )
        }
    }
}
