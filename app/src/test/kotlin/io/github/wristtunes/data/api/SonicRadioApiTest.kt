package io.github.wristtunes.data.api

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SonicRadioApiTest {

    private lateinit var server: MockWebServer
    private lateinit var api: MediaServerApi

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val client = OkHttpClient.Builder()
            .addInterceptor(
                AuthHeaderInterceptor(
                    clientIdentifierProvider = { "watch-test" },
                    tokenProvider = { "tok-123" },
                    deviceNameProvider = { "Smartwatch" },
                    versionProvider = { "0.4.0" }
                )
            )
            .build()
        api = MediaServerApi(httpClient = client, accountBaseUrl = server.url("/").toString().trimEnd('/'))
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `sonic nearest tracks and albums parse cleanly including userRating`() = runTest {
        val tracksBody = """
            {
              "MediaContainer": {
                "Metadata": [
                  {
                    "ratingKey": "501",
                    "title": "Echoes",
                    "grandparentTitle": "Harbor",
                    "parentTitle": "Waves",
                    "duration": 215000,
                    "userRating": 10.0,
                    "Media": [{"audioCodec": "flac", "bitrate": 900, "Part": [{"key": "/library/parts/1/a.flac", "container": "flac"}]}]
                  }
                ]
              }
            }
        """.trimIndent()
        val albumsBody = """
            {
              "MediaContainer": {
                "Metadata": [
                  {
                    "ratingKey": "90",
                    "title": "Tides",
                    "parentTitle": "Harbor",
                    "year": 2024
                  }
                ]
              }
            }
        """.trimIndent()

        server.enqueue(MockResponse().setBody(tracksBody))
        server.enqueue(MockResponse().setBody(albumsBody))

        val base = server.url("/").toString().trimEnd('/')
        val tracks = api.getSonicallySimilarTracks(base, "tok-123", "100", limit = 50, maxDistance = 0.25f)
        assertEquals(1, tracks.size)
        assertEquals("501", tracks[0].ratingKey)
        assertTrue(tracks[0].isFavorited)
        val req1 = server.takeRequest()
        assertEquals("/library/metadata/100/nearest", req1.requestUrl?.encodedPath)
        assertEquals("50", req1.requestUrl?.queryParameter("limit"))
        assertEquals("0.25", req1.requestUrl?.queryParameter("maxDistance"))
        assertEquals("tok-123", req1.getHeader(ProtocolHeaders.TOKEN))
        assertFalse(req1.path.orEmpty().contains("tok-123"))

        val albums = api.getSonicallySimilarAlbums(base, "tok-123", "80", limit = 20)
        assertEquals(1, albums.size)
        assertEquals("Tides", albums[0].title)
        val req2 = server.takeRequest()
        assertEquals("/library/metadata/80/nearest", req2.requestUrl?.encodedPath)
        assertEquals("20", req2.requestUrl?.queryParameter("limit"))
    }

    @Test
    fun `getLibraryStations falls back to hubs endpoint on 404 and handles empty safely`() = runTest {
        val hubsBody = """
            {
              "MediaContainer": {
                "Hub": [
                  {
                    "hubIdentifier": "music.recent",
                    "title": "Recent Albums",
                    "Metadata": [{"ratingKey": "1", "key": "/library/metadata/1", "title": "Not A Station"}]
                  },
                  {
                    "hubIdentifier": "music.stations",
                    "title": "Stations",
                    "Metadata": [
                      {"ratingKey": "s1", "key": "/library/sections/4/stations/1", "title": "Library Radio", "summary": "Endless mix"},
                      {"ratingKey": "s2", "key": "/library/sections/4/stations/2", "title": "Time Travel Radio"}
                    ]
                  }
                ]
              }
            }
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setBody(hubsBody))

        val base = server.url("/").toString().trimEnd('/')
        val stations = api.getLibraryStations(base, "tok-123", "4")
        assertEquals(2, stations.size)
        assertEquals("Library Radio", stations[0].title)
        assertEquals("Time Travel Radio", stations[1].title)

        val firstReq = server.takeRequest()
        assertEquals("/library/sections/4/stations", firstReq.requestUrl?.encodedPath)
        val secondReq = server.takeRequest()
        assertEquals("/hubs/sections/4", secondReq.requestUrl?.encodedPath)
        assertEquals("1", secondReq.requestUrl?.queryParameter("includeStations"))

        // Empty fallback when server has no stations hub.
        server.enqueue(MockResponse().setBody("""{"MediaContainer": {"Metadata": []}}"""))
        server.enqueue(MockResponse().setBody("""{"MediaContainer": {"Hub": []}}"""))
        assertTrue(api.getLibraryStations(base, "tok-123", "4").isEmpty())
    }

    @Test
    fun `playQueues rate timeline and scrobble use header-only auth and expected verbs`() = runTest {
        server.enqueue(MockResponse().setBody("""{"MediaContainer": {"Metadata": [{"ratingKey": "7", "title": "Track 7"}]}}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody(""))
        server.enqueue(MockResponse().setResponseCode(200).setBody(""))
        server.enqueue(MockResponse().setResponseCode(200).setBody(""))

        val base = server.url("/").toString().trimEnd('/')
        val uri = SonicRadioHelper.buildTrackRadioUri("srv-1", "7")
        assertEquals("server://srv-1/com.plexapp.plugins.library/library/metadata/7", uri)

        val pqTracks = api.getTracksFromPlayQueue(base, "tok-123", uri, shuffle = true, includeRelated = true)
        assertEquals(1, pqTracks.size)
        val pqReq = server.takeRequest()
        assertEquals("POST", pqReq.method)
        assertEquals("/playQueues", pqReq.requestUrl?.encodedPath)
        assertEquals("1", pqReq.requestUrl?.queryParameter("includeRelated"))
        assertEquals("1", pqReq.requestUrl?.queryParameter("shuffle"))
        assertEquals(uri, pqReq.requestUrl?.queryParameter("uri"))
        assertFalse(pqReq.path.orEmpty().contains("tok-123"))

        api.setTrackRating(base, "tok-123", "7", 10f)
        val rateReq = server.takeRequest()
        assertEquals("PUT", rateReq.method)
        assertEquals("/:/rate", rateReq.requestUrl?.encodedPath)
        assertEquals("7", rateReq.requestUrl?.queryParameter("key"))
        assertEquals("10.0", rateReq.requestUrl?.queryParameter("rating"))

        api.reportTimeline(base, "tok-123", "7", "playing", 45_000L, 180_000L)
        val tlReq = server.takeRequest()
        assertEquals("GET", tlReq.method)
        assertEquals("/:/timeline", tlReq.requestUrl?.encodedPath)
        assertEquals("playing", tlReq.requestUrl?.queryParameter("state"))
        assertEquals("45000", tlReq.requestUrl?.queryParameter("time"))

        api.scrobbleTrack(base, "tok-123", "7")
        val scReq = server.takeRequest()
        assertEquals("GET", scReq.method)
        assertEquals("/:/scrobble", scReq.requestUrl?.encodedPath)
        assertEquals("7", scReq.requestUrl?.queryParameter("key"))
        assertEquals("tok-123", scReq.getHeader(ProtocolHeaders.TOKEN))
    }

    @Test
    fun `safe relative plex path blocks external hosts and protocol-relative urls`() {
        assertTrue(SonicRadioHelper.isSafeRelativePlexPath("/library/sections/4/stations/1"))
        assertFalse(SonicRadioHelper.isSafeRelativePlexPath("https://evil.test/steal"))
        assertFalse(SonicRadioHelper.isSafeRelativePlexPath("//evil.test/steal"))
        assertFalse(SonicRadioHelper.isSafeRelativePlexPath("/\\evil.test/steal"))
        assertFalse(SonicRadioHelper.isSafeRelativePlexPath("/library/sections/4\r\nX-Injected: 1"))
        assertFalse(SonicRadioHelper.isSafeRelativePlexPath("library/sections/4"))
    }
}
