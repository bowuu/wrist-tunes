package io.github.wristtunes.ui.screens

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.wear.compose.foundation.AmbientMode
import androidx.wear.compose.foundation.LocalAmbientModeManager
import androidx.wear.compose.foundation.hierarchicalFocusGroup
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.AnimatedPage
import androidx.wear.compose.material3.HorizontalPageIndicator
import androidx.wear.compose.material3.HorizontalPagerScaffold
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimeText
import io.github.wristtunes.data.model.PlayerBackgroundMode
import io.github.wristtunes.data.model.ProgressRingStyle
import io.github.wristtunes.data.model.RatingControlMode
import io.github.wristtunes.data.model.TrackRatingState
import io.github.wristtunes.playback.AudioRoutingGuard
import io.github.wristtunes.playback.PlaybackPositionState
import io.github.wristtunes.playback.PlaybackUiState
import io.github.wristtunes.playback.QueueItemUi
import io.github.wristtunes.playback.SleepTimerState
import io.github.wristtunes.playback.WatchAudioOutput
import io.github.wristtunes.ui.theme.WristTunesPalette
import io.github.wristtunes.ui.util.FormatUtils
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

internal object PlayerPagerBackPolicy {
    /**
     * Intercepts hardware Back while on (or animating toward) the Up Next page so Back returns
     * to Now Playing instead of exiting the entire player. Yields immediately to modal overlays
     * and Ambient Mode.
     */
    fun shouldInterceptBackToNowPlaying(
        currentPage: Int,
        targetPage: Int,
        hasActiveOverlay: Boolean,
        isAmbient: Boolean
    ): Boolean = !hasActiveOverlay && !isAmbient && (currentPage != 0 || targetPage != 0)

    /**
     * Prevents rapid Back double-taps from cancelling and restarting an already-running
     * scroll animation back to Now Playing (page 0).
     */
    fun shouldStartBackScroll(
        currentPage: Int,
        targetPage: Int,
        isScrollInProgress: Boolean
    ): Boolean = (currentPage != 0 || targetPage != 0) && (targetPage != 0 || !isScrollInProgress)
}

@Composable
fun PlayerWatchScreen(
    playbackState: PlaybackUiState,
    positionState: StateFlow<PlaybackPositionState>,
    queueItems: List<QueueItemUi>,
    currentQueueIndex: Int,
    downloadedKeys: Set<String>,
    isCurrentDownloaded: Boolean,
    currentRatingState: TrackRatingState,
    sleepTimerStateFlow: StateFlow<SleepTimerState>,
    audioRoutingGuard: AudioRoutingGuard,
    backgroundMode: PlayerBackgroundMode = PlayerBackgroundMode.DEFAULT,
    progressRingStyle: ProgressRingStyle = ProgressRingStyle.DEFAULT,
    ratingControlMode: RatingControlMode = RatingControlMode.DEFAULT,
    isAuthReady: Boolean = true,
    hasActiveOverlay: Boolean = false,
    onNowPlayingVisibleChanged: (Boolean) -> Unit = {},
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit = {},
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onDownloadCurrent: () -> Unit,
    onOpenOutputPicker: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onJumpToQueueIndex: (Int) -> Unit,
    onRemoveQueueIndex: ((Int) -> Unit)? = null,
    onCycleRating: () -> Unit = {},
    onOpenTrackActions: () -> Unit = {}
) {
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val scope = rememberCoroutineScope()
    var pageScrollJob by remember { mutableStateOf<Job?>(null) }
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val isUiActive = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    val ambientMode = LocalAmbientModeManager.current?.currentAmbientMode
    val ambientDetails = ambientMode as? AmbientMode.Ambient
    val isAmbient = ambientDetails != null
    val isLowBitAmbient = ambientDetails?.isLowBitAmbientSupported == true

    val interceptBackToNowPlaying = PlayerPagerBackPolicy.shouldInterceptBackToNowPlaying(
        currentPage = pagerState.currentPage,
        targetPage = pagerState.targetPage,
        hasActiveOverlay = hasActiveOverlay,
        isAmbient = isAmbient
    )
    BackHandler(enabled = interceptBackToNowPlaying) {
        if (PlayerPagerBackPolicy.shouldStartBackScroll(
                currentPage = pagerState.currentPage,
                targetPage = pagerState.targetPage,
                isScrollInProgress = pagerState.isScrollInProgress
            )
        ) {
            pageScrollJob?.cancel()
            pageScrollJob = scope.launch {
                pagerState.animateScrollToPage(0)
            }
        }
    }

    LaunchedEffect(isUiActive, pagerState.currentPage, isAmbient) {
        onNowPlayingVisibleChanged(isUiActive && !isAmbient && pagerState.currentPage == 0)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        HorizontalPagerScaffold(
            pagerState = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            pageIndicator = {
                if (!isAmbient) {
                    HorizontalPageIndicator(
                        pagerState = pagerState,
                        selectedColor = WristTunesPalette.Primary,
                        unselectedColor = Color.White.copy(alpha = 0.28f)
                    )
                }
            }
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !isAmbient,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                AnimatedPage(pageIndex = page, pagerState = pagerState) {
                    if (page == 0) {
                        NowPlayingPage(
                            playbackState = playbackState,
                            positionState = positionState,
                            currentRatingState = currentRatingState,
                            isPageActive = isUiActive && pagerState.currentPage == 0,
                            isUiActive = isUiActive,
                            isAuthReady = isAuthReady,
                            hasActiveOverlay = hasActiveOverlay,
                            isAmbient = isAmbient,
                            isLowBitAmbient = isLowBitAmbient,
                            backgroundMode = backgroundMode,
                            progressRingStyle = progressRingStyle,
                            ratingControlMode = ratingControlMode,
                            audioRoutingGuard = audioRoutingGuard,
                            onTogglePlayPause = onTogglePlayPause,
                            onSeekTo = onSeekTo,
                            onSkipPrevious = onSkipPrevious,
                            onSkipNext = onSkipNext,
                            onOpenOutputPicker = onOpenOutputPicker,
                            onCycleRating = onCycleRating,
                            onOpenTrackActions = onOpenTrackActions
                        )
                    } else {
                        UpNextQueuePage(
                            queueItems = queueItems,
                            currentQueueIndex = currentQueueIndex,
                            downloadedKeys = downloadedKeys,
                            isPageActive = isUiActive && pagerState.currentPage == 1,
                            hasActiveOverlay = hasActiveOverlay,
                            isAmbient = isAmbient,
                            isLowBitAmbient = isLowBitAmbient,
                            onJumpToIndex = { index ->
                                onJumpToQueueIndex(index)
                                pageScrollJob?.cancel()
                                pageScrollJob = scope.launch { pagerState.animateScrollToPage(0) }
                            },
                            onRemoveIndex = onRemoveQueueIndex,
                            hasActiveItem = playbackState.hasActiveItem,
                            shuffleEnabled = playbackState.shuffleEnabled,
                            repeatMode = playbackState.repeatMode,
                            isCurrentDownloaded = isCurrentDownloaded || playbackState.isOfflineTrack,
                            sleepTimerStateFlow = sleepTimerStateFlow,
                            onToggleShuffle = onToggleShuffle,
                            onCycleRepeat = onCycleRepeat,
                            onOpenSleepTimer = onOpenSleepTimer,
                            onDownloadCurrent = onDownloadCurrent
                        )
                    }
                }
            }
        }

        // Generous invisible touch target over the visually unchanged • • page indicator dots
        // so tapping the dots smoothly toggles between Now Playing (page 0) and Up Next (page 1).
        if (!isAmbient && !hasActiveOverlay) {
            val dotActionDescription = if (pagerState.currentPage == 0) {
                "Show Up Next queue"
            } else {
                "Show Now Playing"
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .width(56.dp)
                    .height(32.dp)
                    .semantics { contentDescription = dotActionDescription }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClick = {
                            val targetPage = if (pagerState.currentPage == 0) 1 else 0
                            pageScrollJob?.cancel()
                            pageScrollJob = scope.launch {
                                pagerState.animateScrollToPage(targetPage)
                            }
                        }
                    )
            )
        }
    }
}

@Composable
private fun NowPlayingPage(
    playbackState: PlaybackUiState,
    positionState: StateFlow<PlaybackPositionState>,
    currentRatingState: TrackRatingState,
    isPageActive: Boolean,
    isUiActive: Boolean,
    isAuthReady: Boolean,
    hasActiveOverlay: Boolean,
    isAmbient: Boolean,
    isLowBitAmbient: Boolean,
    backgroundMode: PlayerBackgroundMode,
    progressRingStyle: ProgressRingStyle,
    ratingControlMode: RatingControlMode,
    audioRoutingGuard: AudioRoutingGuard,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit = {},
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onOpenOutputPicker: () -> Unit,
    onCycleRating: () -> Unit,
    onOpenTrackActions: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    val view = LocalView.current
    val density = LocalDensity.current
    val volumeState by audioRoutingGuard.volumeState.collectAsStateWithLifecycle()
    val audioOutput by audioRoutingGuard.audioOutput.collectAsStateWithLifecycle()
    var rotaryAccumulator by remember { mutableFloatStateOf(0f) }
    var seekPreviewState by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var showVolumeIndicator by remember { mutableStateOf(false) }
    var volumeEventNonce by remember { mutableIntStateOf(0) }
    val fixedScrollState = rememberScrollState()
    val animateMarquee = !isAmbient && isPageActive && playbackState.isPlaying && seekPreviewState == null
    val ambientPrimaryText = if (isLowBitAmbient) Color.White else Color(0xFFBFC7D1)
    val ambientSecondaryText = if (isLowBitAmbient) Color.White else Color(0xFF7B8594)
    val ambientIconTint = if (isLowBitAmbient) Color.White else Color(0xFF9AA3B0)
    val ambientDimIconTint = if (isLowBitAmbient) Color.White else Color(0xFF47505C)

    LaunchedEffect(audioRoutingGuard, isPageActive, hasActiveOverlay, isAmbient) {
        audioRoutingGuard.volumeChangedEvents.collect {
            if (isPageActive && !hasActiveOverlay && !isAmbient) {
                showVolumeIndicator = true
                volumeEventNonce++
            }
        }
    }
    LaunchedEffect(volumeEventNonce) {
        if (volumeEventNonce > 0) {
            delay(1_800L)
            showVolumeIndicator = false
        }
    }

    LaunchedEffect(isPageActive, hasActiveOverlay, isAmbient) {
        if (!isPageActive || hasActiveOverlay || isAmbient) {
            rotaryAccumulator = 0f
            seekPreviewState = null
            showVolumeIndicator = false
        } else {
            try {
                focusRequester.requestFocus()
            } catch (_: IllegalStateException) {
                // Focus target not attached yet.
            }
        }
    }

    ScreenScaffold(
        scrollState = fixedScrollState,
        scrollIndicator = {},
        timeText = { TimeText(backgroundColor = Color.Transparent) }
    ) {
        BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .then(if (isAmbient) Modifier.background(Color.Black) else Modifier)
            .hierarchicalFocusGroup(active = isPageActive && !hasActiveOverlay && !isAmbient)
            .onRotaryScrollEvent { event ->
                if (!isPageActive || hasActiveOverlay || isAmbient) return@onRotaryScrollEvent false
                val delta = event.verticalScrollPixels
                if ((delta > 0f && rotaryAccumulator < 0f) || (delta < 0f && rotaryAccumulator > 0f)) {
                    rotaryAccumulator = 0f
                }
                rotaryAccumulator += delta
                val threshold = 18f
                if (rotaryAccumulator >= threshold) {
                    audioRoutingGuard.increaseVolume()
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    rotaryAccumulator = 0f
                } else if (rotaryAccumulator <= -threshold) {
                    audioRoutingGuard.decreaseVolume()
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    rotaryAccumulator = 0f
                }
                true
            }
            .focusRequester(focusRequester)
            .focusable()
    ) {
        val screenWidthDp = maxWidth.value
        val isLargeWatch = screenWidthDp >= 220f
        val isMediumWatch = screenWidthDp >= 205f && !isLargeWatch
        val playRingDiameter = when {
            isLargeWatch -> 76.dp
            isMediumWatch -> 70.dp
            else -> 62.dp
        }
        val playRingContainerSize = playRingDiameter + 8.dp
        val playIconSize = when {
            isLargeWatch -> 40.dp
            isMediumWatch -> 36.dp
            else -> 32.dp
        }
        val skipButtonSize = when {
            isLargeWatch -> 58.dp
            isMediumWatch -> 54.dp
            else -> 48.dp
        }
        val skipIconSize = when {
            isLargeWatch -> 40.dp
            isMediumWatch -> 38.dp
            else -> 32.dp
        }
        val sideGap = when {
            isLargeWatch -> 5.dp
            else -> 4.dp
        }
        val arcStrokeWidth = when {
            isLargeWatch -> 6.5.dp
            isMediumWatch -> 6.dp
            else -> 5.5.dp
        }
        val seekDotDiameter = when {
            isLargeWatch -> 11.dp
            isMediumWatch -> 10.5.dp
            else -> 9.5.dp
        }
        val actionIconSize = when {
            isLargeWatch -> 28.dp
            isMediumWatch -> 26.dp
            else -> 24.dp
        }
        val actionTouchSize = if (isLargeWatch || isMediumWatch) 48.dp else 44.dp
        val curveDx = when {
            isLargeWatch -> 46.dp
            isMediumWatch -> 44.dp
            else -> 39.dp
        }
        val curveLift = when {
            isLargeWatch -> 14.dp
            isMediumWatch -> 12.dp
            else -> 10.dp
        }
        val topPadding = when {
            isLargeWatch -> 24.dp
            isMediumWatch -> 22.dp
            else -> if (density.fontScale >= 1.15f) 22.dp else 18.dp
        }
        val bottomPadding = if (isLargeWatch || isMediumWatch) 10.dp else 8.dp
        val transportTopGap = if (isLargeWatch || isMediumWatch) 6.dp else 4.dp
        val titleFontSize = if (isLargeWatch || isMediumWatch) 16.sp else 15.sp
        val titleLineHeight = if (isLargeWatch || isMediumWatch) 19.sp else 18.sp
        val artistFontSize = if (isLargeWatch || isMediumWatch) 13.sp else 12.sp
        val artistLineHeight = if (isLargeWatch || isMediumWatch) 16.sp else 15.sp
        val titleSlotHeight = with(density) { (titleLineHeight * 1.15f).toDp() }
            .coerceAtLeast(if (isLargeWatch || isMediumWatch) 22.dp else 20.dp)
        val artistSlotHeight = with(density) { (artistLineHeight * 1.15f).toDp() }
            .coerceAtLeast(if (isLargeWatch || isMediumWatch) 18.dp else 16.dp)
        val headerZoneHeight = titleSlotHeight + 1.dp + artistSlotHeight

        if (!isAmbient) {
            PlayerBackdrop(
                artworkModel = playbackState.artworkModel,
                backgroundMode = backgroundMode,
                isAuthReady = isAuthReady
            )
        }

        val backdropTextShadow = if (isAmbient) {
            null
        } else {
            remember(backgroundMode) {
                when (backgroundMode) {
                    PlayerBackgroundMode.PURE_BLACK -> null
                    PlayerBackgroundMode.SUBTLE_ART -> Shadow(
                        color = Color.Black.copy(alpha = 0.65f),
                        offset = Offset(0f, 1.5f),
                        blurRadius = 6f
                    )
                    PlayerBackgroundMode.FOCUSED_ART -> Shadow(
                        color = Color.Black.copy(alpha = 0.85f),
                        offset = Offset(0f, 1.5f),
                        blurRadius = 8f
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = topPadding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Fixed header zone keeps the middle transport row locked at identical vertical
            // coordinates whether nothing is playing, artist is blank, or both rows are shown.
            // Vertically centers "Nothing playing" when idle; swaps to seek timestamp while dragging.
            val activeSeekPreview = seekPreviewState
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        enabled = playbackState.hasActiveItem && activeSeekPreview == null,
                        role = Role.Button,
                        onClick = onOpenTrackActions
                    )
                    .padding(vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (activeSeekPreview == null && !playbackState.hasActiveItem) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(headerZoneHeight),
                        contentAlignment = Alignment.Center
                    ) {
                        SmoothMarqueeText(
                            text = playbackState.title,
                            fontSize = titleFontSize,
                            lineHeight = titleLineHeight,
                            fontWeight = FontWeight.Bold,
                            color = if (isAmbient) ambientPrimaryText else WristTunesPalette.OnBackground,
                            textShadow = backdropTextShadow,
                            animate = false,
                            isAmbient = isAmbient,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 28.dp)
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(titleSlotHeight),
                        contentAlignment = Alignment.Center
                    ) {
                        if (activeSeekPreview != null) {
                            Text(
                                text = FormatUtils.formatDuration(activeSeekPreview.first),
                                style = TextStyle(
                                    fontSize = titleFontSize,
                                    lineHeight = titleLineHeight,
                                    fontWeight = FontWeight.Bold,
                                    color = WristTunesPalette.Primary,
                                    shadow = backdropTextShadow,
                                    textAlign = TextAlign.Center
                                ),
                                maxLines = 1,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 28.dp)
                            )
                        } else {
                            SmoothMarqueeText(
                                text = playbackState.title,
                                fontSize = titleFontSize,
                                lineHeight = titleLineHeight,
                                fontWeight = FontWeight.Bold,
                                color = if (isAmbient) ambientPrimaryText else WristTunesPalette.OnBackground,
                                textShadow = backdropTextShadow,
                                animate = animateMarquee,
                                isAmbient = isAmbient,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 28.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(1.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(artistSlotHeight),
                        contentAlignment = Alignment.Center
                    ) {
                        if (activeSeekPreview != null) {
                            Text(
                                text = "/ ${FormatUtils.formatDuration(activeSeekPreview.second)}",
                                style = TextStyle(
                                    fontSize = artistFontSize,
                                    lineHeight = artistLineHeight,
                                    fontWeight = FontWeight.Normal,
                                    color = Color.White.copy(alpha = 0.84f),
                                    shadow = backdropTextShadow,
                                    textAlign = TextAlign.Center
                                ),
                                maxLines = 1,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 32.dp)
                            )
                        } else if (playbackState.artist.isNotBlank()) {
                            SmoothMarqueeText(
                                text = playbackState.artist,
                                fontSize = artistFontSize,
                                lineHeight = artistLineHeight,
                                fontWeight = FontWeight.Normal,
                                color = if (isAmbient) ambientSecondaryText else Color.White.copy(alpha = 0.84f),
                                textShadow = backdropTextShadow,
                                animate = animateMarquee,
                                isAmbient = isAmbient,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 32.dp)
                            )
                        }
                    }
                }
            }

            // Enlarged center transport row anchored from the top so added size grows downwards.
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(top = transportTopGap),
                contentAlignment = Alignment.TopCenter
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TransportSkipButton(
                        enabled = playbackState.hasPrevious || playbackState.hasActiveItem,
                        onClick = {
                            performWatchHaptic(view, isAmbient)
                            onSkipPrevious()
                        },
                        modifier = Modifier.size(skipButtonSize)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = "Previous",
                            tint = when {
                                isAmbient -> if (playbackState.hasPrevious || playbackState.hasActiveItem) {
                                    ambientIconTint
                                } else {
                                    ambientDimIconTint
                                }
                                playbackState.hasPrevious || playbackState.hasActiveItem ->
                                    WristTunesPalette.OnBackground
                                else -> WristTunesPalette.OnSurfaceMuted.copy(alpha = 0.4f)
                            },
                            modifier = Modifier.size(skipIconSize)
                        )
                    }

                    Spacer(modifier = Modifier.width(sideGap))

                    PlayerCircularPlayButton(
                        hasActiveItem = playbackState.hasActiveItem,
                        isPlaying = playbackState.isPlaying,
                        isBuffering = playbackState.isBuffering && isUiActive && !isAmbient,
                        isPlayerVisible = isPageActive,
                        progressRingStyle = progressRingStyle,
                        positionState = positionState,
                        containerSize = playRingContainerSize,
                        ringOuterDiameter = playRingDiameter,
                        playIconSize = playIconSize,
                        arcStrokeWidth = arcStrokeWidth,
                        dotDiameter = seekDotDiameter,
                        showCenterScrim = !isAmbient && backgroundMode == PlayerBackgroundMode.FOCUSED_ART,
                        isAmbient = isAmbient,
                        isLowBitAmbient = isLowBitAmbient,
                        onTogglePlayPause = onTogglePlayPause,
                        onSeekTo = onSeekTo,
                        onSeekPreviewChanged = { seekPreviewState = it }
                    )

                    Spacer(modifier = Modifier.width(sideGap))

                    TransportSkipButton(
                        enabled = playbackState.hasNext,
                        onClick = {
                            performWatchHaptic(view, isAmbient)
                            onSkipNext()
                        },
                        modifier = Modifier.size(skipButtonSize)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Next",
                            tint = when {
                                isAmbient -> if (playbackState.hasNext) {
                                    ambientIconTint
                                } else {
                                    ambientDimIconTint
                                }
                                playbackState.hasNext -> WristTunesPalette.OnBackground
                                else -> WristTunesPalette.OnSurfaceMuted.copy(alpha = 0.4f)
                            },
                            modifier = Modifier.size(skipIconSize)
                        )
                    }
                }
            }
        }

        // Borderless symmetric bottom bar:
        // [Audio Output] (left) and [Rating] (right), or centered [Audio Output] when Rating is Hidden.
        // Overlaid so it never pushes Play upward and leaves generous clearance for the • • page dots.
        val showRatingButton = ratingControlMode != RatingControlMode.HIDDEN
        val outputOffsetX = if (showRatingButton) -curveDx else 0.dp
        val outputOffsetY = -curveLift
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = bottomPadding)
                .height(actionTouchSize),
            contentAlignment = Alignment.Center
        ) {
            val isExternalOutput = audioOutput !is WatchAudioOutput.Speaker
            val (outputIcon, outputTint, outputDesc) = when (audioOutput) {
                is WatchAudioOutput.BluetoothHeadset -> Triple(
                    Icons.Rounded.BluetoothAudio,
                    if (isAmbient) ambientIconTint else WristTunesPalette.Primary,
                    "Audio output: Bluetooth"
                )
                WatchAudioOutput.Headphones -> Triple(
                    Icons.Rounded.Headphones,
                    if (isAmbient) ambientIconTint else WristTunesPalette.Primary,
                    "Audio output: Headphones"
                )
                WatchAudioOutput.Speaker -> Triple(
                    Icons.Rounded.Watch,
                    if (isAmbient) ambientDimIconTint else Color.White.copy(alpha = 0.80f),
                    "Audio output: Speaker"
                )
            }
            PlayerBottomIconButton(
                showBackground = false,
                minTouchSize = actionTouchSize,
                isActive = isExternalOutput,
                onClick = {
                    performWatchHaptic(view, isAmbient)
                    showVolumeIndicator = true
                    volumeEventNonce++
                    onOpenOutputPicker()
                },
                modifier = Modifier.offset(x = outputOffsetX, y = outputOffsetY)
            ) {
                Icon(
                    imageVector = outputIcon,
                    contentDescription = outputDesc,
                    tint = outputTint,
                    modifier = Modifier.size(actionIconSize)
                )
            }

            if (showRatingButton) {
                val ratingTint = if (isAmbient) {
                    if (playbackState.hasActiveItem) ambientDimIconTint else Color(0xFF333A44).takeIf { !isLowBitAmbient } ?: Color.Black
                } else {
                    when (currentRatingState) {
                        TrackRatingState.LIKED -> WristTunesPalette.Primary
                        TrackRatingState.DISLIKED -> Color.White.copy(alpha = 0.92f)
                        TrackRatingState.UNRATED -> if (playbackState.hasActiveItem) {
                            Color.White.copy(alpha = 0.80f)
                        } else {
                            Color.White.copy(alpha = 0.35f)
                        }
                    }
                }
                val isThumbsMode = ratingControlMode == RatingControlMode.THUMBS
                val ratingDesc = if (isThumbsMode) {
                    when (currentRatingState) {
                        TrackRatingState.LIKED -> "Thumbs up, tap for thumbs down"
                        TrackRatingState.DISLIKED -> "Thumbs down, tap to clear rating"
                        TrackRatingState.UNRATED -> "Rate track, tap for thumbs up"
                    }
                } else {
                    when (currentRatingState) {
                        TrackRatingState.LIKED -> "Liked, tap to edit rating"
                        TrackRatingState.DISLIKED -> "Disliked, tap to edit rating"
                        TrackRatingState.UNRATED -> "Unrated, tap to rate track"
                    }
                }
                PlayerBottomIconButton(
                    showBackground = false,
                    minTouchSize = actionTouchSize,
                    enabled = playbackState.hasActiveItem,
                    onClick = {
                        performWatchHaptic(view, isAmbient)
                        if (isThumbsMode) {
                            onCycleRating()
                        } else {
                            onOpenTrackActions()
                        }
                    },
                    modifier = Modifier.offset(x = curveDx, y = -curveLift)
                ) {
                    TrackRatingIconForMode(
                        state = currentRatingState,
                        mode = ratingControlMode,
                        contentDescription = ratingDesc,
                        tint = ratingTint,
                        modifier = Modifier.size(actionIconSize)
                    )
                }
            }
        }

        // Dedicated concentric right-bezel volume arc rendered directly inside NowPlayingPage
        // rather than ScreenScaffold.scrollIndicator (which fades out when fixedScrollState isn't
        // scrolling and places Wear M3's left-sided LevelIndicator (`rsbSide = false`) on the
        // right edge inverted as `(` over SkipNext).
        if (!isAmbient) {
            val maxVol = volumeState.max.coerceAtLeast(1)
            val minVol = volumeState.min.coerceIn(0, maxVol - 1)
            val curVol = volumeState.current.coerceIn(minVol, maxVol)
            val targetFraction = ((curVol - minVol).toFloat() / (maxVol - minVol).coerceAtLeast(1).toFloat())
                .coerceIn(0f, 1f)
            val animatedFraction by animateFloatAsState(
                targetValue = targetFraction,
                animationSpec = tween(durationMillis = 90),
                label = "volumeArcFraction"
            )
            AnimatedVisibility(
                visible = showVolumeIndicator && isPageActive && !hasActiveOverlay,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize()
            ) {
                RightBezelVolumeArc(
                    fraction = animatedFraction,
                    indicatorColor = WristTunesPalette.Primary,
                    trackColor = Color.White.copy(alpha = 0.22f),
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
    }
}

@Composable
private fun RightBezelVolumeArc(
    fraction: Float,
    indicatorColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
    edgePadding: Dp = 3.dp,
    strokeWidth: Dp = 4.dp,
    sweepAngleDeg: Float = 60f
) {
    Canvas(modifier = modifier) {
        val strokePx = strokeWidth.toPx()
        val insetPx = edgePadding.toPx() + strokePx * 0.5f
        val diameter = (minOf(size.width, size.height) - insetPx * 2f).coerceAtLeast(1f)
        val topLeft = Offset(
            x = (size.width - diameter) * 0.5f,
            y = (size.height - diameter) * 0.5f
        )
        val arcSize = androidx.compose.ui.geometry.Size(diameter, diameter)
        val halfSweep = sweepAngleDeg * 0.5f
        val stroke = Stroke(width = strokePx, cap = StrokeCap.Round)

        // Centered at 3 o'clock (0°) so curvature matches the outer right bezel ')' concentrically.
        drawArc(
            color = trackColor,
            startAngle = -halfSweep,
            sweepAngle = sweepAngleDeg,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = stroke
        )

        val clamped = fraction.coerceIn(0f, 1f)
        if (clamped > 0.005f) {
            val activeSweep = sweepAngleDeg * clamped
            drawArc(
                color = indicatorColor,
                startAngle = halfSweep - activeSweep,
                sweepAngle = activeSweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = stroke
            )
        }
    }
}

@Composable
private fun TransportSkipButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
internal fun PlayerBottomIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    circleSize: Dp = 38.dp,
    minTouchSize: Dp = 44.dp,
    enabled: Boolean = true,
    isActive: Boolean = false,
    showBackground: Boolean = true,
    containerColor: Color? = null,
    content: @Composable () -> Unit
) {
    val touchSize = if (showBackground) {
        (circleSize + 6.dp).coerceAtLeast(minTouchSize)
    } else {
        minTouchSize
    }
    if (!showBackground) {
        Box(
            modifier = modifier
                .size(touchSize)
                .clip(CircleShape)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            content()
        }
        return
    }
    val resolvedColor = containerColor ?: if (isActive) {
        WristTunesPalette.Primary.copy(alpha = 0.22f)
    } else {
        Color.White.copy(alpha = 0.08f)
    }
    Box(
        modifier = modifier
            .size(touchSize)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(circleSize)
                .clip(CircleShape)
                .background(resolvedColor),
            contentAlignment = Alignment.Center
        ) {
            content()
        }
    }
}
