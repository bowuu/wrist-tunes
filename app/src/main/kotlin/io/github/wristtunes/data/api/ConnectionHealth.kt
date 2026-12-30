package io.github.wristtunes.data.api

import io.github.wristtunes.data.model.SavedServer
import io.github.wristtunes.data.model.SavedServerConnection
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale

enum class EndpointType(val label: String) {
    DIRECT_REMOTE_HTTPS("Direct Remote HTTPS"),
    DIRECT_REMOTE_HTTP("Direct Remote HTTP"),
    LAN_HTTPS("LAN"),
    LAN_HTTP("LAN"),
    RELAY("Relay"),
    OFFLINE("Offline")
}

data class EndpointHealth(
    val type: EndpointType,
    val activeUrl: String,
    val warningMessage: String? = null
) {
    val isRelay: Boolean get() = type == EndpointType.RELAY
    val isDirectRemoteHttps: Boolean get() = type == EndpointType.DIRECT_REMOTE_HTTPS
}

/**
 * Classifies active Plex server connections and ranks unthrottled direct endpoints ahead of
 * throttled Plex Relay links (`Remote Direct HTTPS > Remote Direct HTTP > LAN HTTPS > LAN HTTP > Relay`).
 */
object ConnectionHealth {

    const val RELAY_WARNING_MESSAGE =
        "Warning: Connected via Plex Relay (throttled). Check remote port-forwarding."

    const val RANK_REMOTE_DIRECT_HTTPS = 0
    const val RANK_REMOTE_DIRECT_HTTP = 1
    const val RANK_LAN_HTTPS = 2
    const val RANK_LAN_HTTP = 3
    const val RANK_RELAY = 4

    fun isRelayUrl(rawUrl: String): Boolean {
        val host = rawUrl.toHttpUrlOrNull()?.host?.lowercase(Locale.US) ?: return false
        return host == "plex.services" ||
            host.endsWith(".plex.services") ||
            host == "relay.plex.tv" ||
            host.endsWith(".relay.plex.tv")
    }

    fun isLanHost(rawUrl: String): Boolean {
        val host = rawUrl.toHttpUrlOrNull()?.host?.lowercase(Locale.US) ?: return false
        if (host == "localhost" || host.endsWith(".local")) return true
        val normalizedIp = if (host.endsWith(".plex.direct")) {
            host.substringBefore('.').replace('-', '.')
        } else {
            host
        }
        return isPrivateOrLoopbackIpv4(normalizedIp)
    }

    /**
     * Returns true for private RFC1918 (`10/8`, `172.16/12`, `192.168/16`), link-local
     * (`169.254/16`), and `.local` hosts (including dashed `*.plex.direct` equivalents) that are
     * unreachable over standalone cellular/LTE.
     */
    fun isPrivateOrLinkLocalLanUrl(rawUrl: String): Boolean {
        val host = rawUrl.toHttpUrlOrNull()?.host?.lowercase(Locale.US) ?: return false
        if (host.endsWith(".local")) return true
        val normalizedIp = if (host.endsWith(".plex.direct")) {
            host.substringBefore('.').replace('-', '.')
        } else {
            host
        }
        return isPrivateOrLinkLocalIpv4(normalizedIp)
    }

    fun isRelayOrigin(
        originUrl: String,
        savedConnections: List<SavedServerConnection>
    ): Boolean {
        if (isRelayUrl(originUrl)) return true
        val matched = savedConnections.firstOrNull { MediaUrlBuilder.sameOrigin(it.uri, originUrl) }
        return matched?.relay == true
    }

    private fun isPrivateOrLoopbackIpv4(candidate: String): Boolean =
        candidate.startsWith("127.") && isValidIpv4(candidate) ||
            isPrivateOrLinkLocalIpv4(candidate)

    private fun isValidIpv4(candidate: String): Boolean {
        val parts = candidate.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            val octet = part.toIntOrNull() ?: return false
            octet in 0..255
        }
    }

    private fun isPrivateOrLinkLocalIpv4(candidate: String): Boolean {
        val parts = candidate.split('.')
        if (parts.size != 4) return false
        val octets = parts.map { it.toIntOrNull() ?: return false }
        if (octets.any { it !in 0..255 }) return false
        val (a, b) = octets
        return a == 10 ||
            (a == 192 && b == 168) ||
            (a == 172 && b in 16..31) ||
            (a == 169 && b == 254)
    }

    fun isRelayConnection(connection: SavedServerConnection): Boolean =
        connection.relay || isRelayUrl(connection.uri)

    /**
     * Trusts the explicit `local` flag returned by the discovery API on [SavedServerConnection]
     * (so VPN/WireGuard or loopback-forwarded remote endpoints are not misclassified as LAN).
     */
    fun isLocalConnection(connection: SavedServerConnection): Boolean =
        connection.local && !isRelayConnection(connection)

    /**
     * Lower rank is preferred:
     * Remote Direct HTTPS (0) > Remote Direct HTTP (1) > LAN HTTPS (2) > LAN HTTP (3) > Relay (4).
     */
    fun priorityRank(connection: SavedServerConnection): Int {
        val isHttps = connection.uri.startsWith("https://", ignoreCase = true)
        return when {
            isRelayConnection(connection) -> RANK_RELAY
            isLocalConnection(connection) -> if (isHttps) RANK_LAN_HTTPS else RANK_LAN_HTTP
            else -> if (isHttps) RANK_REMOTE_DIRECT_HTTPS else RANK_REMOTE_DIRECT_HTTP
        }
    }

    fun classify(
        activeBaseUrl: String,
        hasCredentials: Boolean,
        savedServers: List<SavedServer>,
        activeServerId: String
    ): EndpointHealth {
        if (!hasCredentials || activeBaseUrl.isBlank()) {
            return EndpointHealth(type = EndpointType.OFFLINE, activeUrl = "")
        }
        val normalized = MediaUrlBuilder.normalizeBaseUrl(activeBaseUrl)
        val matchedConn = savedServers
            .firstOrNull { it.clientIdentifier == activeServerId }
            ?.connections
            ?.firstOrNull { MediaUrlBuilder.sameOrigin(it.uri, normalized) }
        val isHttps = normalized.startsWith("https://", ignoreCase = true)
        val relay = (matchedConn?.relay == true) || isRelayUrl(normalized)
        val local = (matchedConn?.local == true) || (!relay && isLanHost(normalized))

        return when {
            relay -> EndpointHealth(
                type = EndpointType.RELAY,
                activeUrl = normalized,
                warningMessage = RELAY_WARNING_MESSAGE
            )
            local -> EndpointHealth(
                type = if (isHttps) EndpointType.LAN_HTTPS else EndpointType.LAN_HTTP,
                activeUrl = normalized
            )
            isHttps -> EndpointHealth(
                type = EndpointType.DIRECT_REMOTE_HTTPS,
                activeUrl = normalized
            )
            else -> EndpointHealth(
                type = EndpointType.DIRECT_REMOTE_HTTP,
                activeUrl = normalized
            )
        }
    }
}
