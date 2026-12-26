package io.github.wristtunes.ui.screens

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.CompactButton
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.google.android.horologist.audio.AudioOutput
import com.google.android.horologist.audio.ui.VolumePositionIndicator
import com.google.android.horologist.audio.ui.VolumeUiState
import com.google.android.horologist.media.ui.screens.player.PlayerScreen
import io.github.wristtunes.playback.AudioRoutingGuard
import io.github.wristtunes.playback.PlaybackPositionState
import io.github.wristtunes.playback.PlaybackUiState
import io.github.wristtunes.ui.theme.WristTunesPalette
import kotlinx.coroutines.flow.StateFlow

@Composable
fun PlayerWatchScreen(
    playbackState: PlaybackUiState,
    positionState: StateFlow<PlaybackPositionState>,
    isCurrentDownloaded: Boolean,
    audioRoutingGuard: AudioRoutingGuard,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onDownloadCurrent: () -> Unit,
    onOpenOutputPicker: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val isUiActive = lifecycleState.isAtLeast(Lifecycle.State.STARTED)
    val volumeState by audioRoutingGuard.volumeState.collectAsStateWithLifecycle()
    val audioOutput by audioRoutingGuard.audioOutput.collectAsStateWithLifecycle()
    var rotaryAccumulator by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isUiActive) {
        if (isUiActive) {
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
                    rotaryAccumulator = 0f
                } else if (rotaryAccumulator <= -threshold) {
                    audioRoutingGuard.decreaseVolume()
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
                        .padding(horizontal = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (playbackState.isOfflineTrack) {
                        Text(
                            text = "OFFLINE",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = WristTunesPalette.Primary,
                            modifier = Modifier
                                .background(
                                    WristTunesPalette.Primary.copy(alpha = 0.18f),
                                    RoundedCornerShape(8.dp)
                                )
                                .padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                    }
                    val animateMarquee = isUiActive && playbackState.isPlaying
                    Text(
                        text = playbackState.title,
                        style = MaterialTheme.typography.title3,
                        color = WristTunesPalette.OnBackground,
                        maxLines = 1,
                        overflow = if (animateMarquee) TextOverflow.Clip else TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = if (animateMarquee) Modifier.basicMarquee() else Modifier
                    )
                    if (playbackState.artist.isNotBlank()) {
                        Text(
                            text = playbackState.artist,
                            style = MaterialTheme.typography.caption2,
                            color = WristTunesPalette.OnSurfaceMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                }
            },
            controlButtons = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CompactButton(
                        onClick = onSkipPrevious,
                        enabled = playbackState.hasPrevious || playbackState.hasActiveItem,
                        colors = ButtonDefaults.iconButtonColors()
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = "Previous",
                            tint = WristTunesPalette.OnBackground,
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    // Center Play/Pause wrapped by circular track progress ring.
                    Box(
                        modifier = Modifier.size(60.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        PlayerProgressRing(positionState = positionState)

                        if (playbackState.isBuffering && isUiActive) {
                            CircularProgressIndicator(
                                indicatorColor = WristTunesPalette.Secondary,
                                trackColor = Color.Transparent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(50.dp)
                            )
                        }

                        Button(
                            onClick = onTogglePlayPause,
                            colors = ButtonDefaults.primaryButtonColors(),
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = if (playbackState.isPlaying) {
                                    Icons.Rounded.Pause
                                } else {
                                    Icons.Rounded.PlayArrow
                                },
                                contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    CompactButton(
                        onClick = onSkipNext,
                        enabled = playbackState.hasNext,
                        colors = ButtonDefaults.iconButtonColors()
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Next",
                            tint = if (playbackState.hasNext) {
                                WristTunesPalette.OnBackground
                            } else {
                                WristTunesPalette.OnSurfaceMuted.copy(alpha = 0.4f)
                            },
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            },
            buttons = {
                // Horologist PlayerScreen already constrains bottomSection to 0.1248..0.8752 of screen
                // width (144dp on 192dp, 149dp on 198dp, 169dp on 225dp). Avoid extra horizontal
                // padding here so all 4 controls stay fully visible and evenly tappable.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PlayerBottomIconButton(
                        modifier = Modifier.weight(1f),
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

                    PlayerBottomIconButton(
                        modifier = Modifier.weight(1f),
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
private fun PlayerBackdrop(artworkModel: Any?) {
    val context = LocalContext.current
    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        if (artworkModel != null) {
            val backdropRequest = remember(context, artworkModel) {
                ImageRequest.Builder(context)
                    .data(artworkModel)
                    .size(256)
                    .build()
            }
            val artMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Modifier
                    .fillMaxSize()
                    .blur(16.dp)
                    .alpha(0.45f)
            } else {
                Modifier
                    .fillMaxSize()
                    .alpha(0.28f)
            }
            AsyncImage(
                model = backdropRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = artMod
            )
        }
        // Radial vignette ensures crisp OLED legibility over any cover art.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            WristTunesPalette.Primary.copy(alpha = 0.14f),
                            Color.Black.copy(alpha = 0.72f),
                            Color.Black.copy(alpha = 0.94f)
                        )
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
            color = Color.White.copy(alpha = 0.18f),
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
private fun PlayerBottomIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .height(38.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}
