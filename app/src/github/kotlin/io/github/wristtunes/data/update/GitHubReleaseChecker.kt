package io.github.wristtunes.data.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface ReleaseCheckResult {
    data class UpdateAvailable(val update: AvailableUpdate) : ReleaseCheckResult
    data class UpToDate(val currentVersion: String) : ReleaseCheckResult
    data class Failed(val message: String) : ReleaseCheckResult
}

/**
 * Unauthenticated GitHub Releases REST client. MUST receive the dedicated
 * `githubOkHttpClient` from `AppContainer` so media server tokens are never leaked.
 */
class GitHubReleaseChecker(
    private val httpClient: OkHttpClient,
    private val latestReleaseUrl: String = DEFAULT_LATEST_RELEASE_URL,
    private val json: Json = DefaultJson,
    private val allowInsecureHttp: Boolean = false,
    private val metadataTimeoutMs: Long = DEFAULT_METADATA_TIMEOUT_MS
) {

    suspend fun checkForUpdate(installedVersion: String): ReleaseCheckResult {
        if (!isAllowedUrl(latestReleaseUrl, allowInsecureHttp)) {
            return ReleaseCheckResult.Failed("Invalid update endpoint URL.")
        }

        val request = Request.Builder()
            .url(latestReleaseUrl)
            .header(HEADER_ACCEPT, VALUE_ACCEPT_GITHUB)
            .header(HEADER_API_VERSION, VALUE_API_VERSION)
            .header(HEADER_USER_AGENT, VALUE_USER_AGENT)
            .get()
            .build()

        return try {
            // Run on Dispatchers.IO so the coroutine deadline always uses real wall-clock time
            // (never virtual TestDispatcher time) and guards against slow DNS lookups on cold boot.
            val response = withContext(Dispatchers.IO) {
                withTimeoutOrNull(metadataTimeoutMs) {
                    executeRequest(request)
                }
            } ?: return ReleaseCheckResult.Failed(TIMEOUT_MESSAGE)
            val (code, body) = response
            when {
                code == 404 -> ReleaseCheckResult.Failed("No published release found yet.")
                code == 403 || code == 429 -> ReleaseCheckResult.Failed("GitHub rate limit reached. Try later.")
                code !in 200..299 -> ReleaseCheckResult.Failed("Update check failed (HTTP $code).")
                body.isBlank() -> ReleaseCheckResult.Failed("Empty response from GitHub.")
                else -> parseReleaseResponse(body, installedVersion)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SerializationException) {
            ReleaseCheckResult.Failed("Unable to parse release metadata.")
        } catch (_: SocketTimeoutException) {
            ReleaseCheckResult.Failed(TIMEOUT_MESSAGE)
        } catch (_: InterruptedIOException) {
            ReleaseCheckResult.Failed(TIMEOUT_MESSAGE)
        } catch (_: IOException) {
            ReleaseCheckResult.Failed("Unable to reach GitHub. Check connection.")
        } catch (_: Exception) {
            ReleaseCheckResult.Failed("Update check failed.")
        }
    }

    private fun parseReleaseResponse(body: String, installedVersion: String): ReleaseCheckResult {
        val dto = json.decodeFromString<GitHubReleaseDto>(body)
        if (dto.draft || dto.prerelease) {
            return ReleaseCheckResult.UpToDate(installedVersion)
        }
        if (!VersionComparator.isNewer(dto.tagName, installedVersion)) {
            return ReleaseCheckResult.UpToDate(installedVersion)
        }

        val apkCandidates = dto.assets.filter { asset ->
            val lower = asset.name.lowercase()
            lower.endsWith(".apk") &&
                !lower.endsWith("-unsigned.apk") &&
                isAllowedUrl(asset.browserDownloadUrl, allowInsecureHttp)
        }
        val apkAsset = apkCandidates.firstOrNull {
            it.name.contains("wrist-tunes", ignoreCase = true)
        } ?: apkCandidates.firstOrNull()
            ?: return ReleaseCheckResult.Failed("Release ${dto.tagName} has no signed APK.")

        val sha256Asset = dto.assets.firstOrNull { asset ->
            asset.name.equals("${apkAsset.name}.sha256", ignoreCase = true) &&
                isAllowedUrl(asset.browserDownloadUrl, allowInsecureHttp)
        } ?: dto.assets.firstOrNull { asset ->
            asset.name.lowercase().endsWith(".sha256") &&
                isAllowedUrl(asset.browserDownloadUrl, allowInsecureHttp)
        }

        val cleanVersion = VersionComparator.normalize(dto.tagName)
        return ReleaseCheckResult.UpdateAvailable(
            AvailableUpdate(
                tagName = dto.tagName,
                versionName = cleanVersion.ifBlank { dto.tagName },
                title = dto.name?.takeIf { it.isNotBlank() } ?: dto.tagName,
                releaseNotes = dto.body.orEmpty().trim(),
                publishedAt = dto.publishedAt.orEmpty(),
                apkName = apkAsset.name,
                apkUrl = apkAsset.browserDownloadUrl,
                apkSizeBytes = apkAsset.size.coerceAtLeast(0L),
                sha256Url = sha256Asset?.browserDownloadUrl
            )
        )
    }

    private suspend fun executeRequest(request: Request): Pair<Int, String> =
        suspendCancellableCoroutine { cont ->
            val call = httpClient.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) {
                        cont.resumeWithException(e)
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val result = response.use { resp ->
                            resp.code to resp.body.string()
                        }
                        if (cont.isActive) {
                            cont.resume(result)
                        }
                    } catch (t: Throwable) {
                        if (cont.isActive) {
                            cont.resumeWithException(t)
                        }
                    }
                }
            })
        }

    companion object {
        const val DEFAULT_OWNER = "bowuu"
        const val DEFAULT_REPO = "wrist-tunes"
        const val DEFAULT_LATEST_RELEASE_URL =
            "https://api.github.com/repos/$DEFAULT_OWNER/$DEFAULT_REPO/releases/latest"

        const val HEADER_ACCEPT = "Accept"
        const val VALUE_ACCEPT_GITHUB = "application/vnd.github+json"
        const val HEADER_API_VERSION = "X-GitHub-Api-Version"
        const val VALUE_API_VERSION = "2022-11-28"
        const val HEADER_USER_AGENT = "User-Agent"
        const val VALUE_USER_AGENT = "WristTunes-WearOS"

        const val DEFAULT_CONNECT_TIMEOUT_SECONDS = 6L
        const val DEFAULT_READ_TIMEOUT_SECONDS = 8L
        const val DEFAULT_WRITE_TIMEOUT_SECONDS = 6L
        const val DEFAULT_CALL_TIMEOUT_SECONDS = 12L
        const val DEFAULT_METADATA_TIMEOUT_MS = 12_000L
        const val TIMEOUT_MESSAGE = "Update check timed out. Try again."

        val DefaultJson: Json = Json {
            ignoreUnknownKeys = true
        }

        internal fun isAllowedUrl(rawUrl: String, allowInsecureHttp: Boolean = false): Boolean {
            val parsed = rawUrl.toHttpUrlOrNull() ?: return false
            return parsed.scheme == "https" || (allowInsecureHttp && parsed.scheme == "http")
        }
    }
}
