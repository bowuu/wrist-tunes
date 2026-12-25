package io.github.wristtunes.data.api

import io.github.wristtunes.data.model.DownloadQuality
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.model.StreamQuality
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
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
        assertEquals("Echo Harbor (Live)", tracks[1].artist)
    }

    @Test
    fun `url builder never leaks tokens in query string`() {
        val track = MediaTrack(
            ratingKey = "101",
            title = "Signal Dawn",
            artist = "Echo Harbor",
            album = "Night Drive",
            partKey = "/library/parts/8001/1700000001/file.flac"
        )

        val transcodeUrl = MediaUrlBuilder.buildStreamUrl(
            baseUrl = "https://media.example.test:32400/",
            track = track,
            quality = StreamQuality.LTE_128,
            sessionId = "sess-1"
        )
        assertTrue(transcodeUrl.startsWith("https://media.example.test:32400/music/:/transcode/universal/start.mp3?"))
        assertTrue(transcodeUrl.contains("maxAudioBitrate=128"))
        assertTrue(transcodeUrl.contains("directPlay=0"))
        assertTrue(transcodeUrl.contains("directStream=0"))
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
            quality = DownloadQuality.DATA_SAVER_128,
            sessionId = "dl-1"
        )
        assertTrue(downloadUrl.contains("maxAudioBitrate=128"))
        assertFalse(downloadUrl.contains("Token"))

        val artUrl = MediaUrlBuilder.buildArtworkUrl(
            baseUrl = "http://192.168.1.50:32400",
            thumbPath = "/library/metadata/50/thumb/123"
        )
        assertNotNull(artUrl)
        assertTrue(artUrl!!.contains("/photo/:/transcode"))
        assertNull(MediaUrlBuilder.buildArtworkUrl("http://192.168.1.50:32400", null))
    }

    @Test
    fun `connection comparator prefers reachable direct https then http then relay`() {
        val unreachable = io.github.wristtunes.data.model.SavedServerConnection(
            uri = "https://down.example.test:32400", local = false, relay = false, reachable = false, latencyMs = 1
        )
        val relay = io.github.wristtunes.data.model.SavedServerConnection(
            uri = "https://relay.example.test:443", local = false, relay = true, reachable = true, latencyMs = 10
        )
        val lanHttp = io.github.wristtunes.data.model.SavedServerConnection(
            uri = "http://192.168.1.50:32400", local = true, relay = false, reachable = true, latencyMs = 5
        )
        val directHttps = io.github.wristtunes.data.model.SavedServerConnection(
            uri = "https://direct.example.test:32400", local = false, relay = false, reachable = true, latencyMs = 30
        )

        val sorted = listOf(unreachable, relay, lanHttp, directHttps)
            .sortedWith(MediaServerApi.ConnectionComparator)
        assertEquals(directHttps.uri, sorted[0].uri)
        assertEquals(lanHttp.uri, sorted[1].uri)
        assertEquals(relay.uri, sorted[2].uri)
        assertEquals(unreachable.uri, sorted[3].uri)
    }

    @Test
    fun `resolveDeviceName falls back to Smartwatch when blank`() {
        assertEquals("Smartwatch", ProtocolHeaders.resolveDeviceName(null))
        assertEquals("Smartwatch", ProtocolHeaders.resolveDeviceName("   "))
        assertEquals("Watch Model 7", ProtocolHeaders.resolveDeviceName("Watch Model 7"))
    }
}
