package io.github.wristtunes.ui.state

import io.github.wristtunes.data.api.TrackPage
import io.github.wristtunes.data.model.MediaTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.UnknownHostException
import java.util.Collections

class CancellationSafetyTest {

    @Test
    fun `fetchBoundedRandomSlice rethrows CancellationException without running fallback slices`() = runTest {
        val calls = mutableListOf<String>()
        val refTracks = (1..20).map { MediaTrack(ratingKey = "t$it", title = "Track $it", artist = "A", album = "Al") }

        val thrown = runCatching {
            PlaylistPaginationHelper.fetchBoundedRandomSlice(
                totalSize = 500,
                referenceTracks = refTracks,
                maxSize = 50
            ) { start, size, sort ->
                calls.add("$start:$size:${sort ?: "none"}")
                throw CancellationException("caller cancelled")
            }
        }.exceptionOrNull()

        assertTrue("Expected CancellationException, got $thrown", thrown is CancellationException)
        assertEquals(listOf("0:50:random"), calls)
    }

    @Test
    fun `fetchBoundedRandomSlice stops stratified fallback immediately on CancellationException`() = runTest {
        val calls = Collections.synchronizedList(mutableListOf<String>())
        val refTracks = (1..20).map { MediaTrack(ratingKey = "t$it", title = "Track $it", artist = "A", album = "Al") }

        val thrown = runCatching {
            PlaylistPaginationHelper.fetchBoundedRandomSlice(
                totalSize = 500,
                referenceTracks = refTracks,
                maxSize = 100
            ) { start, size, sort ->
                calls.add("$start:$size:${sort ?: "none"}")
                if (sort == "random") {
                    // Simulate server ignoring sort=random so parallel stratified fallback begins.
                    TrackPage(tracks = refTracks, offset = 0, totalSize = 500)
                } else {
                    throw CancellationException("cancelled during stratified slice")
                }
            }
        }.exceptionOrNull()

        assertTrue("Expected CancellationException, got $thrown", thrown is CancellationException)
        assertTrue("Expected random probe plus at least one slice call", calls.size >= 2)
        assertEquals("0:100:random", calls[0])
    }

    @Test
    fun `user error sanitizer suppresses CancellationException obfuscated names and internal messages`() {
        assertNull(UserErrorSanitizer.sanitizeThrowable(CancellationException("nj4 cancelled"), "Playback failed"))
        assertNull(UserErrorSanitizer.sanitizeThrowable(IllegalStateException("wrapped", CancellationException("cancelled")), "Playback failed"))
        assertNull(UserErrorSanitizer.sanitizeMessage("nj4 cancelled", fallback = null))
        assertNull(UserErrorSanitizer.sanitizeMessage("StandaloneCoroutine was cancelled", fallback = null))
        assertNull(UserErrorSanitizer.sanitizeMessage("Cancelled", fallback = null))
        assertEquals("Playback failed", UserErrorSanitizer.sanitizeMessage("nj4 cancelled", fallback = "Playback failed"))
        assertEquals("Playback failed", UserErrorSanitizer.sanitizeMessage("kotlinx.coroutines.JobCancellationException", fallback = "Playback failed"))
        assertEquals("Can't reach server", UserErrorSanitizer.sanitizeThrowable(UnknownHostException("offline"), "Playback failed"))
        assertEquals("No tracks found", UserErrorSanitizer.sanitizeMessage("No tracks found", fallback = null))
    }

    @Test
    fun `fetchBoundedSequentialTail rethrows CancellationException`() = runTest {
        val already = listOf(MediaTrack(ratingKey = "t1", title = "Track 1", artist = "A", album = "Al"))

        val thrown = runCatching {
            PlaylistPaginationHelper.fetchBoundedSequentialTail(
                alreadyLoadedAfterStart = already,
                nextOffset = 1,
                totalHint = 50,
                maxSize = 20
            ) { _, _ ->
                throw CancellationException("tail cancelled")
            }
        }.exceptionOrNull()

        assertTrue("Expected CancellationException, got $thrown", thrown is CancellationException)
    }
}
