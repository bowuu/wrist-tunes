package io.github.wristtunes.data.update

import io.github.wristtunes.data.api.ProtocolHeaders
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GitHubReleaseCheckerTest {

    private lateinit var server: MockWebServer
    private lateinit var checker: GitHubReleaseChecker

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val unauthenticatedClient = OkHttpClient.Builder().build()
        checker = GitHubReleaseChecker(
            httpClient = unauthenticatedClient,
            latestReleaseUrl = server.url("/repos/bowuu/wrist-tunes/releases/latest").toString(),
            allowInsecureHttp = true
        )
    }

    @After
    fun tearDown() {
        try {
            server.shutdown()
        } catch (_: Exception) {
            // MockWebServer may already be shut down by individual test cases.
        }
    }

    @Test
    fun `parses latest release selects signed apk and sha256 and sends no plex headers`() = runTest {
        val base = server.url("/downloads").toString()
        val json = """
            {
              "tag_name": "v1.2.0",
              "name": "WristTunes v1.2.0",
              "body": "OTA updates and LTE handoff polish",
              "published_at": "2026-01-15T12:00:00Z",
              "prerelease": false,
              "draft": false,
              "assets": [
                {
                  "name": "wrist-tunes-v1.2.0-unsigned.apk",
                  "browser_download_url": "$base/wrist-tunes-v1.2.0-unsigned.apk",
                  "size": 7000000,
                  "content_type": "application/vnd.android.package-archive"
                },
                {
                  "name": "wrist-tunes-v1.2.0.apk",
                  "browser_download_url": "$base/wrist-tunes-v1.2.0.apk",
                  "size": 7340032,
                  "content_type": "application/vnd.android.package-archive"
                },
                {
                  "name": "wrist-tunes-v1.2.0.apk.sha256",
                  "browser_download_url": "$base/wrist-tunes-v1.2.0.apk.sha256",
                  "size": 88,
                  "content_type": "text/plain"
                }
              ]
            }
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(json))

        val result = checker.checkForUpdate(installedVersion = "1.1.9")
        assertTrue(result is ReleaseCheckResult.UpdateAvailable)
        val update = (result as ReleaseCheckResult.UpdateAvailable).update
        assertEquals("v1.2.0", update.tagName)
        assertEquals("1.2.0", update.versionName)
        assertEquals("wrist-tunes-v1.2.0.apk", update.apkName)
        assertEquals("$base/wrist-tunes-v1.2.0.apk", update.apkUrl)
        assertEquals(7340032L, update.apkSizeBytes)
        assertEquals("$base/wrist-tunes-v1.2.0.apk.sha256", update.sha256Url)

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/repos/bowuu/wrist-tunes/releases/latest", request.path)
        assertEquals("application/vnd.github+json", request.getHeader("Accept"))
        assertEquals("2022-11-28", request.getHeader("X-GitHub-Api-Version"))
        assertEquals("WristTunes-WearOS", request.getHeader("User-Agent"))

        // Critical security invariant: NO media server token or client headers on GitHub calls.
        assertNull(request.getHeader(ProtocolHeaders.TOKEN))
        assertNull(request.getHeader(ProtocolHeaders.CLIENT_IDENTIFIER))
        assertNull(request.getHeader(ProtocolHeaders.PRODUCT))
        assertNull(request.getHeader(ProtocolHeaders.PLATFORM))
        assertNull(request.getHeader(ProtocolHeaders.DEVICE_NAME))
        assertNull(request.getHeader(ProtocolHeaders.VERSION))
    }

    @Test
    fun `draft and prerelease payloads are ignored`() = runTest {
        val base = server.url("/downloads").toString()
        val draftJson = """
            {
              "tag_name": "v2.0.0",
              "draft": true,
              "prerelease": false,
              "assets": [
                {
                  "name": "wrist-tunes-v2.0.0.apk",
                  "browser_download_url": "$base/wrist-tunes-v2.0.0.apk",
                  "size": 1000
                }
              ]
            }
        """.trimIndent()
        val preJson = draftJson.replace("\"draft\": true", "\"draft\": false")
            .replace("\"prerelease\": false", "\"prerelease\": true")

        server.enqueue(MockResponse().setResponseCode(200).setBody(draftJson))
        server.enqueue(MockResponse().setResponseCode(200).setBody(preJson))

        assertTrue(checker.checkForUpdate("1.0.0") is ReleaseCheckResult.UpToDate)
        assertTrue(checker.checkForUpdate("1.0.0") is ReleaseCheckResult.UpToDate)
    }

    @Test
    fun `detects upgrade from 0_9_13 to v1_0_0 and multi-digit patch segments`() = runTest {
        val base = server.url("/downloads").toString()
        val releaseJson = """
            {
              "tag_name": "v1.0.0",
              "name": "WristTunes v1.0.0",
              "draft": false,
              "prerelease": false,
              "assets": [
                {
                  "name": "wrist-tunes-v1.0.0.apk",
                  "browser_download_url": "$base/wrist-tunes-v1.0.0.apk",
                  "size": 7500000
                }
              ]
            }
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(releaseJson))
        val upgrade = checker.checkForUpdate(installedVersion = "0.9.13")
        assertTrue(upgrade is ReleaseCheckResult.UpdateAvailable)
        assertEquals("1.0.0", (upgrade as ReleaseCheckResult.UpdateAvailable).update.versionName)

        server.enqueue(MockResponse().setResponseCode(200).setBody(releaseJson))
        assertTrue(checker.checkForUpdate(installedVersion = "1.0.0") is ReleaseCheckResult.UpToDate)
    }

    @Test
    fun `equal or older release returns UpToDate`() = runTest {
        val json = """
            {
              "tag_name": "v1.0.0",
              "draft": false,
              "prerelease": false,
              "assets": []
            }
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(json))
        assertTrue(checker.checkForUpdate("1.0.0") is ReleaseCheckResult.UpToDate)
    }

    @Test
    fun `release with only unsigned apk returns Failed`() = runTest {
        val base = server.url("/downloads").toString()
        val json = """
            {
              "tag_name": "v1.1.0",
              "draft": false,
              "prerelease": false,
              "assets": [
                {
                  "name": "wrist-tunes-v1.1.0-unsigned.apk",
                  "browser_download_url": "$base/wrist-tunes-v1.1.0-unsigned.apk",
                  "size": 1000
                }
              ]
            }
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(json))
        assertTrue(checker.checkForUpdate("1.0.0") is ReleaseCheckResult.Failed)
    }

    @Test
    fun `production mode rejects insecure http urls`() = runTest {
        val strictChecker = GitHubReleaseChecker(
            httpClient = OkHttpClient.Builder().build(),
            latestReleaseUrl = server.url("/repos/bowuu/wrist-tunes/releases/latest").toString(),
            allowInsecureHttp = false
        )
        assertTrue(strictChecker.checkForUpdate("1.0.0") is ReleaseCheckResult.Failed)
    }

    @Test
    fun `offline failure returns Failed quietly without throwing`() = runTest {
        server.shutdown()
        assertTrue(checker.checkForUpdate("1.0.0") is ReleaseCheckResult.Failed)
    }

    @Test
    fun `http errors and invalid json return Failed cleanly`() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setResponseCode(403))
        server.enqueue(MockResponse().setResponseCode(200).setBody("{not-json"))

        assertTrue(checker.checkForUpdate("1.0.0") is ReleaseCheckResult.Failed)
        assertTrue(checker.checkForUpdate("1.0.0") is ReleaseCheckResult.Failed)
        assertTrue(checker.checkForUpdate("1.0.0") is ReleaseCheckResult.Failed)
    }

    @Test
    fun `metadata check enforces snappy deadline and returns timeout message`() = runTest {
        val fastTimeoutChecker = GitHubReleaseChecker(
            httpClient = OkHttpClient.Builder().build(),
            latestReleaseUrl = server.url("/repos/bowuu/wrist-tunes/releases/latest").toString(),
            allowInsecureHttp = true,
            metadataTimeoutMs = 250L
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeadersDelay(2, TimeUnit.SECONDS)
                .setBody("""{"tag_name":"v1.1.2"}""")
        )

        val startMs = System.nanoTime() / 1_000_000L
        val result = fastTimeoutChecker.checkForUpdate("1.1.1")
        val elapsedMs = (System.nanoTime() / 1_000_000L) - startMs

        assertTrue(result is ReleaseCheckResult.Failed)
        assertEquals(GitHubReleaseChecker.TIMEOUT_MESSAGE, (result as ReleaseCheckResult.Failed).message)
        assertTrue("Expected fast timeout under 1500ms, took ${elapsedMs}ms", elapsedMs < 1_500L)
    }

    @Test
    fun `default metadata timeout constants stay snappy`() {
        assertTrue(GitHubReleaseChecker.DEFAULT_CONNECT_TIMEOUT_SECONDS in 4L..8L)
        assertTrue(GitHubReleaseChecker.DEFAULT_READ_TIMEOUT_SECONDS in 4L..10L)
        assertTrue(GitHubReleaseChecker.DEFAULT_CALL_TIMEOUT_SECONDS in 8L..15L)
        assertEquals(
            GitHubReleaseChecker.DEFAULT_CALL_TIMEOUT_SECONDS * 1_000L,
            GitHubReleaseChecker.DEFAULT_METADATA_TIMEOUT_MS
        )
    }
}
