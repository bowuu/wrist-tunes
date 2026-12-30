package io.github.wristtunes.data.api

import io.github.wristtunes.data.model.SavedServer
import io.github.wristtunes.data.model.SavedServerConnection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionHealthTest {

    @Test
    fun `detects relay by flag and plex services host without false positives on direct hosts`() {
        assertTrue(ConnectionHealth.isRelayUrl("https://abc-123.plex.services:443"))
        assertTrue(ConnectionHealth.isRelayUrl("https://relay.plex.tv"))
        assertFalse(ConnectionHealth.isRelayUrl("https://1-2-3-4.abcdef.plex.direct:32400"))
        assertFalse(ConnectionHealth.isRelayUrl("https://my-relay-notes.example.com:32400"))

        val relayOnDirectHost = SavedServerConnection(
            uri = "https://1-2-3-4.abcdef.plex.direct:8443",
            local = false,
            relay = true
        )
        assertTrue(ConnectionHealth.isRelayConnection(relayOnDirectHost))
    }

    @Test
    fun `detects RFC1918 and dashed plex direct LAN hosts`() {
        assertTrue(ConnectionHealth.isLanHost("http://192.168.1.50:32400"))
        assertTrue(ConnectionHealth.isLanHost("http://10.0.0.12:32400"))
        assertTrue(ConnectionHealth.isLanHost("http://172.16.4.2:32400"))
        assertTrue(ConnectionHealth.isLanHost("https://192-168-1-50.abcdef.plex.direct:32400"))
        assertFalse(ConnectionHealth.isLanHost("https://172-32-1-2.abcdef.plex.direct:32400"))
        assertFalse(ConnectionHealth.isLanHost("https://98-45-12-10.abcdef.plex.direct:32400"))
    }

    @Test
    fun `priority ranking puts Remote Direct HTTPS above LAN HTTPS above Relay`() {
        val remoteHttps = SavedServerConnection("https://98-45-12-10.abc.plex.direct:32400", local = false, relay = false)
        val remoteHttp = SavedServerConnection("http://98.45.12.10:32400", local = false, relay = false)
        val lanHttps = SavedServerConnection("https://192-168-1-50.abc.plex.direct:32400", local = true, relay = false)
        val lanHttp = SavedServerConnection("http://192.168.1.50:32400", local = true, relay = false)
        val relay = SavedServerConnection("https://1-2-3-4.abc.plex.direct:8443", local = false, relay = true)

        assertTrue(ConnectionHealth.priorityRank(remoteHttps) < ConnectionHealth.priorityRank(remoteHttp))
        assertTrue(ConnectionHealth.priorityRank(remoteHttp) < ConnectionHealth.priorityRank(lanHttps))
        assertTrue(ConnectionHealth.priorityRank(lanHttps) < ConnectionHealth.priorityRank(lanHttp))
        assertTrue(ConnectionHealth.priorityRank(lanHttp) < ConnectionHealth.priorityRank(relay))
    }

    @Test
    fun `classify returns proper EndpointType and warning banner for Relay`() {
        val relayConn = SavedServerConnection("https://1-2-3-4.abc.plex.direct:8443", local = false, relay = true)
        val remoteConn = SavedServerConnection("https://98-45-12-10.abc.plex.direct:32400", local = false, relay = false)
        val servers = listOf(
            SavedServer("srv-1", "Home", "tok", owned = true, connections = listOf(relayConn, remoteConn))
        )

        val offline = ConnectionHealth.classify("", false, servers, "srv-1")
        assertEquals(EndpointType.OFFLINE, offline.type)
        assertNull(offline.warningMessage)

        val direct = ConnectionHealth.classify(remoteConn.uri, true, servers, "srv-1")
        assertEquals(EndpointType.DIRECT_REMOTE_HTTPS, direct.type)
        assertFalse(direct.isRelay)
        assertNull(direct.warningMessage)

        val relay = ConnectionHealth.classify(relayConn.uri, true, servers, "srv-1")
        assertEquals(EndpointType.RELAY, relay.type)
        assertTrue(relay.isRelay)
        assertNotNull(relay.warningMessage)

        val lan = ConnectionHealth.classify("http://192.168.1.50:32400", true, emptyList(), "")
        assertEquals(EndpointType.LAN_HTTP, lan.type)
        assertEquals("LAN", lan.type.label)
    }

    @Test
    fun `isPrivateOrLinkLocalLanUrl detects RFC1918 link-local and dot local hosts without matching public or loopback`() {
        assertTrue(ConnectionHealth.isPrivateOrLinkLocalLanUrl("http://10.0.0.5:32400"))
        assertTrue(ConnectionHealth.isPrivateOrLinkLocalLanUrl("http://172.16.0.1:32400"))
        assertTrue(ConnectionHealth.isPrivateOrLinkLocalLanUrl("http://172.31.255.254:32400"))
        assertTrue(ConnectionHealth.isPrivateOrLinkLocalLanUrl("http://192.168.1.50:32400"))
        assertTrue(ConnectionHealth.isPrivateOrLinkLocalLanUrl("http://169.254.12.34:32400"))
        assertTrue(ConnectionHealth.isPrivateOrLinkLocalLanUrl("http://nas.local:32400"))
        assertTrue(ConnectionHealth.isPrivateOrLinkLocalLanUrl("https://192-168-1-50.abcdef.plex.direct:32400"))
        assertTrue(ConnectionHealth.isPrivateOrLinkLocalLanUrl("https://10-20-30-40.abcdef.plex.direct:32400"))

        assertFalse(ConnectionHealth.isPrivateOrLinkLocalLanUrl("https://172-32-1-2.abcdef.plex.direct:32400"))
        assertFalse(ConnectionHealth.isPrivateOrLinkLocalLanUrl("https://98-45-12-10.abcdef.plex.direct:32400"))
        assertFalse(ConnectionHealth.isPrivateOrLinkLocalLanUrl("http://127.0.0.1:32400"))
        assertFalse(ConnectionHealth.isPrivateOrLinkLocalLanUrl("https://abc.plex.services:443"))
    }

    @Test
    fun `isRelayOrigin identifies relay hosts and connections flagged relay`() {
        val connections = listOf(
            SavedServerConnection("https://direct.example.test:32400", local = false, relay = false),
            SavedServerConnection("https://1-2-3-4.abc.plex.direct:8443", local = false, relay = true)
        )
        assertTrue(ConnectionHealth.isRelayOrigin("https://xyz.plex.services:443", connections))
        assertTrue(ConnectionHealth.isRelayOrigin("https://1-2-3-4.abc.plex.direct:8443", connections))
        assertFalse(ConnectionHealth.isRelayOrigin("https://direct.example.test:32400", connections))
    }
}
