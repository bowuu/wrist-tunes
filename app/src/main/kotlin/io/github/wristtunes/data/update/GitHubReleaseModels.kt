package io.github.wristtunes.data.update

import io.github.wristtunes.data.network.NetworkTransport
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String,
    val name: String? = null,
    val body: String? = null,
    @SerialName("published_at") val publishedAt: String? = null,
    val prerelease: Boolean = false,
    val draft: Boolean = false,
    val assets: List<GitHubAssetDto> = emptyList()
)

@Serializable
data class GitHubAssetDto(
    val name: String,
    @SerialName("browser_download_url") val browserDownloadUrl: String,
    val size: Long = 0L,
    @SerialName("content_type") val contentType: String? = null
)

@Serializable
data class AvailableUpdate(
    val tagName: String,
    val versionName: String,
    val title: String,
    val releaseNotes: String,
    val publishedAt: String,
    val apkName: String,
    val apkUrl: String,
    val apkSizeBytes: Long,
    val sha256Url: String? = null
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val currentVersion: String) : UpdateState
    data class UpdateAvailable(val release: AvailableUpdate) : UpdateState
    data class Downloading(
        val release: AvailableUpdate,
        val progress: Float,
        val isAcquiringWifi: Boolean = false,
        val transportLabel: String? = null
    ) : UpdateState
    data object Committing : UpdateState
    data object RequiresPermission : UpdateState
    data object AwaitingUserConfirmation : UpdateState
    data class Error(
        val message: String,
        val isSignatureMismatch: Boolean = false
    ) : UpdateState
}

/**
 * Zero-background-drain policy for checking GitHub Releases on foreground app open.
 */
object UpdateCheckPolicy {
    const val AUTO_CHECK_INTERVAL_MS: Long = 24L * 60L * 60L * 1000L
    const val FOREGROUND_SETTLE_DELAY_MS: Long = 2_000L
    const val FAILURE_RETRY_BACKOFF_MS: Long = 30L * 60L * 1000L

    fun shouldAutoCheck(
        autoCheckEnabled: Boolean,
        hasValidatedInternet: Boolean,
        lastCheckEpochMs: Long,
        nowEpochMs: Long
    ): Boolean {
        if (!autoCheckEnabled || !hasValidatedInternet) return false
        if (lastCheckEpochMs <= 0L) return true
        val elapsed = nowEpochMs - lastCheckEpochMs
        if (elapsed < 0L) return true
        return elapsed >= AUTO_CHECK_INTERVAL_MS
    }
}

/**
 * Pure, JVM-testable transport labeling and active-Wi-Fi drop fallback retry policy for OTA
 * APK downloads.
 */
object UpdateDownloadTransportPolicy {
    fun labelFor(transport: NetworkTransport): String? = when (transport) {
        NetworkTransport.WIFI -> "Wi-Fi"
        NetworkTransport.CELLULAR -> "LTE"
        NetworkTransport.BLUETOOTH -> "BT"
        NetworkTransport.OTHER -> "Other"
        NetworkTransport.OFFLINE -> null
    }

    fun shouldRetryOnDefaultNetwork(
        isHttpStatusException: Boolean,
        alreadyRetried: Boolean,
        hadWifiLease: Boolean,
        startedOnActiveWifi: Boolean
    ): Boolean {
        if (isHttpStatusException || alreadyRetried) return false
        return hadWifiLease || startedOnActiveWifi
    }
}

object VersionComparator {

    private data class ParsedVersion(
        val core: List<Int>,
        val preRelease: List<String>
    )

    fun normalize(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("v", ignoreCase = true)) {
            trimmed.substring(1).trim()
        } else {
            trimmed
        }
    }

    /**
     * Returns true iff [remoteTag] represents a strictly newer semantic version than
     * [installedVersion]. Returns false safely for malformed or equal tags.
     */
    fun isNewer(remoteTag: String, installedVersion: String): Boolean {
        val remote = parse(remoteTag) ?: return false
        val installed = parse(installedVersion) ?: return false
        return compare(remote, installed) > 0
    }

    private fun parse(raw: String): ParsedVersion? {
        val withoutPrefix = normalize(raw)
        if (withoutPrefix.isEmpty()) return null
        val withoutBuild = withoutPrefix.substringBefore('+')
        if (withoutBuild.isEmpty()) return null

        val dashIndex = withoutBuild.indexOf('-')
        val corePart = if (dashIndex >= 0) withoutBuild.substring(0, dashIndex) else withoutBuild
        val prePart = if (dashIndex >= 0) withoutBuild.substring(dashIndex + 1) else ""

        if (corePart.isEmpty()) return null
        val coreSegments = corePart.split('.').map { segment ->
            if (segment.isEmpty() || !segment.all { it in '0'..'9' }) {
                return null
            }
            segment.toIntOrNull() ?: return null
        }

        val preIdentifiers = if (prePart.isEmpty()) {
            emptyList()
        } else {
            val parts = prePart.split('.')
            if (parts.any { it.isEmpty() }) return null
            parts
        }

        return ParsedVersion(core = coreSegments, preRelease = preIdentifiers)
    }

    private fun compare(a: ParsedVersion, b: ParsedVersion): Int {
        val maxLen = maxOf(a.core.size, b.core.size)
        for (i in 0 until maxLen) {
            val av = a.core.getOrElse(i) { 0 }
            val bv = b.core.getOrElse(i) { 0 }
            if (av != bv) return av.compareTo(bv)
        }

        // No pre-release suffix ranks higher than any pre-release suffix (e.g. 1.0.0 > 1.0.0-rc1).
        val aFinal = a.preRelease.isEmpty()
        val bFinal = b.preRelease.isEmpty()
        if (aFinal && bFinal) return 0
        if (aFinal) return 1
        if (bFinal) return -1

        val preLen = minOf(a.preRelease.size, b.preRelease.size)
        for (i in 0 until preLen) {
            val ai = a.preRelease[i]
            val bi = b.preRelease[i]
            if (ai == bi) continue
            val aNum = ai.toLongOrNull()
            val bNum = bi.toLongOrNull()
            return when {
                aNum != null && bNum != null -> aNum.compareTo(bNum)
                aNum != null -> -1 // Numeric identifiers have lower precedence than non-numeric.
                bNum != null -> 1
                else -> ai.lowercase().compareTo(bi.lowercase())
            }
        }
        return a.preRelease.size.compareTo(b.preRelease.size)
    }
}
