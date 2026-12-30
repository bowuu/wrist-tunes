package io.github.wristtunes.ui.screens

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.StarHalf
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.AmbientMode
import androidx.wear.compose.foundation.LocalAmbientModeManager
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListAnchorType
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.RadioButton
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.ToggleChip
import androidx.wear.compose.material.ToggleChipDefaults
import androidx.wear.compose.material.dialog.Alert
import androidx.wear.compose.material.dialog.Dialog
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import io.github.wristtunes.data.model.PlayerBackgroundMode
import io.github.wristtunes.data.model.RatingControlMode
import io.github.wristtunes.data.model.StarFill
import io.github.wristtunes.data.model.TrackRatingHelper
import io.github.wristtunes.data.model.TrackRatingState
import io.github.wristtunes.playback.SleepTimerPreset
import io.github.wristtunes.playback.SleepTimerState
import io.github.wristtunes.ui.theme.WristTunesPalette

@Composable
internal fun rememberIsAmbient(): Boolean =
    LocalAmbientModeManager.current?.currentAmbientMode is AmbientMode.Ambient

internal fun performWatchHaptic(view: View, isAmbient: Boolean) {
    if (!isAmbient) {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }
}

@Composable
fun ArtworkThumb(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    fallbackIcon: ImageVector = Icons.Rounded.MusicNote,
    containerColor: Color = WristTunesPalette.SurfaceElevated,
    fallbackIconTint: Color = WristTunesPalette.OnSurfaceMuted
) {
    val context = LocalContext.current
    val sizePx = with(LocalDensity.current) { size.roundToPx().coerceIn(32, 256) }
    val request = remember(context, model, sizePx) {
        model?.let {
            ImageRequest.Builder(context)
                .data(it)
                .size(sizePx)
                .build()
        }
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .background(containerColor),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = fallbackIcon,
            contentDescription = contentDescription,
            tint = fallbackIconTint,
            modifier = Modifier.size(size * 0.52f)
        )
        if (request != null) {
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(size)
                    .clip(RoundedCornerShape(10.dp))
            )
        }
    }
}

@Composable
fun LoadingStateItem(label: String = "Loading...") {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator(
            indicatorColor = WristTunesPalette.Primary,
            trackColor = WristTunesPalette.SurfaceElevated,
            modifier = Modifier.size(28.dp)
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.caption2,
            color = WristTunesPalette.OnSurfaceMuted
        )
    }
}

@Composable
fun ErrorStateItem(
    message: String,
    actionLabel: String = "Retry",
    onAction: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.caption1,
            color = WristTunesPalette.Error,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(8.dp))
        Chip(
            onClick = onAction,
            label = { Text(actionLabel) },
            icon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
            colors = ChipDefaults.secondaryChipColors()
        )
    }
}

@Composable
fun EmptyStateItem(message: String) {
    Text(
        text = message,
        style = MaterialTheme.typography.caption1,
        color = WristTunesPalette.OnSurfaceMuted,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 16.dp)
    )
}

@Composable
fun SpeakerGuardDialog(
    show: Boolean,
    onConnectBluetooth: () -> Unit,
    onPlayOnSpeaker: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(showDialog = show, onDismissRequest = onDismiss) {
        Alert(
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Bluetooth,
                    contentDescription = null,
                    tint = WristTunesPalette.Primary
                )
            },
            title = {
                Text(
                    text = "No Bluetooth Audio",
                    textAlign = TextAlign.Center
                )
            },
            message = {
                Text(
                    text = "Connect headphones to avoid speaker audio.",
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.caption2,
                    color = WristTunesPalette.OnSurfaceMuted
                )
            }
        ) {
            item {
                Chip(
                    onClick = {
                        onDismiss()
                        onConnectBluetooth()
                    },
                    label = { Text("Connect BT", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    icon = { Icon(Icons.Rounded.Bluetooth, contentDescription = null) },
                    colors = ChipDefaults.primaryChipColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                Chip(
                    onClick = onPlayOnSpeaker,
                    label = { Text("Use Speaker", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    icon = { Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = null) },
                    colors = ChipDefaults.secondaryChipColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.secondaryButtonColors()
                ) {
                    Text("Cancel", style = MaterialTheme.typography.caption2)
                }
            }
        }
    }
}

@Composable
fun TrackActionsDialog(
    show: Boolean,
    title: String,
    artist: String = "",
    album: String = "",
    formatBadge: String = "",
    artworkModel: Any? = null,
    backgroundMode: PlayerBackgroundMode = PlayerBackgroundMode.PURE_BLACK,
    isAuthReady: Boolean = true,
    ratingState: TrackRatingState = TrackRatingState.UNRATED,
    currentRating: Float? = null,
    ratingControlMode: RatingControlMode = RatingControlMode.DEFAULT,
    hasServerCredentials: Boolean,
    hasAlbumKey: Boolean,
    hasArtistKey: Boolean = false,
    isDownloaded: Boolean,
    isOfflineMode: Boolean,
    onSetRating: (Float?) -> Unit = {},
    onGoToAlbum: (() -> Unit)? = null,
    onGoToArtist: (() -> Unit)? = null,
    onStartTrackRadio: () -> Unit,
    onOpenSimilarTracks: () -> Unit,
    onOpenSimilarAlbums: () -> Unit,
    onDownloadOrDelete: (() -> Unit)?,
    sleepTimerState: SleepTimerState = SleepTimerState(),
    onOpenQueue: (() -> Unit)? = null,
    onOpenSleepTimer: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    Dialog(showDialog = show, onDismissRequest = onDismiss) {
        val listState = rememberScalingLazyListState(
            initialCenterItemIndex = 0,
            initialCenterItemScrollOffset = 0
        )
        val focusRequester = remember { FocusRequester() }
        LaunchedEffect(show) {
            if (show) {
                try {
                    focusRequester.requestFocus()
                } catch (_: IllegalStateException) {
                    // Focus target not attached yet.
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(WristTunesPalette.Background)
        ) {
            PlayerBackdrop(
                artworkModel = artworkModel,
                backgroundMode = backgroundMode,
                isAuthReady = isAuthReady,
                dimForOverlay = true
            )

            ScalingLazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .rotaryScrollable(
                        behavior = RotaryScrollableDefaults.behavior(scrollableState = listState),
                        focusRequester = focusRequester
                    ),
                autoCentering = null,
                anchorType = ScalingLazyListAnchorType.ItemStart,
                rotaryScrollableBehavior = null,
                contentPadding = PaddingValues(top = 24.dp, bottom = 48.dp, start = 14.dp, end = 14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                item(key = "header") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        ArtworkThumb(
                            model = artworkModel,
                            contentDescription = null,
                            size = 50.dp
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = title.ifBlank { "Track Actions" },
                            style = MaterialTheme.typography.title3,
                            fontWeight = FontWeight.Bold,
                            color = WristTunesPalette.OnBackground,
                            textAlign = TextAlign.Center
                        )
                        if (artist.isNotBlank()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = artist,
                                style = MaterialTheme.typography.caption1,
                                color = WristTunesPalette.Primary,
                                textAlign = TextAlign.Center
                            )
                        }
                        val metaLine = buildString {
                            if (album.isNotBlank()) append(album)
                            if (formatBadge.isNotBlank()) {
                                if (isNotEmpty()) append(" · ")
                                append(formatBadge)
                            }
                        }
                        if (metaLine.isNotBlank()) {
                            Spacer(modifier = Modifier.height(1.dp))
                            Text(
                                text = metaLine,
                                style = MaterialTheme.typography.caption3,
                                color = WristTunesPalette.OnSurfaceMuted,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
                if (hasServerCredentials && hasAlbumKey && onGoToAlbum != null) {
                    item(key = "go_to_album") {
                        Chip(
                            onClick = {
                                onDismiss()
                                onGoToAlbum()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Go to Album", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            icon = { Icon(Icons.Rounded.Album, contentDescription = null) },
                            colors = ChipDefaults.secondaryChipColors()
                        )
                    }
                }
                if (hasServerCredentials && hasArtistKey && onGoToArtist != null) {
                    item(key = "go_to_artist") {
                        Chip(
                            onClick = {
                                onDismiss()
                                onGoToArtist()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Go to Artist", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            icon = { Icon(Icons.Rounded.Person, contentDescription = null) },
                            colors = ChipDefaults.secondaryChipColors()
                        )
                    }
                }
                if (ratingControlMode != RatingControlMode.HIDDEN) {
                    item(key = "rating") {
                        TrackRatingControlCard(
                            currentRating = currentRating,
                            ratingState = ratingState,
                            mode = ratingControlMode,
                            onSetRating = onSetRating
                        )
                    }
                }
                if (hasServerCredentials) {
                    item(key = "radio") {
                        Chip(
                            onClick = {
                                onDismiss()
                                onStartTrackRadio()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Track Radio", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.Radio,
                                    contentDescription = null,
                                    tint = WristTunesPalette.Primary
                                )
                            },
                            colors = ChipDefaults.secondaryChipColors()
                        )
                    }
                    item(key = "similar_tracks") {
                        Chip(
                            onClick = {
                                onDismiss()
                                onOpenSimilarTracks()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Sonically Similar", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = WristTunesPalette.Primary
                                )
                            },
                            colors = ChipDefaults.secondaryChipColors()
                        )
                    }
                    if (hasAlbumKey) {
                        item(key = "similar_albums") {
                            Chip(
                                onClick = {
                                    onDismiss()
                                    onOpenSimilarAlbums()
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Similar Albums", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                icon = { Icon(Icons.Rounded.Album, contentDescription = null) },
                                colors = ChipDefaults.secondaryChipColors()
                            )
                        }
                    }
                }
                if (onOpenQueue != null) {
                    item(key = "up_next_queue") {
                        Chip(
                            onClick = {
                                onDismiss()
                                onOpenQueue()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Up Next", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            icon = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                    contentDescription = null,
                                    tint = WristTunesPalette.Primary
                                )
                            },
                            colors = ChipDefaults.secondaryChipColors()
                        )
                    }
                }
                if (onOpenSleepTimer != null) {
                    item(key = "sleep_timer") {
                        Chip(
                            onClick = {
                                onDismiss()
                                onOpenSleepTimer()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = {
                                Text(
                                    text = "Sleep Timer",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            secondaryLabel = if (sleepTimerState.isActive) {
                                {
                                    Text(
                                        text = sleepTimerState.formattedBadge(),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            } else {
                                null
                            },
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.Bedtime,
                                    contentDescription = null,
                                    tint = if (sleepTimerState.isActive) {
                                        WristTunesPalette.Primary
                                    } else {
                                        WristTunesPalette.OnSurface
                                    }
                                )
                            },
                            colors = ChipDefaults.secondaryChipColors()
                        )
                    }
                }
                if (onDownloadOrDelete != null && (isOfflineMode || !isDownloaded)) {
                    item(key = "download_or_delete") {
                        Chip(
                            onClick = {
                                onDismiss()
                                onDownloadOrDelete()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = {
                                Text(
                                    text = if (isOfflineMode) "Remove Offline" else "Download",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = if (isOfflineMode) WristTunesPalette.Error else WristTunesPalette.OnSurface
                                )
                            },
                            icon = {
                                Icon(
                                    imageVector = if (isOfflineMode) Icons.Rounded.Delete else Icons.Rounded.Download,
                                    contentDescription = null,
                                    tint = if (isOfflineMode) WristTunesPalette.Error else WristTunesPalette.Primary
                                )
                            },
                            colors = ChipDefaults.secondaryChipColors()
                        )
                    }
                }
            }
            PositionIndicator(scalingLazyListState = listState)
        }
    }
}

@Composable
private fun TrackRatingControlCard(
    currentRating: Float?,
    ratingState: TrackRatingState,
    mode: RatingControlMode,
    onSetRating: (Float?) -> Unit
) {
    val view = LocalView.current
    val normalized = TrackRatingHelper.normalize(currentRating)
    val label = TrackRatingHelper.formatLabel(normalized, mode)
    val accent = WristTunesPalette.Primary

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(WristTunesPalette.Surface)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
            .padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.caption1,
            fontWeight = FontWeight.SemiBold,
            color = if (normalized != null) accent else WristTunesPalette.OnSurfaceMuted,
            textAlign = TextAlign.Center,
            maxLines = 1
        )

        if (mode == RatingControlMode.THUMBS) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val isDisliked = ratingState == TrackRatingState.DISLIKED
                val isLiked = ratingState == TrackRatingState.LIKED
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(
                            if (isDisliked) Color.White.copy(alpha = 0.22f)
                            else WristTunesPalette.SurfaceElevated
                        )
                        .clickable(role = Role.Button) {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onSetRating(TrackRatingHelper.toggleThumbsTap(normalized, isUp = false))
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ThumbDown,
                        contentDescription = if (isDisliked) "Clear thumbs down" else "Thumbs down",
                        tint = if (isDisliked) Color.White else WristTunesPalette.OnSurfaceMuted,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(
                            if (isLiked) accent.copy(alpha = 0.26f)
                            else WristTunesPalette.SurfaceElevated
                        )
                        .clickable(role = Role.Button) {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onSetRating(TrackRatingHelper.toggleThumbsTap(normalized, isUp = true))
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ThumbUp,
                        contentDescription = if (isLiked) "Clear thumbs up" else "Thumbs up",
                        tint = if (isLiked) accent else WristTunesPalette.OnSurfaceMuted,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (starIndex in 1..5) {
                    val fill = TrackRatingHelper.starFillForSlot(normalized, starIndex)
                    val icon = when (fill) {
                        StarFill.FULL -> Icons.Rounded.Star
                        StarFill.HALF -> Icons.AutoMirrored.Rounded.StarHalf
                        StarFill.EMPTY -> Icons.Rounded.StarOutline
                    }
                    val tint = when (fill) {
                        StarFill.FULL, StarFill.HALF -> accent
                        StarFill.EMPTY -> Color.White.copy(alpha = 0.42f)
                    }
                    Box(
                        modifier = Modifier
                            .size(width = 30.dp, height = 34.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                onSetRating(TrackRatingHelper.toggleStarTap(normalized, starIndex, mode))
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = "Set $starIndex stars",
                            tint = tint,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            if (mode == RatingControlMode.FIVE_STAR_HALF) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val canDecrement = normalized != null
                    val canIncrement = normalized == null || normalized < TrackRatingHelper.MAX_RATING
                    Box(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(RoundedCornerShape(50))
                            .background(WristTunesPalette.SurfaceElevated)
                            .clickable(enabled = canDecrement, role = Role.Button) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                onSetRating(
                                    TrackRatingHelper.stepHalfStar(
                                        normalized,
                                        -TrackRatingHelper.HALF_STAR_STEP
                                    )
                                )
                            }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "-0.5",
                            style = MaterialTheme.typography.caption2,
                            fontWeight = FontWeight.SemiBold,
                            color = if (canDecrement) {
                                WristTunesPalette.OnSurface
                            } else {
                                WristTunesPalette.OnSurfaceMuted.copy(alpha = 0.4f)
                            }
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(WristTunesPalette.SurfaceElevated)
                            .clickable(enabled = normalized != null, role = Role.Button) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                onSetRating(null)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear rating",
                            tint = if (normalized != null) {
                                WristTunesPalette.OnSurface
                            } else {
                                WristTunesPalette.OnSurfaceMuted.copy(alpha = 0.4f)
                            },
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(RoundedCornerShape(50))
                            .background(WristTunesPalette.SurfaceElevated)
                            .clickable(enabled = canIncrement, role = Role.Button) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                onSetRating(
                                    TrackRatingHelper.stepHalfStar(
                                        normalized,
                                        TrackRatingHelper.HALF_STAR_STEP
                                    )
                                )
                            }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "+0.5",
                            style = MaterialTheme.typography.caption2,
                            fontWeight = FontWeight.SemiBold,
                            color = if (canIncrement) {
                                WristTunesPalette.OnSurface
                            } else {
                                WristTunesPalette.OnSurfaceMuted.copy(alpha = 0.4f)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun LteDownloadConfirmDialog(
    show: Boolean,
    trackCount: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(showDialog = show, onDismissRequest = onDismiss) {
        Alert(
            icon = {
                Icon(
                    imageVector = Icons.Rounded.CellTower,
                    contentDescription = null,
                    tint = WristTunesPalette.Secondary
                )
            },
            title = {
                Text(
                    text = "Download $trackCount on LTE?",
                    textAlign = TextAlign.Center
                )
            },
            negativeButton = {
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.secondaryButtonColors()
                ) {
                    Text("Cancel", style = MaterialTheme.typography.caption2)
                }
            },
            positiveButton = {
                Button(
                    onClick = onConfirm,
                    colors = ButtonDefaults.primaryButtonColors()
                ) {
                    Text("Download", style = MaterialTheme.typography.caption2)
                }
            }
        ) {
            Text(
                text = "Uses cellular data and battery.",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.caption3,
                color = WristTunesPalette.OnSurfaceMuted
            )
        }
    }
}

@Composable
fun SleepTimerDialog(
    show: Boolean,
    state: SleepTimerState,
    onSelectPreset: (SleepTimerPreset) -> Unit,
    onDismiss: () -> Unit
) {
    if (!show) return
    Dialog(showDialog = show, onDismissRequest = onDismiss) {
        val listState = rememberScalingLazyListState(initialCenterItemIndex = 0)
        val focusRequester = remember { FocusRequester() }
        val view = LocalView.current
        val isAmbient = rememberIsAmbient()
        LaunchedEffect(show) {
            if (show) {
                try {
                    focusRequester.requestFocus()
                } catch (_: IllegalStateException) {
                    // Focus target not attached yet.
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(WristTunesPalette.Background)
        ) {
            ScalingLazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .rotaryScrollable(
                        behavior = RotaryScrollableDefaults.behavior(scrollableState = listState),
                        focusRequester = focusRequester
                    ),
                autoCentering = null,
                anchorType = ScalingLazyListAnchorType.ItemStart,
                rotaryScrollableBehavior = null,
                contentPadding = PaddingValues(top = 26.dp, bottom = 40.dp, start = 14.dp, end = 14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                item(key = "hdr") {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "Sleep Timer",
                            style = MaterialTheme.typography.title3,
                            color = WristTunesPalette.Primary,
                            textAlign = TextAlign.Center
                        )
                        if (state.isActive) {
                            Text(
                                text = state.formattedBadge(),
                                style = MaterialTheme.typography.caption2,
                                color = WristTunesPalette.OnSurfaceMuted,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
                SleepTimerPreset.entries.forEach { preset ->
                    item(key = preset.name) {
                        ToggleChip(
                            checked = state.preset == preset,
                            onCheckedChange = {
                                performWatchHaptic(view, isAmbient)
                                onSelectPreset(preset)
                                onDismiss()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(preset.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            toggleControl = { RadioButton(selected = state.preset == preset) },
                            colors = ToggleChipDefaults.toggleChipColors()
                        )
                    }
                }
            }
            PositionIndicator(scalingLazyListState = listState)
        }
    }
}
