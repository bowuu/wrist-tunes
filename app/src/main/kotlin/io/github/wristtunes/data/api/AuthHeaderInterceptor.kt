package io.github.wristtunes.data.api

import android.os.Build
import io.github.wristtunes.BuildConfig
import io.github.wristtunes.data.model.SavedServer
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import java.util.Locale

/**
 * Mandatory protocol header names and brand-safe runtime values.
 */
object ProtocolHeaders {
    const val ACCEPT = "Accept"
    const val ACCEPT_JSON = "application/json"

    const val TOKEN = "X-Plex-Token"
    const val CLIENT_IDENTIFIER = "X-Plex-Client-Identifier"
    const val PRODUCT = "X-Plex-Product"
    const val PLATFORM = "X-Plex-Platform"
    const val DEVICE_NAME = "X-Plex-Device-Name"
    const val VERSION = "X-Plex-Version"

    const val PRODUCT_VALUE = "WristTunes"
    const val PLATFORM_VALUE = "Android"

    fun resolveDeviceName(model: String? = safeBuildModel()): String =
        model?.trim().takeUnless { it.isNullOrEmpty() } ?: "Smartwatch"

    fun normalizeOrigin(rawUrl: String): String? {
        val parsed = rawUrl.trim().toHttpUrlOrNull() ?: return null
        if (parsed.scheme != "http" && parsed.scheme != "https") return null
        return normalizeOrigin(parsed)
    }

    fun normalizeOrigin(url: HttpUrl): String {
        val scheme = url.scheme.lowercase(Locale.US)
        val host = url.host.lowercase(Locale.US)
        return "$scheme://$host:${url.port}"
    }

    /**
     * Collects exact `scheme://host:port` origins belonging solely to the currently selected
     * server (`activeBaseUrl` plus known connections of `activeServerId`). Cleared on sign-out.
     */
    fun buildVerifiedOrigins(
        activeBaseUrl: String,
        activeServerId: String,
        savedServers: List<SavedServer>
    ): Set<String> {
        val normalizedActive = normalizeOrigin(activeBaseUrl) ?: return emptySet()
        val origins = LinkedHashSet<String>()
        origins.add(normalizedActive)
        if (activeServerId.isNotBlank()) {
            val activeServer = savedServers.firstOrNull {
                it.clientIdentifier == activeServerId
            }
            activeServer?.connections?.forEach { conn ->
                normalizeOrigin(conn.uri)?.let { origins.add(it) }
            }
        }
        return origins
    }

    fun isTokenAllowedForTarget(requestUrl: HttpUrl, targetUrl: HttpUrl): Boolean {
        if (!requestUrl.host.equals(targetUrl.host, ignoreCase = true)) return false
        if (requestUrl.scheme == "https" && targetUrl.scheme != "https") return false
        val sameScheme = requestUrl.scheme.equals(targetUrl.scheme, ignoreCase = true)
        val isHttpsUpgrade = requestUrl.scheme == "http" && targetUrl.scheme == "https"
        if (!sameScheme && !isHttpsUpgrade) return false
        return if (sameScheme) {
            requestUrl.port == targetUrl.port
        } else {
            targetUrl.port == 443 || targetUrl.port == requestUrl.port
        }
    }

    /**
     * Allows `X-Plex-Token` only when targeting `activeBaseUrl` (same origin or HTTPS upgrade)
     * or an exact scheme+host+port match inside [verifiedOrigins] for the same active server.
     * Strictly blocks all other hosts, port mismatches, third-party domains, and GitHub URLs.
     */
    fun isTokenAllowedForTarget(
        targetUrl: HttpUrl,
        activeBaseUrl: HttpUrl?,
        verifiedOrigins: Set<String>
    ): Boolean {
        if (activeBaseUrl == null) return false
        if (targetUrl.scheme != "http" && targetUrl.scheme != "https") return false
        if (isTokenAllowedForTarget(activeBaseUrl, targetUrl)) return true
        if (verifiedOrigins.isEmpty()) return false
        return normalizeOrigin(targetUrl) in verifiedOrigins
    }

    private fun safeBuildModel(): String? = runCatching { Build.MODEL }.getOrNull()
}

/**
 * Attaches protocol identification headers and auth token via HTTP headers rather than query strings
 * so tokens never leak into request URLs or access logs.
 */
class AuthHeaderInterceptor(
    private val clientIdentifierProvider: () -> String,
    private val tokenProvider: () -> String,
    private val activeBaseUrlProvider: () -> String = { "" },
    private val allowedOriginsProvider: () -> Set<String> = { emptySet() },
    private val deviceNameProvider: () -> String = { ProtocolHeaders.resolveDeviceName() },
    private val versionProvider: () -> String = { BuildConfig.VERSION_NAME }
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val builder = original.newBuilder()

        if (original.header(ProtocolHeaders.ACCEPT) == null) {
            builder.header(ProtocolHeaders.ACCEPT, ProtocolHeaders.ACCEPT_JSON)
        }

        val clientId = clientIdentifierProvider()
        if (clientId.isNotBlank() && original.header(ProtocolHeaders.CLIENT_IDENTIFIER) == null) {
            builder.header(ProtocolHeaders.CLIENT_IDENTIFIER, clientId)
        }

        if (original.header(ProtocolHeaders.PRODUCT) == null) {
            builder.header(ProtocolHeaders.PRODUCT, ProtocolHeaders.PRODUCT_VALUE)
        }
        if (original.header(ProtocolHeaders.PLATFORM) == null) {
            builder.header(ProtocolHeaders.PLATFORM, ProtocolHeaders.PLATFORM_VALUE)
        }
        if (original.header(ProtocolHeaders.DEVICE_NAME) == null) {
            builder.header(ProtocolHeaders.DEVICE_NAME, deviceNameProvider())
        }
        if (original.header(ProtocolHeaders.VERSION) == null) {
            builder.header(ProtocolHeaders.VERSION, versionProvider())
        }

        // Preserve any explicit per-request token header (e.g., when probing shared servers).
        // Ambient activeToken is attached only when targeting the active media server origin or
        // another verified connection origin of that same active server so an in-flight stream
        // finishes cleanly during origin handoff while blocking all other hosts and redirects.
        if (original.header(ProtocolHeaders.TOKEN) == null) {
            val activeToken = tokenProvider()
            if (activeToken.isNotBlank()) {
                val activeBaseUrl = activeBaseUrlProvider().toHttpUrlOrNull()
                if (ProtocolHeaders.isTokenAllowedForTarget(
                        targetUrl = original.url,
                        activeBaseUrl = activeBaseUrl,
                        verifiedOrigins = allowedOriginsProvider()
                    )
                ) {
                    builder.header(ProtocolHeaders.TOKEN, activeToken)
                }
            }
        }

        return chain.proceed(builder.build())
    }
}

/**
 * Network interceptor preventing custom auth tokens from leaking across cross-origin redirects
 * or HTTPS-to-HTTP downgrades (OkHttp only strips `Authorization` automatically).
 */
class CrossOriginRedirectTokenGuard : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val current = chain.request()
        val initialUrl = chain.call().request().url
        val hasToken = current.header(ProtocolHeaders.TOKEN) != null
        return if (hasToken && !ProtocolHeaders.isTokenAllowedForTarget(initialUrl, current.url)) {
            chain.proceed(
                current.newBuilder()
                    .removeHeader(ProtocolHeaders.TOKEN)
                    .build()
            )
        } else {
            chain.proceed(current)
        }
    }
}
