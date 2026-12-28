package io.github.wristtunes.ui.state

import io.github.wristtunes.data.model.OfflineStorageLimit
import io.github.wristtunes.data.model.PinChallenge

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
