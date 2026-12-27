package io.github.wristtunes.ui.state

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.wristtunes.BuildConfig
import io.github.wristtunes.WristTunesApp
import io.github.wristtunes.data.api.ConnectionHealth
import io.github.wristtunes.data.api.EndpointHealth
import io.github.wristtunes.data.api.MediaServerApi
import io.github.wristtunes.data.api.MediaUrlBuilder
import io.github.wristtunes.data.api.SearchResults
import io.github.wristtunes.data.api.SonicRadioHelper
import io.github.wristtunes.data.model.AccentColor
import io.github.wristtunes.data.model.AppSettings
import io.github.wristtunes.data.model.DownloadQuality
import io.github.wristtunes.data.model.LibrarySection
import io.github.wristtunes.data.model.MediaAlbum
import io.github.wristtunes.data.model.MediaArtist
import io.github.wristtunes.data.model.MediaPlaylist
import io.github.wristtunes.data.model.MediaStation
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.model.OfflineStorageLimit
import io.github.wristtunes.data.model.PinChallenge
import io.github.wristtunes.data.model.PlayerBackgroundMode
import io.github.wristtunes.data.model.SavedServer
import io.github.wristtunes.data.model.SavedServerConnection
import io.github.wristtunes.data.model.StreamQuality
import io.github.wristtunes.data.offline.DownloadQueueState
import io.github.wristtunes.data.offline.OfflineCollectionEntity
import io.github.wristtunes.data.offline.PlaylistDiffSync
import io.github.wristtunes.data.offline.StorageGuard
import io.github.wristtunes.data.repository.PinPollState
import io.github.wristtunes.data.repository.ServerAuthRepository
import io.github.wristtunes.data.repository.ServerSelectionResult
import io.github.wristtunes.data.update.AvailableUpdate
import io.github.wristtunes.data.update.UpdateState
import io.github.wristtunes.data.update.VersionComparator
import io.github.wristtunes.playback.PlaybackUiState
import io.github.wristtunes.playback.QueueItemUi
import io.github.wristtunes.playback.SleepTimerPreset
import io.github.wristtunes.playback.SleepTimerState
import io.github.wristtunes.tile.WristTunesSurfaceUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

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

class WristTunesViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as WristTunesApp).container
    private val api = container.mediaServerApi
    private val authRepository = container.authRepository
    private val settingsRepository = container.settingsRepository
    private val offlineRepository = container.offlineRepository
    private val syncQueueManager = container.syncQueueManager
    private val streamCacheManager = container.streamCacheManager
    private val appSelfUpdater = container.appSelfUpdater
    val downloadController = container.downloadController
    val playbackController = container.playbackController
    val audioRoutingGuard = container.audioRoutingGuard

    val settings: StateFlow<AppSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val isAuthInitialized: StateFlow<Boolean> = container.isInitialized

    val updateState: StateFlow<UpdateState> = appSelfUpdater.state

    val availableUpdate: StateFlow<AvailableUpdate?> = combine(
        updateState,
        settings
    ) { state, currentSettings ->
        when (state) {
            is UpdateState.UpdateAvailable -> state.release
            is UpdateState.Downloading -> state.release
            is UpdateState.UpToDate -> null
            else -> currentSettings.cachedAvailableUpdate?.takeIf { cached ->
                VersionComparator.isNewer(cached.tagName, BuildConfig.VERSION_NAME)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val playbackState: StateFlow<PlaybackUiState> = playbackController.uiState
    val queueState: StateFlow<List<QueueItemUi>> = playbackController.queueState
    val currentQueueIndex: StateFlow<Int> = playbackController.currentQueueIndex
    val sleepTimerState: StateFlow<SleepTimerState> = container.sleepTimerController.state

    val downloadState: StateFlow<DownloadQueueState> = downloadController.state

    val offlineCollections: StateFlow<List<OfflineCollectionEntity>> =
        offlineRepository.collectionsFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val downloadedKeys: StateFlow<Set<String>> = offlineRepository.downloadedKeysFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val offlineTrackCount: StateFlow<Int> = offlineRepository.downloadedKeysFlow
        .map { it.size }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val pendingScrobbleCount: StateFlow<Int> = syncQueueManager.pendingScrobbleCountFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val pendingRatingCount: StateFlow<Int> = syncQueueManager.pendingRatingCountFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val streamCacheUsedBytes: StateFlow<Long> = streamCacheManager.usedBytes

    val offlineStorage: StateFlow<OfflineStorageUiState> = combine(
        offlineRepository.usedBytesFlow,
        offlineRepository.downloadedKeysFlow,
        settings.map { it.offlineStorageLimit }.distinctUntilChanged()
    ) { used, keys, limit ->
        OfflineStorageUiState(
            usedBytes = used,
            availableBytes = offlineRepository.readAvailableBytes(),
            trackCount = keys.size,
            limit = limit
        )
    }.conflate()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            OfflineStorageUiState()
        )

    private val _authState = MutableStateFlow<AuthUiState>(AuthUiState.Idle)
    val authState: StateFlow<AuthUiState> = _authState.asStateFlow()

    private val _playlistsState = MutableStateFlow<UiLoadState<List<MediaPlaylist>>>(UiLoadState.Idle)
    val playlistsState: StateFlow<UiLoadState<List<MediaPlaylist>>> = _playlistsState.asStateFlow()

    private val _recentAlbumsState = MutableStateFlow<UiLoadState<List<MediaAlbum>>>(UiLoadState.Idle)
    val recentAlbumsState: StateFlow<UiLoadState<List<MediaAlbum>>> = _recentAlbumsState.asStateFlow()

    private val _artistsState = MutableStateFlow<UiLoadState<List<MediaArtist>>>(UiLoadState.Idle)
    val artistsState: StateFlow<UiLoadState<List<MediaArtist>>> = _artistsState.asStateFlow()

    private val _artistAlbumsState = MutableStateFlow<UiLoadState<List<MediaAlbum>>>(UiLoadState.Idle)
    val artistAlbumsState: StateFlow<UiLoadState<List<MediaAlbum>>> = _artistAlbumsState.asStateFlow()

    private val _tracksState = MutableStateFlow<UiLoadState<List<MediaTrack>>>(UiLoadState.Idle)
    val tracksState: StateFlow<UiLoadState<List<MediaTrack>>> = _tracksState.asStateFlow()

    private val _stationsState = MutableStateFlow<UiLoadState<List<MediaStation>>>(UiLoadState.Idle)
    val stationsState: StateFlow<UiLoadState<List<MediaStation>>> = _stationsState.asStateFlow()

    private val _musicSectionsState = MutableStateFlow<UiLoadState<List<LibrarySection>>>(UiLoadState.Idle)
    val musicSectionsState: StateFlow<UiLoadState<List<LibrarySection>>> = _musicSectionsState.asStateFlow()

    private val _similarTracksState = MutableStateFlow<UiLoadState<List<MediaTrack>>>(UiLoadState.Idle)
    val similarTracksState: StateFlow<UiLoadState<List<MediaTrack>>> = _similarTracksState.asStateFlow()

    private val _similarAlbumsState = MutableStateFlow<UiLoadState<List<MediaAlbum>>>(UiLoadState.Idle)
    val similarAlbumsState: StateFlow<UiLoadState<List<MediaAlbum>>> = _similarAlbumsState.asStateFlow()

    private val _recentlyPlayedState = MutableStateFlow<UiLoadState<List<MediaTrack>>>(UiLoadState.Idle)
    val recentlyPlayedState: StateFlow<UiLoadState<List<MediaTrack>>> = _recentlyPlayedState.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchState = MutableStateFlow<UiLoadState<SearchResults>>(UiLoadState.Idle)
    val searchState: StateFlow<UiLoadState<SearchResults>> = _searchState.asStateFlow()

    private val _ratingOverrides = MutableStateFlow<Map<String, Float>>(emptyMap())
    val ratingOverrides: StateFlow<Map<String, Float>> = _ratingOverrides.asStateFlow()

    private val _trackPagination = MutableStateFlow(TrackListPaginationState())
    val trackPagination: StateFlow<TrackListPaginationState> = _trackPagination.asStateFlow()

    private val _manualAuthMessage = MutableStateFlow<String?>(null)
    val manualAuthMessage: StateFlow<String?> = _manualAuthMessage.asStateFlow()

    private val _manualAuthBusy = MutableStateFlow(false)
    val manualAuthBusy: StateFlow<Boolean> = _manualAuthBusy.asStateFlow()

    private val _serverScanBusy = MutableStateFlow(false)
    val serverScanBusy: StateFlow<Boolean> = _serverScanBusy.asStateFlow()

    private val _retestingDirect = MutableStateFlow(false)
    val retestingDirect: StateFlow<Boolean> = _retestingDirect.asStateFlow()

    val endpointHealth: StateFlow<EndpointHealth> = settings
        .map { current ->
            ConnectionHealth.classify(
                activeBaseUrl = current.activeBaseUrl,
                hasCredentials = current.hasServerCredentials,
                savedServers = current.savedServers,
                activeServerId = current.activeServerId
            )
        }
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            ConnectionHealth.classify("", false, emptyList(), "")
        )

    private val _showSpeakerGuardDialog = MutableStateFlow(false)
    val showSpeakerGuardDialog: StateFlow<Boolean> = _showSpeakerGuardDialog.asStateFlow()

    private val _pendingLteDownload = MutableStateFlow<PendingLteDownload?>(null)
    val pendingLteDownload: StateFlow<PendingLteDownload?> = _pendingLteDownload.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private var pinPollingJob: Job? = null
    private var playlistsJob: Job? = null
    private var recentAlbumsJob: Job? = null
    private var artistsJob: Job? = null
    private var artistAlbumsJob: Job? = null
    private var tracksJob: Job? = null
    private var stationsJob: Job? = null
    private var musicSectionsJob: Job? = null
    private var similarTracksJob: Job? = null
    private var similarAlbumsJob: Job? = null
    private var recentlyPlayedJob: Job? = null
    private var searchJob: Job? = null
    private var radioStartJob: Job? = null
    private var loadMoreTracksJob: Job? = null
    private var playlistExpandJob: Job? = null
    private var playlistDownloadJob: Job? = null
    private var silentSyncJob: Job? = null
    private var collectionActionJob: Job? = null
    private var downloadCurrentJob: Job? = null
    private val autoSyncedCollectionKeys = mutableSetOf<String>()
    private var playlistsCacheKey: String? = null
    private var recentAlbumsCacheKey: String? = null
    private var artistsCacheKey: String? = null
    private var artistAlbumsCacheKey: String? = null
    private var stationsCacheKey: String? = null
    private var pendingSpeakerGuardedAction: (() -> Unit)? = null

    init {
        viewModelScope.launch {
            container.ensureInitialized()
            playbackController.connect()
        }
    }

    fun consumeToast() {
        _toastMessage.value = null
    }

    fun onAppForeground() {
        playbackController.setUiActive(true)
        appSelfUpdater.maybeAutoCheckOnForeground(hasValidatedInternet = ::hasValidatedInternet)
        opportunisticallyFlushPendingSync()
        viewModelScope.launch { streamCacheManager.refreshUsedBytes() }
    }

    private fun isOnCellularNetwork(): Boolean {
        val cm = getApplication<Application>()
            .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    private fun isOnWifiNetwork(): Boolean {
        val cm = getApplication<Application>()
            .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    fun confirmPendingLteDownload() {
        val pending = _pendingLteDownload.value ?: return
        _pendingLteDownload.value = null
        pending.action()
    }

    fun dismissPendingLteDownload() {
        _pendingLteDownload.value = null
    }

    private fun runWithDownloadGuardrails(
        tracksToDownload: List<MediaTrack>,
        bypassLtePrompt: Boolean = false,
        onAllowed: () -> Unit
    ) {
        if (tracksToDownload.isEmpty()) return
        viewModelScope.launch {
            container.ensureInitialized()
            val currentSettings = settingsRepository.settingsFlow.first()
            val onWifi = isOnWifiNetwork()
            val onCellular = isOnCellularNetwork()
            if (StorageGuard.isBlockedByWifiOnly(
                    isCellular = onCellular,
                    isWifi = onWifi,
                    wifiOnlyEnabled = currentSettings.downloadOnWifiOnly
                )
            ) {
                _toastMessage.value = "Wi-Fi only enabled. Connect to Wi-Fi or turn off in Settings."
                return@launch
            }
            val usedBytes = offlineRepository.usedBytesFlow.first()
            val incomingEstimate = StorageGuard.estimateCollectionBytes(
                tracks = tracksToDownload,
                quality = currentSettings.downloadQuality
            )
            if (!StorageGuard.canDownload(usedBytes, incomingEstimate, currentSettings.offlineStorageLimit)) {
                _toastMessage.value = "Storage limit reached (${currentSettings.offlineStorageLimit.shortLabel})"
                return@launch
            }
            if (!bypassLtePrompt && StorageGuard.shouldWarnLargeLteDownload(
                    isCellular = onCellular,
                    trackCount = tracksToDownload.size,
                    warnEnabled = currentSettings.warnLargeLteDownloads
                )
            ) {
                _pendingLteDownload.value = PendingLteDownload(
                    trackCount = tracksToDownload.size,
                    action = onAllowed
                )
                return@launch
            }
            onAllowed()
        }
    }

    private fun opportunisticallyFlushPendingSync() {
        if (!settings.value.hasServerCredentials || !hasValidatedInternet()) return
        viewModelScope.launch {
            runCatching { syncQueueManager.flushPendingMutations() }
        }
    }

    fun onAppBackground() {
        playbackController.setUiActive(false)
        appSelfUpdater.cancelPendingAutoCheck()
    }

    private fun hasValidatedInternet(): Boolean {
        val cm = getApplication<Application>()
            .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    fun artworkUrl(thumbPath: String?, sizePx: Int = MediaUrlBuilder.DEFAULT_ARTWORK_SIZE_PX): String? =
        MediaUrlBuilder.buildArtworkUrl(settings.value.activeBaseUrl, thumbPath, sizePx)

    // --- Authentication & Server Discovery ---

    fun startPinAuth() {
        pinPollingJob?.cancel()
        pinPollingJob = viewModelScope.launch {
            _authState.value = AuthUiState.RequestingPin
            val pinResult = authRepository.requestPin()
            val challenge = pinResult.getOrElse { err ->
                _authState.value = AuthUiState.Error(err.message ?: "Unable to request code.")
                return@launch
            }
            collectPinPoll(challenge)
        }
    }

    fun pausePinAuth() {
        pinPollingJob?.cancel()
        pinPollingJob = null
    }

    fun resumePinAuthIfNeeded() {
        val waiting = _authState.value as? AuthUiState.WaitingForLink ?: return
        if (pinPollingJob?.isActive == true) return
        pinPollingJob = viewModelScope.launch {
            collectPinPoll(waiting.challenge)
        }
    }

    private suspend fun collectPinPoll(challenge: PinChallenge) {
        authRepository.pollForToken(challenge).collect { pollState ->
            when (pollState) {
                is PinPollState.Waiting -> {
                    _authState.value = AuthUiState.WaitingForLink(pollState.challenge)
                }
                is PinPollState.Linked -> {
                    _authState.value = AuthUiState.DiscoveringServers
                    when (val result = authRepository.discoverAndConnectBestServer(pollState.accountToken)) {
                        is ServerSelectionResult.Connected -> {
                            _authState.value = AuthUiState.Linked
                        }
                        is ServerSelectionResult.NeedsManualPick -> {
                            _authState.value = AuthUiState.NeedsServerSelection
                        }
                        is ServerSelectionResult.NoServersFound -> {
                            _authState.value = AuthUiState.Error(result.message)
                        }
                    }
                }
                is PinPollState.Error -> {
                    _authState.value = AuthUiState.Error(pollState.message)
                }
            }
        }
    }

    fun cancelPinAuth() {
        pinPollingJob?.cancel()
        pinPollingJob = null
        _authState.value = AuthUiState.Idle
    }

    fun resetAuthState() {
        _authState.value = AuthUiState.Idle
    }

    fun submitManualServer(rawUrl: String, rawToken: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _manualAuthBusy.value = true
            _manualAuthMessage.value = null
            val result = authRepository.configureManualServer(rawUrl, rawToken)
            _manualAuthBusy.value = false
            result.onSuccess {
                _toastMessage.value = "Connected"
                onSuccess()
            }.onFailure { err ->
                _manualAuthMessage.value = err.message ?: "Connection failed"
            }
        }
    }

    fun clearManualAuthMessage() {
        _manualAuthMessage.value = null
    }

    fun rescanServers() {
        val accountToken = settings.value.accountToken
        if (accountToken.isBlank()) {
            _toastMessage.value = "Link account first"
            return
        }
        viewModelScope.launch {
            _serverScanBusy.value = true
            when (authRepository.discoverAndConnectBestServer(accountToken)) {
                is ServerSelectionResult.Connected -> _toastMessage.value = "Updated servers"
                is ServerSelectionResult.NeedsManualPick -> _toastMessage.value = "No auto-match"
                is ServerSelectionResult.NoServersFound -> _toastMessage.value = "No servers found"
            }
            _serverScanBusy.value = false
        }
    }

    fun selectConnection(
        server: SavedServer,
        connection: SavedServerConnection,
        onConnected: () -> Unit
    ) {
        viewModelScope.launch {
            _serverScanBusy.value = true
            val result = authRepository.selectServerConnection(server, connection)
            _serverScanBusy.value = false
            result.onSuccess {
                _toastMessage.value = "Connected to ${server.name}"
                onConnected()
            }.onFailure { err ->
                _toastMessage.value = err.message ?: "Unreachable"
            }
        }
    }

    fun loadMusicSections(forceRefresh: Boolean = false) {
        if (!settings.value.hasServerCredentials) {
            _musicSectionsState.value = UiLoadState.Error("Connect a media server first.")
            return
        }
        if (!forceRefresh && _musicSectionsState.value is UiLoadState.Loaded) {
            return
        }
        musicSectionsJob?.cancel()
        musicSectionsJob = viewModelScope.launch {
            _musicSectionsState.value = UiLoadState.Loading
            authRepository.fetchMusicSections()
                .onSuccess { sections ->
                    _musicSectionsState.value = UiLoadState.Loaded(sections)
                }
                .onFailure { err ->
                    if (err is kotlinx.coroutines.CancellationException) throw err
                    _musicSectionsState.value = UiLoadState.Error(err.message ?: "Failed to load libraries")
                }
        }
    }

    fun selectMusicSection(section: LibrarySection, onSelected: () -> Unit = {}) {
        viewModelScope.launch {
            playlistsJob?.cancel()
            recentAlbumsJob?.cancel()
            artistsJob?.cancel()
            artistAlbumsJob?.cancel()
            stationsJob?.cancel()
            playlistsCacheKey = null
            recentAlbumsCacheKey = null
            artistsCacheKey = null
            artistAlbumsCacheKey = null
            stationsCacheKey = null
            _recentAlbumsState.value = UiLoadState.Idle
            _artistsState.value = UiLoadState.Idle
            _artistAlbumsState.value = UiLoadState.Idle
            _stationsState.value = UiLoadState.Idle

            authRepository.selectMusicSection(section)
            _toastMessage.value = "Library: ${section.title}"
            onSelected()

            // Reload library data and station hubs immediately for the newly selected section.
            loadRecentlyAddedAlbums(forceRefresh = true, overrideSectionId = section.id)
            loadArtists(forceRefresh = true, overrideSectionId = section.id)
            loadStations(forceRefresh = true, overrideSectionId = section.id)
            loadPlaylists(forceRefresh = true)
        }
    }

    fun refreshMusicSection() {
        val currentSectionId = settings.value.activeSectionId
        if (!settings.value.hasServerCredentials) return
        viewModelScope.launch {
            authRepository.refreshMusicSections()
                .onSuccess { sections ->
                    playlistsCacheKey = null
                    recentAlbumsCacheKey = null
                    artistsCacheKey = null
                    artistAlbumsCacheKey = null
                    stationsCacheKey = null
                    _musicSectionsState.value = UiLoadState.Loaded(sections)
                    val selected = ServerAuthRepository.resolveActiveSection(sections, currentSectionId)
                    val name = selected?.title ?: "None"
                    _toastMessage.value = "Library: $name"
                    if (selected != null) {
                        loadRecentlyAddedAlbums(forceRefresh = true, overrideSectionId = selected.id)
                        loadArtists(forceRefresh = true, overrideSectionId = selected.id)
                        loadStations(forceRefresh = true, overrideSectionId = selected.id)
                    }
                }
                .onFailure { err ->
                    _toastMessage.value = err.message ?: "Refresh failed"
                }
        }
    }

    fun logout(onComplete: () -> Unit) {
        viewModelScope.launch {
            cancelPinAuth()
            downloadController.cancelAll()
            playlistsJob?.cancel()
            recentAlbumsJob?.cancel()
            artistsJob?.cancel()
            artistAlbumsJob?.cancel()
            stationsJob?.cancel()
            musicSectionsJob?.cancel()
            tracksJob?.cancel()
            similarTracksJob?.cancel()
            similarAlbumsJob?.cancel()
            recentlyPlayedJob?.cancel()
            searchJob?.cancel()
            radioStartJob?.cancel()
            collectionActionJob?.cancel()
            silentSyncJob?.cancel()
            loadMoreTracksJob?.cancel()
            playlistExpandJob?.cancel()
            playlistDownloadJob?.cancel()
            downloadCurrentJob?.cancel()
            container.sleepTimerController.cancel()
            authRepository.logout()
            playlistsCacheKey = null
            recentAlbumsCacheKey = null
            artistsCacheKey = null
            artistAlbumsCacheKey = null
            stationsCacheKey = null
            autoSyncedCollectionKeys.clear()
            _ratingOverrides.value = emptyMap()
            _playlistsState.value = UiLoadState.Idle
            _recentAlbumsState.value = UiLoadState.Idle
            _artistsState.value = UiLoadState.Idle
            _artistAlbumsState.value = UiLoadState.Idle
            _stationsState.value = UiLoadState.Idle
            _musicSectionsState.value = UiLoadState.Idle
            _similarTracksState.value = UiLoadState.Idle
            _similarAlbumsState.value = UiLoadState.Idle
            _recentlyPlayedState.value = UiLoadState.Idle
            _searchQuery.value = ""
            _searchState.value = UiLoadState.Idle
            _tracksState.value = UiLoadState.Idle
            _trackPagination.value = TrackListPaginationState()
            onComplete()
        }
    }

    // --- Library Loading ---

    private suspend fun ensureMusicSectionId(
        current: AppSettings,
        baseUrl: String,
        token: String
    ): String {
        if (current.activeSectionId.isNotBlank()) return current.activeSectionId
        val sections = api.getMusicSections(baseUrl, token)
        val music = sections.firstOrNull() ?: error("No music library found")
        settingsRepository.setActiveSection(music.id, music.title)
        return music.id
    }

    private fun libraryCacheKey(current: AppSettings): String =
        "${current.activeBaseUrl}|${current.activeSectionId}"

    fun loadPlaylists(forceRefresh: Boolean = false) {
        val current = settings.value
        if (!current.hasServerCredentials) {
            _playlistsState.value = UiLoadState.Error("Connect a media server first.")
            return
        }
        val key = libraryCacheKey(current)
        if (!forceRefresh && playlistsCacheKey == key && _playlistsState.value is UiLoadState.Loaded) {
            return
        }
        playlistsJob?.cancel()
        playlistsJob = viewModelScope.launch {
            _playlistsState.value = UiLoadState.Loading
            runCatching {
                authRepository.executeWithFailover { url, token ->
                    api.getPlaylists(url, token)
                }
            }
                .onSuccess {
                    playlistsCacheKey = key
                    _playlistsState.value = UiLoadState.Loaded(it)
                }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    _playlistsState.value = UiLoadState.Error(it.message ?: "Failed to load")
                }
        }
    }

    fun loadRecentlyAddedAlbums(
        forceRefresh: Boolean = false,
        overrideSectionId: String? = null
    ) {
        val current = settings.value
        if (!current.hasServerCredentials) {
            _recentAlbumsState.value = UiLoadState.Error("Connect a media server first.")
            return
        }
        val effectiveSection = overrideSectionId?.takeIf { it.isNotBlank() }
        val key = if (effectiveSection != null) {
            "${current.activeBaseUrl}|$effectiveSection"
        } else {
            libraryCacheKey(current)
        }
        if (!forceRefresh && recentAlbumsCacheKey == key && _recentAlbumsState.value is UiLoadState.Loaded) {
            return
        }
        recentAlbumsJob?.cancel()
        recentAlbumsJob = viewModelScope.launch {
            _recentAlbumsState.value = UiLoadState.Loading
            runCatching {
                authRepository.executeWithFailover { url, token ->
                    val sectionId = effectiveSection ?: ensureMusicSectionId(current, url, token)
                    sectionId to api.getRecentlyAddedAlbums(url, token, sectionId)
                }
            }.onSuccess { (sectionId, albums) ->
                recentAlbumsCacheKey = "${settings.value.activeBaseUrl}|$sectionId"
                _recentAlbumsState.value = UiLoadState.Loaded(albums)
            }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                _recentAlbumsState.value = UiLoadState.Error(it.message ?: "Failed to load")
            }
        }
    }

    fun loadArtists(
        forceRefresh: Boolean = false,
        overrideSectionId: String? = null
    ) {
        val current = settings.value
        if (!current.hasServerCredentials) {
            _artistsState.value = UiLoadState.Error("Connect a media server first.")
            return
        }
        val effectiveSection = overrideSectionId?.takeIf { it.isNotBlank() }
        val key = if (effectiveSection != null) {
            "${current.activeBaseUrl}|$effectiveSection"
        } else {
            libraryCacheKey(current)
        }
        if (!forceRefresh && artistsCacheKey == key && _artistsState.value is UiLoadState.Loaded) {
            return
        }
        artistsJob?.cancel()
        artistsJob = viewModelScope.launch {
            _artistsState.value = UiLoadState.Loading
            runCatching {
                authRepository.executeWithFailover { url, token ->
                    val sectionId = effectiveSection ?: ensureMusicSectionId(current, url, token)
                    sectionId to api.getArtists(url, token, sectionId)
                }
            }.onSuccess { (sectionId, artists) ->
                artistsCacheKey = "${settings.value.activeBaseUrl}|$sectionId"
                _artistsState.value = UiLoadState.Loaded(artists)
            }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                _artistsState.value = UiLoadState.Error(it.message ?: "Failed to load")
            }
        }
    }

    fun loadArtistAlbums(artistKey: String, forceRefresh: Boolean = false) {
        val current = settings.value
        if (!current.hasServerCredentials) {
            _artistAlbumsState.value = UiLoadState.Error("Connect a media server first.")
            return
        }
        val key = "${current.activeBaseUrl}|$artistKey"
        if (!forceRefresh && artistAlbumsCacheKey == key && _artistAlbumsState.value is UiLoadState.Loaded) {
            return
        }
        artistAlbumsJob?.cancel()
        artistAlbumsJob = viewModelScope.launch {
            _artistAlbumsState.value = UiLoadState.Loading
            runCatching {
                authRepository.executeWithFailover { url, token ->
                    api.getArtistAlbums(url, token, artistKey)
                }
            }.onSuccess {
                artistAlbumsCacheKey = key
                _artistAlbumsState.value = UiLoadState.Loaded(it)
            }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                _artistAlbumsState.value = UiLoadState.Error(it.message ?: "Failed to load")
            }
        }
    }

    fun loadAlbumTracks(albumKey: String) {
        val current = settings.value
        if (!current.hasServerCredentials) {
            _tracksState.value = UiLoadState.Error("Connect a media server first.")
            return
        }
        tracksJob?.cancel()
        loadMoreTracksJob?.cancel()
        _trackPagination.value = TrackListPaginationState()
        tracksJob = viewModelScope.launch {
            _tracksState.value = UiLoadState.Loading
            runCatching {
                authRepository.executeWithFailover { url, token ->
                    api.getAlbumTracks(url, token, albumKey)
                }
            }.onSuccess {
                _tracksState.value = UiLoadState.Loaded(it)
            }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                _tracksState.value = UiLoadState.Error(it.message ?: "Failed to load")
            }
        }
    }

    fun loadPlaylistTracks(playlistKey: String, forceRefresh: Boolean = false) {
        val current = settings.value
        if (!current.hasServerCredentials) {
            _tracksState.value = UiLoadState.Error("Connect a media server first.")
            return
        }
        val existingPagination = _trackPagination.value
        if (!forceRefresh &&
            existingPagination.isPlaylist &&
            existingPagination.playlistKey == playlistKey &&
            _tracksState.value is UiLoadState.Loaded
        ) {
            return
        }
        tracksJob?.cancel()
        loadMoreTracksJob?.cancel()
        _trackPagination.value = TrackListPaginationState(
            isPlaylist = true,
            playlistKey = playlistKey
        )
        tracksJob = viewModelScope.launch {
            _tracksState.value = UiLoadState.Loading
            val pageSize = MediaServerApi.DEFAULT_PLAYLIST_PAGE_SIZE
            runCatching {
                authRepository.executeWithFailover { url, token ->
                    api.getPlaylistTracksPage(
                        baseUrl = url,
                        token = token,
                        playlistRatingKey = playlistKey,
                        start = 0,
                        size = pageSize
                    )
                }
            }.onSuccess { page ->
                val hasMore = if (page.totalSize != null) {
                    page.tracks.size < page.totalSize
                } else {
                    page.tracks.size >= pageSize
                }
                _tracksState.value = UiLoadState.Loaded(page.tracks)
                _trackPagination.value = TrackListPaginationState(
                    isPlaylist = true,
                    playlistKey = playlistKey,
                    totalCount = page.totalSize,
                    isLoadingMore = false,
                    loadMoreError = null,
                    hasMore = hasMore
                )
            }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                _tracksState.value = UiLoadState.Error(it.message ?: "Failed to load")
            }
        }
    }

    fun loadMorePlaylistTracks() {
        val pagination = _trackPagination.value
        val currentState = _tracksState.value
        if (!pagination.isPlaylist || !pagination.hasMore || pagination.isLoadingMore) return
        if (currentState !is UiLoadState.Loaded) return
        val loaded = currentState.data
        val pageSize = MediaServerApi.DEFAULT_PLAYLIST_PAGE_SIZE

        loadMoreTracksJob?.cancel()
        _trackPagination.value = pagination.copy(isLoadingMore = true, loadMoreError = null)
        loadMoreTracksJob = viewModelScope.launch {
            runCatching {
                authRepository.executeWithFailover { url, token ->
                    api.getPlaylistTracksPage(
                        baseUrl = url,
                        token = token,
                        playlistRatingKey = pagination.playlistKey,
                        start = loaded.size,
                        size = pageSize
                    )
                }
            }.onSuccess { page ->
                val serverIgnoredOffset = PlaylistPaginationHelper.isServerIgnoringOffset(
                    accumulated = loaded,
                    pageTracks = page.tracks,
                    requestedStart = loaded.size
                )

                val merged = if (serverIgnoredOffset || page.tracks.isEmpty()) {
                    loaded
                } else {
                    loaded + page.tracks
                }
                val total = page.totalSize ?: pagination.totalCount
                val hasMore = when {
                    serverIgnoredOffset || page.tracks.isEmpty() -> false
                    total != null -> merged.size < total
                    else -> page.tracks.size >= pageSize
                }
                _tracksState.value = UiLoadState.Loaded(merged)
                _trackPagination.value = pagination.copy(
                    totalCount = total,
                    isLoadingMore = false,
                    loadMoreError = null,
                    hasMore = hasMore
                )
            }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                _trackPagination.value = pagination.copy(
                    isLoadingMore = false,
                    loadMoreError = it.message ?: "Failed to load more"
                )
            }
        }
    }

    fun loadOfflineCollectionTracks(collectionKey: String) {
        tracksJob?.cancel()
        loadMoreTracksJob?.cancel()
        _trackPagination.value = TrackListPaginationState()
        tracksJob = viewModelScope.launch {
            _tracksState.value = UiLoadState.Loading
            offlineRepository.observeTracksForCollection(collectionKey).collect { tracks ->
                _tracksState.value = UiLoadState.Loaded(tracks)
            }
        }
    }

    fun loadRecentlyPlayed(forceRefresh: Boolean = false) {
        if (!forceRefresh && _recentlyPlayedState.value is UiLoadState.Loaded) return
        recentlyPlayedJob?.cancel()
        recentlyPlayedJob = viewModelScope.launch {
            _recentlyPlayedState.value = UiLoadState.Loading
            val localFallback = runCatching { offlineRepository.getRecentPlayedTracks(limit = 50) }
                .getOrDefault(emptyList())
            val current = settings.value
            if (!current.hasServerCredentials || !hasValidatedInternet()) {
                _recentlyPlayedState.value = UiLoadState.Loaded(localFallback)
                return@launch
            }
            val remoteResult = runCatching {
                authRepository.executeWithFailover { url, token ->
                    val sectionId = ensureMusicSectionId(current, url, token)
                    api.getRecentlyPlayedTracks(url, token, sectionId, limit = 50)
                }
            }
            remoteResult.onSuccess { remote ->
                val merged = if (remote.isNotEmpty()) remote else localFallback
                _recentlyPlayedState.value = UiLoadState.Loaded(merged)
            }.onFailure { err ->
                if (err is kotlinx.coroutines.CancellationException) throw err
                if (localFallback.isNotEmpty()) {
                    _recentlyPlayedState.value = UiLoadState.Loaded(localFallback)
                } else {
                    _recentlyPlayedState.value = UiLoadState.Error(err.message ?: "Failed to load")
                }
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun clearSearch() {
        searchJob?.cancel()
        _searchQuery.value = ""
        _searchState.value = UiLoadState.Idle
    }

    fun runSearch(rawQuery: String) {
        val clean = rawQuery.trim()
        _searchQuery.value = rawQuery
        if (clean.isEmpty()) {
            searchJob?.cancel()
            _searchState.value = UiLoadState.Idle
            return
        }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _searchState.value = UiLoadState.Loading
            container.ensureInitialized()
            val current = settingsRepository.settingsFlow.first()

            suspend fun queryOffline(): SearchResults = withContext(Dispatchers.Default) {
                runCatching {
                    val matches = offlineRepository.getAllOfflineTracks().filter { track ->
                        track.title.contains(clean, ignoreCase = true) ||
                            track.artist.contains(clean, ignoreCase = true) ||
                            track.album.contains(clean, ignoreCase = true)
                    }
                    SearchResults(tracks = matches)
                }.getOrDefault(SearchResults())
            }

            if (!current.hasServerCredentials || !hasValidatedInternet()) {
                _searchState.value = UiLoadState.Loaded(queryOffline())
                return@launch
            }

            runCatching {
                authRepository.executeWithFailover { url, token ->
                    val sectionId = ensureMusicSectionId(current, url, token)
                    api.searchLibrary(url, token, sectionId, clean, limit = 25)
                }
            }.onSuccess { results ->
                val finalResults = if (results.isEmpty) {
                    queryOffline().takeUnless { it.isEmpty } ?: results
                } else {
                    results
                }
                _searchState.value = UiLoadState.Loaded(finalResults)
            }.onFailure { err ->
                if (err is kotlinx.coroutines.CancellationException) throw err
                val offlineFallback = queryOffline()
                if (!offlineFallback.isEmpty) {
                    _searchState.value = UiLoadState.Loaded(offlineFallback)
                } else {
                    _searchState.value = UiLoadState.Error(err.message ?: "Search failed")
                }
            }
        }
    }

    // --- Plex Pass Sonic Analysis, Radios & Favorites ---

    fun loadStations(
        forceRefresh: Boolean = false,
        overrideSectionId: String? = null
    ) {
        val current = settings.value
        if (!current.hasServerCredentials) {
            _stationsState.value = UiLoadState.Error("Connect a media server first.")
            return
        }
        val effectiveSection = overrideSectionId?.takeIf { it.isNotBlank() }
        val key = if (effectiveSection != null) {
            "${current.activeBaseUrl}|$effectiveSection"
        } else {
            libraryCacheKey(current)
        }
        if (!forceRefresh && stationsCacheKey == key && _stationsState.value is UiLoadState.Loaded) {
            return
        }
        stationsJob?.cancel()
        stationsJob = viewModelScope.launch {
            _stationsState.value = UiLoadState.Loading
            runCatching {
                authRepository.executeWithFailover { url, token ->
                    val sectionId = effectiveSection ?: ensureMusicSectionId(current, url, token)
                    sectionId to api.getLibraryStations(url, token, sectionId)
                }
            }.onSuccess { (sectionId, stations) ->
                stationsCacheKey = "${settings.value.activeBaseUrl}|$sectionId"
                _stationsState.value = UiLoadState.Loaded(stations)
                opportunisticallyFlushPendingSync()
            }.onFailure { err ->
                if (err is kotlinx.coroutines.CancellationException) throw err
                _stationsState.value = UiLoadState.Error(err.message ?: "Failed to load stations")
            }
        }
    }

    fun startLibraryRadio(onStarted: () -> Unit = {}) {
        runWithSpeakerGuard {
            playlistExpandJob?.cancel()
            radioStartJob?.cancel()
            radioStartJob = viewModelScope.launch {
                container.ensureInitialized()
                val current = settingsRepository.settingsFlow.first()
                if (!current.hasServerCredentials) {
                    requestPlayAllOffline(onStarted)
                    return@launch
                }
                _toastMessage.value = "Starting Library Radio…"
                val tracks = runCatching {
                    authRepository.executeWithFailover { url, token ->
                        val sectionId = ensureMusicSectionId(current, url, token)
                        val stations = runCatching {
                            api.getLibraryStations(url, token, sectionId)
                        }.getOrDefault(emptyList())
                        val libraryStation = stations.firstOrNull {
                            it.title.contains("library", ignoreCase = true)
                        } ?: stations.firstOrNull()
                        val fromStation = if (libraryStation != null) {
                            val queueUri = SonicRadioHelper.buildStationPlayQueueUri(
                                current.activeServerId,
                                libraryStation
                            )
                            runCatching {
                                api.getTracksFromPlayQueue(url, token, queueUri, shuffle = true, includeRelated = true)
                            }.getOrNull()?.takeIf { it.isNotEmpty() }
                                ?: if (SonicRadioHelper.isSafeRelativePlexPath(libraryStation.key)) {
                                    runCatching {
                                        api.getTracksByRelativePath(url, token, libraryStation.key)
                                    }.getOrNull()?.takeIf { it.isNotEmpty() }
                                } else {
                                    null
                                }
                        } else {
                            null
                        }
                        fromStation ?: api.getRandomLibraryTracks(url, token, sectionId, limit = 100)
                    }
                }.getOrDefault(emptyList())

                if (tracks.isNotEmpty()) {
                    playbackController.playTracks(
                        tracks = tracks,
                        startIndex = 0,
                        offlineOnly = false,
                        enableShuffle = true
                    ).onSuccess { onStarted() }
                        .onFailure { _toastMessage.value = it.message ?: "Playback failed" }
                } else {
                    _toastMessage.value = "No radio tracks found"
                }
            }
        }
    }

    fun playStation(station: MediaStation, onStarted: () -> Unit = {}) {
        val current = settings.value
        if (!current.hasServerCredentials) {
            _toastMessage.value = "Connect a server first"
            return
        }
        runWithSpeakerGuard {
            playlistExpandJob?.cancel()
            radioStartJob?.cancel()
            radioStartJob = viewModelScope.launch {
                _toastMessage.value = "Starting ${station.title}…"
                val tracks = runCatching {
                    authRepository.executeWithFailover { url, token ->
                        val queueUri = SonicRadioHelper.buildStationPlayQueueUri(current.activeServerId, station)
                        val queueTracks = runCatching {
                            api.getTracksFromPlayQueue(url, token, queueUri, shuffle = false, includeRelated = true)
                        }.getOrNull()?.takeIf { it.isNotEmpty() }
                        if (queueTracks != null) return@executeWithFailover queueTracks

                        if (SonicRadioHelper.isSafeRelativePlexPath(station.key)) {
                            val direct = runCatching {
                                api.getTracksByRelativePath(url, token, station.key)
                            }.getOrNull()?.takeIf { it.isNotEmpty() }
                            if (direct != null) return@executeWithFailover direct
                        }
                        val sectionId = ensureMusicSectionId(current, url, token)
                        api.getRandomLibraryTracks(url, token, sectionId, limit = 100)
                    }
                }.getOrDefault(emptyList())

                if (tracks.isNotEmpty()) {
                    playbackController.playTracks(
                        tracks = tracks,
                        startIndex = 0,
                        offlineOnly = false,
                        enableShuffle = false
                    ).onSuccess { onStarted() }
                        .onFailure { _toastMessage.value = it.message ?: "Playback failed" }
                } else {
                    _toastMessage.value = "Station is empty"
                }
            }
        }
    }

    fun startTrackRadio(ratingKey: String, onStarted: () -> Unit = {}) {
        val current = settings.value
        if (!current.hasServerCredentials || ratingKey.isBlank()) {
            _toastMessage.value = "Connect a server first"
            return
        }
        runWithSpeakerGuard {
            playlistExpandJob?.cancel()
            radioStartJob?.cancel()
            radioStartJob = viewModelScope.launch {
                _toastMessage.value = "Starting Track Radio…"
                val tracks = runCatching {
                    authRepository.executeWithFailover { url, token ->
                        val uri = SonicRadioHelper.buildTrackRadioUri(current.activeServerId, ratingKey)
                        val fromPlayQueue = runCatching {
                            api.getTracksFromPlayQueue(url, token, uri, shuffle = false, includeRelated = true)
                        }.getOrNull()?.takeIf { it.size > 1 }
                        if (fromPlayQueue != null) return@executeWithFailover fromPlayQueue

                        val similar = runCatching {
                            api.getSonicallySimilarTracks(url, token, ratingKey, limit = 50, maxDistance = 0.25f)
                        }.getOrDefault(emptyList())
                        if (similar.isNotEmpty()) {
                            val seed = runCatching { api.getTrackMetadata(url, token, ratingKey) }.getOrNull()
                            return@executeWithFailover if (seed != null && similar.none { it.ratingKey == seed.ratingKey }) {
                                listOf(seed) + similar
                            } else {
                                similar
                            }
                        }
                        val sectionId = ensureMusicSectionId(current, url, token)
                        api.getRandomLibraryTracks(url, token, sectionId, limit = 50)
                    }
                }.getOrDefault(emptyList())

                if (tracks.isNotEmpty()) {
                    playbackController.playTracks(
                        tracks = tracks,
                        startIndex = 0,
                        offlineOnly = false,
                        enableShuffle = false
                    ).onSuccess { onStarted() }
                        .onFailure { _toastMessage.value = it.message ?: "Playback failed" }
                } else {
                    _toastMessage.value = "No radio tracks found"
                }
            }
        }
    }

    fun loadSonicallySimilarTracks(ratingKey: String) {
        val current = settings.value
        if (!current.hasServerCredentials) {
            _similarTracksState.value = UiLoadState.Error("Connect a media server first.")
            return
        }
        similarTracksJob?.cancel()
        similarTracksJob = viewModelScope.launch {
            _similarTracksState.value = UiLoadState.Loading
            runCatching {
                authRepository.executeWithFailover { url, token ->
                    api.getSonicallySimilarTracks(url, token, ratingKey, limit = 50, maxDistance = 0.25f)
                }
            }.onSuccess {
                _similarTracksState.value = UiLoadState.Loaded(it)
            }.onFailure { err ->
                if (err is kotlinx.coroutines.CancellationException) throw err
                _similarTracksState.value = UiLoadState.Error(err.message ?: "Sonic lookup failed")
            }
        }
    }

    fun loadSonicallySimilarAlbums(albumRatingKey: String) {
        val current = settings.value
        if (!current.hasServerCredentials) {
            _similarAlbumsState.value = UiLoadState.Error("Connect a media server first.")
            return
        }
        similarAlbumsJob?.cancel()
        similarAlbumsJob = viewModelScope.launch {
            _similarAlbumsState.value = UiLoadState.Loading
            runCatching {
                authRepository.executeWithFailover { url, token ->
                    api.getSonicallySimilarAlbums(url, token, albumRatingKey, limit = 20)
                }
            }.onSuccess {
                _similarAlbumsState.value = UiLoadState.Loaded(it)
            }.onFailure { err ->
                if (err is kotlinx.coroutines.CancellationException) throw err
                _similarAlbumsState.value = UiLoadState.Error(err.message ?: "Sonic lookup failed")
            }
        }
    }

    fun cycleTrackRating(ratingKey: String, currentRating: Float?) {
        if (ratingKey.isBlank()) return
        val nextState = io.github.wristtunes.data.model.TrackRatingState.fromUserRating(currentRating).next()
        setTrackRating(ratingKey, nextState)
    }

    fun setTrackRating(ratingKey: String, targetState: io.github.wristtunes.data.model.TrackRatingState) {
        if (ratingKey.isBlank()) return
        val optimisticRating = targetState.localRating ?: 0f
        _ratingOverrides.value = _ratingOverrides.value + (ratingKey to optimisticRating)
        playbackController.updateTrackUserRating(ratingKey, optimisticRating)
        viewModelScope.launch {
            val online = settings.value.hasServerCredentials && hasValidatedInternet()
            syncQueueManager.setTrackRatingAndQueue(
                ratingKey = ratingKey,
                targetState = targetState,
                isOnline = online
            )
            _toastMessage.value = when (targetState) {
                io.github.wristtunes.data.model.TrackRatingState.LIKED ->
                    if (online) "Liked" else "Liked (will sync)"
                io.github.wristtunes.data.model.TrackRatingState.DISLIKED ->
                    if (online) "Disliked" else "Disliked (will sync)"
                io.github.wristtunes.data.model.TrackRatingState.UNRATED ->
                    if (online) "Rating cleared" else "Rating cleared (will sync)"
            }
        }
    }

    // --- Playback with Speaker Blast Protection ---

    private fun runWithSpeakerGuard(action: () -> Unit) {
        if (audioRoutingGuard.shouldPromptForBluetooth(settings.value.requireBluetoothForPlayback)) {
            pendingSpeakerGuardedAction = action
            _showSpeakerGuardDialog.value = true
        } else {
            action()
        }
    }

    fun dismissSpeakerGuard() {
        pendingSpeakerGuardedAction = null
        _showSpeakerGuardDialog.value = false
    }

    fun confirmPlayOnSpeaker() {
        val pending = pendingSpeakerGuardedAction
        pendingSpeakerGuardedAction = null
        _showSpeakerGuardDialog.value = false
        pending?.invoke()
    }

    fun openBluetoothOutputPicker() {
        audioRoutingGuard.openBluetoothSettings()
    }

    fun requestPlayTracks(
        tracks: List<MediaTrack>,
        startIndex: Int,
        offlineOnly: Boolean,
        enableShuffle: Boolean = false,
        playlistPaginationKey: String? = null,
        onStarted: () -> Unit = {}
    ) {
        val pagination = _trackPagination.value
        val shouldExpandPlaylist = !offlineOnly &&
            playlistPaginationKey != null &&
            pagination.isPlaylist &&
            pagination.playlistKey == playlistPaginationKey &&
            pagination.hasMore

        runWithSpeakerGuard {
            playlistExpandJob?.cancel()
            playlistExpandJob = viewModelScope.launch {
                val result = playbackController.playTracks(
                    tracks = tracks,
                    startIndex = startIndex,
                    offlineOnly = offlineOnly,
                    enableShuffle = enableShuffle
                )
                result.onSuccess { queueGen ->
                    onStarted()
                    if (shouldExpandPlaylist) {
                        val allTracks = runCatching {
                            fetchAllPlaylistTracks(
                                playlistKey = playlistPaginationKey,
                                initial = tracks,
                                totalHint = pagination.totalCount
                            )
                        }.getOrNull() ?: return@launch
                        val remaining = PlaylistPaginationHelper.remainingTracksOutsideWindow(
                            allTracks = allTracks,
                            windowStart = 0,
                            windowCount = tracks.size
                        )
                        if (remaining.isNotEmpty()) {
                            playbackController.appendTracksIfQueueMatches(
                                expectedGeneration = queueGen,
                                tracks = remaining,
                                offlineOnly = false
                            )
                        }
                    }
                }.onFailure { err ->
                    _toastMessage.value = err.message ?: "Playback failed"
                }
            }
        }
    }

    fun requestShuffleTracks(
        loadedTracks: List<MediaTrack>,
        offlineOnly: Boolean,
        playlistPaginationKey: String? = null,
        onStarted: () -> Unit = {}
    ) {
        if (loadedTracks.isEmpty()) return
        val pagination = _trackPagination.value
        val pageSize = MediaServerApi.DEFAULT_PLAYLIST_PAGE_SIZE
        val total = pagination.totalCount ?: 0

        if (!offlineOnly &&
            playlistPaginationKey != null &&
            pagination.isPlaylist &&
            pagination.playlistKey == playlistPaginationKey &&
            pagination.hasMore &&
            total > pageSize
        ) {
            runWithSpeakerGuard {
                playlistExpandJob?.cancel()
                playlistExpandJob = viewModelScope.launch {
                    val maxStart = (total - pageSize).coerceAtLeast(0)
                    val randomStart = Random.nextInt(maxStart + 1)
                    val fetchedWindow = runCatching {
                        authRepository.executeWithFailover { url, token ->
                            api.getPlaylistTracksPage(
                                baseUrl = url,
                                token = token,
                                playlistRatingKey = playlistPaginationKey,
                                start = randomStart,
                                size = pageSize
                            )
                        }.tracks
                    }.getOrNull()?.takeIf { it.isNotEmpty() }

                    val windowStart = if (fetchedWindow != null) randomStart else 0
                    val sample = fetchedWindow ?: loadedTracks

                    playbackController.playTracks(
                        tracks = sample.shuffled(),
                        startIndex = 0,
                        offlineOnly = false,
                        enableShuffle = true
                    ).onSuccess { queueGen ->
                        onStarted()
                        val allTracks = runCatching {
                            fetchAllPlaylistTracks(
                                playlistKey = playlistPaginationKey,
                                initial = emptyList(),
                                totalHint = pagination.totalCount
                            )
                        }.getOrNull() ?: return@launch
                        val remaining = PlaylistPaginationHelper.remainingTracksOutsideWindow(
                            allTracks = allTracks,
                            windowStart = windowStart,
                            windowCount = sample.size
                        )
                        if (remaining.isNotEmpty()) {
                            playbackController.appendTracksIfQueueMatches(
                                expectedGeneration = queueGen,
                                tracks = remaining.shuffled(),
                                offlineOnly = false
                            )
                        }
                    }.onFailure { err ->
                        _toastMessage.value = err.message ?: "Playback failed"
                    }
                }
            }
        } else {
            requestPlayTracks(
                tracks = loadedTracks.shuffled(),
                startIndex = 0,
                offlineOnly = offlineOnly,
                enableShuffle = true,
                playlistPaginationKey = null,
                onStarted = onStarted
            )
        }
    }

    fun requestPlayOfflineCollection(collectionKey: String, onStarted: () -> Unit) {
        viewModelScope.launch {
            val tracks = offlineRepository.getTracksForCollection(collectionKey)
            if (tracks.isEmpty()) {
                _toastMessage.value = "No tracks saved"
                return@launch
            }
            requestPlayTracks(tracks, startIndex = 0, offlineOnly = true, onStarted = onStarted)
        }
    }

    /**
     * Launches a pinned or downloaded playlist from the Wear OS Tile: plays locally with zero
     * network when downloaded, otherwise fetches and streams from the server when online.
     */
    fun requestPlayPinnedOrOfflinePlaylist(rawPlaylistKey: String, onStarted: () -> Unit) {
        val cleanKey = rawPlaylistKey.removePrefix("playlist:").trim()
        if (cleanKey.isBlank()) {
            requestShuffleAllOffline(onStarted)
            return
        }
        viewModelScope.launch {
            container.ensureInitialized()
            val offlineKey = OfflineCollectionEntity.playlistKey(cleanKey)
            val localTracks = offlineRepository.getTracksForCollection(offlineKey)
            if (localTracks.isNotEmpty()) {
                requestPlayTracks(localTracks, startIndex = 0, offlineOnly = true, onStarted = onStarted)
                return@launch
            }
            val current = settingsRepository.settingsFlow.first()
            if (!current.hasServerCredentials || !hasValidatedInternet()) {
                _toastMessage.value = "Playlist not downloaded"
                return@launch
            }
            val page = runCatching {
                authRepository.executeWithFailover { url, token ->
                    api.getPlaylistTracksPage(
                        baseUrl = url,
                        token = token,
                        playlistRatingKey = cleanKey,
                        start = 0,
                        size = MediaServerApi.DEFAULT_PLAYLIST_PAGE_SIZE
                    )
                }
            }.getOrNull()
            if (page == null || page.tracks.isEmpty()) {
                _toastMessage.value = "Unable to load playlist"
                return@launch
            }
            requestPlayTracks(
                tracks = page.tracks,
                startIndex = 0,
                offlineOnly = false,
                onStarted = onStarted
            )
        }
    }

    fun requestPlayAllOffline(onStarted: () -> Unit) {
        viewModelScope.launch {
            val tracks = offlineRepository.getAllOfflineTracks()
            if (tracks.isEmpty()) {
                _toastMessage.value = "No offline tracks"
                return@launch
            }
            requestPlayTracks(tracks, startIndex = 0, offlineOnly = true, onStarted = onStarted)
        }
    }

    fun requestShuffleAllOffline(onStarted: () -> Unit) {
        viewModelScope.launch {
            val tracks = offlineRepository.getAllOfflineTracks()
            if (tracks.isEmpty()) {
                _toastMessage.value = "No offline tracks"
                return@launch
            }
            requestShuffleTracks(tracks, offlineOnly = true, onStarted = onStarted)
        }
    }

    fun shuffleAllLibrary(onStarted: () -> Unit = {}) {
        val current = settings.value
        if (!current.hasServerCredentials) {
            requestShuffleAllOffline(onStarted)
            return
        }
        runWithSpeakerGuard {
            playlistExpandJob?.cancel()
            collectionActionJob?.cancel()
            collectionActionJob = viewModelScope.launch {
                val remoteTracks = runCatching {
                    authRepository.executeWithFailover { url, token ->
                        val sectionId = ensureMusicSectionId(current, url, token)
                        api.getRandomLibraryTracks(url, token, sectionId, limit = 100)
                    }
                }.getOrDefault(emptyList())

                val useOfflineFallback = remoteTracks.isEmpty()
                val tracks = if (useOfflineFallback) {
                    offlineRepository.getAllOfflineTracks().shuffled()
                } else {
                    remoteTracks.shuffled()
                }
                if (tracks.isEmpty()) {
                    _toastMessage.value = "No tracks found"
                    return@launch
                }
                if (useOfflineFallback) {
                    _toastMessage.value = "Offline shuffle"
                }
                playbackController.playTracks(
                    tracks = tracks,
                    startIndex = 0,
                    offlineOnly = useOfflineFallback,
                    enableShuffle = true
                ).onSuccess { onStarted() }
                    .onFailure { _toastMessage.value = it.message ?: "Playback failed" }
            }
        }
    }

    fun playArtistTracks(artistKey: String, shuffle: Boolean, onStarted: () -> Unit = {}) {
        val current = settings.value
        if (!current.hasServerCredentials || artistKey.isBlank()) {
            _toastMessage.value = "Connect a server first"
            return
        }
        runWithSpeakerGuard {
            playlistExpandJob?.cancel()
            collectionActionJob?.cancel()
            collectionActionJob = viewModelScope.launch {
                val tracks = runCatching {
                    authRepository.executeWithFailover { url, token ->
                        val leaves = runCatching {
                            api.getArtistTracks(url, token, artistKey)
                        }.getOrDefault(emptyList())
                        if (leaves.isNotEmpty()) return@executeWithFailover leaves
                        val albums = api.getArtistAlbums(url, token, artistKey)
                        coroutineScope {
                            albums.map { album ->
                                async {
                                    runCatching { api.getAlbumTracks(url, token, album.ratingKey) }
                                        .getOrDefault(emptyList())
                                }
                            }.awaitAll().flatten()
                        }
                    }
                }.getOrDefault(emptyList())

                if (tracks.isEmpty()) {
                    _toastMessage.value = "No tracks found for artist"
                    return@launch
                }
                val ordered = if (shuffle) tracks.shuffled() else tracks
                playbackController.playTracks(
                    tracks = ordered,
                    startIndex = 0,
                    offlineOnly = false,
                    enableShuffle = shuffle
                ).onSuccess { onStarted() }
                    .onFailure { _toastMessage.value = it.message ?: "Playback failed" }
            }
        }
    }

    fun playRecentlyAddedTracks(
        loadedAlbums: List<MediaAlbum>,
        shuffle: Boolean,
        onStarted: () -> Unit = {}
    ) {
        val current = settings.value
        if (!current.hasServerCredentials) {
            _toastMessage.value = "Connect a server first"
            return
        }
        runWithSpeakerGuard {
            playlistExpandJob?.cancel()
            collectionActionJob?.cancel()
            collectionActionJob = viewModelScope.launch {
                val tracks = runCatching {
                    authRepository.executeWithFailover { url, token ->
                        val sectionId = ensureMusicSectionId(current, url, token)
                        val recentTracks = runCatching {
                            api.getRecentlyAddedTracks(url, token, sectionId, limit = 100)
                        }.getOrDefault(emptyList())
                        if (recentTracks.isNotEmpty()) return@executeWithFailover recentTracks
                        coroutineScope {
                            loadedAlbums.take(10).map { album ->
                                async {
                                    runCatching { api.getAlbumTracks(url, token, album.ratingKey) }
                                        .getOrDefault(emptyList())
                                }
                            }.awaitAll().flatten()
                        }
                    }
                }.getOrDefault(emptyList())

                if (tracks.isEmpty()) {
                    _toastMessage.value = "No recent tracks found"
                    return@launch
                }
                val ordered = if (shuffle) tracks.shuffled() else tracks
                playbackController.playTracks(
                    tracks = ordered,
                    startIndex = 0,
                    offlineOnly = false,
                    enableShuffle = shuffle
                ).onSuccess { onStarted() }
                    .onFailure { _toastMessage.value = it.message ?: "Playback failed" }
            }
        }
    }

    fun resumeSavedOrPlayOffline(onStarted: () -> Unit) {
        if (playbackState.value.hasActiveItem) {
            onStarted()
            if (!playbackState.value.isPlaying) {
                togglePlayPauseGuarded()
            }
            return
        }
        viewModelScope.launch {
            val snapshot = offlineRepository.loadPlaybackSnapshot()
            if (snapshot != null && snapshot.items.isNotEmpty()) {
                runWithSpeakerGuard {
                    playlistExpandJob?.cancel()
                    viewModelScope.launch {
                        playbackController.playTracks(
                            tracks = snapshot.items,
                            startIndex = snapshot.currentIndex.coerceIn(0, snapshot.items.lastIndex),
                            offlineOnly = snapshot.offlineOnly,
                            enableShuffle = snapshot.shuffleMode,
                            startPositionMs = snapshot.positionMs,
                            repeatMode = snapshot.repeatMode
                        ).onSuccess {
                            onStarted()
                        }.onFailure { err ->
                            _toastMessage.value = err.message ?: "Unable to resume"
                        }
                    }
                }
            } else {
                requestPlayAllOffline(onStarted)
            }
        }
    }

    fun togglePlayPauseGuarded() {
        if (playbackState.value.isPlaying) {
            playbackController.togglePlayPause()
        } else {
            runWithSpeakerGuard { playbackController.togglePlayPause() }
        }
    }

    fun jumpToQueueIndex(index: Int) {
        runWithSpeakerGuard { playbackController.skipToQueueIndex(index) }
    }

    fun removeQueueItem(index: Int) {
        if (playbackController.removeQueueItem(index)) {
            _toastMessage.value = "Removed from queue"
        }
    }

    fun setSleepTimer(preset: SleepTimerPreset) {
        container.sleepTimerController.start(preset)
        _toastMessage.value = when (preset) {
            SleepTimerPreset.OFF -> "Sleep timer off"
            SleepTimerPreset.END_OF_TRACK -> "Sleep: end of track"
            else -> "Sleep timer: ${preset.label}"
        }
    }

    // --- Offline Download Management ---

    fun downloadTrack(track: MediaTrack) {
        if (!settings.value.hasServerCredentials) {
            _toastMessage.value = "Connect a server first"
            return
        }
        runWithDownloadGuardrails(listOf(track), bypassLtePrompt = true) {
            downloadController.enqueueTrack(track)
            _toastMessage.value = "Queued ${track.title}"
        }
    }

    fun downloadCurrentTrack() {
        val current = playbackState.value
        if (current.ratingKey.isBlank() || current.isOfflineTrack) return
        if (downloadCurrentJob?.isActive == true) return
        val s = settings.value
        if (!s.hasServerCredentials) return
        downloadCurrentJob = viewModelScope.launch {
            val track = runCatching {
                authRepository.executeWithFailover { url, token ->
                    api.getTrackMetadata(url, token, current.ratingKey)
                }
            }.getOrNull()
            if (track != null) {
                runWithDownloadGuardrails(listOf(track), bypassLtePrompt = true) {
                    downloadController.enqueueTrack(track)
                    _toastMessage.value = "Queued ${track.title}"
                }
            } else {
                _toastMessage.value = "Could not fetch track"
            }
        }
    }

    fun downloadAlbum(albumKey: String, title: String, subtitle: String, tracks: List<MediaTrack>) {
        if (!settings.value.hasServerCredentials) {
            _toastMessage.value = "Connect a server first"
            return
        }
        runWithDownloadGuardrails(tracks) {
            downloadController.enqueueCollection(
                collectionKey = OfflineCollectionEntity.albumKey(albumKey),
                collectionType = "album",
                collectionTitle = title,
                collectionSubtitle = subtitle,
                tracks = tracks
            )
            _toastMessage.value = "Downloading album"
        }
    }

    fun downloadPlaylist(playlistKey: String, title: String, tracks: List<MediaTrack>) {
        if (!settings.value.hasServerCredentials) {
            _toastMessage.value = "Connect a server first"
            return
        }
        val pagination = _trackPagination.value
        if (pagination.isPlaylist && pagination.playlistKey == playlistKey && pagination.hasMore) {
            playlistDownloadJob?.cancel()
            _toastMessage.value = "Checking full playlist…"
            playlistDownloadJob = viewModelScope.launch {
                val fullResult = runCatching {
                    fetchAllPlaylistTracks(
                        playlistKey = playlistKey,
                        initial = tracks,
                        totalHint = pagination.totalCount
                    )
                }
                val allTracks = fullResult.getOrDefault(tracks)
                runWithDownloadGuardrails(allTracks) {
                    downloadController.enqueueCollection(
                        collectionKey = OfflineCollectionEntity.playlistKey(playlistKey),
                        collectionType = "playlist",
                        collectionTitle = title,
                        collectionSubtitle = "${allTracks.size} tracks",
                        tracks = allTracks
                    )
                    _toastMessage.value = if (fullResult.isSuccess) {
                        "Downloading ${allTracks.size} tracks"
                    } else {
                        "Full fetch failed; queuing ${allTracks.size} loaded"
                    }
                }
            }
        } else {
            runWithDownloadGuardrails(tracks) {
                downloadController.enqueueCollection(
                    collectionKey = OfflineCollectionEntity.playlistKey(playlistKey),
                    collectionType = "playlist",
                    collectionTitle = title,
                    collectionSubtitle = "${tracks.size} tracks",
                    tracks = tracks
                )
                _toastMessage.value = "Downloading playlist"
            }
        }
    }

    fun syncOfflineCollection(collection: OfflineCollectionEntity) {
        val rawKey = collection.collectionKey
        when {
            rawKey.startsWith("playlist:") -> {
                syncPlaylistChanges(
                    playlistKey = rawKey.removePrefix("playlist:"),
                    title = collection.title
                )
            }
            rawKey.startsWith("album:") -> {
                syncAlbumChanges(
                    albumKey = rawKey.removePrefix("album:"),
                    title = collection.title,
                    subtitle = collection.subtitle
                )
            }
        }
    }

    fun maybeAutoSyncPlaylistInBackground(playlistKey: String, title: String) {
        if (!settings.value.hasServerCredentials || playlistKey.isBlank()) return
        val collectionKey = OfflineCollectionEntity.playlistKey(playlistKey)
        if (collectionKey in autoSyncedCollectionKeys) return
        silentSyncJob?.cancel()
        silentSyncJob = viewModelScope.launch {
            val isDownloadedPlaylist = offlineRepository.getTracksForCollection(collectionKey).isNotEmpty()
            if (!isDownloadedPlaylist) return@launch
            autoSyncedCollectionKeys.add(collectionKey)
            val remoteTracks = runCatching {
                fetchAllPlaylistTracks(playlistKey = playlistKey, initial = emptyList(), totalHint = null)
            }.getOrNull() ?: return@launch
            applyIncrementalDiffSync(
                collectionKey = collectionKey,
                collectionType = "playlist",
                title = title,
                subtitle = "${remoteTracks.size} tracks",
                remoteTracks = remoteTracks,
                silent = true
            )
        }
    }

    fun syncPlaylistChanges(playlistKey: String, title: String, silent: Boolean = false) {
        if (!settings.value.hasServerCredentials) {
            if (!silent) _toastMessage.value = "Connect a server first"
            return
        }
        val collectionKey = OfflineCollectionEntity.playlistKey(playlistKey)
        playlistDownloadJob?.cancel()
        if (!silent) _toastMessage.value = "Syncing changes…"
        playlistDownloadJob = viewModelScope.launch {
            val remoteTracks = runCatching {
                fetchAllPlaylistTracks(playlistKey = playlistKey, initial = emptyList(), totalHint = null)
            }.getOrElse { err ->
                if (err is kotlinx.coroutines.CancellationException) throw err
                if (!silent) _toastMessage.value = err.message ?: "Sync failed"
                return@launch
            }
            applyIncrementalDiffSync(
                collectionKey = collectionKey,
                collectionType = "playlist",
                title = title,
                subtitle = "${remoteTracks.size} tracks",
                remoteTracks = remoteTracks,
                silent = silent
            )
        }
    }

    fun syncAlbumChanges(albumKey: String, title: String, subtitle: String, silent: Boolean = false) {
        if (!settings.value.hasServerCredentials) {
            if (!silent) _toastMessage.value = "Connect a server first"
            return
        }
        val collectionKey = OfflineCollectionEntity.albumKey(albumKey)
        playlistDownloadJob?.cancel()
        if (!silent) _toastMessage.value = "Syncing album…"
        playlistDownloadJob = viewModelScope.launch {
            val remoteTracks = runCatching {
                authRepository.executeWithFailover { url, token ->
                    api.getAlbumTracks(url, token, albumKey)
                }
            }.getOrElse { err ->
                if (err is kotlinx.coroutines.CancellationException) throw err
                if (!silent) _toastMessage.value = err.message ?: "Sync failed"
                return@launch
            }
            applyIncrementalDiffSync(
                collectionKey = collectionKey,
                collectionType = "album",
                title = title,
                subtitle = subtitle,
                remoteTracks = remoteTracks,
                silent = silent
            )
        }
    }

    private suspend fun applyIncrementalDiffSync(
        collectionKey: String,
        collectionType: String,
        title: String,
        subtitle: String,
        remoteTracks: List<MediaTrack>,
        silent: Boolean = false
    ) {
        val localInCollection = offlineRepository.getTracksForCollection(collectionKey).map { it.ratingKey }
        val validLocalKeys = withContext(Dispatchers.IO) {
            offlineRepository.getAllOfflineTracks()
                .filter { track ->
                    val path = track.localFilePath
                    !path.isNullOrBlank() && java.io.File(path).let { it.exists() && it.length() > 0L }
                }
                .map { it.ratingKey }
                .toSet()
        }

        val diff = PlaylistDiffSync.compute(
            localCollectionKeys = localInCollection,
            allValidLocalTrackKeys = validLocalKeys,
            remoteTracks = remoteTracks
        )

        val positionsByKey = diff.orderedEntries.toMap()
        val linkTasks = diff.alreadyDownloadedElsewhere.map { (track, pos) -> track to pos }
        if (linkTasks.isNotEmpty()) {
            downloadController.enqueueTracksWithPositions(
                collectionKey = collectionKey,
                collectionType = collectionType,
                collectionTitle = title,
                collectionSubtitle = subtitle,
                collectionTrackCount = diff.orderedEntries.size,
                tracksWithPositions = linkTasks
            )
        }

        // Only update/prune cross-refs for removed + unchanged entries immediately; newly
        // downloaded tracks add their cross-refs atomically as they complete.
        val existingOrdered = diff.orderedEntries.filter { (key, _) ->
            key in validLocalKeys
        }
        offlineRepository.syncCollectionCrossRefsAndPrune(
            collectionKey = collectionKey,
            newTitle = title,
            newSubtitle = subtitle,
            orderedKeys = existingOrdered,
            toRemoveKeys = diff.toRemoveKeys
        )

        if (diff.toDownload.isNotEmpty()) {
            val newWithPositions = diff.toDownload.mapNotNull { track ->
                positionsByKey[track.ratingKey]?.let { pos -> track to pos }
            }
            runWithDownloadGuardrails(diff.toDownload, bypassLtePrompt = silent) {
                downloadController.enqueueTracksWithPositions(
                    collectionKey = collectionKey,
                    collectionType = collectionType,
                    collectionTitle = title,
                    collectionSubtitle = subtitle,
                    collectionTrackCount = diff.orderedEntries.size,
                    tracksWithPositions = newWithPositions
                )
                if (!silent) {
                    _toastMessage.value = "+${diff.addedCount} added, -${diff.removedCount} removed"
                }
            }
        } else if (!silent && (diff.removedCount > 0 || diff.alreadyDownloadedElsewhere.isNotEmpty())) {
            _toastMessage.value = "Synced (-${diff.removedCount}, linked ${diff.alreadyDownloadedElsewhere.size})"
        } else if (!silent) {
            _toastMessage.value = "Already in sync"
        }
    }

    private suspend fun fetchAllPlaylistTracks(
        playlistKey: String,
        initial: List<MediaTrack>,
        totalHint: Int? = null
    ): List<MediaTrack> = PlaylistPaginationHelper.collectAllPages(
        initial = initial,
        totalHint = totalHint,
        pageSize = PlaylistPaginationHelper.DEFAULT_FULL_FETCH_PAGE_SIZE
    ) { start, size ->
        authRepository.executeWithFailover { url, token ->
            api.getPlaylistTracksPage(
                baseUrl = url,
                token = token,
                playlistRatingKey = playlistKey,
                start = start,
                size = size
            )
        }
    }

    fun deleteOfflineCollection(collectionKey: String) {
        viewModelScope.launch {
            offlineRepository.deleteCollectionAndOrphans(collectionKey)
            _toastMessage.value = "Removed download"
        }
    }

    fun deleteOfflineTrack(ratingKey: String) {
        viewModelScope.launch {
            offlineRepository.deleteSingleTrack(ratingKey)
            _toastMessage.value = "Removed track"
        }
    }

    fun deleteAllOffline() {
        viewModelScope.launch {
            downloadController.cancelAll()
            offlineRepository.deleteAllDownloads()
            _toastMessage.value = "Cleared downloads"
        }
    }

    // --- Settings Toggles ---

    fun setStreamQuality(quality: StreamQuality) {
        viewModelScope.launch {
            settingsRepository.setStreamQuality(quality)
        }
    }

    fun setDownloadQuality(quality: DownloadQuality) {
        viewModelScope.launch {
            settingsRepository.setDownloadQuality(quality)
        }
    }

    fun setAccentColor(accentColor: AccentColor) {
        viewModelScope.launch {
            settingsRepository.setAccentColor(accentColor)
            WristTunesSurfaceUpdater.requestTileUpdate(getApplication())
        }
    }

    fun togglePlayerBackgroundMode() {
        val next = when (settings.value.playerBackgroundMode) {
            PlayerBackgroundMode.PURE_BLACK -> PlayerBackgroundMode.SUBTLE_ART
            PlayerBackgroundMode.SUBTLE_ART -> PlayerBackgroundMode.PURE_BLACK
        }
        viewModelScope.launch {
            settingsRepository.setPlayerBackgroundMode(next)
        }
    }

    fun togglePinnedPlaylist(ratingKey: String, title: String = "") {
        if (ratingKey.isBlank()) return
        viewModelScope.launch {
            val isNowPinned = settingsRepository.togglePinnedPlaylist(ratingKey, title)
            WristTunesSurfaceUpdater.requestTileUpdate(getApplication(), force = true)
            _toastMessage.value = if (isNowPinned) "Pinned playlist" else "Unpinned playlist"
        }
    }

    fun toggleDownloadOnWifiOnly() {
        viewModelScope.launch {
            settingsRepository.setDownloadOnWifiOnly(!settings.value.downloadOnWifiOnly)
        }
    }

    fun toggleLoudnessLeveling() {
        viewModelScope.launch {
            settingsRepository.setLoudnessLevelingEnabled(!settings.value.loudnessLevelingEnabled)
        }
    }

    fun toggleRequireBluetooth() {
        viewModelScope.launch {
            settingsRepository.setRequireBluetooth(!settings.value.requireBluetoothForPlayback)
        }
    }

    fun setOfflineStorageLimit(limit: OfflineStorageLimit) {
        viewModelScope.launch {
            settingsRepository.setOfflineStorageLimit(limit)
        }
    }

    fun toggleWarnLargeLteDownloads() {
        viewModelScope.launch {
            settingsRepository.setWarnLargeLteDownloads(!settings.value.warnLargeLteDownloads)
        }
    }

    fun clearStreamCache() {
        viewModelScope.launch {
            streamCacheManager.clear()
            _toastMessage.value = "Cleared stream cache"
        }
    }

    fun retestDirectConnections() {
        if (_retestingDirect.value) return
        viewModelScope.launch {
            _retestingDirect.value = true
            val health = runCatching { authRepository.retestDirectConnections() }.getOrNull()
            _retestingDirect.value = false
            _toastMessage.value = when {
                health == null -> "Retest failed"
                health.isRelay -> "Still on Relay — check port-forwarding"
                else -> "Connected: ${health.type.label}"
            }
        }
    }

    // --- OTA Self-Updates ---

    fun checkForUpdates() {
        appSelfUpdater.checkForUpdates()
    }

    fun installUpdate(release: AvailableUpdate) {
        appSelfUpdater.startUpdate(release)
    }

    fun toggleAutoCheckUpdates() {
        viewModelScope.launch {
            settingsRepository.setAutoCheckUpdates(!settings.value.autoCheckUpdates)
        }
    }
}
