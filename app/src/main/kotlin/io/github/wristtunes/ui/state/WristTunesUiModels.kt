package io.github.wristtunes.ui.state

import io.github.wristtunes.data.model.OfflineStorageLimit
import io.github.wristtunes.data.model.PinChallenge
import kotlinx.coroutines.CancellationException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

sealed interface UiLoadState<out T> {
    data object Idle : UiLoadState<Nothing>
    data object Loading : UiLoadState<Nothing>
    data class Loaded<T>(val data: T) : UiLoadState<T>
    data class Error(val message: String) : UiLoadState<Nothing>
}

sealed interface AuthUiState {
    data object Idle : AuthUiState
    data object RequestingPin : AuthUiState
    data class WaitingForLink(val challenge: PinChallenge) : AuthUiState
    data object DiscoveringServers : AuthUiState
    data object Linked : AuthUiState
    data object NeedsServerSelection : AuthUiState
    data class Error(val message: String) : AuthUiState
}

enum class CollectionActionType {
    SHUFFLE,
    PLAY
}

data class CollectionLoadingAction(
    val collectionId: String,
    val action: CollectionActionType
)

data class OfflineStorageUiState(
    val usedBytes: Long = 0L,
    val availableBytes: Long = 0L,
    val trackCount: Int = 0,
    val limit: OfflineStorageLimit = OfflineStorageLimit.FOUR_GB
)

data class PendingLteDownload(
    val trackCount: Int,
    val action: () -> Unit
)

data class TrackListPaginationState(
    val isPlaylist: Boolean = false,
    val playlistKey: String = "",
    val totalCount: Int? = null,
    val isLoadingMore: Boolean = false,
    val loadMoreError: String? = null,
    val hasMore: Boolean = false
)

/**
 * Prevents `CancellationException` and R8-obfuscated internal coroutine/exception messages
 * (e.g., `"nj4 cancelled"`, `"StandaloneCoroutine was cancelled"`) from ever reaching
 * user-visible toasts or error banners.
 */
object UserErrorSanitizer {
    private val INTERNAL_CANCEL_REGEX = Regex(
        """(?i)\b(standalonecoroutine|deferredcoroutine|scopecoroutine|jobcancellation|was cancelled|caller cancelled|coroutine.*cancel{1,2}ed)\b"""
    )
    private val MINIFIED_CANCEL_REGEX = Regex(
        """(?i)^[a-z][a-z0-9]{0,5}\s+(?:was\s+)?cancel{1,2}ed\b.*$"""
    )
    private val RAW_CLASS_OR_PACKAGE_REGEX = Regex(
        """(?i)\b(kotlinx\.coroutines|java\.lang\.|java\.util\.concurrent|okhttp3\.|androidx\.media3\.|NullPointerException|IllegalStateException|ClassCastException|IndexOutOfBoundsException)\b"""
    )
    private val SIMPLE_CANCELLED_ONLY_REGEX = Regex("""(?i)^cancel{1,2}ed$""")

    fun isCancellation(throwable: Throwable?): Boolean {
        if (throwable == null) return false
        return generateSequence(throwable) { it.cause }
            .take(8)
            .any { current ->
                current is CancellationException ||
                    current::class.java.simpleName.contains("Cancellation", ignoreCase = true)
            }
    }

    fun isInternalOrObfuscatedMessage(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        return SIMPLE_CANCELLED_ONLY_REGEX.matches(trimmed) ||
            INTERNAL_CANCEL_REGEX.containsMatchIn(trimmed) ||
            MINIFIED_CANCEL_REGEX.matches(trimmed) ||
            RAW_CLASS_OR_PACKAGE_REGEX.containsMatchIn(trimmed)
    }

    /**
     * Maps [throwable] to safe plain-English copy, or returns `null` if [throwable] represents
     * coroutine cancellation and must be silently ignored.
     */
    fun sanitizeThrowable(throwable: Throwable?, fallback: String): String? {
        if (isCancellation(throwable)) return null
        if (throwable == null) return fallback
        when (throwable) {
            is UnknownHostException, is ConnectException -> return "Can't reach server"
            is SocketTimeoutException -> return "Connection timed out"
        }
        return sanitizeMessage(throwable.message, fallback)
    }

    /**
     * Sanitizes a raw error/toast string. If it matches a cancellation or R8-obfuscated message,
     * returns [fallback] (which is `null` to drop toast messages entirely).
     */
    fun sanitizeMessage(raw: String?, fallback: String? = null): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return fallback
        if (isInternalOrObfuscatedMessage(trimmed)) return fallback
        return trimmed
    }
}
