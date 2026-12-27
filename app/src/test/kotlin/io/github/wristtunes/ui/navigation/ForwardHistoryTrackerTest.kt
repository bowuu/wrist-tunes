package io.github.wristtunes.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForwardHistoryTrackerTest {

    @Test
    fun `back and forward traversal mirrors full browse chain`() {
        val tracker = ForwardHistoryTracker()

        tracker.onDestinationChanged("e1", "home", previousEntryId = null)
        tracker.onDestinationChanged("e2", "playlists", previousEntryId = "e1")
        tracker.onDestinationChanged("e3", "playlist_tracks/42/Road%20Trip", previousEntryId = "e2")
        tracker.onDestinationChanged("e4", "player", previousEntryId = "e3")
        assertFalse(tracker.canGoForward)

        // Swipe back all the way to home.
        tracker.onDestinationChanged("e3", "playlist_tracks/42/Road%20Trip", previousEntryId = "e2")
        assertEquals("player", tracker.nextForwardRoute)

        tracker.onDestinationChanged("e2", "playlists", previousEntryId = "e1")
        assertEquals("playlist_tracks/42/Road%20Trip", tracker.nextForwardRoute)

        tracker.onDestinationChanged("e1", "home", previousEntryId = null)
        assertEquals("playlists", tracker.nextForwardRoute)
        assertEquals(3, tracker.forwardDepth)

        // Swipe forward all the way back to player.
        val fwd1 = tracker.consumeNextForwardRoute()
        assertEquals("playlists", fwd1)
        tracker.onDestinationChanged("e5", fwd1!!, previousEntryId = "e1")
        assertEquals("playlist_tracks/42/Road%20Trip", tracker.nextForwardRoute)

        val fwd2 = tracker.consumeNextForwardRoute()
        assertEquals("playlist_tracks/42/Road%20Trip", fwd2)
        tracker.onDestinationChanged("e6", fwd2!!, previousEntryId = "e5")
        assertEquals("player", tracker.nextForwardRoute)

        val fwd3 = tracker.consumeNextForwardRoute()
        assertEquals("player", fwd3)
        tracker.onDestinationChanged("e7", fwd3!!, previousEntryId = "e6")
        assertFalse(tracker.canGoForward)
        assertNull(tracker.nextForwardRoute)
    }

    @Test
    fun `selecting different branch clears forward history`() {
        val tracker = ForwardHistoryTracker()

        tracker.onDestinationChanged("e1", "home", previousEntryId = null)
        tracker.onDestinationChanged("e2", "playlists", previousEntryId = "e1")
        tracker.onDestinationChanged("e3", "playlist_tracks/1/One", previousEntryId = "e2")
        tracker.onDestinationChanged("e4", "player", previousEntryId = "e3")

        tracker.onDestinationChanged("e3", "playlist_tracks/1/One", previousEntryId = "e2")
        tracker.onDestinationChanged("e2", "playlists", previousEntryId = "e1")
        assertTrue(tracker.canGoForward)

        tracker.onDestinationChanged("e5", "playlist_tracks/2/Two", previousEntryId = "e2")
        assertFalse(tracker.canGoForward)
    }

    @Test
    fun `reopening exact next route preserves deeper forward screens`() {
        val tracker = ForwardHistoryTracker()

        tracker.onDestinationChanged("e1", "home", previousEntryId = null)
        tracker.onDestinationChanged("e2", "playlists", previousEntryId = "e1")
        tracker.onDestinationChanged("e3", "playlist_tracks/1/One", previousEntryId = "e2")
        tracker.onDestinationChanged("e4", "player", previousEntryId = "e3")

        tracker.onDestinationChanged("e3", "playlist_tracks/1/One", previousEntryId = "e2")
        tracker.onDestinationChanged("e2", "playlists", previousEntryId = "e1")

        // User taps the exact same playlist manually.
        tracker.onDestinationChanged("e5", "playlist_tracks/1/One", previousEntryId = "e2")
        assertEquals("player", tracker.nextForwardRoute)
    }

    @Test
    fun `suppressNextPop skips picker commit pop`() {
        val tracker = ForwardHistoryTracker()

        tracker.onDestinationChanged("e1", "home", previousEntryId = null)
        tracker.onDestinationChanged("e2", "settings", previousEntryId = "e1")
        tracker.onDestinationChanged("e3", "accent_color", previousEntryId = "e2")

        tracker.suppressNextPop()
        tracker.onDestinationChanged("e2", "settings", previousEntryId = "e1")
        assertFalse(tracker.canGoForward)
    }

    @Test
    fun `excluded auth routes are not pushed onto forward stack`() {
        val tracker = ForwardHistoryTracker()

        tracker.onDestinationChanged("e1", "home", previousEntryId = null)
        tracker.onDestinationChanged("e2", "auth", previousEntryId = "e1")
        tracker.onDestinationChanged("e1", "home", previousEntryId = null)
        assertFalse(tracker.canGoForward)
    }

    @Test
    fun `root replacement clears forward history`() {
        val tracker = ForwardHistoryTracker()

        tracker.onDestinationChanged("e1", "home", previousEntryId = null)
        tracker.onDestinationChanged("e2", "settings", previousEntryId = "e1")
        tracker.onDestinationChanged("e1", "home", previousEntryId = null)
        assertTrue(tracker.canGoForward)

        // Logout recreates home with a new entry ID and null previousEntryId.
        tracker.onDestinationChanged("e9", "home", previousEntryId = null)
        assertFalse(tracker.canGoForward)
    }

    @Test
    fun `multi-pop preserves exact forward stack order`() {
        val tracker = ForwardHistoryTracker()

        tracker.onDestinationChanged("e1", "home", previousEntryId = null)
        tracker.onDestinationChanged("e2", "playlists", previousEntryId = "e1")
        tracker.onDestinationChanged("e3", "playlist_tracks/9/Mix", previousEntryId = "e2")
        tracker.onDestinationChanged("e4", "player", previousEntryId = "e3")

        // Pop directly back to home.
        tracker.onDestinationChanged("e1", "home", previousEntryId = null)
        assertEquals(listOf("player", "playlist_tracks/9/Mix", "playlists"), tracker.forwardSnapshot())
    }
}
