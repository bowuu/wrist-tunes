package io.github.wristtunes.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.RadioButtonDefaults
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import io.github.wristtunes.BuildConfig
import io.github.wristtunes.R
import io.github.wristtunes.data.model.AccentColor
import io.github.wristtunes.data.model.DownloadQuality
import io.github.wristtunes.data.model.LibrarySection
import io.github.wristtunes.data.model.OfflineStorageLimit
import io.github.wristtunes.data.model.PlayerBackgroundMode
import io.github.wristtunes.data.model.ProgressRingStyle
import io.github.wristtunes.data.model.RatingControlMode
import io.github.wristtunes.data.model.StreamQuality
import io.github.wristtunes.ui.state.UiLoadState
import io.github.wristtunes.ui.theme.WristTunesPalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun StreamQualityScreen(
    selected: StreamQuality,
    onSelect: (StreamQuality) -> Unit
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val haptics = LocalHapticFeedback.current
    val isAmbient = rememberIsAmbient()

    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            item(key = "hdr") {
                ListHeader(
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ListHeaderDefaults.minimumTopListContentPadding)
                ) {
                    Text("Stream Quality", maxLines = 1)
                }
            }
            items(StreamQuality.entries, key = { it.name }, contentType = { "radio_option" }) { preset ->
                val subtitle = when (preset) {
                    StreamQuality.EFFICIENT -> "Lower data usage"
                    StreamQuality.HIGH -> "Recommended balance"
                    StreamQuality.ORIGINAL -> "Original source file"
                }
                RadioButton(
                    selected = selected == preset,
                    onSelect = {
                        if (!isAmbient) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        onSelect(preset)
                    },
                    label = {
                        Text(
                            text = preset.label,
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = subtitle,
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 2,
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

@Composable
fun DownloadQualityScreen(
    selected: DownloadQuality,
    onSelect: (DownloadQuality) -> Unit
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val view = LocalView.current
    val isAmbient = rememberIsAmbient()

    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            item(key = "hdr") {
                ListHeader(
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ListHeaderDefaults.minimumTopListContentPadding)
                ) {
                    Text("Download Quality", maxLines = 1)
                }
            }
            items(DownloadQuality.entries, key = { it.name }, contentType = { "radio_option" }) { preset ->
                val subtitle = when (preset) {
                    DownloadQuality.EFFICIENT -> "Saves watch storage"
                    DownloadQuality.HIGH -> "Recommended balance"
                    DownloadQuality.ORIGINAL -> "Full source quality"
                }
                RadioButton(
                    selected = selected == preset,
                    onSelect = {
                        performWatchHaptic(view, isAmbient)
                        onSelect(preset)
                    },
                    label = {
                        Text(
                            text = preset.label,
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = subtitle,
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 2,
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

@Composable
fun StorageLimitScreen(
    selected: OfflineStorageLimit,
    onSelect: (OfflineStorageLimit) -> Unit
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val view = LocalView.current
    val isAmbient = rememberIsAmbient()

    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            item(key = "hdr") {
                ListHeader(
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ListHeaderDefaults.minimumTopListContentPadding)
                ) {
                    Text("Storage Limit", maxLines = 1)
                }
            }
            items(OfflineStorageLimit.entries, key = { it.name }, contentType = { "radio_option" }) { preset ->
                RadioButton(
                    selected = selected == preset,
                    onSelect = {
                        performWatchHaptic(view, isAmbient)
                        onSelect(preset)
                    },
                    label = {
                        Text(
                            text = preset.label,
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = if (preset == OfflineStorageLimit.FOUR_GB) {
                        { Text("Default", style = ListRowMetrics.SubtitleStyle, maxLines = 1) }
                    } else {
                        null
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, RadioButtonDefaults.ContentPadding.calculateTopPadding())
                )
            }
        }
    }
}

@Composable
fun AccentColorScreen(
    selected: AccentColor,
    onSelect: (AccentColor) -> Unit
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val view = LocalView.current
    val isAmbient = rememberIsAmbient()

    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            item(key = "hdr") {
                ListHeader(
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ListHeaderDefaults.minimumTopListContentPadding)
                ) {
                    Text("Accent Color", maxLines = 1)
                }
            }
            items(AccentColor.entries, key = { it.name }, contentType = { "radio_option" }) { preset ->
                RadioButton(
                    selected = selected == preset,
                    onSelect = {
                        performWatchHaptic(view, isAmbient)
                        onSelect(preset)
                    },
                    label = {
                        Text(
                            text = preset.label,
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = if (preset == AccentColor.DEFAULT) {
                        { Text("Default", style = ListRowMetrics.SubtitleStyle, maxLines = 1) }
                    } else {
                        null
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(Color(preset.primaryArgb))
                                    .border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape)
                            )
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, RadioButtonDefaults.ContentPadding.calculateTopPadding())
                )
            }
        }
    }
}

@Composable
fun PlayerBackgroundScreen(
    selected: PlayerBackgroundMode,
    onSelect: (PlayerBackgroundMode) -> Unit
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val view = LocalView.current
    val isAmbient = rememberIsAmbient()
    val accent = WristTunesPalette.Primary

    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            item(key = "hdr") {
                ListHeader(
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ListHeaderDefaults.minimumTopListContentPadding)
                ) {
                    Text("Player Background", maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
                }
            }
            items(PlayerBackgroundMode.entries, key = { it.name }, contentType = { "radio_option" }) { mode ->
                RadioButton(
                    selected = selected == mode,
                    onSelect = {
                        performWatchHaptic(view, isAmbient)
                        onSelect(mode)
                    },
                    label = {
                        Text(
                            text = mode.label,
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = mode.subtitle,
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            PlayerBackgroundSwatch(mode = mode, accent = accent)
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, RadioButtonDefaults.ContentPadding.calculateTopPadding())
                )
            }
        }
    }
}

@Composable
private fun PlayerBackgroundSwatch(
    mode: PlayerBackgroundMode,
    accent: Color
) {
    val borderBrush = Color.White.copy(alpha = 0.4f)
    when (mode) {
        PlayerBackgroundMode.PURE_BLACK -> {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(Color.Black)
                    .border(1.dp, borderBrush, CircleShape)
            )
        }
        PlayerBackgroundMode.SUBTLE_ART -> {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            0.0f to accent.copy(alpha = 0.90f),
                            0.55f to accent.copy(alpha = 0.45f),
                            1.0f to Color.Black
                        )
                    )
                    .border(1.dp, borderBrush, CircleShape)
            )
        }
        PlayerBackgroundMode.FOCUSED_ART -> {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            0.0f to accent,
                            0.55f to accent.copy(alpha = 0.72f),
                            0.95f to Color.Black
                        )
                    )
                    .border(1.dp, borderBrush, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.85f))
                )
            }
        }
    }
}

@Composable
fun ProgressRingStyleScreen(
    selected: ProgressRingStyle,
    onSelect: (ProgressRingStyle) -> Unit
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val view = LocalView.current
    val isAmbient = rememberIsAmbient()
    val accent = WristTunesPalette.Primary

    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            item(key = "hdr") {
                ListHeader(
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ListHeaderDefaults.minimumTopListContentPadding)
                ) {
                    Text("Progress Ring", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            items(ProgressRingStyle.entries, key = { it.name }, contentType = { "radio_option" }) { style ->
                RadioButton(
                    selected = selected == style,
                    onSelect = {
                        performWatchHaptic(view, isAmbient)
                        onSelect(style)
                    },
                    label = {
                        Text(
                            text = style.label,
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = style.subtitle,
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            ProgressRingSwatch(style = style, accent = accent)
                        }
                    },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, RadioButtonDefaults.ContentPadding.calculateTopPadding())
                )
            }
        }
    }
}

@Composable
internal fun ProgressRingSwatch(
    style: ProgressRingStyle,
    accent: Color
) {
    val wavePath = remember { Path() }
    Canvas(modifier = Modifier.size(20.dp)) {
        val strokeWidth = if (style == ProgressRingStyle.MINIMAL_RING) 3.dp.toPx() else 2.2.dp.toPx()
        val inset = 2.5.dp.toPx()
        val diameter = (size.minDimension - inset * 2f).coerceAtLeast(1f)
        val radius = diameter / 2f
        val cx = size.width / 2f
        val cy = size.height / 2f
        val topLeft = Offset(cx - radius, cy - radius)
        val arcSize = Size(diameter, diameter)
        val trackColor = Color.White.copy(alpha = 0.28f)

        drawArc(
            color = trackColor,
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth)
        )

        val sweep = 215f
        if (style == ProgressRingStyle.WAVE_RING) {
            val amp = 1.2.dp.toPx()
            val waveStroke = 1.9.dp.toPx()
            wavePath.reset()
            var deg = 0f
            var first = true
            while (deg <= sweep - 12f) {
                val theta = (-90.0 + deg) * PI / 180.0
                val wave = sin((deg / 360.0) * 2.0 * PI * 8.0)
                val r = radius + (amp * wave).toFloat()
                val px = cx + (r * cos(theta)).toFloat()
                val py = cy + (r * sin(theta)).toFloat()
                if (first) {
                    wavePath.moveTo(px, py)
                    first = false
                } else {
                    wavePath.lineTo(px, py)
                }
                deg += 6f
            }
            drawPath(
                path = wavePath,
                color = accent,
                style = Stroke(width = waveStroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        } else {
            drawArc(
                color = accent,
                startAngle = -90f,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
        }

        val angle = (-90.0 + sweep) * PI / 180.0
        val cosA = cos(angle).toFloat()
        val sinA = sin(angle).toFloat()
        when (style) {
            ProgressRingStyle.CLASSIC_DOT -> {
                drawCircle(
                    color = Color.White,
                    radius = 2.4.dp.toPx(),
                    center = Offset(cx + radius * cosA, cy + radius * sinA)
                )
            }
            ProgressRingStyle.CLASSIC_FLAT, ProgressRingStyle.WAVE_RING -> {
                val halfLen = 2.8.dp.toPx()
                drawLine(
                    color = Color.White,
                    start = Offset(cx + (radius - halfLen) * cosA, cy + (radius - halfLen) * sinA),
                    end = Offset(cx + (radius + halfLen) * cosA, cy + (radius + halfLen) * sinA),
                    strokeWidth = 1.8.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
            ProgressRingStyle.MINIMAL_RING -> Unit
        }
    }
}

@Composable
fun RatingControlModeScreen(
    selected: RatingControlMode,
    onSelect: (RatingControlMode) -> Unit
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val view = LocalView.current
    val isAmbient = rememberIsAmbient()

    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            item(key = "hdr") {
                ListHeader(
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ListHeaderDefaults.minimumTopListContentPadding)
                ) {
                    Text("Rating Control", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            items(RatingControlMode.entries, key = { it.name }, contentType = { "radio_option" }) { mode ->
                RadioButton(
                    selected = selected == mode,
                    onSelect = {
                        performWatchHaptic(view, isAmbient)
                        onSelect(mode)
                    },
                    label = {
                        Text(
                            text = mode.label,
                            style = ListRowMetrics.TitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = mode.subtitle,
                            style = ListRowMetrics.SubtitleStyle,
                            maxLines = 2,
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

@Composable
fun MusicLibraryPickerScreen(
    state: UiLoadState<List<LibrarySection>>,
    activeSectionId: String,
    onRetry: () -> Unit,
    onSelect: (LibrarySection) -> Unit
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val view = LocalView.current
    val isAmbient = rememberIsAmbient()

    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            item(key = "hdr") {
                ListHeader(
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ListHeaderDefaults.minimumTopListContentPadding)
                ) {
                    Text("Music Library", maxLines = 1)
                }
            }
            when (state) {
                UiLoadState.Idle, UiLoadState.Loading -> item(key = "loading") { LoadingStateItem("Loading libraries…") }
                is UiLoadState.Error -> item(key = "error") {
                    ErrorStateItem(
                        message = state.message,
                        actionLabel = "Retry",
                        onAction = onRetry
                    )
                }
                is UiLoadState.Loaded -> {
                    if (state.data.isEmpty()) {
                        item(key = "empty") { EmptyStateItem("No music libraries found.") }
                    } else {
                        items(state.data, key = { it.id }, contentType = { "radio_option" }) { section ->
                            val isSelected = section.id == activeSectionId
                            RadioButton(
                                selected = isSelected,
                                onSelect = {
                                    performWatchHaptic(view, isAmbient)
                                    onSelect(section)
                                },
                                label = {
                                    Text(
                                        text = section.title,
                                        style = ListRowMetrics.TitleStyle,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                secondaryLabel = if (isSelected) {
                                    { Text("Active", style = ListRowMetrics.SubtitleStyle, maxLines = 1) }
                                } else {
                                    null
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
}

@Composable
fun AboutScreen() {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()

    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item(key = "hdr") {
                ListHeader(
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.m3ItemModifier(this, transformationSpec, ListHeaderDefaults.minimumTopListContentPadding)
                ) {
                    Text("About", maxLines = 1)
                }
            }
            item(key = "version") {
                Text(
                    text = "WristTunes v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.titleMedium,
                    color = WristTunesPalette.Primary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.m3ContentModifier(this, transformationSpec, 2.dp)
                )
            }
            item(key = "license") {
                Text(
                    text = "Open-source audio client (MIT License).",
                    style = MaterialTheme.typography.bodySmall,
                    color = WristTunesPalette.OnSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.m3ContentModifier(this, transformationSpec, 2.dp)
                        .padding(horizontal = 12.dp)
                )
            }
            item(key = "disclaimer") {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.disclaimer_text),
                    style = MaterialTheme.typography.bodyExtraSmall,
                    color = WristTunesPalette.OnSurfaceMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.m3ContentModifier(this, transformationSpec, 2.dp)
                        .padding(start = 22.dp, end = 22.dp, bottom = 14.dp)
                )
            }
        }
    }
}
