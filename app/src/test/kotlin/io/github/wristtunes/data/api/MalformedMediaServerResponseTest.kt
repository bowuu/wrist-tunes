package io.github.wristtunes.data.api

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MalformedMediaServerResponseTest {

    private lateinit var server: MockWebServer
    private lateinit var api: MediaServerApi
    private val testToken = "fictional-secret-token-42"

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val interceptor = AuthHeaderInterceptor(
            clientIdentifierProvider = { "fictional-watch-client" },
            tokenProvider = { testToken },
            deviceNameProvider = { "TestWatch" },
            versionProvider = { "1.2.4" }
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
    fun `missing MediaContainer returns empty collections without crashing`() = runTest {
        val base = server.url("/").toString().trimEnd('/')
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"unexpected":"shape","count":7}"""))

        assertTrue(api.getMusicSections(base, testToken).isEmpty())
        assertTrue(api.getAlbumTracks(base, testToken, "901").isEmpty())

        repeat(2) {
            val req = server.takeRequest()
            assertFalse(req.path.orEmpty().contains(testToken))
            assertEquals(testToken, req.getHeader(ProtocolHeaders.TOKEN))
        }
    }

    @Test
    fun `omitted metadata fields use safe fallback titles`() = runTest {
        val base = server.url("/").toString().trimEnd('/')
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "MediaContainer": {
                    "Metadata": [
                      { "ratingKey": "501", "type": "album" }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val albums = api.getRecentlyAddedAlbums(base, testToken, "4")
        assertEquals(1, albums.size)
        assertEquals("501", albums[0].ratingKey)
        assertEquals("Unknown Album", albums[0].title)
        assertEquals("Unknown Artist", albums[0].artistName)
        assertEquals(0, albums[0].trackCount)
    }

    @Test
    fun `wrong type numeric ratingKey is coerced cleanly by lenient JSON without crashing`() = runTest {
        val base = server.url("/").toString().trimEnd('/')
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "MediaContainer": {
                    "Metadata": [
                      { "ratingKey": 7001, "title": "Cedar Drift", "parentTitle": "Kira Vance" }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val tracks = api.getAlbumTracks(base, testToken, "700")
        assertEquals(1, tracks.size)
        assertEquals("7001", tracks[0].ratingKey)
        assertEquals("Cedar Drift", tracks[0].title)
    }

    @Test
    fun `wrong type JSON primitives for userRating year duration and leafCount fail gracefully with SerializationException`() = runTest {
        val base = server.url("/").toString().trimEnd('/')
        val malformedPayloads = listOf(
            "userRating" to """{"MediaContainer":{"Metadata":[{"ratingKey":"1","userRating":"five_stars"}]}}""",
            "year" to """{"MediaContainer":{"Metadata":[{"ratingKey":"2","year":"twenty-twenty"}]}}""",
            "duration" to """{"MediaContainer":{"Metadata":[{"ratingKey":"3","duration":"three_mins"}]}}""",
            "leafCount" to """{"MediaContainer":{"Metadata":[{"ratingKey":"4","leafCount":true}]}}"""
        )

        for ((field, body) in malformedPayloads) {
            server.enqueue(MockResponse().setResponseCode(200).setBody(body))
            val result = runCatching { api.getAlbumTracks(base, testToken, "900") }
            assertTrue("Expected failure for malformed '$field'", result.isFailure)
            assertTrue(
                "Expected SerializationException for '$field', got ${result.exceptionOrNull()}",
                result.exceptionOrNull() is SerializationException
            )
        }
    }

    @Test
    fun `truncated JSON and empty 200 OK body fail with SerializationException`() = runTest {
        val base = server.url("/").toString().trimEnd('/')
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"MediaContainer":{"Metadata":[{"ratingKey":"9"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody(""))

        val truncatedResult = runCatching { api.getPlaylists(base, testToken) }
        assertTrue(truncatedResult.exceptionOrNull() is SerializationException)

        val emptyResult = runCatching { api.getMusicSections(base, testToken) }
        assertTrue(emptyResult.exceptionOrNull() is SerializationException)
    }

    @Test
    fun `HTTP 502 and 503 HTML error bodies return clean MediaServerApiException without leaking html or token`() = runTest {
        val base = server.url("/").toString().trimEnd('/')
        server.enqueue(
            MockResponse()
                .setResponseCode(502)
                .setHeader("Content-Type", "text/html")
                .setBody("<html><body><h1>502 Bad Gateway</h1><p>Proxy error</p></body></html>")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(503)
                .setHeader("Content-Type", "text/html")
                .setBody("<html><body>Service Unavailable</body></html>")
        )

        val res502 = runCatching { api.getMusicSections(base, testToken) }
        val ex502 = res502.exceptionOrNull() as? MediaServerApiException
        assertEquals(502, ex502?.statusCode)
        assertFalse(ex502?.message.orEmpty().contains("<html>"))
        assertFalse(ex502?.message.orEmpty().contains(testToken))

        val res503 = runCatching { api.getAlbumTracks(base, testToken, "123") }
        val ex503 = res503.exceptionOrNull() as? MediaServerApiException
        assertEquals(503, ex503?.statusCode)
        assertFalse(ex503?.message.orEmpty().contains("<html>"))
        assertFalse(ex503?.message.orEmpty().contains(testToken))
    }
}
