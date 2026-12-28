package io.github.wristtunes.data.offline

import io.github.wristtunes.data.model.MediaTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadControllerTest {

    @Test
    fun `cancelForTimeout preserves error message, clears queue, invalidates generation, and does not call stopService`() {
        var startCalls = 0
        var stopCalls = 0
        val controller = DownloadController(
            onStartService = { startCalls++ },
            onStopService = { stopCalls++ }
        )

        val track1 = MediaTrack(ratingKey = "101", title = "Track One", artist = "Artist", album = "Album")
        val track2 = MediaTrack(ratingKey = "102", title = "Track Two", artist = "Artist", album = "Album")
        controller.enqueueCollection(
            collectionKey = "album:1",
            collectionType = "album",
            collectionTitle = "Album",
            collectionSubtitle = "Artist",
            tracks = listOf(track1, track2)
        )
        assertEquals(1, startCalls)
        val gen1 = controller.acquireWorkerGeneration()
        assertNotNull(gen1)
        assertNotNull(controller.pollNextOrFinish(gen1!!))

        controller.cancelForTimeout()

        assertEquals(0, stopCalls)
        assertTrue(controller.isCancelRequested(gen1))
        assertNull(controller.pollNextOrFinish(gen1))
        assertNull(controller.acquireWorkerGeneration())
        assertFalse(controller.state.value.isDownloading)
        assertEquals(DownloadController.TIMEOUT_ERROR_MESSAGE, controller.state.value.lastError)

        // Old generation cannot mutate state after timeout.
        controller.updateProgress(gen1, "Track One", 0.5f)
        assertFalse(controller.state.value.isDownloading)
        assertEquals(DownloadController.TIMEOUT_ERROR_MESSAGE, controller.state.value.lastError)

        // Re-enqueueing the same track succeeds because queuedKeys was cleared on timeout.
        controller.enqueueTrack(track2)
        assertEquals(2, startCalls)
        assertTrue(controller.state.value.isDownloading)
        assertNull(controller.state.value.lastError)
        val gen2 = controller.acquireWorkerGeneration()
        assertNotNull(gen2)
        assertTrue(gen2!! > gen1)
    }

    @Test
    fun `cancelAll clears lastError and calls stopService`() {
        var stopCalls = 0
        val controller = DownloadController(
            onStartService = {},
            onStopService = { stopCalls++ }
        )

        controller.enqueueTrack(
            MediaTrack(ratingKey = "201", title = "Track", artist = "Artist", album = "Album")
        )
        controller.cancelForTimeout()
        assertEquals(DownloadController.TIMEOUT_ERROR_MESSAGE, controller.state.value.lastError)

        controller.cancelAll()

        assertEquals(1, stopCalls)
        assertFalse(controller.state.value.isDownloading)
        assertNull(controller.state.value.lastError)
    }
}
