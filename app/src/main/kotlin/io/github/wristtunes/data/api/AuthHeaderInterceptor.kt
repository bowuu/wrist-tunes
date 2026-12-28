package io.github.wristtunes.data.api

import android.os.Build
import io.github.wristtunes.BuildConfig
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response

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
        // Ambient activeToken is attached only when targeting the active media server origin so
        // tokens never leak to account endpoints (e.g., PIN auth) or external artwork URLs.
        if (original.header(ProtocolHeaders.TOKEN) == null) {
            val activeToken = tokenProvider()
            val activeBaseUrl = activeBaseUrlProvider().toHttpUrlOrNull()
            if (activeToken.isNotBlank() &&
                activeBaseUrl != null &&
                ProtocolHeaders.isTokenAllowedForTarget(activeBaseUrl, original.url)
            ) {
                builder.header(ProtocolHeaders.TOKEN, activeToken)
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
