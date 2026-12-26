package io.github.wristtunes.ui.screens

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.Player
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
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
import io.github.wristtunes.data.model.PlayerBackgroundMode
import io.github.wristtunes.playback.AudioRoutingGuard
import io.github.wristtunes.playback.PlaybackPositionState
import io.github.wristtunes.playback.PlaybackUiState
import io.github.wristtunes.playback.QueueItemUi
import io.github.wristtunes.ui.theme.WristTunesPalette
import io.github.wristtunes.ui.util.FormatUtils
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

@Composable
fun PlayerWatchScreen(
    playbackState: PlaybackUiState,
    positionState: StateFlow<PlaybackPositionState>,
    queueItems: List<QueueItemUi>,
    currentQueueIndex: Int,
    downloadedKeys: Set<String>,
    isCurrentDownloaded: Boolean,
    audioRoutingGuard: AudioRoutingGuard,
    backgroundMode: PlayerBackgroundMode = PlayerBackgroundMode.DEFAULT,
    isAuthReady: Boolean = true,
    hasActiveOverlay: Boolean = false,
    onNowPlayingVisibleChanged: (Boolean) -> Unit = {},
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onDownloadCurrent: () -> Unit,
    onOpenOutputPicker: () -> Unit,
    onJumpToQueueIndex: (Int) -> Unit,
    onRemoveQueueIndex: ((Int) -> Unit)? = null,
    onToggleFavorite: () -> Unit = {},
    onOpenTrackActions: () -> Unit = {}
) {
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val scope = rememberCoroutineScope()
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val isUiActive = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)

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
                    isCurrentDownloaded = isCurrentDownloaded,
                    isPageActive = isUiActive && pagerState.currentPage == 0,
                    isUiActive = isUiActive,
                    isAuthReady = isAuthReady,
                    hasActiveOverlay = hasActiveOverlay,
                    backgroundMode = backgroundMode,
                    audioRoutingGuard = audioRoutingGuard,
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipPrevious = onSkipPrevious,
                    onSkipNext = onSkipNext,
                    onToggleShuffle = onToggleShuffle,
                    onCycleRepeat = onCycleRepeat,
                    onDownloadCurrent = onDownloadCurrent,
                    onOpenOutputPicker = onOpenOutputPicker,
                    onToggleFavorite = onToggleFavorite,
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
                    onRemoveIndex = onRemoveQueueIndex
                )
            }
        }

        // Unobtrusive 2-dot page indicator below the bottom control row (Now Playing | Up Next).
        HorizontalPageIndicator(
            pageIndicatorState = pageIndicatorState,
            selectedColor = WristTunesPalette.Primary,
            unselectedColor = Color.White.copy(alpha = 0.28f),
            indicatorSize = 4.dp,
            spacing = 4.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 3.dp)
        )
    }
}

@Composable
private fun NowPlayingPage(
    playbackState: PlaybackUiState,
    positionState: StateFlow<PlaybackPositionState>,
    isCurrentDownloaded: Boolean,
    isPageActive: Boolean,
    isUiActive: Boolean,
    isAuthReady: Boolean,
    hasActiveOverlay: Boolean,
    backgroundMode: PlayerBackgroundMode,
    audioRoutingGuard: AudioRoutingGuard,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onDownloadCurrent: () -> Unit,
    onOpenOutputPicker: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenTrackActions: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    val view = LocalView.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val volumeState by audioRoutingGuard.volumeState.collectAsStateWithLifecycle()
    val audioOutput by audioRoutingGuard.audioOutput.collectAsStateWithLifecycle()
    var rotaryAccumulator by remember { mutableFloatStateOf(0f) }

    val isLargeWatch = screenWidthDp >= 210
    val ringSize = if (isLargeWatch) 58.dp else 54.dp
    val playButtonSize = if (isLargeWatch) 48.dp else 44.dp
    val playIconSize = if (isLargeWatch) 26.dp else 24.dp
    val skipButtonSize = if (isLargeWatch) 48.dp else 44.dp
    val skipIconSize = if (isLargeWatch) 26.dp else 24.dp
    val sideGap = if (isLargeWatch) 8.dp else 6.dp
    val actionCircleSize = if (isLargeWatch) 36.dp else 34.dp
    val actionIconSize = if (isLargeWatch) 20.dp else 18.dp
    val actionGap = if (isLargeWatch) 8.dp else 4.dp
    val animateMarquee = isPageActive && playbackState.isPlaying

    LaunchedEffect(isPageActive, hasActiveOverlay) {
        if (isPageActive && !hasActiveOverlay) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onRotaryScrollEvent { event ->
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
        PlayerBackdrop(
            artworkModel = playbackState.artworkModel,
            backgroundMode = backgroundMode,
            isAuthReady = isAuthReady
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = if (isLargeWatch) 26.dp else 22.dp,
                    bottom = 14.dp
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Single-line marquee Title & Artist inside chord-safe horizontal padding.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        enabled = playbackState.hasActiveItem,
                        role = Role.Button,
                        onClick = onOpenTrackActions
                    )
                    .padding(vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = playbackState.title,
                        fontSize = if (isLargeWatch) 15.sp else 14.sp,
                        lineHeight = if (isLargeWatch) 18.sp else 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = WristTunesPalette.OnBackground,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = if (animateMarquee) {
                            Modifier.basicMarquee(
                                iterations = Int.MAX_VALUE,
                                initialDelayMillis = 1500
                            )
                        } else {
                            Modifier
                        }
                    )
                }
                if (playbackState.artist.isNotBlank()) {
                    Spacer(modifier = Modifier.height(1.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = playbackState.artist,
                            fontSize = if (isLargeWatch) 13.sp else 12.sp,
                            fontWeight = FontWeight.Normal,
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = if (animateMarquee) {
                                Modifier.basicMarquee(
                                    iterations = Int.MAX_VALUE,
                                    initialDelayMillis = 1500
                                )
                            } else {
                                Modifier
                            }
                        )
                    }
                }
            }

            // Compact center transport row.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp),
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
                        tint = if (playbackState.hasPrevious || playbackState.hasActiveItem) {
                            WristTunesPalette.OnBackground
                        } else {
                            WristTunesPalette.OnSurfaceMuted.copy(alpha = 0.4f)
                        },
                        modifier = Modifier.size(skipIconSize)
                    )
                }

                Spacer(modifier = Modifier.width(sideGap))

                Box(
                    modifier = Modifier.size(ringSize),
                    contentAlignment = Alignment.Center
                ) {
                    PlayerProgressRing(positionState = positionState)

                    if (playbackState.isBuffering && isUiActive) {
                        CircularProgressIndicator(
                            indicatorColor = WristTunesPalette.Primary,
                            trackColor = Color.Transparent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(playButtonSize + 4.dp)
                        )
                    }

                    Button(
                        onClick = onTogglePlayPause,
                        colors = ButtonDefaults.primaryButtonColors(),
                        modifier = Modifier.size(playButtonSize)
                    ) {
                        Icon(
                            imageVector = if (playbackState.isPlaying) {
                                Icons.Rounded.Pause
                            } else {
                                Icons.Rounded.PlayArrow
                            },
                            contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                            modifier = Modifier.size(playIconSize)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(sideGap))

                TransportSkipButton(
                    enabled = playbackState.hasNext,
                    onClick = onSkipNext,
                    modifier = Modifier.size(skipButtonSize)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Next",
                        tint = if (playbackState.hasNext) {
                            WristTunesPalette.OnBackground
                        } else {
                            WristTunesPalette.OnSurfaceMuted.copy(alpha = 0.4f)
                        },
                        modifier = Modifier.size(skipIconSize)
                    )
                }
            }

            // Compact 4-button action bar ordered left->right: Repeat, Shuffle, Audio Output, Download.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(actionGap, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val repeatActive = playbackState.repeatMode != Player.REPEAT_MODE_OFF
                PlayerBottomIconButton(
                    circleSize = actionCircleSize,
                    isActive = repeatActive,
                    onClick = onCycleRepeat
                ) {
                    val (icon, tint, repeatDesc) = when (playbackState.repeatMode) {
                        Player.REPEAT_MODE_ONE ->
                            Triple(Icons.Rounded.RepeatOne, WristTunesPalette.Primary, "Repeat one")
                        Player.REPEAT_MODE_ALL ->
                            Triple(Icons.Rounded.Repeat, WristTunesPalette.Primary, "Repeat all")
                        else ->
                            Triple(Icons.Rounded.Repeat, WristTunesPalette.OnSurfaceMuted, "Repeat off")
                    }
                    Icon(
                        imageVector = icon,
                        contentDescription = repeatDesc,
                        tint = tint,
                        modifier = Modifier.size(actionIconSize)
                    )
                }

                PlayerBottomIconButton(
                    circleSize = actionCircleSize,
                    isActive = playbackState.shuffleEnabled,
                    onClick = onToggleShuffle
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = if (playbackState.shuffleEnabled) "Shuffle on" else "Shuffle off",
                        tint = if (playbackState.shuffleEnabled) {
                            WristTunesPalette.Primary
                        } else {
                            WristTunesPalette.OnSurfaceMuted
                        },
                        modifier = Modifier.size(actionIconSize)
                    )
                }

                val isExternalOutput = audioOutput is AudioOutput.BluetoothHeadset ||
                    audioOutput.type == AudioOutput.TYPE_HEADPHONES
                val (outputIcon, outputTint, outputDesc) = when {
                    audioOutput is AudioOutput.BluetoothHeadset ->
                        Triple(Icons.Rounded.BluetoothAudio, WristTunesPalette.Primary, "Audio output: Bluetooth")
                    audioOutput.type == AudioOutput.TYPE_HEADPHONES ->
                        Triple(Icons.Rounded.Headphones, WristTunesPalette.Primary, "Audio output: Headphones")
                    else ->
                        Triple(Icons.AutoMirrored.Rounded.VolumeUp, WristTunesPalette.OnSurfaceMuted, "Audio output")
                }
                PlayerBottomIconButton(
                    circleSize = actionCircleSize,
                    isActive = isExternalOutput,
                    onClick = onOpenOutputPicker
                ) {
                    Icon(
                        imageVector = outputIcon,
                        contentDescription = outputDesc,
                        tint = outputTint,
                        modifier = Modifier.size(actionIconSize)
                    )
                }

                val downloaded = isCurrentDownloaded || playbackState.isOfflineTrack
                PlayerBottomIconButton(
                    circleSize = actionCircleSize,
                    enabled = playbackState.hasActiveItem,
                    isActive = downloaded,
                    onClick = { if (!downloaded) onDownloadCurrent() }
                ) {
                    Icon(
                        imageVector = if (downloaded) {
                            Icons.Rounded.CheckCircle
                        } else {
                            Icons.Rounded.Download
                        },
                        contentDescription = if (downloaded) "Downloaded" else "Download track",
                        tint = if (downloaded) {
                            WristTunesPalette.Primary
                        } else if (playbackState.hasActiveItem) {
                            WristTunesPalette.OnSurfaceMuted
                        } else {
                            WristTunesPalette.OnSurfaceMuted.copy(alpha = 0.4f)
                        },
                        modifier = Modifier.size(actionIconSize)
                    )
                }
            }

            // Bottom chin row: [Codec/Format Pill] + [Compact Heart toggle].
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp)
                    .heightIn(min = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (playbackState.hasActiveItem && playbackState.formatBadge.isNotBlank()) {
                    AudioFormatBadge(
                        badge = playbackState.formatBadge,
                        isOffline = playbackState.isOfflineTrack
                    )
                }
                if (playbackState.hasActiveItem) {
                    Box(
                        modifier = Modifier
                            .size(width = 40.dp, height = 32.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClick = onToggleFavorite),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(
                                    if (playbackState.isFavorited) {
                                        WristTunesPalette.Error.copy(alpha = 0.18f)
                                    } else {
                                        Color.White.copy(alpha = 0.08f)
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (playbackState.isFavorited) {
                                    Icons.Rounded.Favorite
                                } else {
                                    Icons.Rounded.FavoriteBorder
                                },
                                contentDescription = if (playbackState.isFavorited) "Unfavorite" else "Favorite",
                                tint = if (playbackState.isFavorited) {
                                    WristTunesPalette.Error
                                } else {
                                    Color.White.copy(alpha = 0.72f)
                                },
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }

        // Edge-hugging Horologist rotary volume feedback arc.
        val maxVol = volumeState.max.coerceAtLeast(1)
        val minVol = volumeState.min.coerceIn(0, maxVol - 1)
        val curVol = volumeState.current.coerceIn(minVol, maxVol)
        VolumePositionIndicator(
            volumeUiState = { VolumeUiState(current = curVol, max = maxVol, min = minVol) },
            displayIndicatorEvents = audioRoutingGuard.volumeChangedEvents
        )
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
    onRemoveIndex: ((Int) -> Unit)? = null
) {
    val columnState = rememberResponsiveColumnState()
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(isPageActive, currentQueueIndex) {
        if (isPageActive &&
            !columnState.state.isScrollInProgress &&
            queueItems.isNotEmpty() &&
            currentQueueIndex in queueItems.indices
        ) {
            columnState.state.scrollToItem((currentQueueIndex + 1).coerceAtLeast(0))
        }
    }
    LaunchedEffect(isPageActive, hasActiveOverlay) {
        if (isPageActive && !hasActiveOverlay) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(
            columnState = columnState,
            modifier = Modifier.focusRequester(focusRequester)
        ) {
            item {
                ResponsiveListHeader(contentPadding = ListHeaderDefaults.firstItemPadding()) {
                    val subtitle = if (queueItems.isNotEmpty()) {
                        "Up Next · ${(currentQueueIndex + 1).coerceAtMost(queueItems.size)}/${queueItems.size}"
                    } else {
                        "Up Next"
                    }
                    Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                    val rowBg = if (isCurrent) {
                        WristTunesPalette.Primary.copy(alpha = 0.20f)
                    } else {
                        WristTunesPalette.Surface
                    }
                    val borderMod = if (isCurrent) {
                        Modifier.border(
                            width = 1.dp,
                            color = WristTunesPalette.Primary.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(50)
                        )
                    } else {
                        Modifier
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .clip(RoundedCornerShape(50))
                            .background(rowBg)
                            .then(borderMod)
                            .clickable(role = Role.Button) { onJumpToIndex(item.index) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isCurrent) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(8.dp))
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
                                contentDescription = item.title,
                                size = 30.dp
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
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
                        if (!isCurrent && onRemoveIndex != null) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button) { onRemoveIndex(item.index) },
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
            }
        }
    }
}

@Composable
private fun AudioFormatBadge(
    badge: String,
    isOffline: Boolean
) {
    val accent = when {
        isOffline || badge.equals("FLAC", ignoreCase = true) || badge.equals("ALAC", ignoreCase = true) ->
            WristTunesPalette.Primary
        badge.startsWith("DIRECT", ignoreCase = true) -> Color(0xFF93C5FD)
        else -> WristTunesPalette.Primary.copy(alpha = 0.90f)
    }
    Text(
        text = badge,
        fontSize = 9.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.5.sp,
        color = accent,
        maxLines = 1,
        modifier = Modifier
            .background(Color.Black.copy(alpha = 0.50f), RoundedCornerShape(8.dp))
            .border(0.75.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp)
    )
}

@Composable
private fun PlayerBackdrop(
    artworkModel: Any?,
    backgroundMode: PlayerBackgroundMode,
    isAuthReady: Boolean
) {
    if (backgroundMode == PlayerBackgroundMode.PURE_BLACK) {
        return
    }
    val context = LocalContext.current
    Box(modifier = Modifier.fillMaxSize()) {
        if (artworkModel != null && isAuthReady) {
            val backdropRequest = remember(context, artworkModel, isAuthReady) {
                ImageRequest.Builder(context)
                    .data(artworkModel)
                    .size(SOFT_BLUR_SIZE_PX)
                    .allowHardware(false)
                    .transformations(SoftBlurTransformation(targetSizePx = SOFT_BLUR_SIZE_PX))
                    .build()
            }
            AsyncImage(
                model = backdropRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        // Dark radial scrim (~0.74f center fading to solid OLED black at the outer bezel).
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        0f to Color.Black.copy(alpha = 0.74f),
                        0.55f to Color.Black.copy(alpha = 0.80f),
                        0.84f to Color.Black.copy(alpha = 0.94f),
                        0.98f to Color.Black
                    )
                )
        )
    }
}

private const val SOFT_BLUR_SIZE_PX = 96

internal data class SoftBlurTransformation(
    private val targetSizePx: Int = SOFT_BLUR_SIZE_PX,
    private val radius: Int = 3,
    private val passes: Int = 2
) : Transformation() {
    override val cacheKey: String = "wt_soft_blur_${targetSizePx}_r${radius}_p$passes"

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
        return boxBlur(scaled, radius, passes)
    }

    private fun boxBlur(source: Bitmap, radius: Int, passes: Int): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= 1 || h <= 1 || radius <= 0 || passes <= 0) return source
        val pixels = IntArray(w * h)
        val scratch = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        val window = radius * 2 + 1

        repeat(passes) {
            for (y in 0 until h) {
                val rowOffset = y * w
                var rSum = 0
                var gSum = 0
                var bSum = 0
                for (k in -radius..radius) {
                    val c = pixels[rowOffset + k.coerceIn(0, w - 1)]
                    rSum += (c ushr 16) and 0xFF
                    gSum += (c ushr 8) and 0xFF
                    bSum += c and 0xFF
                }
                for (x in 0 until w) {
                    scratch[rowOffset + x] = (0xFF shl 24) or
                        ((rSum / window) shl 16) or
                        ((gSum / window) shl 8) or
                        (bSum / window)
                    val rem = pixels[rowOffset + (x - radius).coerceIn(0, w - 1)]
                    val add = pixels[rowOffset + (x + radius + 1).coerceIn(0, w - 1)]
                    rSum += ((add ushr 16) and 0xFF) - ((rem ushr 16) and 0xFF)
                    gSum += ((add ushr 8) and 0xFF) - ((rem ushr 8) and 0xFF)
                    bSum += (add and 0xFF) - (rem and 0xFF)
                }
            }
            for (x in 0 until w) {
                var rSum = 0
                var gSum = 0
                var bSum = 0
                for (k in -radius..radius) {
                    val c = scratch[k.coerceIn(0, h - 1) * w + x]
                    rSum += (c ushr 16) and 0xFF
                    gSum += (c ushr 8) and 0xFF
                    bSum += c and 0xFF
                }
                for (y in 0 until h) {
                    pixels[y * w + x] = (0xFF shl 24) or
                        ((rSum / window) shl 16) or
                        ((gSum / window) shl 8) or
                        (bSum / window)
                    val rem = scratch[(y - radius).coerceIn(0, h - 1) * w + x]
                    val add = scratch[(y + radius + 1).coerceIn(0, h - 1) * w + x]
                    rSum += ((add ushr 16) and 0xFF) - ((rem ushr 16) and 0xFF)
                    gSum += ((add ushr 8) and 0xFF) - ((rem ushr 8) and 0xFF)
                    bSum += (add and 0xFF) - (rem and 0xFF)
                }
            }
        }
        val out = createBitmap(w, h)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }
}

@Composable
private fun PlayerProgressRing(positionState: StateFlow<PlaybackPositionState>) {
    val position by positionState.collectAsStateWithLifecycle()
    val progress = position.progress
    val primaryColor = WristTunesPalette.Primary
    Canvas(modifier = Modifier.fillMaxSize()) {
        val strokeWidth = 3.5.dp.toPx()
        drawArc(
            color = Color.White.copy(alpha = 0.16f),
            startAngle = -90f,
            sweepAngle = 360f,
            useCenter = false,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
        )
        drawArc(
            color = primaryColor,
            startAngle = -90f,
            sweepAngle = 360f * progress,
            useCenter = false,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
        )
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
    circleSize: androidx.compose.ui.unit.Dp = 32.dp,
    enabled: Boolean = true,
    isActive: Boolean = false,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .size(circleSize + 2.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(circleSize)
                .clip(CircleShape)
                .background(
                    if (isActive) {
                        WristTunesPalette.Primary.copy(alpha = 0.22f)
                    } else {
                        Color.White.copy(alpha = 0.06f)
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            content()
        }
    }
}
