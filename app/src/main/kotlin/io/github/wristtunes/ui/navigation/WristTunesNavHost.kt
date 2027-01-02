package io.github.wristtunes.ui.navigation

import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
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
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import io.github.wristtunes.data.model.TrackRatingState
import io.github.wristtunes.tile.WristTunesTileService
import io.github.wristtunes.ui.screens.LteDownloadConfirmDialog
import io.github.wristtunes.ui.screens.SleepTimerDialog
import io.github.wristtunes.ui.screens.SpeakerGuardDialog
import io.github.wristtunes.ui.screens.TrackActionsDialog
import io.github.wristtunes.ui.state.UserErrorSanitizer
import io.github.wristtunes.ui.state.WristTunesViewModel
import io.github.wristtunes.ui.theme.WristTunesPalette
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot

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
    val showSpeakerGuardState = viewModel.showSpeakerGuardDialog.collectAsStateWithLifecycle()
    val pendingLteDownloadState = viewModel.pendingLteDownload.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()
    val isAuthInitialized by viewModel.isAuthInitialized.collectAsStateWithLifecycle()
    val selectedTrackActionState = remember { mutableStateOf<TrackActionSelection?>(null) }
    val showSleepTimerDialogState = remember { mutableStateOf(false) }
    val hasActiveOverlayState = remember(
        showSpeakerGuardState,
        pendingLteDownloadState,
        selectedTrackActionState,
        showSleepTimerDialogState
    ) {
        derivedStateOf {
            showSpeakerGuardState.value ||
                pendingLteDownloadState.value != null ||
                selectedTrackActionState.value != null ||
                showSleepTimerDialogState.value
        }
    }
    val hasActiveOverlay by hasActiveOverlayState
    val readHasActiveOverlay: () -> Boolean = remember(hasActiveOverlayState) {
        { hasActiveOverlayState.value }
    }

    val clearForwardHistory = {
        forwardHistory.clearForward()
        canGoForward = false
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.onAppForeground()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        viewModel.onAppBackground()
    }

    LaunchedEffect(toastMessage) {
        val raw = toastMessage ?: return@LaunchedEffect
        val msg = UserErrorSanitizer.sanitizeMessage(raw, fallback = null)
        if (msg != null) {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
        viewModel.consumeToast()
    }

    LaunchedEffect(playbackError) {
        val raw = playbackError ?: return@LaunchedEffect
        val err = UserErrorSanitizer.sanitizeMessage(raw, fallback = "Playback failed")
        if (err != null) {
            Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
        }
        viewModel.playbackController.clearError()
    }

    LaunchedEffect(downloadError) {
        val raw = downloadError ?: return@LaunchedEffect
        val err = UserErrorSanitizer.sanitizeMessage(raw, fallback = "Download failed")
        if (err != null) {
            Toast.makeText(context, "Download failed: $err", Toast.LENGTH_SHORT).show()
        }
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

    AppScaffold(
        timeText = {
            Box(modifier = Modifier.fillMaxSize()) {
                // Opaque OLED-black band + soft fade scrim so scrolled text never bleeds
                // behind TimeText (Wear M3 TimeTextDefaults.backgroundColor() uses 85% alpha).
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(42.dp)
                        .background(
                            Brush.verticalGradient(
                                0.00f to Color.Black,
                                0.52f to Color.Black,
                                0.76f to Color.Black.copy(alpha = 0.58f),
                                1.00f to Color.Transparent
                            )
                        )
                )
                TimeText(backgroundColor = Color.Transparent)
            }
        }
    ) {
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
                                    clearForwardHistory()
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
                    wristTunesAuthAndServerRoutes(
                        navController = navController,
                        viewModel = viewModel,
                        onClearForwardHistory = clearForwardHistory
                    )
                    wristTunesLibraryRoutes(
                        navController = navController,
                        viewModel = viewModel,
                        hasActiveOverlayProvider = readHasActiveOverlay,
                        onOpenSleepTimer = { showSleepTimerDialogState.value = true },
                        onSelectActionTrack = { selectedTrackActionState.value = it }
                    )
                    wristTunesSettingsRoutes(
                        navController = navController,
                        viewModel = viewModel,
                        onOpenSleepTimer = { showSleepTimerDialogState.value = true },
                        onClearForwardHistory = clearForwardHistory,
                        onSuppressNextPop = { forwardHistory.suppressNextPop() }
                    )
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
        show = showSpeakerGuardState.value,
        onConnectBluetooth = { viewModel.openBluetoothOutputPicker() },
        onPlayOnSpeaker = { viewModel.confirmPlayOnSpeaker() },
        onDismiss = { viewModel.dismissSpeakerGuard() }
    )

    val ltePrompt = pendingLteDownloadState.value
    LteDownloadConfirmDialog(
        show = ltePrompt != null,
        trackCount = ltePrompt?.trackCount ?: 0,
        onConfirm = { viewModel.confirmPendingLteDownload() },
        onDismiss = { viewModel.dismissPendingLteDownload() }
    )

    val actionSelection = selectedTrackActionState.value
    val showSleepTimer = showSleepTimerDialogState.value
    if (actionSelection != null) {
        val ratingOverrides by viewModel.ratingOverrides.collectAsStateWithLifecycle()
        val downloadedKeysForDialogs by viewModel.downloadedKeys.collectAsStateWithLifecycle()
        val queueForDialogs by viewModel.queueState.collectAsStateWithLifecycle()
        val sleepTimerState by viewModel.sleepTimerState.collectAsStateWithLifecycle()
        val settingsForDialogs by viewModel.settings.collectAsStateWithLifecycle()
        val selectedActionTrack = actionSelection.track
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
            formatBadge = actionSelection.formatBadge,
            artworkModel = actionSelection.artworkModel,
            backgroundMode = settingsForDialogs.playerBackgroundMode,
            isAuthReady = isAuthInitialized || actionSelection.offlineMode,
            ratingState = currentRatingState,
            currentRating = effectiveRating,
            ratingControlMode = settingsForDialogs.ratingControlMode,
            hasServerCredentials = settingsForDialogs.hasServerCredentials,
            hasAlbumKey = !albKey.isNullOrBlank(),
            hasArtistKey = !artKey.isNullOrBlank(),
            isDownloaded = isSaved,
            isOfflineMode = actionSelection.offlineMode,
            onSetRating = { nextRating ->
                viewModel.setTrackRatingValue(
                    ratingKey = selectedActionTrack.ratingKey,
                    rating = nextRating,
                    mode = settingsForDialogs.ratingControlMode
                )
            },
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
                if (actionSelection.offlineMode) {
                    viewModel.deleteOfflineTrack(selectedActionTrack.ratingKey)
                } else {
                    viewModel.downloadTrack(selectedActionTrack)
                }
            },
            sleepTimerState = sleepTimerState,
            onOpenQueue = if (!actionSelection.fromPlayer && queueForDialogs.isNotEmpty()) {
                { navController.navigate(Routes.QUEUE) { launchSingleTop = true } }
            } else null,
            onOpenSleepTimer = if (!actionSelection.fromPlayer) {
                { showSleepTimerDialogState.value = true }
            } else null,
            onDismiss = { selectedTrackActionState.value = null }
        )
    }

    if (showSleepTimer) {
        val sleepTimerState by viewModel.sleepTimerState.collectAsStateWithLifecycle()
        SleepTimerDialog(
            show = true,
            state = sleepTimerState,
            onSelectPreset = { preset -> viewModel.setSleepTimer(preset) },
            onDismiss = { showSleepTimerDialogState.value = false }
        )
    }
}
