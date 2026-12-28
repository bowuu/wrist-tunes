package io.github.wristtunes.ui.navigation

import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.wear.compose.material.Icon
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.google.android.horologist.compose.layout.AppScaffold
import io.github.wristtunes.ui.theme.WristTunesPalette
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import io.github.wristtunes.ui.screens.AboutScreen
import io.github.wristtunes.ui.screens.AccentColorScreen
import io.github.wristtunes.ui.screens.AlbumsScreen
import io.github.wristtunes.ui.screens.ArtistsScreen
import io.github.wristtunes.ui.screens.DownloadQualityScreen
import io.github.wristtunes.ui.screens.DownloadedScreen
import io.github.wristtunes.ui.screens.HomeScreen
import io.github.wristtunes.ui.screens.LteDownloadConfirmDialog
import io.github.wristtunes.ui.screens.ManualServerScreen
import io.github.wristtunes.ui.screens.MusicLibraryPickerScreen
import io.github.wristtunes.ui.screens.PinAuthScreen
import io.github.wristtunes.ui.screens.PlayerBackgroundScreen
import io.github.wristtunes.ui.screens.PlayerWatchScreen
import io.github.wristtunes.ui.screens.PlaylistsScreen
import io.github.wristtunes.ui.screens.RadiosScreen
import io.github.wristtunes.ui.screens.SearchScreen
import io.github.wristtunes.ui.screens.ServerPickerScreen
import io.github.wristtunes.ui.screens.SettingsScreen
import io.github.wristtunes.ui.screens.SleepTimerDialog
import io.github.wristtunes.ui.screens.SpeakerGuardDialog
import io.github.wristtunes.ui.screens.StreamQualityScreen
import io.github.wristtunes.ui.screens.TrackActionsDialog
import io.github.wristtunes.ui.screens.TrackListScreen
import io.github.wristtunes.ui.screens.UpNextQueuePage
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.model.PlayerBackgroundMode
import io.github.wristtunes.data.model.TrackRatingState
import io.github.wristtunes.tile.WristTunesTileService
import io.github.wristtunes.ui.state.WristTunesViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private data class DialogSettingsSlice(
    val hasServerCredentials: Boolean = false,
    val playerBackgroundMode: PlayerBackgroundMode = PlayerBackgroundMode.DEFAULT,
    val pinnedPlaylistKeys: Set<String> = emptySet()
)

private object Routes {
    const val HOME = "home"
    const val AUTH = "auth"
    const val MANUAL_AUTH = "manual_auth"
    const val SERVERS = "servers"
    const val DOWNLOADED = "downloaded"
    const val RADIOS = "radios"
    const val SONIC_TRACKS = "sonic_tracks/{trackKey}/{title}"
    const val SONIC_ALBUMS = "sonic_albums/{albumKey}/{title}"
    const val PLAYLISTS = "playlists"
    const val RECENTLY_PLAYED = "recently_played"
    const val RECENTLY_ADDED = "recently_added"
    const val ARTISTS = "artists"
    const val SEARCH = "search"
    const val QUEUE = "queue"
    const val ARTIST_ALBUMS = "artist_albums/{artistKey}/{artistTitle}"
    const val ALBUM_TRACKS = "album_tracks/{albumKey}/{albumTitle}"
    const val PLAYLIST_TRACKS = "playlist_tracks/{playlistKey}/{playlistTitle}"
    const val OFFLINE_COLLECTION = "offline_collection/{collectionKey}/{title}"
    const val PLAYER = "player"
    const val SETTINGS = "settings"
    const val STREAM_QUALITY = "stream_quality"
    const val DOWNLOAD_QUALITY = "download_quality"
    const val ACCENT_COLOR = "accent_color"
    const val PLAYER_BACKGROUND = "player_background"
    const val MUSIC_LIBRARY = "music_library"
    const val ABOUT = "about"

    fun artistAlbums(key: String, title: String) =
        "artist_albums/${Uri.encode(key)}/${Uri.encode(title.ifBlank { "Albums" })}"

    fun albumTracks(key: String, title: String) =
        "album_tracks/${Uri.encode(key)}/${Uri.encode(title.ifBlank { "Album" })}"

    fun playlistTracks(key: String, title: String) =
        "playlist_tracks/${Uri.encode(key)}/${Uri.encode(title.ifBlank { "Playlist" })}"

    fun offlineCollection(key: String, title: String) =
        "offline_collection/${Uri.encode(key)}/${Uri.encode(title.ifBlank { "Offline" })}"

    fun sonicTracks(key: String, title: String) =
        "sonic_tracks/${Uri.encode(key)}/${Uri.encode(title.ifBlank { "Similar" })}"

    fun sonicAlbums(key: String, title: String) =
        "sonic_albums/${Uri.encode(key)}/${Uri.encode(title.ifBlank { "Similar Albums" })}"
}

data class TileLaunchRequest(
    val action: String,
    val playlistKey: String? = null,
    val nonce: Long = 0L
)

private fun resolveConcreteRoute(pattern: String?, args: Bundle?): String {
    if (pattern.isNullOrBlank()) return ""
    if (!pattern.contains('{')) return pattern
    return ROUTE_ARG_REGEX.replace(pattern) { match ->
        val key = match.groupValues[1]
        Uri.encode(args?.getString(key).orEmpty())
    }
}

private val ROUTE_ARG_REGEX = Regex("\\{([^}]+)\\}")

@Composable
fun WristTunesNavHost(
    viewModel: WristTunesViewModel,
    openPlayerOnStart: Boolean,
    onPlayerIntentHandled: () -> Unit,
    openDownloadedOnStart: Boolean = false,
    onDownloadedIntentHandled: () -> Unit = {},
    tileLaunchRequest: TileLaunchRequest? = null,
    onTileLaunchHandled: () -> Unit = {}
) {
    val navController = rememberSwipeDismissableNavController()
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val screenWidthPx = with(density) { LocalConfiguration.current.screenWidthDp.dp.toPx() }.coerceAtLeast(1f)
    val forwardHistory = remember { ForwardHistoryTracker() }
    var canGoForward by remember { mutableStateOf(false) }
    var currentRoutePattern by remember { mutableStateOf<String?>(Routes.HOME) }
    val contentOffsetX = remember { Animatable(0f) }
    var forwardDragPx by remember { mutableFloatStateOf(0f) }

    DisposableEffect(navController) {
        val listener = NavController.OnDestinationChangedListener { controller, destination, arguments ->
            val currentEntry = controller.currentBackStackEntry ?: return@OnDestinationChangedListener
            val concreteRoute = resolveConcreteRoute(destination.route, arguments)
            currentRoutePattern = destination.route
            forwardHistory.onDestinationChanged(
                entryId = currentEntry.id,
                concreteRoute = concreteRoute,
                previousEntryId = controller.previousBackStackEntry?.id
            )
            canGoForward = forwardHistory.canGoForward
        }
        navController.addOnDestinationChangedListener(listener)
        onDispose {
            navController.removeOnDestinationChangedListener(listener)
        }
    }

    val playbackErrorFlow = remember(viewModel) {
        viewModel.playbackState.map { it.errorMessage }.distinctUntilChanged()
    }
    val downloadErrorFlow = remember(viewModel) {
        viewModel.downloadState.map { it.lastError }.distinctUntilChanged()
    }
    val playbackError by playbackErrorFlow.collectAsStateWithLifecycle(initialValue = null)
    val downloadError by downloadErrorFlow.collectAsStateWithLifecycle(initialValue = null)
    val showSpeakerGuard by viewModel.showSpeakerGuardDialog.collectAsStateWithLifecycle()
    val pendingLteDownload by viewModel.pendingLteDownload.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()
    val ratingOverrides by viewModel.ratingOverrides.collectAsStateWithLifecycle()
    val dialogSettingsFlow = remember(viewModel) {
        viewModel.settings
            .map {
                DialogSettingsSlice(
                    hasServerCredentials = it.hasServerCredentials,
                    playerBackgroundMode = it.playerBackgroundMode,
                    pinnedPlaylistKeys = it.pinnedPlaylistKeys
                )
            }
            .distinctUntilChanged()
    }
    val settingsForDialogs by dialogSettingsFlow.collectAsStateWithLifecycle(initialValue = DialogSettingsSlice())
    val isAuthInitialized by viewModel.isAuthInitialized.collectAsStateWithLifecycle()
    val downloadedKeysForDialogs by viewModel.downloadedKeys.collectAsStateWithLifecycle()
    val offlineCollectionsForDialogs by viewModel.offlineCollections.collectAsStateWithLifecycle()
    val sleepTimerState by viewModel.sleepTimerState.collectAsStateWithLifecycle()
    val queueForDialogs by viewModel.queueState.collectAsStateWithLifecycle()
    var actionTrack by remember { mutableStateOf<MediaTrack?>(null) }
    var actionTrackFormatBadge by remember { mutableStateOf("") }
    var actionTrackArtworkModel by remember { mutableStateOf<Any?>(null) }
    var actionTrackOfflineMode by remember { mutableStateOf(false) }
    var actionFromPlayer by remember { mutableStateOf(false) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    val hasActiveOverlay = showSpeakerGuard ||
        pendingLteDownload != null ||
        actionTrack != null ||
        showSleepTimerDialog

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.onAppForeground()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        viewModel.onAppBackground()
    }

    LaunchedEffect(toastMessage) {
        val msg = toastMessage ?: return@LaunchedEffect
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        viewModel.consumeToast()
    }

    LaunchedEffect(playbackError) {
        val err = playbackError ?: return@LaunchedEffect
        Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
        viewModel.playbackController.clearError()
    }

    LaunchedEffect(downloadError) {
        val err = downloadError ?: return@LaunchedEffect
        Toast.makeText(context, "Download failed: $err", Toast.LENGTH_SHORT).show()
        viewModel.downloadController.clearLastError()
    }

    LaunchedEffect(tileLaunchRequest?.nonce, isAuthInitialized) {
        val req = tileLaunchRequest ?: return@LaunchedEffect
        val needsAuthCheck = req.action == WristTunesTileService.TILE_ACTION_LIBRARY_RADIO ||
            req.action == WristTunesTileService.TILE_ACTION_PLAY_PLAYLIST ||
            req.action == WristTunesTileService.TILE_ACTION_RESUME
        if (needsAuthCheck && !isAuthInitialized) return@LaunchedEffect
        val openPlayer = {
            navController.navigate(Routes.PLAYER) {
                launchSingleTop = true
            }
        }
        when (req.action) {
            WristTunesTileService.TILE_ACTION_SHUFFLE_OFFLINE -> {
                viewModel.requestShuffleAllOffline(onStarted = openPlayer)
            }
            WristTunesTileService.TILE_ACTION_LIBRARY_RADIO -> {
                viewModel.startLibraryRadio(onStarted = openPlayer)
            }
            WristTunesTileService.TILE_ACTION_PLAY_PLAYLIST -> {
                val key = req.playlistKey
                if (!key.isNullOrBlank()) {
                    viewModel.requestPlayPinnedOrOfflinePlaylist(key, onStarted = openPlayer)
                } else {
                    viewModel.requestShuffleAllOffline(onStarted = openPlayer)
                }
            }
            WristTunesTileService.TILE_ACTION_DOWNLOADED -> {
                navController.navigate(Routes.DOWNLOADED) {
                    launchSingleTop = true
                }
            }
            else -> {
                viewModel.resumeSavedOrPlayOffline(onStarted = openPlayer)
            }
        }
        onTileLaunchHandled()
        onPlayerIntentHandled()
        onDownloadedIntentHandled()
    }

    LaunchedEffect(openPlayerOnStart) {
        if (openPlayerOnStart && tileLaunchRequest == null) {
            navController.navigate(Routes.PLAYER) {
                launchSingleTop = true
            }
            onPlayerIntentHandled()
        }
    }

    LaunchedEffect(openDownloadedOnStart) {
        if (openDownloadedOnStart && tileLaunchRequest == null) {
            navController.navigate(Routes.DOWNLOADED) {
                launchSingleTop = true
            }
            onDownloadedIntentHandled()
        }
    }

    val allowForwardSwipe = canGoForward &&
        currentRoutePattern != Routes.PLAYER &&
        !hasActiveOverlay

    AppScaffold {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(allowForwardSwipe, screenWidthPx) {
                    if (!allowForwardSwipe) return@pointerInput
                    val touchSlop = viewConfiguration.touchSlop
                    val commitThresholdPx = screenWidthPx * 0.22f
                    awaitEachGesture {
                        val down = awaitFirstDown(
                            requireUnconsumed = false,
                            pass = PointerEventPass.Initial
                        )
                        val pointerId = down.id
                        var totalDx = 0f
                        var totalDy = 0f
                        var claimedForward = false
                        var crossedThreshold = false
                        val velocityTracker = VelocityTracker()
                        velocityTracker.addPosition(down.uptimeMillis, down.position)

                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                            if (!change.pressed) {
                                if (claimedForward) {
                                    change.consume()
                                }
                                break
                            }
                            val delta = change.positionChange()
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            if (!claimedForward) {
                                totalDx += delta.x
                                totalDy += delta.y
                                if (hypot(totalDx, totalDy) > touchSlop) {
                                    if (totalDx < 0f && abs(totalDx) > abs(totalDy)) {
                                        claimedForward = true
                                        forwardDragPx = totalDx.coerceIn(-screenWidthPx * 0.55f, 0f)
                                        change.consume()
                                    } else {
                                        return@awaitEachGesture
                                    }
                                }
                            } else {
                                totalDx += delta.x
                                val clamped = totalDx.coerceIn(-screenWidthPx * 0.55f, 0f)
                                forwardDragPx = clamped
                                val nowCrossed = -clamped >= commitThresholdPx
                                if (nowCrossed && !crossedThreshold) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                crossedThreshold = nowCrossed
                                change.consume()
                            }
                        }

                        if (!claimedForward) return@awaitEachGesture
                        val velocityX = velocityTracker.calculateVelocity().x
                        val shouldCommit = -forwardDragPx >= commitThresholdPx || velocityX <= -350f
                        val releaseOffset = forwardDragPx * 0.28f
                        forwardDragPx = 0f
                        if (shouldCommit) {
                            val nextRoute = forwardHistory.consumeNextForwardRoute()
                            canGoForward = forwardHistory.canGoForward
                            if (!nextRoute.isNullOrBlank()) {
                                val navigated = runCatching {
                                    navController.navigate(nextRoute) { launchSingleTop = true }
                                }.isSuccess
                                if (navigated) {
                                    scope.launch {
                                        contentOffsetX.snapTo(screenWidthPx * 0.24f)
                                        contentOffsetX.animateTo(0f, tween(durationMillis = 190))
                                    }
                                } else {
                                    forwardHistory.clearForward()
                                    canGoForward = false
                                    scope.launch {
                                        contentOffsetX.snapTo(releaseOffset)
                                        contentOffsetX.animateTo(0f, tween(durationMillis = 140))
                                    }
                                }
                            }
                        } else {
                            scope.launch {
                                contentOffsetX.snapTo(releaseOffset)
                                contentOffsetX.animateTo(0f, tween(durationMillis = 150))
                            }
                        }
                    }
                }
        ) {
            val activeDragProgress = (-forwardDragPx / (screenWidthPx * 0.22f)).coerceIn(0f, 1.2f)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = if (forwardDragPx < 0f) {
                            forwardDragPx * 0.28f
                        } else {
                            contentOffsetX.value
                        }
                        if (forwardDragPx < 0f) {
                            alpha = 1f - (activeDragProgress.coerceAtMost(1f) * 0.22f)
                        }
                    }
            ) {
                SwipeDismissableNavHost(
                    navController = navController,
                    startDestination = Routes.HOME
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
                        forwardHistory.clearForward()
                        canGoForward = false
                        navController.navigate(Routes.HOME) {
                            popUpTo(Routes.HOME) { inclusive = true }
                        }
                    },
                    onNeedsServerPick = {
                        viewModel.resetAuthState()
                        forwardHistory.clearForward()
                        canGoForward = false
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
                            forwardHistory.clearForward()
                            canGoForward = false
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
                            forwardHistory.clearForward()
                            canGoForward = false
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

            composable(Routes.DOWNLOADED) {
                val offlineCollections by viewModel.offlineCollections.collectAsStateWithLifecycle()
                val offlineStorage by viewModel.offlineStorage.collectAsStateWithLifecycle()
                val settings by viewModel.settings.collectAsStateWithLifecycle()
                DownloadedScreen(
                    collections = offlineCollections,
                    storage = offlineStorage,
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
                val trackKey = Uri.decode(entry.arguments?.getString("trackKey").orEmpty())
                val title = Uri.decode(entry.arguments?.getString("title").orEmpty())
                val similarState by viewModel.similarTracksState.collectAsStateWithLifecycle()
                val downloadedKeys by viewModel.downloadedKeys.collectAsStateWithLifecycle()
                val downloadState by viewModel.downloadState.collectAsStateWithLifecycle()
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
                        viewModel.requestPlayTracks(tracks, index, offlineOnly = false) {
                            navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                        }
                    },
                    onShufflePlay = { tracks ->
                        viewModel.requestShuffleTracks(tracks, offlineOnly = false) {
                            navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                        }
                    },
                    onTrackLongClick = { track ->
                        actionTrackOfflineMode = false
                        actionTrackFormatBadge = ""
                        actionTrackArtworkModel = viewModel.artworkUrl(track.thumbPath) ?: track.localThumbPath
                        actionFromPlayer = false
                        actionTrack = track
                    },
                    ratingOverrides = ratingOverrides
                )
            }

            composable(
                route = Routes.SONIC_ALBUMS,
                arguments = listOf(
                    navArgument("albumKey") { type = NavType.StringType },
                    navArgument("title") { type = NavType.StringType }
                )
            ) { entry ->
                val albumKey = Uri.decode(entry.arguments?.getString("albumKey").orEmpty())
                val title = Uri.decode(entry.arguments?.getString("title").orEmpty())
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
                LaunchedEffect(Unit) { viewModel.loadPlaylists() }
                PlaylistsScreen(
                    state = playlistsState,
                    artworkUrlProvider = { viewModel.artworkUrl(it) },
                    onRetry = { viewModel.loadPlaylists(forceRefresh = true) },
                    onPlaylistClick = { playlist ->
                        navController.navigate(Routes.playlistTracks(playlist.ratingKey, playlist.title))
                    },
                    pinnedKeys = settingsForDialogs.pinnedPlaylistKeys,
                    onTogglePin = { playlist -> viewModel.togglePinnedPlaylist(playlist.ratingKey, playlist.title) }
                )
            }

            composable(Routes.RECENTLY_PLAYED) {
                val recentPlayedState by viewModel.recentlyPlayedState.collectAsStateWithLifecycle()
                val downloadedKeys by viewModel.downloadedKeys.collectAsStateWithLifecycle()
                LaunchedEffect(Unit) { viewModel.loadRecentlyPlayed() }
                TrackListScreen(
                    title = "Recently Played",
                    state = recentPlayedState,
                    downloadedKeys = downloadedKeys,
                    isOfflineMode = !settingsForDialogs.hasServerCredentials,
                    artworkUrlProvider = { viewModel.artworkUrl(it) },
                    onRetry = { viewModel.loadRecentlyPlayed(forceRefresh = true) },
                    onPlayTrack = { tracks, index ->
                        val offlineOnly = !settingsForDialogs.hasServerCredentials
                        viewModel.requestPlayTracks(tracks, index, offlineOnly = offlineOnly) {
                            navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                        }
                    },
                    onShufflePlay = { tracks ->
                        val offlineOnly = !settingsForDialogs.hasServerCredentials
                        viewModel.requestShuffleTracks(tracks, offlineOnly = offlineOnly) {
                            navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                        }
                    },
                    onTrackLongClick = { track ->
                        actionTrackOfflineMode = !settingsForDialogs.hasServerCredentials
                        actionTrackFormatBadge = ""
                        actionTrackArtworkModel = viewModel.artworkUrl(track.thumbPath) ?: track.localThumbPath
                        actionFromPlayer = false
                        actionTrack = track
                    },
                    ratingOverrides = ratingOverrides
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
                UpNextQueuePage(
                    queueItems = queueItems,
                    currentQueueIndex = currentQueueIndex,
                    downloadedKeys = downloadedKeys,
                    isPageActive = true,
                    hasActiveOverlay = hasActiveOverlay,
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
                    onOpenSleepTimer = { showSleepTimerDialog = true },
                    onDownloadCurrent = { viewModel.downloadCurrentTrack() }
                )
            }

            composable(Routes.RECENTLY_ADDED) {
                val recentAlbumsState by viewModel.recentAlbumsState.collectAsStateWithLifecycle()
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
                    }
                )
            }

            composable(Routes.ARTISTS) {
                val artistsState by viewModel.artistsState.collectAsStateWithLifecycle()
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
                    }
                )
            }

            composable(
                route = Routes.ARTIST_ALBUMS,
                arguments = listOf(
                    navArgument("artistKey") { type = NavType.StringType },
                    navArgument("artistTitle") { type = NavType.StringType }
                )
            ) { entry ->
                val artistKey = Uri.decode(entry.arguments?.getString("artistKey").orEmpty())
                val artistTitle = Uri.decode(entry.arguments?.getString("artistTitle").orEmpty())
                val artistAlbumsState by viewModel.artistAlbumsState.collectAsStateWithLifecycle()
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
                    }
                )
            }

            composable(
                route = Routes.ALBUM_TRACKS,
                arguments = listOf(
                    navArgument("albumKey") { type = NavType.StringType },
                    navArgument("albumTitle") { type = NavType.StringType }
                )
            ) { entry ->
                val albumKey = Uri.decode(entry.arguments?.getString("albumKey").orEmpty())
                val albumTitle = Uri.decode(entry.arguments?.getString("albumTitle").orEmpty())
                val tracksState by viewModel.tracksState.collectAsStateWithLifecycle()
                val downloadedKeys by viewModel.downloadedKeys.collectAsStateWithLifecycle()
                val downloadState by viewModel.downloadState.collectAsStateWithLifecycle()
                val albumCollectionKey = io.github.wristtunes.data.offline.OfflineCollectionEntity.albumKey(albumKey)
                val isAlbumSynced = offlineCollectionsForDialogs.any { it.collectionKey == albumCollectionKey }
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
                        viewModel.requestPlayTracks(tracks, index, offlineOnly = false) {
                            navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                        }
                    },
                    onShufflePlay = { tracks ->
                        viewModel.requestShuffleTracks(tracks, offlineOnly = false) {
                            navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                        }
                    },
                    onDownloadAll = { tracks ->
                        val artist = tracks.firstOrNull()?.artist ?: "Album"
                        viewModel.downloadAlbum(albumKey, albumTitle, artist, tracks)
                    },
                    isCollectionSynced = isAlbumSynced,
                    onSyncChanges = if (settingsForDialogs.hasServerCredentials) {
                        { tracks ->
                            val artist = tracks.firstOrNull()?.artist ?: "Album"
                            viewModel.syncAlbumChanges(albumKey, albumTitle, artist)
                        }
                    } else null,
                    onTrackLongClick = { track ->
                        actionTrackOfflineMode = false
                        actionTrackFormatBadge = ""
                        actionTrackArtworkModel = viewModel.artworkUrl(track.thumbPath) ?: track.localThumbPath
                        actionFromPlayer = false
                        actionTrack = track
                    },
                    ratingOverrides = ratingOverrides
                )
            }

            composable(
                route = Routes.PLAYLIST_TRACKS,
                arguments = listOf(
                    navArgument("playlistKey") { type = NavType.StringType },
                    navArgument("playlistTitle") { type = NavType.StringType }
                )
            ) { entry ->
                val playlistKey = Uri.decode(entry.arguments?.getString("playlistKey").orEmpty())
                val playlistTitle = Uri.decode(entry.arguments?.getString("playlistTitle").orEmpty())
                val tracksState by viewModel.tracksState.collectAsStateWithLifecycle()
                val trackPagination by viewModel.trackPagination.collectAsStateWithLifecycle()
                val downloadedKeys by viewModel.downloadedKeys.collectAsStateWithLifecycle()
                val downloadState by viewModel.downloadState.collectAsStateWithLifecycle()
                val playlistCollectionKey = io.github.wristtunes.data.offline.OfflineCollectionEntity.playlistKey(playlistKey)
                val isPlaylistSynced = offlineCollectionsForDialogs.any { it.collectionKey == playlistCollectionKey }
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
                            playlistPaginationKey = playlistKey
                        ) {
                            navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                        }
                    },
                    onShufflePlay = { tracks ->
                        viewModel.requestShuffleTracks(
                            loadedTracks = tracks,
                            offlineOnly = false,
                            playlistPaginationKey = playlistKey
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
                    onSyncChanges = if (settingsForDialogs.hasServerCredentials) {
                        { _ -> viewModel.syncPlaylistChanges(playlistKey, playlistTitle) }
                    } else null,
                    onTrackLongClick = { track ->
                        actionTrackOfflineMode = false
                        actionTrackFormatBadge = ""
                        actionTrackArtworkModel = viewModel.artworkUrl(track.thumbPath) ?: track.localThumbPath
                        actionFromPlayer = false
                        actionTrack = track
                    },
                    ratingOverrides = ratingOverrides,
                    isPinned = playlistKey in settingsForDialogs.pinnedPlaylistKeys,
                    onTogglePin = { viewModel.togglePinnedPlaylist(playlistKey, playlistTitle) }
                )
            }

            composable(
                route = Routes.OFFLINE_COLLECTION,
                arguments = listOf(
                    navArgument("collectionKey") { type = NavType.StringType },
                    navArgument("title") { type = NavType.StringType }
                )
            ) { entry ->
                val collectionKey = Uri.decode(entry.arguments?.getString("collectionKey").orEmpty())
                val title = Uri.decode(entry.arguments?.getString("title").orEmpty())
                val tracksState by viewModel.tracksState.collectAsStateWithLifecycle()
                val downloadedKeys by viewModel.downloadedKeys.collectAsStateWithLifecycle()
                LaunchedEffect(collectionKey) { viewModel.loadOfflineCollectionTracks(collectionKey) }
                TrackListScreen(
                    title = title.ifBlank { "Offline" },
                    state = tracksState,
                    downloadedKeys = downloadedKeys,
                    isOfflineMode = true,
                    artworkUrlProvider = { null },
                    onRetry = { viewModel.loadOfflineCollectionTracks(collectionKey) },
                    onPlayTrack = { tracks, index ->
                        viewModel.requestPlayTracks(tracks, index, offlineOnly = true) {
                            navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                        }
                    },
                    onShufflePlay = { tracks ->
                        viewModel.requestShuffleTracks(tracks, offlineOnly = true) {
                            navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                        }
                    },
                    onTrackLongClick = { track ->
                        actionTrackOfflineMode = true
                        actionTrackFormatBadge = ""
                        actionTrackArtworkModel = track.localThumbPath?.let { java.io.File(it) }
                        actionFromPlayer = false
                        actionTrack = track
                    },
                    ratingOverrides = ratingOverrides
                )
            }

            composable(Routes.PLAYER) {
                val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
                val queueItems by viewModel.queueState.collectAsStateWithLifecycle()
                val currentQueueIndex by viewModel.currentQueueIndex.collectAsStateWithLifecycle()
                val downloadedKeys by viewModel.downloadedKeys.collectAsStateWithLifecycle()
                val isAuthInitialized by viewModel.isAuthInitialized.collectAsStateWithLifecycle()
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
                    isCurrentDownloaded = playbackState.ratingKey in downloadedKeys,
                    currentRatingState = TrackRatingState.fromUserRating(effectiveRating),
                    sleepTimerState = sleepTimerState,
                    audioRoutingGuard = viewModel.audioRoutingGuard,
                    backgroundMode = settingsForDialogs.playerBackgroundMode,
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
                    onOpenSleepTimer = { showSleepTimerDialog = true },
                    onJumpToQueueIndex = { index -> viewModel.jumpToQueueIndex(index) },
                    onRemoveQueueIndex = { index -> viewModel.removeQueueItem(index) },
                    onCycleRating = {
                        if (playbackState.hasActiveItem && playbackState.ratingKey.isNotBlank()) {
                            viewModel.cycleTrackRating(playbackState.ratingKey, effectiveRating)
                        }
                    },
                    onOpenTrackActions = {
                        if (playbackState.hasActiveItem && playbackState.ratingKey.isNotBlank()) {
                            actionTrackOfflineMode = playbackState.isOfflineTrack
                            actionTrackFormatBadge = playbackState.formatBadge
                            actionTrackArtworkModel = playbackState.artworkModel
                            actionFromPlayer = true
                            actionTrack = MediaTrack(
                                ratingKey = playbackState.ratingKey,
                                title = playbackState.title,
                                artist = playbackState.artist,
                                album = playbackState.album,
                                albumRatingKey = playbackState.albumRatingKey,
                                artistRatingKey = playbackState.artistRatingKey,
                                userRating = playbackState.userRating
                            )
                        }
                    }
                )
            }

            composable(Routes.SETTINGS) {
                val settings by viewModel.settings.collectAsStateWithLifecycle()
                val storage by viewModel.offlineStorage.collectAsStateWithLifecycle()
                val streamCacheBytes by viewModel.streamCacheUsedBytes.collectAsStateWithLifecycle()
                val endpointHealth by viewModel.endpointHealth.collectAsStateWithLifecycle()
                val isRetestingDirect by viewModel.retestingDirect.collectAsStateWithLifecycle()
                val updateState by viewModel.updateState.collectAsStateWithLifecycle()
                val availableUpdate by viewModel.availableUpdate.collectAsStateWithLifecycle()
                SettingsScreen(
                    settings = settings,
                    storage = storage,
                    streamCacheBytes = streamCacheBytes,
                    endpointHealth = endpointHealth,
                    isRetestingDirect = isRetestingDirect,
                    updateState = updateState,
                    availableUpdate = availableUpdate,
                    isSelfUpdateEnabled = viewModel.isSelfUpdateEnabled,
                    onOpenStreamQuality = { navController.navigate(Routes.STREAM_QUALITY) },
                    onOpenDownloadQuality = { navController.navigate(Routes.DOWNLOAD_QUALITY) },
                    onOpenAccentColor = { navController.navigate(Routes.ACCENT_COLOR) },
                    onOpenPlayerBackground = { navController.navigate(Routes.PLAYER_BACKGROUND) },
                    onSelectStorageLimit = { viewModel.setOfflineStorageLimit(it) },
                    onToggleDownloadOnWifiOnly = { viewModel.toggleDownloadOnWifiOnly() },
                    onToggleWarnLargeLteDownloads = { viewModel.toggleWarnLargeLteDownloads() },
                    onOpenManageDownloads = { navController.navigate(Routes.DOWNLOADED) },
                    onClearStreamCache = { viewModel.clearStreamCache() },
                    sleepTimerState = sleepTimerState,
                    onOpenSleepTimer = { showSleepTimerDialog = true },
                    onRetestDirectConnections = { viewModel.retestDirectConnections() },
                    onToggleLoudnessLeveling = { viewModel.toggleLoudnessLeveling() },
                    onToggleRequireBluetooth = { viewModel.toggleRequireBluetooth() },
                    onCheckForUpdates = { viewModel.checkForUpdates() },
                    onInstallUpdate = { release -> viewModel.installUpdate(release) },
                    onToggleAutoCheckUpdates = { viewModel.toggleAutoCheckUpdates() },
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
                            forwardHistory.clearForward()
                            canGoForward = false
                            navController.navigate(Routes.HOME) {
                                popUpTo(Routes.HOME) { inclusive = true }
                            }
                        }
                    }
                )
            }

            composable(Routes.STREAM_QUALITY) {
                val settings by viewModel.settings.collectAsStateWithLifecycle()
                StreamQualityScreen(
                    selected = settings.streamQuality,
                    onSelect = { quality ->
                        viewModel.setStreamQuality(quality)
                        forwardHistory.suppressNextPop()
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
                        forwardHistory.suppressNextPop()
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
                        forwardHistory.suppressNextPop()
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
                        forwardHistory.suppressNextPop()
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
                            forwardHistory.suppressNextPop()
                            navController.popBackStack()
                        }
                    }
                )
            }

            composable(Routes.ABOUT) {
                AboutScreen()
            }
                }
            }

            if (forwardDragPx < -2f) {
                val progress = activeDragProgress.coerceIn(0f, 1f)
                val ready = activeDragProgress >= 1f
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 6.dp)
                        .size((28f + 8f * progress).dp)
                        .graphicsLayer {
                            alpha = (progress * 1.15f).coerceIn(0f, 1f)
                            translationX = (1f - progress) * 20f
                        }
                        .background(
                            color = if (ready) {
                                WristTunesPalette.Primary
                            } else {
                                Color.White.copy(alpha = 0.22f)
                            },
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = "Forward",
                        tint = if (ready) WristTunesPalette.OnPrimary else Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }

    SpeakerGuardDialog(
        show = showSpeakerGuard,
        onConnectBluetooth = { viewModel.openBluetoothOutputPicker() },
        onPlayOnSpeaker = { viewModel.confirmPlayOnSpeaker() },
        onDismiss = { viewModel.dismissSpeakerGuard() }
    )

    val ltePrompt = pendingLteDownload
    LteDownloadConfirmDialog(
        show = ltePrompt != null,
        trackCount = ltePrompt?.trackCount ?: 0,
        onConfirm = { viewModel.confirmPendingLteDownload() },
        onDismiss = { viewModel.dismissPendingLteDownload() }
    )

    val selectedActionTrack = actionTrack
    if (selectedActionTrack != null) {
        val effectiveRating = ratingOverrides[selectedActionTrack.ratingKey] ?: selectedActionTrack.userRating
        val currentRatingState = TrackRatingState.fromUserRating(effectiveRating)
        val isSaved = selectedActionTrack.ratingKey in downloadedKeysForDialogs || selectedActionTrack.isOfflineAvailable
        val albKey = selectedActionTrack.albumRatingKey
        val artKey = selectedActionTrack.artistRatingKey
        TrackActionsDialog(
            show = true,
            title = selectedActionTrack.title,
            artist = selectedActionTrack.artist,
            album = selectedActionTrack.album,
            formatBadge = actionTrackFormatBadge,
            artworkModel = actionTrackArtworkModel,
            backgroundMode = settingsForDialogs.playerBackgroundMode,
            isAuthReady = isAuthInitialized || actionTrackOfflineMode,
            ratingState = currentRatingState,
            hasServerCredentials = settingsForDialogs.hasServerCredentials,
            hasAlbumKey = !albKey.isNullOrBlank(),
            hasArtistKey = !artKey.isNullOrBlank(),
            isDownloaded = isSaved,
            isOfflineMode = actionTrackOfflineMode,
            onCycleRating = { viewModel.cycleTrackRating(selectedActionTrack.ratingKey, effectiveRating) },
            onGoToAlbum = if (!albKey.isNullOrBlank()) {
                { navController.navigate(Routes.albumTracks(albKey, selectedActionTrack.album)) }
            } else null,
            onGoToArtist = if (!artKey.isNullOrBlank()) {
                { navController.navigate(Routes.artistAlbums(artKey, selectedActionTrack.artist)) }
            } else null,
            onStartTrackRadio = {
                viewModel.startTrackRadio(selectedActionTrack.ratingKey) {
                    navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                }
            },
            onOpenSimilarTracks = {
                navController.navigate(Routes.sonicTracks(selectedActionTrack.ratingKey, selectedActionTrack.title))
            },
            onOpenSimilarAlbums = {
                val targetAlbumKey = albKey ?: return@TrackActionsDialog
                navController.navigate(Routes.sonicAlbums(targetAlbumKey, selectedActionTrack.album))
            },
            onDownloadOrDelete = {
                if (actionTrackOfflineMode) {
                    viewModel.deleteOfflineTrack(selectedActionTrack.ratingKey)
                } else {
                    viewModel.downloadTrack(selectedActionTrack)
                }
            },
            sleepTimerState = sleepTimerState,
            onOpenQueue = if (!actionFromPlayer && queueForDialogs.isNotEmpty()) {
                { navController.navigate(Routes.QUEUE) { launchSingleTop = true } }
            } else null,
            onOpenSleepTimer = if (!actionFromPlayer) {
                { showSleepTimerDialog = true }
            } else null,
            onDismiss = { actionTrack = null }
        )
    }

    SleepTimerDialog(
        show = showSleepTimerDialog,
        state = sleepTimerState,
        onSelectPreset = { preset -> viewModel.setSleepTimer(preset) },
        onDismiss = { showSleepTimerDialog = false }
    )
}
