package io.github.wristtunes.ui.screens

import android.os.Build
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
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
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
import com.google.android.horologist.audio.AudioOutput
import com.google.android.horologist.audio.ui.VolumePositionIndicator
import com.google.android.horologist.audio.ui.VolumeUiState
import com.google.android.horologist.compose.layout.ScalingLazyColumn
import com.google.android.horologist.compose.layout.ScreenScaffold
import com.google.android.horologist.compose.layout.rememberResponsiveColumnState
import com.google.android.horologist.compose.material.ListHeaderDefaults
import com.google.android.horologist.compose.material.ResponsiveListHeader
import com.google.android.horologist.media.ui.screens.player.PlayerScreen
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
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onDownloadCurrent: () -> Unit,
    onOpenOutputPicker: () -> Unit,
    onJumpToQueueIndex: (Int) -> Unit,
    onOpenTrackActions: () -> Unit = {}
) {
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val scope = rememberCoroutineScope()
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val isUiActive = lifecycleState.isAtLeast(Lifecycle.State.STARTED)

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
                    audioRoutingGuard = audioRoutingGuard,
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipPrevious = onSkipPrevious,
                    onSkipNext = onSkipNext,
                    onToggleShuffle = onToggleShuffle,
                    onCycleRepeat = onCycleRepeat,
                    onDownloadCurrent = onDownloadCurrent,
                    onOpenOutputPicker = onOpenOutputPicker,
                    onOpenTrackActions = onOpenTrackActions
                )
            } else {
                UpNextQueuePage(
                    queueItems = queueItems,
                    currentQueueIndex = currentQueueIndex,
                    downloadedKeys = downloadedKeys,
                    onJumpToIndex = { index ->
                        onJumpToQueueIndex(index)
                        scope.launch { pagerState.animateScrollToPage(0) }
                    }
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
    audioRoutingGuard: AudioRoutingGuard,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onDownloadCurrent: () -> Unit,
    onOpenOutputPicker: () -> Unit,
    onOpenTrackActions: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    val view = LocalView.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val volumeState by audioRoutingGuard.volumeState.collectAsStateWithLifecycle()
    val audioOutput by audioRoutingGuard.audioOutput.collectAsStateWithLifecycle()
    var rotaryAccumulator by remember { mutableFloatStateOf(0f) }

    val ringSize = when {
        screenWidthDp >= 225 -> 68.dp
        screenWidthDp >= 205 -> 64.dp
        else -> 58.dp
    }
    val playButtonSize = when {
        screenWidthDp >= 225 -> 58.dp
        screenWidthDp >= 205 -> 54.dp
        else -> 48.dp
    }
    val skipButtonSize = 48.dp
    val sideGap = if (screenWidthDp >= 225) 10.dp else 4.dp

    LaunchedEffect(isPageActive) {
        if (isPageActive) {
            focusRequester.requestFocus()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onRotaryScrollEvent { event ->
                rotaryAccumulator += event.verticalScrollPixels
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
        PlayerScreen(
            modifier = Modifier.fillMaxSize(),
            background = {
                PlayerBackdrop(artworkModel = playbackState.artworkModel)
            },
            mediaDisplay = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(
                            enabled = playbackState.hasActiveItem,
                            role = Role.Button,
                            onClick = onOpenTrackActions
                        )
                        .padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val animateMarquee = isUiActive && isPageActive && playbackState.isPlaying
                    Text(
                        text = playbackState.title,
                        fontSize = if (screenWidthDp >= 225) 16.sp else 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = WristTunesPalette.OnBackground,
                        maxLines = 1,
                        overflow = if (animateMarquee) TextOverflow.Clip else TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = if (animateMarquee) {
                            Modifier
                                .fillMaxWidth()
                                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                                .drawWithContent {
                                    drawContent()
                                    drawRect(
                                        brush = Brush.horizontalGradient(
                                            0f to Color.Transparent,
                                            0.08f to Color.Black,
                                            0.92f to Color.Black,
                                            1f to Color.Transparent
                                        ),
                                        blendMode = BlendMode.DstIn
                                    )
                                }
                                .basicMarquee(iterations = Int.MAX_VALUE)
                        } else {
                            Modifier.fillMaxWidth()
                        }
                    )
                    if (playbackState.artist.isNotBlank()) {
                        Text(
                            text = playbackState.artist,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Normal,
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp)
                        )
                    }
                    if (playbackState.hasActiveItem && (playbackState.formatBadge.isNotBlank() || playbackState.isFavorited)) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (playbackState.formatBadge.isNotBlank()) {
                                AudioFormatBadge(
                                    badge = playbackState.formatBadge,
                                    isOffline = playbackState.isOfflineTrack
                                )
                            }
                            if (playbackState.isFavorited) {
                                Icon(
                                    imageVector = Icons.Rounded.Favorite,
                                    contentDescription = "Favorited",
                                    tint = WristTunesPalette.Error,
                                    modifier = Modifier.size(11.dp)
                                )
                            }
                        }
                    }
                }
            },
            controlButtons = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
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
                            modifier = Modifier.size(30.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(sideGap))

                    // Hero Play/Pause wrapped by circular progress ring + buffering spinner.
                    Box(
                        modifier = Modifier.size(ringSize),
                        contentAlignment = Alignment.Center
                    ) {
                        PlayerProgressRing(positionState = positionState)

                        if (playbackState.isBuffering && isUiActive) {
                            CircularProgressIndicator(
                                indicatorColor = WristTunesPalette.Secondary,
                                trackColor = Color.Transparent,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(playButtonSize + 6.dp)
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
                                modifier = Modifier.size(if (screenWidthDp >= 225) 32.dp else 28.dp)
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
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
            },
            buttons = {
                // Preserves the restored v0.2.2 4-button action bar inside Horologist's
                // bottomSection width bounds so no icon clips against the round chin.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PlayerBottomIconButton(
                        modifier = Modifier.weight(1f),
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
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    val repeatActive = playbackState.repeatMode != Player.REPEAT_MODE_OFF
                    PlayerBottomIconButton(
                        modifier = Modifier.weight(1f),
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
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    val downloaded = isCurrentDownloaded || playbackState.isOfflineTrack
                    PlayerBottomIconButton(
                        modifier = Modifier.weight(1f),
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
                            modifier = Modifier.size(20.dp)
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
                        modifier = Modifier.weight(1f),
                        isActive = isExternalOutput,
                        onClick = onOpenOutputPicker
                    ) {
                        Icon(
                            imageVector = outputIcon,
                            contentDescription = outputDesc,
                            tint = outputTint,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        )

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
private fun UpNextQueuePage(
    queueItems: List<QueueItemUi>,
    currentQueueIndex: Int,
    downloadedKeys: Set<String>,
    onJumpToIndex: (Int) -> Unit
) {
    val columnState = rememberResponsiveColumnState()
    LaunchedEffect(currentQueueIndex, queueItems.size) {
        if (queueItems.isNotEmpty() && currentQueueIndex in queueItems.indices) {
            columnState.state.scrollToItem((currentQueueIndex + 1).coerceAtLeast(0))
        }
    }

    ScreenScaffold(scrollState = columnState) {
        ScalingLazyColumn(columnState = columnState) {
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
        else -> Color.White.copy(alpha = 0.78f)
    }
    Text(
        text = badge,
        fontSize = 9.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.5.sp,
        color = accent,
        maxLines = 1,
        modifier = Modifier
            .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .border(0.5.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
            .padding(horizontal = 6.dp, vertical = 1.dp)
    )
}

@Composable
private fun PlayerBackdrop(artworkModel: Any?) {
    val context = LocalContext.current
    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        if (artworkModel != null) {
            val backdropRequest = remember(context, artworkModel) {
                ImageRequest.Builder(context)
                    .data(artworkModel)
                    .size(128)
                    .build()
            }
            val artMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Modifier
                    .fillMaxSize()
                    .blur(20.dp)
                    .alpha(0.42f)
            } else {
                Modifier
                    .fillMaxSize()
                    .alpha(0.24f)
            }
            AsyncImage(
                model = backdropRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = artMod
            )
        }
        // Smooth radial dark scrim (>= 75% opacity across center/bottom, pure #000000 bezel vignette).
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        0f to Color.Black.copy(alpha = 0.75f),
                        0.65f to Color.Black.copy(alpha = 0.86f),
                        1f to Color.Black
                    )
                )
        )
    }
}

@Composable
private fun PlayerProgressRing(positionState: StateFlow<PlaybackPositionState>) {
    val position by positionState.collectAsStateWithLifecycle()
    val progress = position.progress
    Canvas(modifier = Modifier.fillMaxSize()) {
        val strokeWidth = 4.dp.toPx()
        drawArc(
            color = Color.White.copy(alpha = 0.16f),
            startAngle = -90f,
            sweepAngle = 360f,
            useCenter = false,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
        )
        drawArc(
            color = WristTunesPalette.Primary,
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
    enabled: Boolean = true,
    isActive: Boolean = false,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .height(36.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(
                    if (isActive) {
                        WristTunesPalette.Primary.copy(alpha = 0.22f)
                    } else {
                        Color.Transparent
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            content()
        }
    }
}
