package io.github.wristtunes.ui.screens

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.AmbientMode
import androidx.wear.compose.foundation.LocalAmbientModeManager
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ButtonGroup
import androidx.wear.compose.material3.Dialog
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.LocalContentColor
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.RadioButtonDefaults
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.TransformationSpec
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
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

internal object ListRowMetrics {
    val ItemSpacing = 4.dp
    val TrackRowContentPadding = PaddingValues(start = 10.dp, end = 12.dp, top = 6.dp, bottom = 6.dp)
    val TrailingActionRowContentPadding = PaddingValues(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
    val TrackArtworkSize = 28.dp
    val CollectionArtworkSize = 34.dp
    val ArtworkCornerRadius = 10.dp
    val MetaIconSize = 11.dp
    val MetaIconGap = 3.dp
    val MenuIconBoxSize = 24.dp
    val MenuIconSize = 22.dp

    val TitleStyle: TextStyle
        @Composable @ReadOnlyComposable get() = MaterialTheme.typography.titleSmall

    val SubtitleStyle: TextStyle
        @Composable @ReadOnlyComposable get() = MaterialTheme.typography.bodySmall

    val CaptionStyle: TextStyle
        @Composable @ReadOnlyComposable get() = MaterialTheme.typography.bodyExtraSmall
}

internal fun Modifier.m3ItemModifier(
    scope: TransformingLazyColumnItemScope,
    transformationSpec: TransformationSpec,
    minVerticalPadding: Dp
): Modifier = with(scope) {
    this@m3ItemModifier
        .fillMaxWidth()
        .transformedHeight(scope, transformationSpec)
        .minimumVerticalContentPadding(minVerticalPadding)
}

internal fun Modifier.m3ContentModifier(
    scope: TransformingLazyColumnItemScope,
    transformationSpec: TransformationSpec,
    minVerticalPadding: Dp = ListRowMetrics.ItemSpacing
): Modifier = with(scope) {
    this@m3ContentModifier
        .fillMaxWidth()
        .transformedHeight(scope, transformationSpec)
        .minimumVerticalContentPadding(minVerticalPadding)
        .graphicsLayer {
            with(transformationSpec) {
                applyContainerTransformation(scrollProgress)
            }
        }
}

/**
 * Renders `"Primary · Trailing"` inside a [Row] where [primaryText] shrinks and ellipsizes via
 * `Modifier.weight(1f, fill = false)` while [trailingText] (duration, year, track count, codec)
 * never wraps or truncates off screen.
 */
@Composable
internal fun SecondaryMetaRow(
    primaryText: String,
    trailingText: String?,
    modifier: Modifier = Modifier,
    color: Color = LocalContentColor.current,
    style: TextStyle = MaterialTheme.typography.bodySmall,
    separator: String = " · ",
    leadingContent: (@Composable RowScope.() -> Unit)? = null
) {
    val cleanPrimary = primaryText.trim()
    val cleanTrailing = trailingText?.takeIf { it.isNotBlank() }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leadingContent != null) {
            leadingContent()
        }
        if (cleanPrimary.isNotEmpty()) {
            Text(
                text = cleanPrimary,
                style = style,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
        }
        if (cleanTrailing != null) {
            Text(
                text = if (cleanPrimary.isNotEmpty()) "$separator$cleanTrailing" else cleanTrailing,
                style = style,
                color = color,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
internal fun WatchConfirmAlertDialog(
    show: Boolean,
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    icon: (@Composable () -> Unit)? = null,
    destructive: Boolean = false
) {
    AlertDialog(
        visible = show,
        onDismissRequest = onDismiss,
        icon = icon,
        title = {
            Text(
                text = title,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Text(
                text = message,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall,
                color = WristTunesPalette.OnSurfaceMuted
            )
        },
        confirmButton = {
            AlertDialogDefaults.ConfirmButton(
                onClick = onConfirm,
                colors = if (destructive) {
                    IconButtonDefaults.filledIconButtonColors(
                        containerColor = WristTunesPalette.Error,
                        contentColor = WristTunesPalette.OnError
                    )
                } else {
                    IconButtonDefaults.filledIconButtonColors()
                }
            )
        },
        dismissButton = {
            AlertDialogDefaults.DismissButton(onClick = onDismiss)
        }
    )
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
            .clip(RoundedCornerShape(ListRowMetrics.ArtworkCornerRadius))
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
                    .clip(RoundedCornerShape(ListRowMetrics.ArtworkCornerRadius))
            )
        }
    }
}

internal val DefaultSmallProgressStrokeWidth = 2.5.dp
internal val DefaultSmallProgressTrackColor = Color.White.copy(alpha = 0.20f)
private const val SMALL_SPINNER_ARC_SWEEP_DEG = 100f
private const val SMALL_SPINNER_ROTATION_DURATION_MS = 1000

/**
 * Clamps a progress fraction into `[0f, 1f]`, mapping non-finite values (`NaN`/`Infinity`) to `0f`.
 */
internal fun clampProgressFraction(progress: Float): Float =
    if (progress.isFinite()) progress.coerceIn(0f, 1f) else 0f

/**
 * Crisp determinate circular progress icon for small Wear OS buttons/rings (16dp-46dp).
 * Draws directly via Canvas with zero M3 segmented gap so 1%-99% visibly fills clockwise
 * from 12 o'clock (-90f) in the active accent color over a subtle neutral grey track.
 */
@Composable
internal fun SmallCircularProgress(
    progress: Float,
    modifier: Modifier = Modifier,
    indicatorColor: Color = WristTunesPalette.Primary,
    trackColor: Color = DefaultSmallProgressTrackColor,
    strokeWidth: Dp = DefaultSmallProgressStrokeWidth
) {
    val clamped = clampProgressFraction(progress)
    Canvas(modifier = modifier.progressSemantics(clamped)) {
        val strokePx = strokeWidth.toPx()
        val inset = strokePx / 2f
        val minDim = minOf(size.width, size.height)
        val diameter = (minDim - strokePx).coerceAtLeast(0f)
        if (diameter <= 0f) return@Canvas
        val topLeft = Offset(
            x = inset + (size.width - minDim) / 2f,
            y = inset + (size.height - minDim) / 2f
        )
        val arcSize = Size(diameter, diameter)
        drawArc(
            color = trackColor,
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokePx)
        )
        if (clamped > 0f) {
            drawArc(
                color = indicatorColor,
                startAngle = -90f,
                sweepAngle = clamped * 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }
    }
}

/**
 * Crisp indeterminate spinner for small Wear OS buttons and inline loading states.
 * Halts rotation and skips allocating an infinite transition while in Ambient Mode.
 */
@Composable
internal fun SmallIndeterminateSpinner(
    modifier: Modifier = Modifier,
    indicatorColor: Color = WristTunesPalette.Primary,
    trackColor: Color = DefaultSmallProgressTrackColor,
    strokeWidth: Dp = DefaultSmallProgressStrokeWidth
) {
    val isAmbient = rememberIsAmbient()
    val rotationDeg = if (isAmbient) {
        0f
    } else {
        val transition = rememberInfiniteTransition(label = "small_spinner")
        val animatedAngle by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = SMALL_SPINNER_ROTATION_DURATION_MS,
                    easing = LinearEasing
                ),
                repeatMode = RepeatMode.Restart
            ),
            label = "small_spinner_rotation"
        )
        animatedAngle
    }

    Canvas(modifier = modifier.progressSemantics()) {
        val strokePx = strokeWidth.toPx()
        val inset = strokePx / 2f
        val minDim = minOf(size.width, size.height)
        val diameter = (minDim - strokePx).coerceAtLeast(0f)
        if (diameter <= 0f) return@Canvas
        val topLeft = Offset(
            x = inset + (size.width - minDim) / 2f,
            y = inset + (size.height - minDim) / 2f
        )
        val arcSize = Size(diameter, diameter)
        drawArc(
            color = trackColor,
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokePx)
        )
        drawArc(
            color = indicatorColor,
            startAngle = -90f + rotationDeg,
            sweepAngle = SMALL_SPINNER_ARC_SWEEP_DEG,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokePx, cap = StrokeCap.Round)
        )
    }
}

@Composable
fun LoadingStateItem(label: String = "Loading…") {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        SmallIndeterminateSpinner(
            modifier = Modifier.size(28.dp),
            strokeWidth = DefaultSmallProgressStrokeWidth
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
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
            style = MaterialTheme.typography.bodySmall,
            color = WristTunesPalette.Error,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(8.dp))
        FilledTonalButton(
            onClick = onAction,
            label = {
                Text(
                    text = actionLabel,
                    style = ListRowMetrics.TitleStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.IconSize)
                )
            }
        )
    }
}

@Composable
fun EmptyStateItem(message: String) {
    Text(
        text = message,
        style = MaterialTheme.typography.bodySmall,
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
    val transformationSpec = rememberTransformationSpec()
    AlertDialog(
        visible = show,
        onDismissRequest = onDismiss,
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
        text = {
            Text(
                text = "Connect headphones to avoid speaker audio.",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall,
                color = WristTunesPalette.OnSurfaceMuted
            )
        },
        edgeButton = {
            AlertDialogDefaults.EdgeButton(
                onClick = onDismiss,
                colors = ButtonDefaults.filledTonalButtonColors()
            ) {
                Text("Cancel", maxLines = 1)
            }
        },
        transformationSpec = transformationSpec
    ) {
        item(key = "connect_bt") {
            Button(
                onClick = {
                    onDismiss()
                    onConnectBluetooth()
                },
                label = {
                    Text(
                        text = "Connect BT",
                        style = ListRowMetrics.TitleStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.Bluetooth,
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.IconSize)
                    )
                },
                transformation = SurfaceTransformation(transformationSpec),
                modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
            )
        }
        item(key = "use_speaker") {
            FilledTonalButton(
                onClick = onPlayOnSpeaker,
                label = {
                    Text(
                        text = "Use Speaker",
                        style = ListRowMetrics.TitleStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                icon = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.IconSize)
                    )
                },
                transformation = SurfaceTransformation(transformationSpec),
                modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
            )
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
    Dialog(visible = show, onDismissRequest = onDismiss) {
        val listState = rememberTransformingLazyColumnState()
        val transformationSpec = rememberTransformationSpec()
        val isAmbient = rememberIsAmbient()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(WristTunesPalette.Background)
        ) {
            if (!isAmbient) {
                PlayerBackdrop(
                    artworkModel = artworkModel,
                    backgroundMode = backgroundMode,
                    isAuthReady = isAuthReady,
                    dimForOverlay = true
                )
            }

            ScreenScaffold(
                scrollState = listState,
                contentPadding = PaddingValues(top = 24.dp, bottom = 44.dp, start = 12.dp, end = 12.dp)
            ) { contentPadding ->
                TransformingLazyColumn(
                    state = listState,
                    contentPadding = contentPadding,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxSize()
                ) {
                    item(key = "header") {
                        Column(
                            modifier = Modifier
                                .m3ContentModifier(this, transformationSpec, 4.dp)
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
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = WristTunesPalette.OnBackground,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (artist.isNotBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = artist,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = WristTunesPalette.Primary,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (album.isNotBlank() || formatBadge.isNotBlank()) {
                                Spacer(modifier = Modifier.height(1.dp))
                                SecondaryMetaRow(
                                    primaryText = album,
                                    trailingText = formatBadge,
                                    color = WristTunesPalette.OnSurfaceMuted,
                                    style = MaterialTheme.typography.bodyExtraSmall
                                )
                            }
                        }
                    }
                    if (hasServerCredentials && hasAlbumKey && onGoToAlbum != null) {
                        item(key = "go_to_album") {
                            FilledTonalButton(
                                onClick = {
                                    onDismiss()
                                    onGoToAlbum()
                                },
                                label = {
                                    Text(
                                        text = "Go to Album",
                                        style = ListRowMetrics.TitleStyle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                icon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Album,
                                        contentDescription = null,
                                        modifier = Modifier.size(ButtonDefaults.IconSize)
                                    )
                                },
                                transformation = SurfaceTransformation(transformationSpec),
                                modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                            )
                        }
                    }
                    if (hasServerCredentials && hasArtistKey && onGoToArtist != null) {
                        item(key = "go_to_artist") {
                            FilledTonalButton(
                                onClick = {
                                    onDismiss()
                                    onGoToArtist()
                                },
                                label = {
                                    Text(
                                        text = "Go to Artist",
                                        style = ListRowMetrics.TitleStyle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                icon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Person,
                                        contentDescription = null,
                                        modifier = Modifier.size(ButtonDefaults.IconSize)
                                    )
                                },
                                transformation = SurfaceTransformation(transformationSpec),
                                modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                            )
                        }
                    }
                    if (ratingControlMode != RatingControlMode.HIDDEN) {
                        item(key = "rating") {
                            TrackRatingControlCard(
                                currentRating = currentRating,
                                ratingState = ratingState,
                                mode = ratingControlMode,
                                onSetRating = onSetRating,
                                modifier = Modifier.m3ContentModifier(this, transformationSpec, 4.dp)
                            )
                        }
                    }
                    if (hasServerCredentials) {
                        item(key = "radio") {
                            FilledTonalButton(
                                onClick = {
                                    onDismiss()
                                    onStartTrackRadio()
                                },
                                label = {
                                    Text(
                                        text = "Track Radio",
                                        style = ListRowMetrics.TitleStyle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                icon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Radio,
                                        contentDescription = null,
                                        tint = WristTunesPalette.Primary,
                                        modifier = Modifier.size(ButtonDefaults.IconSize)
                                    )
                                },
                                transformation = SurfaceTransformation(transformationSpec),
                                modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                            )
                        }
                        item(key = "similar_tracks") {
                            FilledTonalButton(
                                onClick = {
                                    onDismiss()
                                    onOpenSimilarTracks()
                                },
                                label = {
                                    Text(
                                        text = "Similar Tracks",
                                        style = ListRowMetrics.TitleStyle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                icon = {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = WristTunesPalette.Primary,
                                        modifier = Modifier.size(ButtonDefaults.IconSize)
                                    )
                                },
                                transformation = SurfaceTransformation(transformationSpec),
                                modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                            )
                        }
                        if (hasAlbumKey) {
                            item(key = "similar_albums") {
                                FilledTonalButton(
                                    onClick = {
                                        onDismiss()
                                        onOpenSimilarAlbums()
                                    },
                                    label = {
                                        Text(
                                            text = "Similar Albums",
                                            style = ListRowMetrics.TitleStyle,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Album,
                                            contentDescription = null,
                                            modifier = Modifier.size(ButtonDefaults.IconSize)
                                        )
                                    },
                                    transformation = SurfaceTransformation(transformationSpec),
                                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                                )
                            }
                        }
                    }
                    if (onOpenQueue != null) {
                        item(key = "up_next_queue") {
                            FilledTonalButton(
                                onClick = {
                                    onDismiss()
                                    onOpenQueue()
                                },
                                label = {
                                    Text(
                                        text = "Up Next",
                                        style = ListRowMetrics.TitleStyle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                icon = {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                        contentDescription = null,
                                        tint = WristTunesPalette.Primary,
                                        modifier = Modifier.size(ButtonDefaults.IconSize)
                                    )
                                },
                                transformation = SurfaceTransformation(transformationSpec),
                                modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                            )
                        }
                    }
                    if (onOpenSleepTimer != null) {
                        item(key = "sleep_timer") {
                            FilledTonalButton(
                                onClick = {
                                    onDismiss()
                                    onOpenSleepTimer()
                                },
                                label = {
                                    Text(
                                        text = "Sleep Timer",
                                        style = ListRowMetrics.TitleStyle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                secondaryLabel = if (sleepTimerState.isActive) {
                                    {
                                        Text(
                                            text = sleepTimerState.formattedBadge(),
                                            style = ListRowMetrics.SubtitleStyle,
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
                                        modifier = Modifier.size(ButtonDefaults.IconSize)
                                    )
                                },
                                transformation = SurfaceTransformation(transformationSpec),
                                modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                            )
                        }
                    }
                    if (onDownloadOrDelete != null && (isOfflineMode || !isDownloaded)) {
                        item(key = "download_or_delete") {
                            FilledTonalButton(
                                onClick = {
                                    onDismiss()
                                    onDownloadOrDelete()
                                },
                                label = {
                                    Text(
                                        text = if (isOfflineMode) "Remove Offline" else "Download",
                                        style = ListRowMetrics.TitleStyle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = if (isOfflineMode) WristTunesPalette.Error else WristTunesPalette.OnSurface
                                    )
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (isOfflineMode) Icons.Rounded.Delete else Icons.Rounded.Download,
                                        contentDescription = null,
                                        tint = if (isOfflineMode) WristTunesPalette.Error else WristTunesPalette.Primary,
                                        modifier = Modifier.size(ButtonDefaults.IconSize)
                                    )
                                },
                                transformation = SurfaceTransformation(transformationSpec),
                                modifier = Modifier.m3ItemModifier(this, transformationSpec, ButtonDefaults.minimumVerticalListContentPadding)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackRatingControlCard(
    currentRating: Float?,
    ratingState: TrackRatingState,
    mode: RatingControlMode,
    onSetRating: (Float?) -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val isAmbient = rememberIsAmbient()
    val indication = LocalIndication.current
    val normalized = TrackRatingHelper.normalize(currentRating)
    val label = TrackRatingHelper.formatLabel(normalized, mode)
    val accent = WristTunesPalette.Primary

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(WristTunesPalette.Surface)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(20.dp))
            .padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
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
                            performWatchHaptic(view, isAmbient)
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
                            performWatchHaptic(view, isAmbient)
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
                            .size(width = 30.dp, height = 40.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button) {
                                performWatchHaptic(view, isAmbient)
                                onSetRating(TrackRatingHelper.toggleStarTap(normalized, starIndex, mode))
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = if (starIndex == 1) "Set 1 star" else "Set $starIndex stars",
                            tint = tint,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            if (mode == RatingControlMode.FIVE_STAR_HALF) {
                val canDecrement = normalized != null
                val canIncrement = normalized == null || normalized < TrackRatingHelper.MAX_RATING
                val minusInteraction = remember { MutableInteractionSource() }
                val clearInteraction = remember { MutableInteractionSource() }
                val plusInteraction = remember { MutableInteractionSource() }

                ButtonGroup(
                    modifier = Modifier.fillMaxWidth(),
                    spacing = 6.dp,
                    expansionWidth = 8.dp,
                    contentPadding = PaddingValues(horizontal = 2.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .minWidth(36.dp)
                            .animateWidth(minusInteraction)
                            .height(34.dp)
                            .clip(RoundedCornerShape(50))
                            .background(WristTunesPalette.SurfaceElevated)
                            .clickable(
                                interactionSource = minusInteraction,
                                indication = indication,
                                enabled = canDecrement,
                                role = Role.Button
                            ) {
                                performWatchHaptic(view, isAmbient)
                                onSetRating(
                                    TrackRatingHelper.stepHalfStar(
                                        normalized,
                                        -TrackRatingHelper.HALF_STAR_STEP
                                    )
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "-0.5",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (canDecrement) {
                                WristTunesPalette.OnSurface
                            } else {
                                WristTunesPalette.OnSurfaceMuted.copy(alpha = 0.4f)
                            },
                            maxLines = 1
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(0.75f)
                            .minWidth(28.dp)
                            .animateWidth(clearInteraction)
                            .height(34.dp)
                            .clip(CircleShape)
                            .background(WristTunesPalette.SurfaceElevated)
                            .clickable(
                                interactionSource = clearInteraction,
                                indication = indication,
                                enabled = normalized != null,
                                role = Role.Button
                            ) {
                                performWatchHaptic(view, isAmbient)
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
                            .weight(1f)
                            .minWidth(36.dp)
                            .animateWidth(plusInteraction)
                            .height(34.dp)
                            .clip(RoundedCornerShape(50))
                            .background(WristTunesPalette.SurfaceElevated)
                            .clickable(
                                interactionSource = plusInteraction,
                                indication = indication,
                                enabled = canIncrement,
                                role = Role.Button
                            ) {
                                performWatchHaptic(view, isAmbient)
                                onSetRating(
                                    TrackRatingHelper.stepHalfStar(
                                        normalized,
                                        TrackRatingHelper.HALF_STAR_STEP
                                    )
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "+0.5",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (canIncrement) {
                                WristTunesPalette.OnSurface
                            } else {
                                WristTunesPalette.OnSurfaceMuted.copy(alpha = 0.4f)
                            },
                            maxLines = 1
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
    WatchConfirmAlertDialog(
        show = show,
        title = "Download $trackCount on LTE?",
        message = "Uses cellular data and battery.",
        icon = {
            Icon(
                imageVector = Icons.Rounded.CellTower,
                contentDescription = null,
                tint = WristTunesPalette.Primary
            )
        },
        onConfirm = onConfirm,
        onDismiss = onDismiss
    )
}

@Composable
fun SleepTimerDialog(
    show: Boolean,
    state: SleepTimerState,
    onSelectPreset: (SleepTimerPreset) -> Unit,
    onDismiss: () -> Unit
) {
    if (!show) return
    Dialog(visible = show, onDismissRequest = onDismiss) {
        val listState = rememberTransformingLazyColumnState()
        val transformationSpec = rememberTransformationSpec()
        val view = LocalView.current
        val isAmbient = rememberIsAmbient()

        ScreenScaffold(
            scrollState = listState,
            contentPadding = PaddingValues(top = 24.dp, bottom = 36.dp, start = 12.dp, end = 12.dp)
        ) { contentPadding ->
            TransformingLazyColumn(
                state = listState,
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxSize()
                    .background(WristTunesPalette.Background)
            ) {
                item(key = "hdr") {
                    ListHeader(
                        transformation = SurfaceTransformation(transformationSpec),
                        modifier = Modifier.m3ItemModifier(this, transformationSpec, ListHeaderDefaults.minimumTopListContentPadding)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "Sleep Timer",
                                style = MaterialTheme.typography.titleMedium,
                                color = WristTunesPalette.Primary,
                                textAlign = TextAlign.Center
                            )
                            if (state.isActive) {
                                Text(
                                    text = state.formattedBadge(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = WristTunesPalette.OnSurfaceMuted,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
                SleepTimerPreset.entries.forEach { preset ->
                    item(key = preset.name) {
                        RadioButton(
                            selected = state.preset == preset,
                            onSelect = {
                                performWatchHaptic(view, isAmbient)
                                onSelectPreset(preset)
                                onDismiss()
                            },
                            label = {
                                Text(
                                    text = preset.label,
                                    style = ListRowMetrics.TitleStyle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            transformation = SurfaceTransformation(transformationSpec),
                            modifier = Modifier.m3ItemModifier(this, transformationSpec, RadioButtonDefaults.ContentPadding.calculateTopPadding())
                        )
                    }
                }
            }
        }
    }
}
