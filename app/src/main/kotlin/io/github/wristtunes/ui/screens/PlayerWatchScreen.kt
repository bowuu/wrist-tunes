package io.github.wristtunes.ui.screens

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.basicMarquee
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.CompactButton
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import coil3.compose.AsyncImage
import com.google.android.horologist.audio.ui.VolumePositionIndicator
import com.google.android.horologist.audio.ui.VolumeUiState
import com.google.android.horologist.media.ui.screens.player.PlayerScreen
import io.github.wristtunes.playback.AudioRoutingGuard
import io.github.wristtunes.playback.PlaybackUiState
import io.github.wristtunes.ui.theme.WristTunesPalette

@Composable
fun PlayerWatchScreen(
    playbackState: PlaybackUiState,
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
    val volumeState by audioRoutingGuard.volumeState.collectAsState()
    var rotaryAccumulator by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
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
                Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
                    if (playbackState.artworkModel != null) {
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
                            model = playbackState.artworkModel,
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
            },
            mediaDisplay = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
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
                    Text(
                        text = playbackState.title,
                        style = MaterialTheme.typography.title3,
                        color = WristTunesPalette.OnBackground,
                        maxLines = 1,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.basicMarquee()
                    )
                    if (playbackState.artist.isNotBlank()) {
                        Text(
                            text = playbackState.artist,
                            style = MaterialTheme.typography.caption2,
                            color = WristTunesPalette.OnSurfaceMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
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
                                sweepAngle = 360f * playbackState.progress,
                                useCenter = false,
                                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                            )
                        }

                        if (playbackState.isBuffering) {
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
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CompactButton(
                        onClick = onToggleShuffle,
                        colors = ButtonDefaults.iconButtonColors()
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

                    CompactButton(
                        onClick = onCycleRepeat,
                        colors = ButtonDefaults.iconButtonColors()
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

                    CompactButton(
                        onClick = { if (!isCurrentDownloaded && !playbackState.isOfflineTrack) onDownloadCurrent() },
                        enabled = playbackState.hasActiveItem,
                        colors = ButtonDefaults.iconButtonColors()
                    ) {
                        val downloaded = isCurrentDownloaded || playbackState.isOfflineTrack
                        Icon(
                            imageVector = if (downloaded) {
                                Icons.Rounded.CheckCircle
                            } else {
                                Icons.Rounded.Download
                            },
                            contentDescription = if (downloaded) "Downloaded" else "Download track",
                            tint = if (downloaded) {
                                WristTunesPalette.Primary
                            } else {
                                WristTunesPalette.OnSurfaceMuted
                            },
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    CompactButton(
                        onClick = onOpenOutputPicker,
                        colors = ButtonDefaults.iconButtonColors()
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = "Audio output",
                            tint = WristTunesPalette.OnSurfaceMuted,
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
