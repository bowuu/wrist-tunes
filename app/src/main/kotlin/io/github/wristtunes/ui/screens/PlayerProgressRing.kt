package io.github.wristtunes.ui.screens

import android.graphics.Paint
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import io.github.wristtunes.playback.PlaybackPositionState
import io.github.wristtunes.ui.theme.WristTunesPalette
import io.github.wristtunes.ui.util.PlayerSeekDialHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

@Composable
internal fun SmoothMarqueeText(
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
internal fun PlayerCircularPlayButton(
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
        // Transparent circular play/pause target with crisp icon.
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
