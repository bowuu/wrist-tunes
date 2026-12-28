package io.github.wristtunes.ui.screens

import android.graphics.Bitmap
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.rotary.onPreRotaryScrollEvent
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.Player
import androidx.wear.compose.foundation.AmbientMode
import androidx.wear.compose.foundation.LocalAmbientModeManager
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.HorizontalPageIndicator
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PageIndicatorState
import androidx.wear.compose.material.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.transformations
import coil3.size.Size
import coil3.transform.Transformation
import com.google.android.horologist.audio.AudioOutput
import com.google.android.horologist.audio.ui.VolumePositionIndicator
import com.google.android.horologist.audio.ui.VolumeUiState
import com.google.android.horologist.compose.layout.ScalingLazyColumn
import com.google.android.horologist.compose.layout.ScreenScaffold
import com.google.android.horologist.compose.layout.rememberResponsiveColumnState
import com.google.android.horologist.compose.material.ListHeaderDefaults
import com.google.android.horologist.compose.material.ResponsiveListHeader
import io.github.wristtunes.data.api.MediaUrlBuilder
import io.github.wristtunes.data.model.PlayerBackgroundMode
import io.github.wristtunes.data.model.TrackRatingState
import io.github.wristtunes.playback.AudioRoutingGuard
import io.github.wristtunes.playback.PlaybackPositionState
import io.github.wristtunes.playback.PlaybackUiState
import io.github.wristtunes.playback.QueueItemUi
import io.github.wristtunes.playback.SleepTimerState
import io.github.wristtunes.ui.theme.WristTunesPalette
import io.github.wristtunes.ui.util.FormatUtils
import io.github.wristtunes.ui.util.PlayerSeekDialHelper
import io.github.wristtunes.ui.util.QueueRotaryBooster
import io.github.wristtunes.ui.util.QueueScrollHelper
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

@Composable
fun PlayerWatchScreen(
    playbackState: PlaybackUiState,
    positionState: StateFlow<PlaybackPositionState>,
    queueItems: List<QueueItemUi>,
    currentQueueIndex: Int,
    downloadedKeys: Set<String>,
    isCurrentDownloaded: Boolean,
    currentRatingState: TrackRatingState,
    sleepTimerState: SleepTimerState,
    audioRoutingGuard: AudioRoutingGuard,
    backgroundMode: PlayerBackgroundMode = PlayerBackgroundMode.DEFAULT,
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
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val isUiActive = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    val ambientMode = LocalAmbientModeManager.current?.currentAmbientMode
    val ambientDetails = ambientMode as? AmbientMode.Ambient
    val isAmbient = ambientDetails != null
    val isLowBitAmbient = ambientDetails?.isLowBitAmbientSupported == true

    LaunchedEffect(isUiActive, pagerState.currentPage) {
        onNowPlayingVisibleChanged(isUiActive && pagerState.currentPage == 0)
    }

    val pageIndicatorState = remember(pagerState) {
        object : PageIndicatorState {
            override val selectedPage: Int
                get() = pagerState.currentPage
            override val pageOffset: Float
                get() = pagerState.currentPageOffsetFraction
            override val pageCount: Int
                get() = pagerState.pageCount
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { page ->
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
                    audioRoutingGuard = audioRoutingGuard,
                    onTogglePlayPause = onTogglePlayPause,
                    onSeekTo = onSeekTo,
                    onSkipPrevious = onSkipPrevious,
                    onSkipNext = onSkipNext,
                    onOpenOutputPicker = onOpenOutputPicker,
                    onCycleRating = onCycleRating,
                    onOpenQueuePage = { scope.launch { pagerState.animateScrollToPage(1) } },
                    onOpenTrackActions = onOpenTrackActions
                )
            } else {
                UpNextQueuePage(
                    queueItems = queueItems,
                    currentQueueIndex = currentQueueIndex,
                    downloadedKeys = downloadedKeys,
                    isPageActive = isUiActive && pagerState.currentPage == 1,
                    hasActiveOverlay = hasActiveOverlay,
                    onJumpToIndex = { index ->
                        onJumpToQueueIndex(index)
                        scope.launch { pagerState.animateScrollToPage(0) }
                    },
                    onRemoveIndex = onRemoveQueueIndex,
                    hasActiveItem = playbackState.hasActiveItem,
                    shuffleEnabled = playbackState.shuffleEnabled,
                    repeatMode = playbackState.repeatMode,
                    isCurrentDownloaded = isCurrentDownloaded || playbackState.isOfflineTrack,
                    sleepTimerState = sleepTimerState,
                    onToggleShuffle = onToggleShuffle,
                    onCycleRepeat = onCycleRepeat,
                    onOpenSleepTimer = onOpenSleepTimer,
                    onDownloadCurrent = onDownloadCurrent
                )
            }
        }

        if (!isAmbient) {
            HorizontalPageIndicator(
                pageIndicatorState = pageIndicatorState,
                selectedColor = WristTunesPalette.Primary,
                unselectedColor = Color.White.copy(alpha = 0.28f),
                indicatorSize = 4.dp,
                spacing = 4.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 4.dp)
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
    audioRoutingGuard: AudioRoutingGuard,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit = {},
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onOpenOutputPicker: () -> Unit,
    onCycleRating: () -> Unit,
    onOpenQueuePage: () -> Unit,
    onOpenTrackActions: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    val view = LocalView.current
    val volumeState by audioRoutingGuard.volumeState.collectAsStateWithLifecycle()
    val audioOutput by audioRoutingGuard.audioOutput.collectAsStateWithLifecycle()
    var rotaryAccumulator by remember { mutableFloatStateOf(0f) }
    var seekPreviewState by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    val animateMarquee = !isAmbient && isPageActive && playbackState.isPlaying && seekPreviewState == null
    val ambientPrimaryText = if (isLowBitAmbient) Color.White else Color(0xFFBFC7D1)
    val ambientSecondaryText = if (isLowBitAmbient) Color.White else Color(0xFF7B8594)
    val ambientIconTint = if (isLowBitAmbient) Color.White else Color(0xFF9AA3B0)
    val ambientDimIconTint = if (isLowBitAmbient) Color.White else Color(0xFF47505C)

    LaunchedEffect(isAmbient) {
        if (isAmbient) {
            seekPreviewState = null
        }
    }

    LaunchedEffect(isPageActive, hasActiveOverlay, isAmbient) {
        if (isPageActive && !hasActiveOverlay && !isAmbient) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .then(if (isAmbient) Modifier.background(Color.Black) else Modifier)
            .onRotaryScrollEvent { event ->
                if (isAmbient) return@onRotaryScrollEvent false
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
            isLargeWatch -> 52.dp
            isMediumWatch -> 50.dp
            else -> 44.dp
        }
        val curveLift = when {
            isLargeWatch -> 15.dp
            isMediumWatch -> 14.dp
            else -> 12.dp
        }
        val topPadding = when {
            isLargeWatch -> 24.dp
            isMediumWatch -> 22.dp
            else -> 18.dp
        }
        val bottomPadding = if (isLargeWatch || isMediumWatch) 5.dp else 4.dp
        val transportTopGap = if (isLargeWatch || isMediumWatch) 12.dp else 9.dp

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
            // Single-line rasterized smooth-scroll Title & Artist inside chord-safe padding.
            // Swaps temporarily to live seek timestamp while dragging the progress dot.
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
                if (activeSeekPreview != null) {
                    Text(
                        text = FormatUtils.formatDuration(activeSeekPreview.first),
                        style = TextStyle(
                            fontSize = if (isLargeWatch || isMediumWatch) 16.sp else 15.sp,
                            lineHeight = if (isLargeWatch || isMediumWatch) 19.sp else 18.sp,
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
                    Spacer(modifier = Modifier.height(1.dp))
                    Text(
                        text = "/ ${FormatUtils.formatDuration(activeSeekPreview.second)}",
                        style = TextStyle(
                            fontSize = if (isLargeWatch || isMediumWatch) 13.sp else 12.sp,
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
                } else {
                    SmoothMarqueeText(
                        text = playbackState.title,
                        fontSize = if (isLargeWatch || isMediumWatch) 16.sp else 15.sp,
                        lineHeight = if (isLargeWatch || isMediumWatch) 19.sp else 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isAmbient) ambientPrimaryText else WristTunesPalette.OnBackground,
                        textShadow = backdropTextShadow,
                        animate = animateMarquee,
                        isAmbient = isAmbient,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 28.dp)
                    )
                    if (playbackState.artist.isNotBlank()) {
                        Spacer(modifier = Modifier.height(1.dp))
                        SmoothMarqueeText(
                            text = playbackState.artist,
                            fontSize = if (isLargeWatch || isMediumWatch) 13.sp else 12.sp,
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
                        onClick = onSkipPrevious,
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

                    PlayerSpotifyPlayButton(
                        hasActiveItem = playbackState.hasActiveItem,
                        isPlaying = playbackState.isPlaying,
                        isBuffering = playbackState.isBuffering && isUiActive && !isAmbient,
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
                        onClick = onSkipNext,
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

        // Borderless, wider-spaced Spotify-curved 3-button bottom bar:
        // [Audio Output] [⋯ Queue & Controls] [Star] overlaid so it never pushes Play upward.
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = bottomPadding)
                .height(actionTouchSize),
            contentAlignment = Alignment.Center
        ) {
            val isExternalOutput = audioOutput is AudioOutput.BluetoothHeadset ||
                audioOutput.type == AudioOutput.TYPE_HEADPHONES
            val (outputIcon, outputTint, outputDesc) = when {
                audioOutput is AudioOutput.BluetoothHeadset -> Triple(
                    Icons.Rounded.BluetoothAudio,
                    if (isAmbient) ambientIconTint else WristTunesPalette.Primary,
                    "Audio output: Bluetooth"
                )
                audioOutput.type == AudioOutput.TYPE_HEADPHONES -> Triple(
                    Icons.Rounded.Headphones,
                    if (isAmbient) ambientIconTint else WristTunesPalette.Primary,
                    "Audio output: Headphones"
                )
                else -> Triple(
                    Icons.Rounded.Watch,
                    if (isAmbient) ambientDimIconTint else Color.White.copy(alpha = 0.80f),
                    "Audio output: Watch"
                )
            }
            PlayerBottomIconButton(
                showBackground = false,
                minTouchSize = actionTouchSize,
                isActive = isExternalOutput,
                onClick = onOpenOutputPicker,
                modifier = Modifier.offset(x = -curveDx, y = -curveLift)
            ) {
                Icon(
                    imageVector = outputIcon,
                    contentDescription = outputDesc,
                    tint = outputTint,
                    modifier = Modifier.size(actionIconSize)
                )
            }

            PlayerBottomIconButton(
                showBackground = false,
                minTouchSize = actionTouchSize,
                onClick = onOpenQueuePage
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreHoriz,
                    contentDescription = "Queue and controls",
                    tint = if (isAmbient) ambientDimIconTint else Color.White.copy(alpha = 0.88f),
                    modifier = Modifier.size(actionIconSize)
                )
            }

            val starTint = if (isAmbient) {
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
            val starDesc = when (currentRatingState) {
                TrackRatingState.LIKED -> "Liked, tap to dislike"
                TrackRatingState.DISLIKED -> "Disliked, tap to clear rating"
                TrackRatingState.UNRATED -> "Rate track, tap to like"
            }
            PlayerBottomIconButton(
                showBackground = false,
                minTouchSize = actionTouchSize,
                enabled = playbackState.hasActiveItem,
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onCycleRating()
                },
                modifier = Modifier.offset(x = curveDx, y = -curveLift)
            ) {
                TrackRatingIcon(
                    state = currentRatingState,
                    contentDescription = starDesc,
                    tint = starTint,
                    modifier = Modifier.size(actionIconSize)
                )
            }
        }

        // Edge-hugging Horologist rotary volume feedback arc.
        if (!isAmbient) {
            val maxVol = volumeState.max.coerceAtLeast(1)
            val minVol = volumeState.min.coerceIn(0, maxVol - 1)
            val curVol = volumeState.current.coerceIn(minVol, maxVol)
            VolumePositionIndicator(
                volumeUiState = { VolumeUiState(current = curVol, max = maxVol, min = minVol) },
                displayIndicatorEvents = audioRoutingGuard.volumeChangedEvents
            )
        }
    }
}

@Composable
internal fun UpNextQueuePage(
    queueItems: List<QueueItemUi>,
    currentQueueIndex: Int,
    downloadedKeys: Set<String>,
    isPageActive: Boolean = true,
    hasActiveOverlay: Boolean = false,
    onJumpToIndex: (Int) -> Unit,
    onRemoveIndex: ((Int) -> Unit)? = null,
    hasActiveItem: Boolean = false,
    shuffleEnabled: Boolean = false,
    repeatMode: Int = Player.REPEAT_MODE_OFF,
    isCurrentDownloaded: Boolean = false,
    sleepTimerState: SleepTimerState = SleepTimerState(),
    onToggleShuffle: (() -> Unit)? = null,
    onCycleRepeat: (() -> Unit)? = null,
    onOpenSleepTimer: (() -> Unit)? = null,
    onDownloadCurrent: (() -> Unit)? = null
) {
    // Disable per-event Wear Compose / ScrollFeedbackProvider rotary haptics on the queue list
    // so rapid touch-bezel spins never stall the main thread or vibrator IPC on Galaxy Watch.
    // Focus is managed natively by HorizontalPager's hierarchicalFocusGroup + ScalingLazyColumn's
    // requestFocusOnHierarchyActive() (no duplicate FocusRequester fighting the pager).
    val columnState = rememberResponsiveColumnState(hapticsEnabled = false)
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val showQuickControls = onToggleShuffle != null &&
        onCycleRepeat != null &&
        onOpenSleepTimer != null &&
        onDownloadCurrent != null
    val headerItemsCount = if (showQuickControls) 2 else 1
    val quickScrollEnabled = queueItems.size >= QueueScrollHelper.QUICK_SCROLL_THRESHOLD
    val latestQueueSize by rememberUpdatedState(queueItems.size)
    val latestHeaderItemsCount by rememberUpdatedState(headerItemsCount)
    val scrubFractionState = remember { mutableFloatStateOf(0f) }
    var isScrubbing by remember { mutableStateOf(false) }
    var isRecentlyScrolling by remember { mutableStateOf(false) }
    var lastHapticBucket by remember { mutableIntStateOf(-1) }
    var lastHapticTimeMs by remember { mutableLongStateOf(0L) }
    val rotaryBooster = remember { QueueRotaryBooster() }
    val rotaryState = remember { QueueRotaryExtraState() }

    val showScrollToTop by remember(queueItems.size, headerItemsCount) {
        derivedStateOf {
            QueueScrollHelper.shouldShowScrollToTop(
                queueSize = queueItems.size,
                centerItemIndex = columnState.state.centerItemIndex,
                headerItemsCount = headerItemsCount,
                isScrubbing = isScrubbing,
                isRecentlyScrolling = isRecentlyScrolling
            )
        }
    }

    LaunchedEffect(isPageActive) {
        if (!isPageActive) {
            rotaryBooster.reset()
            rotaryState.cancelAndReset()
            isScrubbing = false
            return@LaunchedEffect
        }
        if (!columnState.state.isScrollInProgress &&
            !isScrubbing &&
            queueItems.isNotEmpty() &&
            currentQueueIndex in queueItems.indices
        ) {
            val targetItem = if (showQuickControls && currentQueueIndex == 0) {
                0
            } else {
                (currentQueueIndex + headerItemsCount).coerceAtLeast(0)
            }
            columnState.state.scrollToItem(targetItem)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            rotaryBooster.reset()
            rotaryState.cancelAndReset()
        }
    }
    LaunchedEffect(columnState.state.isScrollInProgress) {
        if (columnState.state.isScrollInProgress) {
            isRecentlyScrolling = true
        } else if (isRecentlyScrolling) {
            delay(2_200L)
            isRecentlyScrolling = false
        }
    }

    val maybeFireScrubHaptic: (trackNumber: Int, nowMs: Long) -> Unit = remember(view) {
        { trackNumber, nowMs ->
            val qSize = latestQueueSize
            val bucket = (trackNumber - 1) / QueueScrollHelper.hapticBucketSize(qSize)
            if (bucket != lastHapticBucket && (nowMs - lastHapticTimeMs) >= 60L) {
                lastHapticBucket = bucket
                lastHapticTimeMs = nowMs
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
        }
    }

    // Gesture listener lives on the ancestor Box with hit-region checks so taps on row X buttons
    // and horizontal back-swipes pass straight through untouched.
    // Touch-bezel rotary events pass through (return false) to Wear Compose's native spring/fling
    // handler while a single frame-paced vsync coroutine adds a capped speed boost on sustained spins.
    // Right-edge scrubbing yields immediately to active rotary scroll and only commits on clean release.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onPreRotaryScrollEvent { event ->
                if (isPageActive && !hasActiveOverlay) {
                    if (isScrubbing) {
                        rotaryState.scrubCanceledByRotary = true
                        isScrubbing = false
                    }
                    val deltaPx = event.verticalScrollPixels
                    val extraDelta = rotaryBooster.computeExtraDelta(
                        deltaPx = deltaPx,
                        eventTimeMs = event.uptimeMillis,
                        queueSize = latestQueueSize
                    )
                    if (extraDelta != 0f) {
                        val canScroll = if (extraDelta > 0f) {
                            columnState.state.canScrollForward
                        } else {
                            columnState.state.canScrollBackward
                        }
                        if (canScroll) {
                            if (rotaryState.pendingExtraDeltaPx != 0f &&
                                (rotaryState.pendingExtraDeltaPx > 0f) != (extraDelta > 0f)
                            ) {
                                rotaryState.pendingExtraDeltaPx = 0f
                            }
                            rotaryState.pendingExtraDeltaPx = (rotaryState.pendingExtraDeltaPx + extraDelta)
                                .coerceIn(
                                    -QueueScrollHelper.MAX_FRAME_EXTRA_DELTA_PX,
                                    QueueScrollHelper.MAX_FRAME_EXTRA_DELTA_PX
                                )
                            if (rotaryState.drainJob?.isActive != true) {
                                rotaryState.drainJob = scope.launch {
                                    while (abs(rotaryState.pendingExtraDeltaPx) >= 0.5f) {
                                        withFrameNanos { }
                                        val raw = rotaryState.pendingExtraDeltaPx
                                        rotaryState.pendingExtraDeltaPx = 0f
                                        val allowScroll = if (raw > 0f) {
                                            columnState.state.canScrollForward
                                        } else {
                                            columnState.state.canScrollBackward
                                        }
                                        if (!allowScroll) break
                                        val step = raw.coerceIn(
                                            -QueueScrollHelper.MAX_FRAME_EXTRA_DELTA_PX,
                                            QueueScrollHelper.MAX_FRAME_EXTRA_DELTA_PX
                                        )
                                        if (abs(step) >= 0.5f) {
                                            columnState.state.dispatchRawDelta(step)
                                        }
                                    }
                                }
                            }
                        } else {
                            rotaryState.pendingExtraDeltaPx = 0f
                        }
                    }
                }
                false
            }
            .pointerInput(quickScrollEnabled) {
                if (!quickScrollEnabled) return@pointerInput
                val touchSlop = viewConfiguration.touchSlop
                val scrubZoneWidthPx = 24.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(
                        requireUnconsumed = false,
                        pass = PointerEventPass.Initial
                    )
                    if (columnState.state.isScrollInProgress) {
                        return@awaitEachGesture
                    }
                    if (!QueueScrollHelper.isInRightEdgeScrubZone(
                            touchX = down.position.x,
                            touchY = down.position.y,
                            containerWidthPx = size.width.toFloat(),
                            containerHeightPx = size.height.toFloat(),
                            scrubZoneWidthPx = scrubZoneWidthPx
                        )
                    ) {
                        return@awaitEachGesture
                    }
                    val pointerId = down.id
                    var totalDx = 0f
                    var totalDy = 0f
                    var claimed = false
                    rotaryState.scrubCanceledByRotary = false
                    val heightPx = size.height.toFloat().coerceAtLeast(1f)

                    fun updateScrubPreview(yPx: Float, nowMs: Long) {
                        val qSize = latestQueueSize
                        val hdrCount = latestHeaderItemsCount
                        val frac = QueueScrollHelper.scrubFractionFromY(
                            touchY = yPx,
                            containerHeightPx = heightPx
                        )
                        scrubFractionState.floatValue = frac
                        val targetItem = QueueScrollHelper.mapScrubFractionToItemIndex(
                            fraction = frac,
                            queueSize = qSize,
                            headerItemsCount = hdrCount
                        )
                        val trackNum = QueueScrollHelper.trackNumberForItemIndex(
                            itemIndex = targetItem,
                            queueSize = qSize,
                            headerItemsCount = hdrCount
                        )
                        maybeFireScrubHaptic(trackNum, nowMs)
                    }

                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (rotaryState.scrubCanceledByRotary) {
                                break
                            }
                            val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                            if (!change.pressed) {
                                if (claimed &&
                                    !rotaryState.scrubCanceledByRotary &&
                                    !columnState.state.isScrollInProgress
                                ) {
                                    updateScrubPreview(change.position.y, change.uptimeMillis)
                                    val targetItem = QueueScrollHelper.mapScrubFractionToItemIndex(
                                        fraction = scrubFractionState.floatValue,
                                        queueSize = latestQueueSize,
                                        headerItemsCount = latestHeaderItemsCount
                                    )
                                    change.consume()
                                    isScrubbing = false
                                    scope.launch { columnState.state.scrollToItem(targetItem) }
                                }
                                break
                            }
                            val delta = change.positionChange()
                            if (!claimed) {
                                totalDx += delta.x
                                totalDy += delta.y
                                if (hypot(totalDx, totalDy) > touchSlop) {
                                    if (QueueScrollHelper.shouldClaimVerticalScrub(totalDx, totalDy) &&
                                        !columnState.state.isScrollInProgress
                                    ) {
                                        claimed = true
                                        isScrubbing = true
                                        lastHapticBucket = -1
                                        updateScrubPreview(change.position.y, change.uptimeMillis)
                                        change.consume()
                                    } else {
                                        return@awaitEachGesture
                                    }
                                }
                            } else {
                                updateScrubPreview(change.position.y, change.uptimeMillis)
                                change.consume()
                            }
                        }
                    } finally {
                        if (claimed) {
                            isScrubbing = false
                        }
                    }
                }
            }
    ) {
        ScreenScaffold(
            scrollState = columnState,
            positionIndicator = if (quickScrollEnabled) {
                {}
            } else {
                {
                    androidx.wear.compose.material.PositionIndicator(scalingLazyListState = columnState.state)
                }
            }
        ) {
            ScalingLazyColumn(columnState = columnState) {
                item(key = "queue_header") {
                    ResponsiveListHeader(
                        contentPadding = ListHeaderDefaults.firstItemPadding(),
                        modifier = Modifier.clickable(
                            enabled = queueItems.isNotEmpty(),
                            role = Role.Button,
                            onClick = {
                                val target = if (showQuickControls && currentQueueIndex == 0) {
                                    0
                                } else {
                                    (currentQueueIndex + headerItemsCount).coerceIn(
                                        0,
                                        (queueItems.size + headerItemsCount - 1).coerceAtLeast(0)
                                    )
                                }
                                scope.launch { columnState.state.scrollToItem(target) }
                            }
                        )
                    ) {
                        val subtitle = if (queueItems.isNotEmpty()) {
                            "Up Next · ${FormatUtils.formatCount((currentQueueIndex + 1).coerceAtMost(queueItems.size))}/${FormatUtils.formatCount(queueItems.size)}"
                        } else {
                            "Up Next"
                        }
                        Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

            if (showQuickControls) {
                item(key = "queue_quick_controls") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val repeatActive = repeatMode != Player.REPEAT_MODE_OFF
                            PlayerBottomIconButton(
                                circleSize = 36.dp,
                                minTouchSize = 40.dp,
                                isActive = repeatActive,
                                onClick = onCycleRepeat
                            ) {
                                val (icon, tint, desc) = when (repeatMode) {
                                    Player.REPEAT_MODE_ONE ->
                                        Triple(PlayerIcons.RepeatOne, WristTunesPalette.Primary, "Repeat one")
                                    Player.REPEAT_MODE_ALL ->
                                        Triple(PlayerIcons.Repeat, WristTunesPalette.Primary, "Repeat all")
                                    else ->
                                        Triple(PlayerIcons.Repeat, WristTunesPalette.OnSurfaceMuted, "Repeat off")
                                }
                                Icon(
                                    imageVector = icon,
                                    contentDescription = desc,
                                    tint = tint,
                                    modifier = Modifier.size(19.dp)
                                )
                            }

                            PlayerBottomIconButton(
                                circleSize = 36.dp,
                                minTouchSize = 40.dp,
                                isActive = shuffleEnabled,
                                onClick = onToggleShuffle
                            ) {
                                Icon(
                                    imageVector = PlayerIcons.Shuffle,
                                    contentDescription = if (shuffleEnabled) "Shuffle on" else "Shuffle off",
                                    tint = if (shuffleEnabled) {
                                        WristTunesPalette.Primary
                                    } else {
                                        WristTunesPalette.OnSurfaceMuted
                                    },
                                    modifier = Modifier.size(19.dp)
                                )
                            }

                            PlayerBottomIconButton(
                                circleSize = 36.dp,
                                minTouchSize = 40.dp,
                                enabled = hasActiveItem,
                                isActive = isCurrentDownloaded,
                                onClick = { if (!isCurrentDownloaded) onDownloadCurrent() }
                            ) {
                                Icon(
                                    imageVector = if (isCurrentDownloaded) {
                                        Icons.Rounded.CheckCircle
                                    } else {
                                        Icons.Rounded.Download
                                    },
                                    contentDescription = if (isCurrentDownloaded) "Downloaded" else "Download track",
                                    tint = if (isCurrentDownloaded) {
                                        WristTunesPalette.Primary
                                    } else if (hasActiveItem) {
                                        WristTunesPalette.OnSurfaceMuted
                                    } else {
                                        WristTunesPalette.OnSurfaceMuted.copy(alpha = 0.4f)
                                    },
                                    modifier = Modifier.size(19.dp)
                                )
                            }

                            PlayerBottomIconButton(
                                circleSize = 36.dp,
                                minTouchSize = 40.dp,
                                isActive = sleepTimerState.isActive,
                                onClick = onOpenSleepTimer
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Bedtime,
                                    contentDescription = "Sleep timer: ${sleepTimerState.formattedBadge()}",
                                    tint = if (sleepTimerState.isActive) {
                                        WristTunesPalette.Primary
                                    } else {
                                        WristTunesPalette.OnSurfaceMuted
                                    },
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }

                        if (sleepTimerState.isActive) {
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = "Sleep: ${sleepTimerState.formattedBadge()}",
                                style = MaterialTheme.typography.caption3,
                                color = WristTunesPalette.Primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (queueItems.isEmpty()) {
                item {
                    EmptyStateItem("Queue is empty.")
                }
            } else {
                items(queueItems, key = { "${it.index}_${it.mediaId}" }) { item ->
                    val isCurrent = item.index == currentQueueIndex
                    val isOffline = item.isOffline || item.mediaId in downloadedKeys
                    QueueRow(
                        item = item,
                        isCurrent = isCurrent,
                        isOffline = isOffline,
                        onJump = { onJumpToIndex(item.index) },
                        onRemove = if (!isCurrent && onRemoveIndex != null) {
                            { onRemoveIndex(item.index) }
                        } else {
                            null
                        }
                    )
                }
            }
        }
        }

        if (quickScrollEnabled) {
            QueueFastScrollbarOverlay(
                listState = columnState.state,
                queueItems = queueItems,
                headerItemsCount = headerItemsCount,
                isScrubbing = isScrubbing,
                scrubFractionState = scrubFractionState
            )
        }

        // Compact Scroll-to-Top button shown briefly while scrolling down in long queues.
        // Positioned below TimeText so it never collides with the right-edge scrollbar or row X buttons.
        AnimatedVisibility(
            visible = showScrollToTop,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 26.dp)
        ) {
            Row(
                modifier = Modifier
                    .heightIn(min = 34.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.88f))
                    .border(1.dp, WristTunesPalette.Primary.copy(alpha = 0.78f), RoundedCornerShape(50))
                    .clickable(role = Role.Button) {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        isRecentlyScrolling = false
                        scope.launch { columnState.state.scrollToItem(0) }
                    }
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowUp,
                    contentDescription = "Scroll to top",
                    tint = WristTunesPalette.Primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Top",
                    style = MaterialTheme.typography.caption2,
                    fontWeight = FontWeight.Bold,
                    color = WristTunesPalette.Primary,
                    maxLines = 1
                )
            }
        }
    }
}

private class QueueRotaryExtraState {
    var pendingExtraDeltaPx: Float = 0f
    var drainJob: Job? = null
    var scrubCanceledByRotary: Boolean = false

    fun cancelAndReset() {
        pendingExtraDeltaPx = 0f
        scrubCanceledByRotary = false
        drainJob?.cancel()
        drainJob = null
    }
}

private val QueueRowShape = RoundedCornerShape(50)
private val QueueThumbClipShape = RoundedCornerShape(8.dp)

@Composable
private fun QueueRow(
    item: QueueItemUi,
    isCurrent: Boolean,
    isOffline: Boolean,
    onJump: () -> Unit,
    onRemove: (() -> Unit)?
) {
    val rowBg = if (isCurrent) {
        WristTunesPalette.Primary.copy(alpha = 0.20f)
    } else {
        WristTunesPalette.Surface
    }
    val borderMod = if (isCurrent) {
        Modifier.border(
            width = 1.dp,
            color = WristTunesPalette.Primary.copy(alpha = 0.65f),
            shape = QueueRowShape
        )
    } else {
        Modifier
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .clip(QueueRowShape)
            .background(rowBg)
            .then(borderMod)
            .clickable(role = Role.Button, onClick = onJump)
            .padding(start = 10.dp, end = if (onRemove != null) 4.dp else 10.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isCurrent) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(QueueThumbClipShape)
                    .background(WristTunesPalette.Primary.copy(alpha = 0.25f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = "Now playing",
                    tint = WristTunesPalette.Primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        } else {
            ArtworkThumb(
                model = item.artworkModel,
                contentDescription = null,
                size = 30.dp
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.button,
                color = if (isCurrent) {
                    WristTunesPalette.Primary
                } else {
                    WristTunesPalette.OnSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isOffline) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Offline",
                        tint = WristTunesPalette.Primary,
                        modifier = Modifier.size(11.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                }
                val sub = buildString {
                    if (item.artist.isNotBlank()) append(item.artist)
                    if (item.durationMs > 0L) {
                        if (isNotEmpty()) append(" · ")
                        append(FormatUtils.formatDuration(item.durationMs))
                    }
                }
                Text(
                    text = sub.ifBlank { if (isOffline) "Offline" else "Queued" },
                    style = MaterialTheme.typography.caption2,
                    color = WristTunesPalette.OnSurfaceMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (onRemove != null) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onRemove),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.08f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Remove ${item.title} from queue",
                        tint = WristTunesPalette.OnSurfaceMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueFastScrollbarOverlay(
    listState: ScalingLazyListState,
    queueItems: List<QueueItemUi>,
    headerItemsCount: Int,
    isScrubbing: Boolean,
    scrubFractionState: FloatState
) {
    val primaryColor = WristTunesPalette.Primary
    val thumbColor = if (isScrubbing) primaryColor else Color.White.copy(alpha = 0.78f)
    val trackColor = if (isScrubbing) Color.White.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.14f)
    val trackStrokeDp = if (isScrubbing) 4.5.dp else 2.75.dp
    val thumbExtraDp = if (isScrubbing) 1.dp else 0.5.dp

    // Draw-phase-only state reads ensure scrolling or dragging never recomposes ScalingLazyColumn.
    Box(modifier = Modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val queueSize = queueItems.size
            val activeFraction = if (isScrubbing) {
                scrubFractionState.floatValue
            } else {
                QueueScrollHelper.mapItemIndexToFraction(
                    firstVisibleIndex = listState.centerItemIndex.coerceAtLeast(0),
                    queueSize = queueSize,
                    headerItemsCount = headerItemsCount
                )
            }
            val visibleCount = listState.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
            val thumbSweepDeg = QueueScrollHelper.computeThumbSweepDeg(
                visibleCount = visibleCount,
                totalListItems = queueSize + headerItemsCount
            )
            val trackStroke = trackStrokeDp.toPx()
            val edgeInset = 7.dp.toPx()
            val diameter = (minOf(size.width, size.height) - edgeInset * 2f).coerceAtLeast(1f)
            val topLeft = Offset(
                x = (size.width - diameter) / 2f,
                y = (size.height - diameter) / 2f
            )
            val arcSize = androidx.compose.ui.geometry.Size(diameter, diameter)

            drawArc(
                color = trackColor,
                startAngle = QueueScrollHelper.ARC_START_DEG,
                sweepAngle = QueueScrollHelper.MAX_ARC_SWEEP_DEG,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = trackStroke, cap = StrokeCap.Round)
            )

            val movableSweep = (QueueScrollHelper.MAX_ARC_SWEEP_DEG - thumbSweepDeg).coerceAtLeast(0f)
            val thumbStart = QueueScrollHelper.ARC_START_DEG + activeFraction * movableSweep
            drawArc(
                color = thumbColor,
                startAngle = thumbStart,
                sweepAngle = thumbSweepDeg,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = trackStroke + thumbExtraDp.toPx(), cap = StrokeCap.Round)
            )
        }

        AnimatedVisibility(
            visible = isScrubbing,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 26.dp)
        ) {
            val previewTrackNumber by remember(queueItems.size, headerItemsCount) {
                derivedStateOf {
                    val idx = QueueScrollHelper.mapScrubFractionToItemIndex(
                        fraction = scrubFractionState.floatValue,
                        queueSize = queueItems.size,
                        headerItemsCount = headerItemsCount
                    )
                    QueueScrollHelper.trackNumberForItemIndex(idx, queueItems.size, headerItemsCount)
                }
            }
            val previewTitle = queueItems.getOrNull(previewTrackNumber - 1)?.title.orEmpty()
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black.copy(alpha = 0.90f))
                    .border(1.dp, primaryColor.copy(alpha = 0.80f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "${FormatUtils.formatCount(previewTrackNumber)} / ${FormatUtils.formatCount(queueItems.size)}",
                    style = MaterialTheme.typography.caption1,
                    fontWeight = FontWeight.Bold,
                    color = primaryColor,
                    maxLines = 1
                )
                if (previewTitle.isNotBlank()) {
                    Text(
                        text = previewTitle,
                        style = MaterialTheme.typography.caption3,
                        color = Color.White.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun PlayerBackdrop(
    artworkModel: Any?,
    backgroundMode: PlayerBackgroundMode,
    isAuthReady: Boolean,
    dimForOverlay: Boolean = false
) {
    if (backgroundMode == PlayerBackgroundMode.PURE_BLACK) {
        return
    }
    val context = LocalContext.current
    Box(modifier = Modifier.fillMaxSize()) {
        if (artworkModel != null && isAuthReady) {
            val backdropRequest = remember(context, artworkModel, backgroundMode, isAuthReady) {
                when (backgroundMode) {
                    PlayerBackgroundMode.SUBTLE_ART -> ImageRequest.Builder(context)
                        .data(artworkModel)
                        .size(AmbientGlowProcessor.TARGET_SIZE_PX)
                        .allowHardware(false)
                        .transformations(
                            AmbientGlowTransformation(targetSizePx = AmbientGlowProcessor.TARGET_SIZE_PX)
                        )
                        .build()

                    PlayerBackgroundMode.FOCUSED_ART -> ImageRequest.Builder(context)
                        .data(artworkModel)
                        .size(MediaUrlBuilder.BACKDROP_ARTWORK_SIZE_PX)
                        .allowHardware(true)
                        .build()

                    PlayerBackgroundMode.PURE_BLACK -> null
                }
            }
            if (backdropRequest != null) {
                AsyncImage(
                    model = backdropRequest,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        // Zero-allocation cached gradient scrims tuned to YTM Wear OS (Ambient Glow) and
        // Spotify Wear OS (Album Art) so artwork colors & details stand out while text stays crisp.
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val radius = (minOf(size.width, size.height) / 2f).coerceAtLeast(1f)
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val (verticalBrush, radialBrush, overlayDimAlpha) = when (backgroundMode) {
                        PlayerBackgroundMode.SUBTLE_ART -> Triple(
                            Brush.verticalGradient(
                                0.00f to Color.Black.copy(alpha = 0.24f),
                                0.28f to Color.Black.copy(alpha = 0.10f),
                                0.56f to Color.Black.copy(alpha = 0.28f),
                                0.78f to Color.Black.copy(alpha = 0.78f),
                                0.94f to Color.Black.copy(alpha = 0.96f),
                                1.00f to Color.Black
                            ),
                            Brush.radialGradient(
                                0.00f to Color.Transparent,
                                0.58f to Color.Transparent,
                                0.84f to Color.Black.copy(alpha = 0.45f),
                                0.99f to Color.Black,
                                center = center,
                                radius = radius
                            ),
                            if (dimForOverlay) 0.48f else 0f
                        )

                        PlayerBackgroundMode.FOCUSED_ART -> Triple(
                            Brush.verticalGradient(
                                0.00f to Color.Black.copy(alpha = 0.60f),
                                0.24f to Color.Black.copy(alpha = 0.30f),
                                0.50f to Color.Black.copy(alpha = 0.28f),
                                0.76f to Color.Black.copy(alpha = 0.62f),
                                0.94f to Color.Black.copy(alpha = 0.95f),
                                1.00f to Color.Black
                            ),
                            Brush.radialGradient(
                                0.00f to Color.Transparent,
                                0.48f to Color.Transparent,
                                0.76f to Color.Black.copy(alpha = 0.52f),
                                0.96f to Color.Black.copy(alpha = 0.94f),
                                1.00f to Color.Black,
                                center = center,
                                radius = radius
                            ),
                            if (dimForOverlay) 0.62f else 0f
                        )

                        PlayerBackgroundMode.PURE_BLACK -> Triple(null, null, 0f)
                    }
                    onDrawBehind {
                        verticalBrush?.let { drawRect(it) }
                        radialBrush?.let { drawRect(it) }
                        if (overlayDimAlpha > 0f) {
                            drawRect(Color.Black.copy(alpha = overlayDimAlpha))
                        }
                    }
                }
        )
    }
}

/**
 * Pure, JVM-testable low-cost pixel processor for the YouTube Music-inspired **Ambient Glow**
 * Wear OS backdrop: boosts color saturation and soft-caps overly bright covers so white
 * controls stay legible, then runs a fast separable sliding-window box blur on a tiny
 * 64x64 buffer (~16 KB RAM, <2 ms once per track change, zero per-frame GPU blur shaders).
 */
internal object AmbientGlowProcessor {
    const val TARGET_SIZE_PX = 64
    const val DEFAULT_RADIUS = 4
    const val DEFAULT_PASSES = 3
    const val DEFAULT_SATURATION = 1.42f
    const val TARGET_MAX_AVG_LUMA = 104f
    const val MIN_BRIGHTNESS_SCALE = 0.40f

    fun processInPlace(
        pixels: IntArray,
        width: Int,
        height: Int,
        radius: Int = DEFAULT_RADIUS,
        passes: Int = DEFAULT_PASSES,
        saturation: Float = DEFAULT_SATURATION,
        maxAvgLuma: Float = TARGET_MAX_AVG_LUMA
    ) {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return
        val count = width * height

        // Pass 1: measure mean perceived luminance (Rec. 709) to compute soft brightness cap.
        var lumaSum = 0.0
        for (i in 0 until count) {
            val c = pixels[i]
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            lumaSum += 0.2126 * r + 0.7152 * g + 0.0722 * b
        }
        val avgLuma = (lumaSum / count.toDouble()).toFloat()
        val brightnessScale = if (avgLuma > maxAvgLuma && avgLuma > 0f) {
            (maxAvgLuma / avgLuma).coerceIn(MIN_BRIGHTNESS_SCALE, 1f)
        } else {
            1f
        }

        // Pass 2: boost saturation around pixel luminance and apply luminance-aware dimming
        // so bright/pastel covers keep crisp white-text contrast without muting dark neon art.
        for (i in 0 until count) {
            val c = pixels[i]
            val r = ((c ushr 16) and 0xFF).toFloat()
            val g = ((c ushr 8) and 0xFF).toFloat()
            val b = (c and 0xFF).toFloat()
            val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
            val nr = ((luma + (r - luma) * saturation) * brightnessScale).toInt().coerceIn(0, 255)
            val ng = ((luma + (g - luma) * saturation) * brightnessScale).toInt().coerceIn(0, 255)
            val nb = ((luma + (b - luma) * saturation) * brightnessScale).toInt().coerceIn(0, 255)
            pixels[i] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
        }

        if (width <= 1 || height <= 1 || radius <= 0 || passes <= 0) return

        // Pass 3: separable sliding-window box blur (3 passes approximates smooth Gaussian).
        val scratch = IntArray(count)
        val window = radius * 2 + 1

        repeat(passes) {
            for (y in 0 until height) {
                val rowOffset = y * width
                var rSum = 0
                var gSum = 0
                var bSum = 0
                for (k in -radius..radius) {
                    val c = pixels[rowOffset + k.coerceIn(0, width - 1)]
                    rSum += (c ushr 16) and 0xFF
                    gSum += (c ushr 8) and 0xFF
                    bSum += c and 0xFF
                }
                for (x in 0 until width) {
                    scratch[rowOffset + x] = (0xFF shl 24) or
                        ((rSum / window) shl 16) or
                        ((gSum / window) shl 8) or
                        (bSum / window)
                    val rem = pixels[rowOffset + (x - radius).coerceIn(0, width - 1)]
                    val add = pixels[rowOffset + (x + radius + 1).coerceIn(0, width - 1)]
                    rSum += ((add ushr 16) and 0xFF) - ((rem ushr 16) and 0xFF)
                    gSum += ((add ushr 8) and 0xFF) - ((rem ushr 8) and 0xFF)
                    bSum += (add and 0xFF) - (rem and 0xFF)
                }
            }
            for (x in 0 until width) {
                var rSum = 0
                var gSum = 0
                var bSum = 0
                for (k in -radius..radius) {
                    val c = scratch[k.coerceIn(0, height - 1) * width + x]
                    rSum += (c ushr 16) and 0xFF
                    gSum += (c ushr 8) and 0xFF
                    bSum += c and 0xFF
                }
                for (y in 0 until height) {
                    pixels[y * width + x] = (0xFF shl 24) or
                        ((rSum / window) shl 16) or
                        ((gSum / window) shl 8) or
                        (bSum / window)
                    val rem = scratch[(y - radius).coerceIn(0, height - 1) * width + x]
                    val add = scratch[(y + radius + 1).coerceIn(0, height - 1) * width + x]
                    rSum += ((add ushr 16) and 0xFF) - ((rem ushr 16) and 0xFF)
                    gSum += ((add ushr 8) and 0xFF) - ((rem ushr 8) and 0xFF)
                    bSum += (add and 0xFF) - (rem and 0xFF)
                }
            }
        }
    }
}

internal data class AmbientGlowTransformation(
    private val targetSizePx: Int = AmbientGlowProcessor.TARGET_SIZE_PX,
    private val radius: Int = AmbientGlowProcessor.DEFAULT_RADIUS,
    private val passes: Int = AmbientGlowProcessor.DEFAULT_PASSES,
    private val saturation: Float = AmbientGlowProcessor.DEFAULT_SATURATION
) : Transformation() {
    override val cacheKey: String =
        "wt_ambient_glow_${targetSizePx}_r${radius}_p${passes}_s${(saturation * 100).toInt()}"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val src = if (input.config == Bitmap.Config.ARGB_8888) {
            input
        } else {
            input.copy(Bitmap.Config.ARGB_8888, false)
        }
        val maxDim = maxOf(src.width, src.height)
        val scaled = if (maxDim > targetSizePx && maxDim > 0) {
            val scale = targetSizePx.toFloat() / maxDim.toFloat()
            val w = (src.width * scale).toInt().coerceAtLeast(1)
            val h = (src.height * scale).toInt().coerceAtLeast(1)
            src.scale(w, h, filter = true)
        } else {
            src
        }
        val w = scaled.width
        val h = scaled.height
        val pixels = IntArray(w * h)
        scaled.getPixels(pixels, 0, w, 0, 0, w, h)
        AmbientGlowProcessor.processInPlace(
            pixels = pixels,
            width = w,
            height = h,
            radius = radius,
            passes = passes,
            saturation = saturation
        )
        val out = createBitmap(w, h)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }
}

@Composable
private fun SmoothMarqueeText(
    text: String,
    fontSize: TextUnit,
    color: Color,
    animate: Boolean,
    modifier: Modifier = Modifier,
    isAmbient: Boolean = false,
    lineHeight: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight = FontWeight.Normal,
    textShadow: Shadow? = null,
    initialDelayMillis: Long = 1_500L,
    velocityDpPerSec: Dp = 32.dp,
    gapDp: Dp = 40.dp,
    edgeFadeDp: Dp = 10.dp
) {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val textMeasurer = rememberTextMeasurer()
    val textStyle = remember(color, fontSize, lineHeight, fontWeight, textShadow) {
        TextStyle(
            color = color,
            fontSize = fontSize,
            lineHeight = lineHeight,
            fontWeight = fontWeight,
            shadow = textShadow
        )
    }
    val layoutResult = remember(text, textStyle, density, layoutDirection) {
        textMeasurer.measure(
            text = AnnotatedString(text),
            style = textStyle,
            maxLines = 1,
            softWrap = false,
            constraints = Constraints()
        )
    }

    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        val maxWidthPx = constraints.maxWidth
        val textWidthPx = layoutResult.size.width
        if (isAmbient || text.isEmpty() || maxWidthPx <= 0 || textWidthPx <= maxWidthPx) {
            Text(
                text = text,
                style = textStyle,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            return@BoxWithConstraints
        }

        val shadowPadPx = if (textShadow != null) {
            ceil(textShadow.blurRadius).toInt().coerceIn(2, 12)
        } else {
            0
        }
        val renderWidthPx = (textWidthPx + 4 + shadowPadPx * 2).coerceIn(1, MAX_MARQUEE_BITMAP_WIDTH_PX)
        val renderHeightPx = (ceil(layoutResult.size.height.toFloat()).toInt() + 2 + shadowPadPx * 2).coerceAtLeast(1)
        val gapPx = with(density) { gapDp.toPx() }
        val velocityPxPerSec = with(density) { velocityDpPerSec.toPx() }
        val edgeFadePx = with(density) { edgeFadeDp.toPx() }
        val cycleDistancePx = renderWidthPx.toFloat() + gapPx

        // Rasterize once into a bitmap so slow horizontal scrolling never triggers per-glyph
        // subpixel snapping/hinting jitter across frames.
        val cachedBitmap = remember(text, textStyle, density, layoutDirection, renderWidthPx, renderHeightPx, shadowPadPx) {
            val imageBitmap = ImageBitmap(renderWidthPx, renderHeightPx)
            val canvas = androidx.compose.ui.graphics.Canvas(imageBitmap)
            val drawScope = CanvasDrawScope()
            drawScope.draw(
                density = density,
                layoutDirection = layoutDirection,
                canvas = canvas,
                size = androidx.compose.ui.geometry.Size(
                    width = renderWidthPx.toFloat(),
                    height = renderHeightPx.toFloat()
                )
            ) {
                drawText(
                    textLayoutResult = layoutResult,
                    topLeft = Offset(shadowPadPx.toFloat(), shadowPadPx.toFloat())
                )
            }
            imageBitmap.asAndroidBitmap()
        }
        val bitmapPaint = remember {
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        }
        val scrollOffsetPx = remember(text, maxWidthPx, textWidthPx, animate) {
            mutableFloatStateOf(0f)
        }

        LaunchedEffect(text, maxWidthPx, textWidthPx, animate, velocityPxPerSec, cycleDistancePx) {
            scrollOffsetPx.floatValue = 0f
            if (!animate || velocityPxPerSec <= 0f) return@LaunchedEffect
            while (true) {
                delay(initialDelayMillis)
                var lastFrameNanos = 0L
                var offset = 0f
                while (offset < cycleDistancePx) {
                    withFrameNanos { frameNanos ->
                        if (lastFrameNanos != 0L) {
                            val dtSec = ((frameNanos - lastFrameNanos) / 1_000_000_000f)
                                .coerceIn(0f, 0.05f)
                            offset += dtSec * velocityPxPerSec
                            scrollOffsetPx.floatValue = offset.coerceAtMost(cycleDistancePx)
                        }
                        lastFrameNanos = frameNanos
                    }
                }
                scrollOffsetPx.floatValue = 0f
            }
        }

        val heightDp = with(density) { renderHeightPx.toDp() }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(heightDp)
                .clipToBounds()
                .semantics { this.text = AnnotatedString(text) }
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    val width = size.width
                    if (width > edgeFadePx * 2f && edgeFadePx > 0f) {
                        val fadeFraction = (edgeFadePx / width).coerceIn(0.01f, 0.25f)
                        val leftAlpha = 1f - (scrollOffsetPx.floatValue / edgeFadePx).coerceIn(0f, 1f)
                        drawRect(
                            brush = Brush.horizontalGradient(
                                0f to Color.Black.copy(alpha = leftAlpha),
                                fadeFraction to Color.Black,
                                (1f - fadeFraction) to Color.Black,
                                1f to Color.Transparent
                            ),
                            blendMode = BlendMode.DstIn
                        )
                    }
                }
        ) {
            val x = -scrollOffsetPx.floatValue
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                native.drawBitmap(cachedBitmap, x, 0f, bitmapPaint)
                val secondX = x + cycleDistancePx
                if (secondX < size.width) {
                    native.drawBitmap(cachedBitmap, secondX, 0f, bitmapPaint)
                }
            }
        }
    }
}

private const val MAX_MARQUEE_BITMAP_WIDTH_PX = 4096

@Composable
private fun PlayerSpotifyPlayButton(
    hasActiveItem: Boolean,
    isPlaying: Boolean,
    isBuffering: Boolean,
    positionState: StateFlow<PlaybackPositionState>,
    containerSize: Dp,
    ringOuterDiameter: Dp,
    playIconSize: Dp,
    arcStrokeWidth: Dp,
    dotDiameter: Dp,
    showCenterScrim: Boolean = false,
    isAmbient: Boolean = false,
    isLowBitAmbient: Boolean = false,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekPreviewChanged: (Pair<Long, Long>?) -> Unit
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val positionStateHolder = positionState.collectAsStateWithLifecycle()
    val primaryColor = WristTunesPalette.Primary
    val trackColor = Color.White.copy(alpha = 0.24f)
    val dotOutlineColor = Color.Black.copy(alpha = 0.28f)
    val iconTint = if (isAmbient) {
        if (isLowBitAmbient) Color.White else Color(0xFFBFC7D1)
    } else {
        Color.White
    }

    var isSeeking by remember { mutableStateOf(false) }
    val dragFractionState = remember { mutableFloatStateOf(0f) }

    val latestOnSeekTo by rememberUpdatedState(onSeekTo)
    val latestOnSeekPreviewChanged by rememberUpdatedState(onSeekPreviewChanged)

    LaunchedEffect(isAmbient) {
        if (isAmbient && isSeeking) {
            isSeeking = false
            latestOnSeekPreviewChanged(null)
        }
    }

    val containerSizePx = with(density) { containerSize.toPx() }
    val ringOuterDiameterPx = with(density) { ringOuterDiameter.toPx() }
    val arcStrokeWidthPx = with(density) { arcStrokeWidth.toPx() }
    val dotHitRadiusPx = with(density) { 22.dp.toPx() }

    Box(
        modifier = Modifier
            .size(containerSize)
            .pointerInput(hasActiveItem, isAmbient, positionStateHolder, containerSizePx, ringOuterDiameterPx, arcStrokeWidthPx) {
                if (!hasActiveItem || isAmbient) return@pointerInput
                val touchSlop = viewConfiguration.touchSlop
                val claimSlop = touchSlop * 0.45f
                val cx = containerSizePx / 2f
                val cy = containerSizePx / 2f
                val ringRadiusPx = ((ringOuterDiameterPx - arcStrokeWidthPx) / 2f).coerceAtLeast(1f)
                val deadCenterRadiusPx = ringRadiusPx * 0.30f

                awaitEachGesture {
                    val down = awaitFirstDown(
                        requireUnconsumed = false,
                        pass = PointerEventPass.Initial
                    )
                    val initialPosition = positionStateHolder.value
                    if (initialPosition.durationMs <= 0L) return@awaitEachGesture

                    val initialFraction = initialPosition.progress
                    val initialAngle = PlayerSeekDialHelper.dotAngleRad(initialFraction)
                    val dotX = cx + (ringRadiusPx * cos(initialAngle)).toFloat()
                    val dotY = cy + (ringRadiusPx * sin(initialAngle)).toFloat()
                    if (!PlayerSeekDialHelper.isWithinHitRadius(
                            touchX = down.position.x,
                            touchY = down.position.y,
                            dotX = dotX,
                            dotY = dotY,
                            hitRadiusPx = dotHitRadiusPx
                        )
                    ) {
                        return@awaitEachGesture
                    }

                    val pointerId = down.id
                    var totalDx = 0f
                    var totalDy = 0f
                    var claimed = false
                    var lastHapticBucket = -1
                    var lastHapticTimeMs = 0L

                    fun updateSeekFromPointer(x: Float, y: Float, nowMs: Long) {
                        val currentDurationMs = positionStateHolder.value.durationMs
                        val nextFrac = PlayerSeekDialHelper.fractionFromTouch(
                            dx = x - cx,
                            dy = y - cy,
                            minRadiusPx = deadCenterRadiusPx,
                            previousFraction = dragFractionState.floatValue
                        ) ?: return
                        dragFractionState.floatValue = nextFrac
                        val previewMs = PlayerSeekDialHelper.positionMsFromFraction(nextFrac, currentDurationMs)
                        latestOnSeekPreviewChanged(previewMs to currentDurationMs)
                        val bucket = PlayerSeekDialHelper.hapticBucket(nextFrac)
                        if (bucket != lastHapticBucket && (nowMs - lastHapticTimeMs) >= 60L) {
                            lastHapticBucket = bucket
                            lastHapticTimeMs = nowMs
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        }
                    }

                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                            if (!change.pressed) {
                                if (claimed) {
                                    updateSeekFromPointer(change.position.x, change.position.y, change.uptimeMillis)
                                    val targetMs = PlayerSeekDialHelper.positionMsFromFraction(
                                        fraction = dragFractionState.floatValue,
                                        durationMs = positionStateHolder.value.durationMs
                                    )
                                    change.consume()
                                    isSeeking = false
                                    latestOnSeekPreviewChanged(null)
                                    latestOnSeekTo(targetMs)
                                }
                                break
                            }
                            val delta = change.positionChange()
                            if (!claimed) {
                                totalDx += delta.x
                                totalDy += delta.y
                                if (hypot(totalDx, totalDy) > claimSlop) {
                                    claimed = true
                                    isSeeking = true
                                    dragFractionState.floatValue = initialFraction
                                    lastHapticBucket = PlayerSeekDialHelper.hapticBucket(initialFraction)
                                    lastHapticTimeMs = change.uptimeMillis
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    updateSeekFromPointer(change.position.x, change.position.y, change.uptimeMillis)
                                    change.consume()
                                }
                            } else {
                                updateSeekFromPointer(change.position.x, change.position.y, change.uptimeMillis)
                                change.consume()
                            }
                        }
                    } finally {
                        if (claimed) {
                            isSeeking = false
                            latestOnSeekPreviewChanged(null)
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        // Transparent circular play/pause target with crisp icon (Spotify-style).
        // Optional subtle dark disc inside the ring ensures crisp white icon contrast over bright covers.
        Box(
            modifier = Modifier
                .size(ringOuterDiameter)
                .clip(CircleShape)
                .then(
                    if (showCenterScrim) {
                        Modifier.background(Color.Black.copy(alpha = 0.28f))
                    } else {
                        Modifier
                    }
                )
                .clickable(role = Role.Button, onClick = onTogglePlayPause),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                tint = iconTint,
                modifier = Modifier.size(playIconSize)
            )
        }

        // Leaf Canvas composable isolates progress-tick reads strictly to the draw phase.
        PlayerProgressRingCanvas(
            hasActiveItem = hasActiveItem,
            isBuffering = isBuffering,
            isSeeking = isSeeking,
            isAmbient = isAmbient,
            isLowBitAmbient = isLowBitAmbient,
            positionStateHolder = positionStateHolder,
            dragFractionState = dragFractionState,
            ringOuterDiameter = ringOuterDiameter,
            arcStrokeWidth = arcStrokeWidth,
            dotDiameter = dotDiameter,
            primaryColor = primaryColor,
            trackColor = trackColor,
            dotOutlineColor = dotOutlineColor
        )

        if (!isAmbient && isBuffering && !isSeeking) {
            CircularProgressIndicator(
                indicatorColor = primaryColor,
                trackColor = Color.Transparent,
                strokeWidth = arcStrokeWidth,
                modifier = Modifier.size(ringOuterDiameter)
            )
        }
    }
}

@Composable
private fun PlayerProgressRingCanvas(
    hasActiveItem: Boolean,
    isBuffering: Boolean,
    isSeeking: Boolean,
    isAmbient: Boolean,
    isLowBitAmbient: Boolean,
    positionStateHolder: State<PlaybackPositionState>,
    dragFractionState: FloatState,
    ringOuterDiameter: Dp,
    arcStrokeWidth: Dp,
    dotDiameter: Dp,
    primaryColor: Color,
    trackColor: Color,
    dotOutlineColor: Color
) {
    val ambientRingColor = Color(0xFF5A6370)
    val lowBitRingPaint = remember {
        Paint().apply {
            isAntiAlias = false
            style = Paint.Style.STROKE
            color = android.graphics.Color.WHITE
        }
    }

    Canvas(modifier = Modifier.fillMaxSize()) {
        val strokeWidth = arcStrokeWidth.toPx()
        val ringDiameter = (ringOuterDiameter.toPx() - strokeWidth).coerceAtLeast(1f)
        val ringRadius = ringDiameter / 2f
        val cx = size.width / 2f
        val cy = size.height / 2f
        val topLeft = Offset(x = cx - ringRadius, y = cy - ringRadius)
        val arcSize = androidx.compose.ui.geometry.Size(ringDiameter, ringDiameter)

        if (isAmbient) {
            val ambientStrokeWidth = 2.dp.toPx()
            if (isLowBitAmbient) {
                lowBitRingPaint.strokeWidth = ambientStrokeWidth
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawCircle(cx, cy, ringRadius, lowBitRingPaint)
                }
            } else {
                drawArc(
                    color = ambientRingColor,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = ambientStrokeWidth)
                )
            }
            return@Canvas
        }

        // Full translucent background track ring.
        drawArc(
            color = trackColor,
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth)
        )

        if (isBuffering && !isSeeking) return@Canvas

        val displayProgress = if (isSeeking) dragFractionState.floatValue else positionStateHolder.value.progress
        if (displayProgress > 0f) {
            val sweep = (360f * displayProgress).coerceIn(0f, 360f)
            drawArc(
                color = primaryColor,
                startAngle = -90f,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
        }

        if (hasActiveItem) {
            val angleRad = PlayerSeekDialHelper.dotAngleRad(displayProgress)
            val dotCenter = Offset(
                x = cx + (ringRadius * cos(angleRad)).toFloat(),
                y = cy + (ringRadius * sin(angleRad)).toFloat()
            )
            val baseDotRadius = dotDiameter.toPx() / 2f
            val activeDotRadius = if (isSeeking) baseDotRadius * 1.22f else baseDotRadius
            if (isSeeking) {
                drawCircle(
                    color = primaryColor.copy(alpha = 0.34f),
                    radius = baseDotRadius * 1.85f,
                    center = dotCenter
                )
            }
            drawCircle(
                color = dotOutlineColor,
                radius = activeDotRadius + 0.75.dp.toPx(),
                center = dotCenter
            )
            drawCircle(
                color = Color.White,
                radius = activeDotRadius,
                center = dotCenter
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
private fun PlayerBottomIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    circleSize: androidx.compose.ui.unit.Dp = 38.dp,
    minTouchSize: androidx.compose.ui.unit.Dp = 44.dp,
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
