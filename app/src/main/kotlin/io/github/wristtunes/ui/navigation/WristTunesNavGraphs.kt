package io.github.wristtunes.ui.navigation

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.wear.compose.foundation.AmbientMode
import androidx.wear.compose.foundation.LocalAmbientModeManager
import androidx.wear.compose.navigation.composable
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.model.TrackRatingState
import io.github.wristtunes.data.offline.OfflineCollectionEntity
import io.github.wristtunes.ui.screens.AboutScreen
import io.github.wristtunes.ui.screens.AccentColorScreen
import io.github.wristtunes.ui.screens.AlbumsScreen
import io.github.wristtunes.ui.screens.AppUpdatesScreen
import io.github.wristtunes.ui.screens.AppearanceSettingsScreen
import io.github.wristtunes.ui.screens.ArtistsScreen
import io.github.wristtunes.ui.screens.DiagnosticsScreen
import io.github.wristtunes.ui.screens.DownloadQualityScreen
import io.github.wristtunes.ui.screens.DownloadedScreen
import io.github.wristtunes.ui.screens.HomeScreen
import io.github.wristtunes.ui.screens.ManualServerScreen
import io.github.wristtunes.ui.screens.MusicLibraryPickerScreen
import io.github.wristtunes.ui.screens.PinAuthScreen
import io.github.wristtunes.ui.screens.PlaybackSettingsScreen
import io.github.wristtunes.ui.screens.PlayerBackgroundScreen
import io.github.wristtunes.ui.screens.PlayerWatchScreen
import io.github.wristtunes.ui.screens.PlaylistsScreen
import io.github.wristtunes.ui.screens.ProgressRingStyleScreen
import io.github.wristtunes.ui.screens.RadiosScreen
import io.github.wristtunes.ui.screens.RatingControlModeScreen
import io.github.wristtunes.ui.screens.SearchScreen
import io.github.wristtunes.ui.screens.ServerPickerScreen
import io.github.wristtunes.ui.screens.ServerSettingsScreen
import io.github.wristtunes.ui.screens.SettingsScreen
import io.github.wristtunes.ui.screens.StorageLimitScreen
import io.github.wristtunes.ui.screens.StorageSettingsScreen
import io.github.wristtunes.ui.screens.StreamQualityScreen
import io.github.wristtunes.ui.screens.TrackListScreen
import io.github.wristtunes.ui.screens.UpNextQueuePage
import io.github.wristtunes.ui.screens.WalkLogExportScreen
import io.github.wristtunes.ui.state.CollectionActionType
import io.github.wristtunes.ui.state.WristTunesViewModel
import java.io.File

internal data class TrackActionSelection(
    val track: MediaTrack,
    val formatBadge: String = "",
    val artworkModel: Any? = null,
    val offlineMode: Boolean = false,
    val fromPlayer: Boolean = false
)

private fun resolveTrackActionArtwork(
    track: MediaTrack,
    artworkUrlProvider: (String?) -> String?
): Any? = track.localThumbPath?.takeIf { it.isNotBlank() }?.let(::File)
    ?: artworkUrlProvider(track.thumbPath)

internal fun NavGraphBuilder.wristTunesAuthAndServerRoutes(
    navController: NavController,
    viewModel: WristTunesViewModel,
    onClearForwardHistory: () -> Unit
) {
    composable(Routes.HOME) {
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
        val downloadState by viewModel.downloadState.collectAsStateWithLifecycle()
        val offlineTrackCount by viewModel.offlineTrackCount.collectAsStateWithLifecycle()
        val availableUpdate by viewModel.availableUpdate.collectAsStateWithLifecycle()
        HomeScreen(
            settings = settings,
            playbackState = playbackState,
            downloadState = downloadState,
            offlineTrackCount = offlineTrackCount,
            availableUpdate = availableUpdate,
            onOpenPlayer = {
                navController.navigate(Routes.PLAYER) { launchSingleTop = true }
            },
            onOpenDownloaded = { navController.navigate(Routes.DOWNLOADED) },
            onOpenRadios = { navController.navigate(Routes.RADIOS) },
            onOpenPlaylists = { navController.navigate(Routes.PLAYLISTS) },
            onOpenRecentlyPlayed = { navController.navigate(Routes.RECENTLY_PLAYED) },
            onOpenRecentlyAdded = { navController.navigate(Routes.RECENTLY_ADDED) },
            onOpenArtists = { navController.navigate(Routes.ARTISTS) },
            onOpenSearch = { navController.navigate(Routes.SEARCH) },
            onOpenSettings = { navController.navigate(Routes.SETTINGS) },
            onOpenUpdates = {
                if (viewModel.isSelfUpdateEnabled) {
                    navController.navigate(Routes.SETTINGS_UPDATES)
                } else {
                    navController.navigate(Routes.SETTINGS)
                }
            },
            onOpenAuth = {
                viewModel.resetAuthState()
                navController.navigate(Routes.AUTH)
            },
            onCancelDownloads = { viewModel.downloadController.cancelAll() }
        )
    }

    composable(Routes.AUTH) {
        val authState by viewModel.authState.collectAsStateWithLifecycle()
        PinAuthScreen(
            authState = authState,
            onRequestPin = { viewModel.startPinAuth() },
            onCancelPin = { viewModel.cancelPinAuth() },
            onPausePin = { viewModel.pausePinAuth() },
            onResumePin = { viewModel.resumePinAuthIfNeeded() },
            onOpenManual = {
                viewModel.clearManualAuthMessage()
                navController.navigate(Routes.MANUAL_AUTH)
            },
            onOpenDownloaded = { navController.navigate(Routes.DOWNLOADED) },
            onLinked = {
                viewModel.resetAuthState()
                onClearForwardHistory()
                navController.navigate(Routes.HOME) {
                    popUpTo(Routes.HOME) { inclusive = true }
                }
            },
            onNeedsServerPick = {
                viewModel.resetAuthState()
                onClearForwardHistory()
                navController.navigate(Routes.SERVERS) {
                    popUpTo(Routes.AUTH) { inclusive = true }
                }
            }
        )
    }

    composable(Routes.MANUAL_AUTH) {
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        val manualBusy by viewModel.manualAuthBusy.collectAsStateWithLifecycle()
        val manualError by viewModel.manualAuthMessage.collectAsStateWithLifecycle()
        ManualServerScreen(
            initialUrl = settings.activeBaseUrl,
            isBusy = manualBusy,
            errorMessage = manualError,
            onSave = { url, token ->
                viewModel.submitManualServer(url, token) {
                    onClearForwardHistory()
                    navController.navigate(Routes.HOME) {
                        popUpTo(Routes.HOME) { inclusive = true }
                    }
                }
            }
        )
    }

    composable(Routes.SERVERS) {
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        val serverScanBusy by viewModel.serverScanBusy.collectAsStateWithLifecycle()
        ServerPickerScreen(
            settings = settings,
            isScanning = serverScanBusy,
            onSelectConnection = { server, conn ->
                viewModel.selectConnection(server, conn) {
                    onClearForwardHistory()
                    navController.navigate(Routes.HOME) {
                        popUpTo(Routes.HOME) { inclusive = true }
                    }
                }
            },
            onRescan = { viewModel.rescanServers() },
            onOpenManual = {
                viewModel.clearManualAuthMessage()
                navController.navigate(Routes.MANUAL_AUTH)
            }
        )
    }
}

internal fun NavGraphBuilder.wristTunesLibraryRoutes(
    navController: NavController,
    viewModel: WristTunesViewModel,
    hasActiveOverlayProvider: () -> Boolean,
    onOpenSleepTimer: () -> Unit,
    onSelectActionTrack: (TrackActionSelection) -> Unit
) {
    composable(Routes.DOWNLOADED) {
        val offlineCollections by viewModel.offlineCollections.collectAsStateWithLifecycle()
        val offlineStorage by viewModel.offlineStorage.collectAsStateWithLifecycle()
        val downloadState by viewModel.downloadState.collectAsStateWithLifecycle()
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        DownloadedScreen(
            collections = offlineCollections,
            storage = offlineStorage,
            downloadState = downloadState,
            canSync = settings.hasServerCredentials,
            onPlayAllOffline = {
                viewModel.requestPlayAllOffline {
                    navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                }
            },
            onOpenCollection = { collection ->
                if (collection.type == "track") {
                    viewModel.requestPlayOfflineCollection(collection.collectionKey) {
                        navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                    }
                } else {
                    navController.navigate(
                        Routes.offlineCollection(collection.collectionKey, collection.title)
                    )
                }
            },
            onSyncCollection = { collection -> viewModel.syncOfflineCollection(collection) },
            onCancelDownloads = { viewModel.downloadController.cancelAll() },
            onDeleteCollection = { key -> viewModel.deleteOfflineCollection(key) },
            onDeleteAll = { viewModel.deleteAllOffline() }
        )
    }

    composable(Routes.RADIOS) {
        val stationsState by viewModel.stationsState.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { viewModel.loadStations() }
        RadiosScreen(
            state = stationsState,
            artworkUrlProvider = { viewModel.artworkUrl(it) },
            onRetry = { viewModel.loadStations(forceRefresh = true) },
            onStationClick = { station ->
                viewModel.playStation(station) {
                    navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                }
            },
            onStartLibraryShuffle = {
                viewModel.startLibraryRadio {
                    navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                }
            }
        )
    }

    composable(
        route = Routes.SONIC_TRACKS,
        arguments = listOf(
            navArgument("trackKey") { type = NavType.StringType },
            navArgument("title") { type = NavType.StringType }
        )
    ) { entry ->
        val trackKey = entry.arguments?.getString("trackKey").orEmpty()
        val title = entry.arguments?.getString("title").orEmpty()
        val similarState by viewModel.similarTracksState.collectAsStateWithLifecycle()
        val downloadedKeys by viewModel.downloadedKeys.collectAsStateWithLifecycle()
        val downloadState by viewModel.downloadState.collectAsStateWithLifecycle()
        val ratingOverrides by viewModel.ratingOverrides.collectAsStateWithLifecycle()
        val loadingCollectionAction by viewModel.loadingCollectionAction.collectAsStateWithLifecycle()
        val sonicCollectionId = "sonic:$trackKey"
        val activeLoadingAction = loadingCollectionAction
            ?.takeIf { it.collectionId == sonicCollectionId }
            ?.action
        LaunchedEffect(trackKey) { viewModel.loadSonicallySimilarTracks(trackKey) }
        TrackListScreen(
            title = "Similar: $title",
            state = similarState,
            downloadedKeys = downloadedKeys,
            downloadState = downloadState,
            isOfflineMode = false,
            artworkUrlProvider = { viewModel.artworkUrl(it) },
            onRetry = { viewModel.loadSonicallySimilarTracks(trackKey) },
            onPlayTrack = { tracks, index ->
                viewModel.requestPlayTracks(
                    tracks = tracks,
                    startIndex = index,
                    offlineOnly = false,
                    collectionId = if (index == 0) sonicCollectionId else null,
                    actionType = CollectionActionType.PLAY
                ) {
                    navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                }
            },
            onShufflePlay = { tracks ->
                viewModel.requestShuffleTracks(
                    loadedTracks = tracks,
                    offlineOnly = false,
                    collectionId = sonicCollectionId
                ) {
                    navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                }
            },
            onTrackLongClick = { track ->
                onSelectActionTrack(
                    TrackActionSelection(
                        track = track,
                        artworkModel = resolveTrackActionArtwork(track, viewModel::artworkUrl)
                    )
                )
            },
            ratingOverrides = ratingOverrides,
            loadingAction = activeLoadingAction
        )
    }

    composable(
        route = Routes.SONIC_ALBUMS,
        arguments = listOf(
            navArgument("albumKey") { type = NavType.StringType },
            navArgument("title") { type = NavType.StringType }
        )
    ) { entry ->
        val albumKey = entry.arguments?.getString("albumKey").orEmpty()
        val title = entry.arguments?.getString("title").orEmpty()
        val similarAlbumsState by viewModel.similarAlbumsState.collectAsStateWithLifecycle()
        LaunchedEffect(albumKey) { viewModel.loadSonicallySimilarAlbums(albumKey) }
        AlbumsScreen(
            headerTitle = "Similar: $title",
            state = similarAlbumsState,
            artworkUrlProvider = { viewModel.artworkUrl(it) },
            onRetry = { viewModel.loadSonicallySimilarAlbums(albumKey) },
            onAlbumClick = { album ->
                navController.navigate(Routes.albumTracks(album.ratingKey, album.title))
            }
        )
    }

    composable(Routes.PLAYLISTS) {
        val playlistsState by viewModel.playlistsState.collectAsStateWithLifecycle()
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { viewModel.loadPlaylists() }
        PlaylistsScreen(
            state = playlistsState,
            artworkUrlProvider = { viewModel.artworkUrl(it) },
            onRetry = { viewModel.loadPlaylists(forceRefresh = true) },
            onPlaylistClick = { playlist ->
                navController.navigate(Routes.playlistTracks(playlist.ratingKey, playlist.title))
            },
            pinnedKeys = settings.pinnedPlaylistKeys,
            onTogglePin = { playlist -> viewModel.togglePinnedPlaylist(playlist.ratingKey, playlist.title) }
        )
    }

    composable(Routes.RECENTLY_PLAYED) {
        val recentPlayedState by viewModel.recentlyPlayedState.collectAsStateWithLifecycle()
        val downloadedKeys by viewModel.downloadedKeys.collectAsStateWithLifecycle()
        val ratingOverrides by viewModel.ratingOverrides.collectAsStateWithLifecycle()
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        val loadingCollectionAction by viewModel.loadingCollectionAction.collectAsStateWithLifecycle()
        val hasServerCredentials = settings.hasServerCredentials
        val collectionId = "recently_played"
        val activeLoadingAction = loadingCollectionAction
            ?.takeIf { it.collectionId == collectionId }
            ?.action
        LaunchedEffect(Unit) { viewModel.loadRecentlyPlayed() }
        TrackListScreen(
            title = "Recently Played",
            state = recentPlayedState,
            downloadedKeys = downloadedKeys,
            isOfflineMode = !hasServerCredentials,
            artworkUrlProvider = { viewModel.artworkUrl(it) },
            onRetry = { viewModel.loadRecentlyPlayed(forceRefresh = true) },
            onPlayTrack = { tracks, index ->
                val offlineOnly = !hasServerCredentials
                viewModel.requestPlayTracks(
                    tracks = tracks,
                    startIndex = index,
                    offlineOnly = offlineOnly,
                    collectionId = if (index == 0) collectionId else null,
                    actionType = CollectionActionType.PLAY
                ) {
                    navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                }
            },
            onShufflePlay = { tracks ->
                val offlineOnly = !hasServerCredentials
                viewModel.requestShuffleTracks(
                    loadedTracks = tracks,
                    offlineOnly = offlineOnly,
                    collectionId = collectionId
                ) {
                    navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                }
            },
            onTrackLongClick = { track ->
                onSelectActionTrack(
                    TrackActionSelection(
                        track = track,
                        artworkModel = resolveTrackActionArtwork(track, viewModel::artworkUrl),
                        offlineMode = !hasServerCredentials
                    )
                )
            },
            ratingOverrides = ratingOverrides,
            loadingAction = activeLoadingAction
        )
    }

    composable(Routes.SEARCH) {
        val query by viewModel.searchQuery.collectAsStateWithLifecycle()
        val searchState by viewModel.searchState.collectAsStateWithLifecycle()
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        SearchScreen(
            query = query,
            isOfflineMode = !settings.hasServerCredentials,
            state = searchState,
            artworkUrlProvider = { viewModel.artworkUrl(it) },
            onQueryChange = { viewModel.updateSearchQuery(it) },
            onSubmitSearch = { viewModel.runSearch(it) },
            onClear = { viewModel.clearSearch() },
            onPlayTrack = { tracks, index ->
                val offlineOnly = !settings.hasServerCredentials
                viewModel.requestPlayTracks(tracks, index, offlineOnly = offlineOnly) {
                    navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                }
            },
            onArtistClick = { artist ->
                navController.navigate(Routes.artistAlbums(artist.ratingKey, artist.title))
            },
            onAlbumClick = { album ->
                navController.navigate(Routes.albumTracks(album.ratingKey, album.title))
            }
        )
    }

    composable(Routes.QUEUE) {
        val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
        val queueItems by viewModel.queueState.collectAsStateWithLifecycle()
        val currentQueueIndex by viewModel.currentQueueIndex.collectAsStateWithLifecycle()
        val downloadedKeys by viewModel.downloadedKeys.collectAsStateWithLifecycle()
        val sleepTimerState by viewModel.sleepTimerState.collectAsStateWithLifecycle()
        val hasActiveOverlay = hasActiveOverlayProvider()
        val ambientDetails = LocalAmbientModeManager.current?.currentAmbientMode as? AmbientMode.Ambient
        val isAmbient = ambientDetails != null
        val isLowBitAmbient = ambientDetails?.isLowBitAmbientSupported == true
        UpNextQueuePage(
            queueItems = queueItems,
            currentQueueIndex = currentQueueIndex,
            downloadedKeys = downloadedKeys,
            isPageActive = true,
            hasActiveOverlay = hasActiveOverlay,
            isAmbient = isAmbient,
            isLowBitAmbient = isLowBitAmbient,
            onJumpToIndex = { index ->
                viewModel.jumpToQueueIndex(index)
                navController.navigate(Routes.PLAYER) { launchSingleTop = true }
            },
            onRemoveIndex = { index -> viewModel.removeQueueItem(index) },
            hasActiveItem = playbackState.hasActiveItem,
            shuffleEnabled = playbackState.shuffleEnabled,
            repeatMode = playbackState.repeatMode,
            isCurrentDownloaded = playbackState.ratingKey in downloadedKeys || playbackState.isOfflineTrack,
            sleepTimerState = sleepTimerState,
            onToggleShuffle = { viewModel.playbackController.toggleShuffle() },
            onCycleRepeat = { viewModel.playbackController.cycleRepeatMode() },
            onOpenSleepTimer = onOpenSleepTimer,
            onDownloadCurrent = { viewModel.downloadCurrentTrack() }
        )
    }

    composable(Routes.RECENTLY_ADDED) {
        val recentAlbumsState by viewModel.recentAlbumsState.collectAsStateWithLifecycle()
        val loadingCollectionAction by viewModel.loadingCollectionAction.collectAsStateWithLifecycle()
        val activeLoadingAction = loadingCollectionAction
            ?.takeIf { it.collectionId == "recently_added" }
            ?.action
        LaunchedEffect(Unit) { viewModel.loadRecentlyAddedAlbums() }
        AlbumsScreen(
            headerTitle = "Recently Added",
            state = recentAlbumsState,
            artworkUrlProvider = { viewModel.artworkUrl(it) },
            onRetry = { viewModel.loadRecentlyAddedAlbums(forceRefresh = true) },
            onAlbumClick = { album ->
                navController.navigate(Routes.albumTracks(album.ratingKey, album.title))
            },
            onShuffleCollection = { albums ->
                viewModel.playRecentlyAddedTracks(albums, shuffle = true) {
                    navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                }
            },
            onPlayCollection = { albums ->
                viewModel.playRecentlyAddedTracks(albums, shuffle = false) {
                    navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                }
            },
            loadingAction = activeLoadingAction
        )
    }

    composable(Routes.ARTISTS) {
        val artistsState by viewModel.artistsState.collectAsStateWithLifecycle()
        val loadingCollectionAction by viewModel.loadingCollectionAction.collectAsStateWithLifecycle()
        val isShuffleAllLoading = loadingCollectionAction?.collectionId == "artists_shuffle_all"
        LaunchedEffect(Unit) { viewModel.loadArtists() }
        ArtistsScreen(
            state = artistsState,
            artworkUrlProvider = { viewModel.artworkUrl(it) },
            onRetry = { viewModel.loadArtists(forceRefresh = true) },
            onArtistClick = { artist ->
                navController.navigate(Routes.artistAlbums(artist.ratingKey, artist.title))
            },
            onShuffleAllLibrary = {
                viewModel.shuffleAllLibrary {
                    navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                }
            },
            isShuffleAllLoading = isShuffleAllLoading
        )
    }

    composable(
        route = Routes.ARTIST_ALBUMS,
        arguments = listOf(
            navArgument("artistKey") { type = NavType.StringType },
            navArgument("artistTitle") { type = NavType.StringType }
        )
    ) { entry ->
        val artistKey = entry.arguments?.getString("artistKey").orEmpty()
        val artistTitle = entry.arguments?.getString("artistTitle").orEmpty()
        val artistAlbumsState by viewModel.artistAlbumsState.collectAsStateWithLifecycle()
        val loadingCollectionAction by viewModel.loadingCollectionAction.collectAsStateWithLifecycle()
        val activeLoadingAction = loadingCollectionAction
            ?.takeIf { it.collectionId == "artist:$artistKey" }
            ?.action
        LaunchedEffect(artistKey) { viewModel.loadArtistAlbums(artistKey) }
        AlbumsScreen(
            headerTitle = artistTitle.ifBlank { "Albums" },
            state = artistAlbumsState,
            artworkUrlProvider = { viewModel.artworkUrl(it) },
            onRetry = { viewModel.loadArtistAlbums(artistKey, forceRefresh = true) },
            onAlbumClick = { album ->
                navController.navigate(Routes.albumTracks(album.ratingKey, album.title))
            },
            onShuffleCollection = { _ ->
                viewModel.playArtistTracks(artistKey, shuffle = true) {
                    navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                }
            },
            onPlayCollection = { _ ->
                viewModel.playArtistTracks(artistKey, shuffle = false) {
                    navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                }
            },
            loadingAction = activeLoadingAction
        )
    }

    composable(
        route = Routes.ALBUM_TRACKS,
        arguments = listOf(
            navArgument("albumKey") { type = NavType.StringType },
            navArgument("albumTitle") { type = NavType.StringType }
        )
    ) { entry ->
        val albumKey = entry.arguments?.getString("albumKey").orEmpty()
        val albumTitle = entry.arguments?.getString("albumTitle").orEmpty()
        val tracksState by viewModel.tracksState.collectAsStateWithLifecycle()
        val downloadedKeys by viewModel.downloadedKeys.collectAsStateWithLifecycle()
        val downloadState by viewModel.downloadState.collectAsStateWithLifecycle()
        val offlineCollections by viewModel.offlineCollections.collectAsStateWithLifecycle()
        val ratingOverrides by viewModel.ratingOverrides.collectAsStateWithLifecycle()
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        val loadingCollectionAction by viewModel.loadingCollectionAction.collectAsStateWithLifecycle()
        val hasServerCredentials = settings.hasServerCredentials
        val albumCollectionKey = OfflineCollectionEntity.albumKey(albumKey)
        val isAlbumSynced = offlineCollections.any { it.collectionKey == albumCollectionKey }
        val activeLoadingAction = loadingCollectionAction
            ?.takeIf { it.collectionId == albumCollectionKey }
            ?.action
        LaunchedEffect(albumKey) { viewModel.loadAlbumTracks(albumKey) }
        TrackListScreen(
            title = albumTitle.ifBlank { "Album" },
            state = tracksState,
            downloadedKeys = downloadedKeys,
            downloadState = downloadState,
            isOfflineMode = false,
            artworkUrlProvider = { viewModel.artworkUrl(it) },
            onRetry = { viewModel.loadAlbumTracks(albumKey) },
            onPlayTrack = { tracks, index ->
                viewModel.requestPlayTracks(
                    tracks = tracks,
                    startIndex = index,
                    offlineOnly = false,
                    collectionId = if (index == 0) albumCollectionKey else null,
                    actionType = CollectionActionType.PLAY
                ) {
                    navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                }
            },
            onShufflePlay = { tracks ->
                viewModel.requestShuffleTracks(
                    loadedTracks = tracks,
                    offlineOnly = false,
                    collectionId = albumCollectionKey
                ) {
                    navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                }
            },
            onDownloadAll = { tracks ->
                val artist = tracks.firstOrNull()?.artist ?: "Album"
                viewModel.downloadAlbum(albumKey, albumTitle, artist, tracks)
            },
            isCollectionSynced = isAlbumSynced,
            onSyncChanges = if (hasServerCredentials) {
                { tracks ->
                    val artist = tracks.firstOrNull()?.artist ?: "Album"
                    viewModel.syncAlbumChanges(albumKey, albumTitle, artist)
                }
            } else null,
            onTrackLongClick = { track ->
                onSelectActionTrack(
                    TrackActionSelection(
                        track = track,
                        artworkModel = resolveTrackActionArtwork(track, viewModel::artworkUrl)
                    )
                )
            },
            ratingOverrides = ratingOverrides,
            loadingAction = activeLoadingAction
        )
    }

    composable(
        route = Routes.PLAYLIST_TRACKS,
        arguments = listOf(
            navArgument("playlistKey") { type = NavType.StringType },
            navArgument("playlistTitle") { type = NavType.StringType }
        )
    ) { entry ->
        val playlistKey = entry.arguments?.getString("playlistKey").orEmpty()
        val playlistTitle = entry.arguments?.getString("playlistTitle").orEmpty()
        val tracksState by viewModel.tracksState.collectAsStateWithLifecycle()
        val trackPagination by viewModel.trackPagination.collectAsStateWithLifecycle()
        val downloadedKeys by viewModel.downloadedKeys.collectAsStateWithLifecycle()
        val downloadState by viewModel.downloadState.collectAsStateWithLifecycle()
        val offlineCollections by viewModel.offlineCollections.collectAsStateWithLifecycle()
        val ratingOverrides by viewModel.ratingOverrides.collectAsStateWithLifecycle()
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        val loadingCollectionAction by viewModel.loadingCollectionAction.collectAsStateWithLifecycle()
        val hasServerCredentials = settings.hasServerCredentials
        val pinnedPlaylistKeys = settings.pinnedPlaylistKeys
        val playlistCollectionKey = OfflineCollectionEntity.playlistKey(playlistKey)
        val isPlaylistSynced = offlineCollections.any { it.collectionKey == playlistCollectionKey }
        val activeLoadingAction = loadingCollectionAction
            ?.takeIf { it.collectionId == playlistCollectionKey }
            ?.action
        LaunchedEffect(playlistKey) {
            viewModel.loadPlaylistTracks(playlistKey)
            viewModel.maybeAutoSyncPlaylistInBackground(playlistKey, playlistTitle)
        }
        TrackListScreen(
            title = playlistTitle.ifBlank { "Playlist" },
            state = tracksState,
            downloadedKeys = downloadedKeys,
            downloadState = downloadState,
            isOfflineMode = false,
            artworkUrlProvider = { viewModel.artworkUrl(it) },
            onRetry = { viewModel.loadPlaylistTracks(playlistKey, forceRefresh = true) },
            onPlayTrack = { tracks, index ->
                viewModel.requestPlayTracks(
                    tracks = tracks,
                    startIndex = index,
                    offlineOnly = false,
                    playlistPaginationKey = playlistKey,
                    collectionId = if (index == 0) playlistCollectionKey else null,
                    actionType = CollectionActionType.PLAY
                ) {
                    navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                }
            },
            onShufflePlay = { tracks ->
                viewModel.requestShuffleTracks(
                    loadedTracks = tracks,
                    offlineOnly = false,
                    playlistPaginationKey = playlistKey,
                    collectionId = playlistCollectionKey
                ) {
                    navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                }
            },
            pagination = trackPagination,
            onLoadMore = { viewModel.loadMorePlaylistTracks() },
            onDownloadAll = { tracks ->
                viewModel.downloadPlaylist(playlistKey, playlistTitle, tracks)
            },
            isCollectionSynced = isPlaylistSynced,
            onSyncChanges = if (hasServerCredentials) {
                { _ -> viewModel.syncPlaylistChanges(playlistKey, playlistTitle) }
            } else null,
            onTrackLongClick = { track ->
                onSelectActionTrack(
                    TrackActionSelection(
                        track = track,
                        artworkModel = resolveTrackActionArtwork(track, viewModel::artworkUrl)
                    )
                )
            },
            ratingOverrides = ratingOverrides,
            isPinned = playlistKey in pinnedPlaylistKeys,
            onTogglePin = { viewModel.togglePinnedPlaylist(playlistKey, playlistTitle) },
            loadingAction = activeLoadingAction
        )
    }

    composable(
        route = Routes.OFFLINE_COLLECTION,
        arguments = listOf(
            navArgument("collectionKey") { type = NavType.StringType },
            navArgument("title") { type = NavType.StringType }
        )
    ) { entry ->
        val collectionKey = entry.arguments?.getString("collectionKey").orEmpty()
        val title = entry.arguments?.getString("title").orEmpty()
        val tracksState by viewModel.tracksState.collectAsStateWithLifecycle()
        val downloadedKeys by viewModel.downloadedKeys.collectAsStateWithLifecycle()
        val ratingOverrides by viewModel.ratingOverrides.collectAsStateWithLifecycle()
        val loadingCollectionAction by viewModel.loadingCollectionAction.collectAsStateWithLifecycle()
        val offlineId = "offline:$collectionKey"
        val activeLoadingAction = loadingCollectionAction
            ?.takeIf { it.collectionId == offlineId }
            ?.action
        LaunchedEffect(collectionKey) { viewModel.loadOfflineCollectionTracks(collectionKey) }
        TrackListScreen(
            title = title.ifBlank { "Offline" },
            state = tracksState,
            downloadedKeys = downloadedKeys,
            isOfflineMode = true,
            artworkUrlProvider = { null },
            onRetry = { viewModel.loadOfflineCollectionTracks(collectionKey) },
            onPlayTrack = { tracks, index ->
                viewModel.requestPlayTracks(
                    tracks = tracks,
                    startIndex = index,
                    offlineOnly = true,
                    collectionId = if (index == 0) offlineId else null,
                    actionType = CollectionActionType.PLAY
                ) {
                    navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                }
            },
            onShufflePlay = { tracks ->
                viewModel.requestShuffleTracks(
                    loadedTracks = tracks,
                    offlineOnly = true,
                    collectionId = offlineId
                ) {
                    navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                }
            },
            onTrackLongClick = { track ->
                onSelectActionTrack(
                    TrackActionSelection(
                        track = track,
                        artworkModel = track.localThumbPath?.let { File(it) },
                        offlineMode = true
                    )
                )
            },
            ratingOverrides = ratingOverrides,
            loadingAction = activeLoadingAction
        )
    }

    composable(Routes.PLAYER) {
        val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
        val queueItems by viewModel.queueState.collectAsStateWithLifecycle()
        val currentQueueIndex by viewModel.currentQueueIndex.collectAsStateWithLifecycle()
        val downloadedKeys by viewModel.downloadedKeys.collectAsStateWithLifecycle()
        val isAuthInitialized by viewModel.isAuthInitialized.collectAsStateWithLifecycle()
        val ratingOverrides by viewModel.ratingOverrides.collectAsStateWithLifecycle()
        val sleepTimerState by viewModel.sleepTimerState.collectAsStateWithLifecycle()
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        val playerBackgroundMode = settings.playerBackgroundMode
        val progressRingStyle = settings.progressRingStyle
        val ratingControlMode = settings.ratingControlMode
        val hasActiveOverlay = hasActiveOverlayProvider()
        val effectiveRating = if (playbackState.ratingKey.isNotBlank()) {
            ratingOverrides[playbackState.ratingKey] ?: playbackState.userRating
        } else {
            playbackState.userRating
        }
        DisposableEffect(Unit) {
            viewModel.playbackController.setPlayerVisible(true)
            onDispose {
                viewModel.playbackController.setPlayerVisible(false)
            }
        }
        PlayerWatchScreen(
            playbackState = playbackState,
            positionState = viewModel.playbackController.positionState,
            queueItems = queueItems,
            currentQueueIndex = currentQueueIndex,
            downloadedKeys = downloadedKeys,
            isCurrentDownloaded = playbackState.ratingKey in downloadedKeys || playbackState.isOfflineTrack,
            currentRatingState = TrackRatingState.fromUserRating(effectiveRating),
            sleepTimerState = sleepTimerState,
            audioRoutingGuard = viewModel.audioRoutingGuard,
            backgroundMode = playerBackgroundMode,
            progressRingStyle = progressRingStyle,
            ratingControlMode = ratingControlMode,
            isAuthReady = isAuthInitialized || playbackState.isOfflineTrack,
            hasActiveOverlay = hasActiveOverlay,
            onNowPlayingVisibleChanged = { visible ->
                viewModel.playbackController.setPlayerVisible(visible)
            },
            onTogglePlayPause = { viewModel.togglePlayPauseGuarded() },
            onSeekTo = { positionMs -> viewModel.playbackController.seekTo(positionMs) },
            onSkipPrevious = { viewModel.playbackController.seekToPrevious() },
            onSkipNext = { viewModel.playbackController.seekToNext() },
            onToggleShuffle = { viewModel.playbackController.toggleShuffle() },
            onCycleRepeat = { viewModel.playbackController.cycleRepeatMode() },
            onDownloadCurrent = { viewModel.downloadCurrentTrack() },
            onOpenOutputPicker = { viewModel.openBluetoothOutputPicker() },
            onOpenSleepTimer = onOpenSleepTimer,
            onJumpToQueueIndex = { index -> viewModel.jumpToQueueIndex(index) },
            onRemoveQueueIndex = { index -> viewModel.removeQueueItem(index) },
            onCycleRating = {
                if (playbackState.hasActiveItem && playbackState.ratingKey.isNotBlank()) {
                    viewModel.cycleTrackRating(playbackState.ratingKey, effectiveRating)
                }
            },
            onOpenTrackActions = {
                if (playbackState.hasActiveItem && playbackState.ratingKey.isNotBlank()) {
                    onSelectActionTrack(
                        TrackActionSelection(
                            track = MediaTrack(
                                ratingKey = playbackState.ratingKey,
                                title = playbackState.title,
                                artist = playbackState.artist,
                                album = playbackState.album,
                                albumRatingKey = playbackState.albumRatingKey,
                                artistRatingKey = playbackState.artistRatingKey,
                                userRating = effectiveRating
                            ),
                            formatBadge = playbackState.formatBadge,
                            artworkModel = playbackState.artworkModel,
                            offlineMode = playbackState.isOfflineTrack,
                            fromPlayer = true
                        )
                    )
                }
            }
        )
    }
}

internal fun NavGraphBuilder.wristTunesSettingsRoutes(
    navController: NavController,
    viewModel: WristTunesViewModel,
    onOpenSleepTimer: () -> Unit,
    onClearForwardHistory: () -> Unit,
    onSuppressNextPop: () -> Unit
) {
    composable(Routes.SETTINGS) {
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        val storage by viewModel.offlineStorage.collectAsStateWithLifecycle()
        val activeTransport by viewModel.activeTransport.collectAsStateWithLifecycle()
        val endpointHealth by viewModel.endpointHealth.collectAsStateWithLifecycle()
        val isRetestingDirect by viewModel.retestingDirect.collectAsStateWithLifecycle()
        val updateState by viewModel.updateState.collectAsStateWithLifecycle()
        val availableUpdate by viewModel.availableUpdate.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { viewModel.refreshDiagnosticsSnapshot() }
        SettingsScreen(
            settings = settings,
            storage = storage,
            activeTransport = activeTransport,
            endpointHealth = endpointHealth,
            isRetestingDirect = isRetestingDirect,
            updateState = updateState,
            availableUpdate = availableUpdate,
            isSelfUpdateEnabled = viewModel.isSelfUpdateEnabled,
            onRetestDirectConnections = { viewModel.retestDirectConnections() },
            onOpenPlayback = { navController.navigate(Routes.SETTINGS_PLAYBACK) },
            onOpenAppearance = { navController.navigate(Routes.SETTINGS_APPEARANCE) },
            onOpenStorage = { navController.navigate(Routes.SETTINGS_STORAGE) },
            onOpenDiagnostics = { navController.navigate(Routes.DIAGNOSTICS) },
            onOpenUpdates = {
                if (viewModel.isSelfUpdateEnabled) {
                    navController.navigate(Routes.SETTINGS_UPDATES)
                }
            },
            onOpenServer = { navController.navigate(Routes.SETTINGS_SERVER) },
            onOpenAbout = { navController.navigate(Routes.ABOUT) }
        )
    }

    composable(Routes.SETTINGS_PLAYBACK) {
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        val sleepTimerState by viewModel.sleepTimerState.collectAsStateWithLifecycle()
        PlaybackSettingsScreen(
            settings = settings,
            sleepTimerState = sleepTimerState,
            onOpenStreamQuality = { navController.navigate(Routes.STREAM_QUALITY) },
            onOpenDownloadQuality = { navController.navigate(Routes.DOWNLOAD_QUALITY) },
            onToggleLoudnessLeveling = { viewModel.toggleLoudnessLeveling() },
            onToggleAudioOffload = { viewModel.toggleAudioOffload() },
            onToggleRequireBluetooth = { viewModel.toggleRequireBluetooth() },
            onOpenSleepTimer = onOpenSleepTimer
        )
    }

    composable(Routes.SETTINGS_APPEARANCE) {
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        AppearanceSettingsScreen(
            settings = settings,
            onOpenAccentColor = { navController.navigate(Routes.ACCENT_COLOR) },
            onOpenPlayerBackground = { navController.navigate(Routes.PLAYER_BACKGROUND) },
            onOpenProgressRing = { navController.navigate(Routes.PROGRESS_RING) },
            onOpenRatingControl = { navController.navigate(Routes.RATING_CONTROL) }
        )
    }

    composable(Routes.SETTINGS_STORAGE) {
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        val storage by viewModel.offlineStorage.collectAsStateWithLifecycle()
        val streamCacheBytes by viewModel.streamCacheUsedBytes.collectAsStateWithLifecycle()
        StorageSettingsScreen(
            settings = settings,
            storage = storage,
            streamCacheBytes = streamCacheBytes,
            onOpenStorageLimit = { navController.navigate(Routes.STORAGE_LIMIT) },
            onOpenManageDownloads = { navController.navigate(Routes.DOWNLOADED) },
            onClearStreamCache = { viewModel.clearStreamCache() },
            onToggleDownloadOnWifiOnly = { viewModel.toggleDownloadOnWifiOnly() },
            onToggleWarnLargeLteDownloads = { viewModel.toggleWarnLargeLteDownloads() }
        )
    }

    if (viewModel.isSelfUpdateEnabled) {
        composable(Routes.SETTINGS_UPDATES) {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val updateState by viewModel.updateState.collectAsStateWithLifecycle()
            val availableUpdate by viewModel.availableUpdate.collectAsStateWithLifecycle()
            AppUpdatesScreen(
                autoCheckUpdates = settings.autoCheckUpdates,
                updateState = updateState,
                availableUpdate = availableUpdate,
                onCheckForUpdates = { viewModel.checkForUpdates() },
                onInstallUpdate = { release -> viewModel.installUpdate(release) },
                onToggleAutoCheckUpdates = { viewModel.toggleAutoCheckUpdates() }
            )
        }
    }

    composable(Routes.SETTINGS_SERVER) {
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        ServerSettingsScreen(
            settings = settings,
            onOpenServers = { navController.navigate(Routes.SERVERS) },
            onOpenAuth = {
                viewModel.resetAuthState()
                navController.navigate(Routes.AUTH)
            },
            onOpenManual = {
                viewModel.clearManualAuthMessage()
                navController.navigate(Routes.MANUAL_AUTH)
            },
            onOpenMusicLibrary = { navController.navigate(Routes.MUSIC_LIBRARY) },
            onRefreshLibrary = { viewModel.refreshMusicSection() },
            onOpenAbout = { navController.navigate(Routes.ABOUT) },
            onLogout = {
                viewModel.logout {
                    onClearForwardHistory()
                    navController.navigate(Routes.HOME) {
                        popUpTo(Routes.HOME) { inclusive = true }
                    }
                }
            }
        )
    }

    composable(Routes.STORAGE_LIMIT) {
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        StorageLimitScreen(
            selected = settings.offlineStorageLimit,
            onSelect = { limit ->
                viewModel.setOfflineStorageLimit(limit)
                onSuppressNextPop()
                navController.popBackStack()
            }
        )
    }

    composable(Routes.STREAM_QUALITY) {
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        StreamQualityScreen(
            selected = settings.streamQuality,
            onSelect = { quality ->
                viewModel.setStreamQuality(quality)
                onSuppressNextPop()
                navController.popBackStack()
            }
        )
    }

    composable(Routes.DOWNLOAD_QUALITY) {
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        DownloadQualityScreen(
            selected = settings.downloadQuality,
            onSelect = { quality ->
                viewModel.setDownloadQuality(quality)
                onSuppressNextPop()
                navController.popBackStack()
            }
        )
    }

    composable(Routes.ACCENT_COLOR) {
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        AccentColorScreen(
            selected = settings.accentColor,
            onSelect = { accent ->
                viewModel.setAccentColor(accent)
                onSuppressNextPop()
                navController.popBackStack()
            }
        )
    }

    composable(Routes.PLAYER_BACKGROUND) {
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        PlayerBackgroundScreen(
            selected = settings.playerBackgroundMode,
            onSelect = { mode ->
                viewModel.setPlayerBackgroundMode(mode)
                onSuppressNextPop()
                navController.popBackStack()
            }
        )
    }

    composable(Routes.PROGRESS_RING) {
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        ProgressRingStyleScreen(
            selected = settings.progressRingStyle,
            onSelect = { style ->
                viewModel.setProgressRingStyle(style)
                onSuppressNextPop()
                navController.popBackStack()
            }
        )
    }

    composable(Routes.RATING_CONTROL) {
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        RatingControlModeScreen(
            selected = settings.ratingControlMode,
            onSelect = { mode ->
                viewModel.setRatingControlMode(mode)
                onSuppressNextPop()
                navController.popBackStack()
            }
        )
    }

    composable(Routes.MUSIC_LIBRARY) {
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        val sectionsState by viewModel.musicSectionsState.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { viewModel.loadMusicSections(forceRefresh = true) }
        MusicLibraryPickerScreen(
            state = sectionsState,
            activeSectionId = settings.activeSectionId,
            onRetry = { viewModel.loadMusicSections(forceRefresh = true) },
            onSelect = { section ->
                viewModel.selectMusicSection(section) {
                    onSuppressNextPop()
                    navController.popBackStack()
                }
            }
        )
    }

    composable(Routes.DIAGNOSTICS) {
        val activeTransport by viewModel.activeTransport.collectAsStateWithLifecycle()
        val endpointHealth by viewModel.endpointHealth.collectAsStateWithLifecycle()
        val audioOffloadRuntimeState by viewModel.audioOffloadRuntimeState.collectAsStateWithLifecycle()
        val isRetestingDirect by viewModel.retestingDirect.collectAsStateWithLifecycle()
        val retestResultMessage by viewModel.retestResultMessage.collectAsStateWithLifecycle()
        val dataUsage by viewModel.dataUsage.collectAsStateWithLifecycle()
        val pendingScrobbleCount by viewModel.pendingScrobbleCount.collectAsStateWithLifecycle()
        val pendingRatingCount by viewModel.pendingRatingCount.collectAsStateWithLifecycle()
        val streamCacheBytes by viewModel.streamCacheUsedBytes.collectAsStateWithLifecycle()
        val recentEvents by viewModel.recentDiagnosticEvents.collectAsStateWithLifecycle()
        val activeStream by viewModel.activeStream.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { viewModel.refreshDiagnosticsSnapshot() }
        DiagnosticsScreen(
            activeTransport = activeTransport,
            endpointHealth = endpointHealth,
            audioOffloadRuntimeState = audioOffloadRuntimeState,
            isRetestingDirect = isRetestingDirect,
            retestResultMessage = retestResultMessage,
            dataUsage = dataUsage,
            pendingScrobbleCount = pendingScrobbleCount,
            pendingRatingCount = pendingRatingCount,
            streamCacheBytes = streamCacheBytes,
            recentEvents = recentEvents,
            activeStream = activeStream,
            onRetestDirectConnections = { viewModel.retestDirectConnections() },
            onResetDataUsage = { viewModel.resetDataUsage() },
            onOpenWalkLogExport = { navController.navigate(Routes.WALK_LOG_EXPORT) }
        )
    }

    composable(Routes.WALK_LOG_EXPORT) {
        val activeTransport by viewModel.activeTransport.collectAsStateWithLifecycle()
        val endpointHealth by viewModel.endpointHealth.collectAsStateWithLifecycle()
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        val audioOffloadRuntimeState by viewModel.audioOffloadRuntimeState.collectAsStateWithLifecycle()
        val dataUsage by viewModel.dataUsage.collectAsStateWithLifecycle()
        val pendingScrobbleCount by viewModel.pendingScrobbleCount.collectAsStateWithLifecycle()
        val pendingRatingCount by viewModel.pendingRatingCount.collectAsStateWithLifecycle()
        val streamCacheBytes by viewModel.streamCacheUsedBytes.collectAsStateWithLifecycle()
        val recentEvents by viewModel.recentDiagnosticEvents.collectAsStateWithLifecycle()
        val activeStream by viewModel.activeStream.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { viewModel.refreshDiagnosticsSnapshot() }
        WalkLogExportScreen(
            activeTransport = activeTransport,
            endpointHealth = endpointHealth,
            settings = settings,
            audioOffloadRuntimeState = audioOffloadRuntimeState,
            dataUsage = dataUsage,
            pendingScrobbleCount = pendingScrobbleCount,
            pendingRatingCount = pendingRatingCount,
            streamCacheBytes = streamCacheBytes,
            recentEvents = recentEvents,
            activeStream = activeStream,
            onClose = {
                onSuppressNextPop()
                navController.popBackStack()
            }
        )
    }

    composable(Routes.ABOUT) {
        AboutScreen()
    }
}
