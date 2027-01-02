package io.github.wristtunes.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.ThumbUpOffAlt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Icon
import io.github.wristtunes.data.model.RatingControlMode
import io.github.wristtunes.data.model.TrackRatingState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Custom rounded-loop Repeat and smooth S-curve Shuffle vector icons.
 */
object PlayerIcons {

    val Repeat: ImageVector by lazy {
        ImageVector.Builder(
            name = "WristTunesRepeat",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(14f, 5.5f)
                horizontalLineTo(17.75f)
                arcTo(2.75f, 2.75f, 0f, isMoreThanHalf = false, isPositiveArc = true, 20.5f, 8.25f)
                verticalLineTo(15.75f)
                arcTo(2.75f, 2.75f, 0f, isMoreThanHalf = false, isPositiveArc = true, 17.75f, 18.5f)
                horizontalLineTo(6.25f)
                arcTo(2.75f, 2.75f, 0f, isMoreThanHalf = false, isPositiveArc = true, 3.5f, 15.75f)
                verticalLineTo(8.25f)
                arcTo(2.75f, 2.75f, 0f, isMoreThanHalf = false, isPositiveArc = true, 6.25f, 5.5f)
                horizontalLineTo(10.25f)
            }
            path(
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(7.5f, 2.5f)
                lineTo(10.75f, 5.5f)
                lineTo(7.5f, 8.5f)
            }
        }.build()
    }

    val RepeatOne: ImageVector by lazy {
        ImageVector.Builder(
            name = "WristTunesRepeatOne",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(14f, 5.5f)
                horizontalLineTo(17.75f)
                arcTo(2.75f, 2.75f, 0f, isMoreThanHalf = false, isPositiveArc = true, 20.5f, 8.25f)
                verticalLineTo(15.75f)
                arcTo(2.75f, 2.75f, 0f, isMoreThanHalf = false, isPositiveArc = true, 17.75f, 18.5f)
                horizontalLineTo(6.25f)
                arcTo(2.75f, 2.75f, 0f, isMoreThanHalf = false, isPositiveArc = true, 3.5f, 15.75f)
                verticalLineTo(8.25f)
                arcTo(2.75f, 2.75f, 0f, isMoreThanHalf = false, isPositiveArc = true, 6.25f, 5.5f)
                horizontalLineTo(10.25f)
            }
            path(
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(7.5f, 2.5f)
                lineTo(10.75f, 5.5f)
                lineTo(7.5f, 8.5f)
            }
            path(
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(11.75f, 10.75f)
                lineTo(13.25f, 9.5f)
                verticalLineTo(14.75f)
            }
        }.build()
    }

    val Shuffle: ImageVector by lazy {
        ImageVector.Builder(
            name = "WristTunesShuffle",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(3.5f, 7f)
                horizontalLineTo(5f)
                curveTo(8.5f, 7f, 11f, 17f, 14.5f, 17f)
                horizontalLineTo(20f)
            }
            path(
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(3.5f, 17f)
                horizontalLineTo(5f)
                curveTo(8.5f, 17f, 11f, 7f, 14.5f, 7f)
                horizontalLineTo(20f)
            }
            path(
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(16.75f, 3.75f)
                lineTo(20.25f, 7f)
                lineTo(16.75f, 10.25f)
            }
            path(
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(16.75f, 13.75f)
                lineTo(20.25f, 17f)
                lineTo(16.75f, 20.25f)
            }
        }.build()
    }
}

/**
 * Solid star with a crisp transparent diagonal cutout and slash bar.
 * Uses [PathOperation.Difference] so it renders cleanly on both pure black and blurred backdrops.
 */
@Composable
fun SlashedStarIcon(
    contentDescription: String?,
    tint: Color,
    modifier: Modifier = Modifier
) {
    val starPath = remember { Path() }
    val gapPath = remember { Path() }
    val starCutPath = remember { Path() }
    val semanticsModifier = if (contentDescription != null) {
        modifier.semantics { this.contentDescription = contentDescription }
    } else {
        modifier
    }

    Canvas(modifier = semanticsModifier) {
        val w = size.width
        val h = size.height
        val s = minOf(w, h) / 24f
        val ox = (w - 24f * s) / 2f
        val oy = (h - 24f * s) / 2f

        val cx = ox + 12f * s
        val cy = oy + 12.2f * s
        val outerR = 9.4f * s
        val innerR = 4.05f * s

        starPath.reset()
        for (i in 0 until 10) {
            val angle = (-90.0 + i * 36.0) * PI / 180.0
            val r = if (i % 2 == 0) outerR else innerR
            val px = cx + (r * cos(angle)).toFloat()
            val py = cy + (r * sin(angle)).toFloat()
            if (i == 0) starPath.moveTo(px, py) else starPath.lineTo(px, py)
        }
        starPath.close()

        // Diagonal gap running bottom-left -> top-right (~45 deg) separating the star halves.
        val halfGap = 2.15f * s
        val x1 = ox + 2.5f * s
        val y1 = oy + 21.5f * s
        val x2 = ox + 21.5f * s
        val y2 = oy + 2.5f * s
        // Perpendicular unit normal for (x2-x1, y2-y1) = (19, -19) -> (1/sqrt2, 1/sqrt2)
        val nx = 0.70710677f * halfGap
        val ny = 0.70710677f * halfGap

        gapPath.reset()
        gapPath.moveTo(x1 - nx, y1 - ny)
        gapPath.lineTo(x2 - nx, y2 - ny)
        gapPath.lineTo(x2 + nx, y2 + ny)
        gapPath.lineTo(x1 + nx, y1 + ny)
        gapPath.close()

        starCutPath.reset()
        starCutPath.op(starPath, gapPath, PathOperation.Difference)
        drawPath(path = starCutPath, color = tint)

        // Centered diagonal slash bar forming a crossed-out dislike star glyph.
        drawLine(
            color = tint,
            start = Offset(ox + 4.4f * s, oy + 19.6f * s),
            end = Offset(ox + 19.6f * s, oy + 4.4f * s),
            strokeWidth = 1.85f * s,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun TrackRatingIcon(
    state: TrackRatingState,
    contentDescription: String?,
    tint: Color,
    modifier: Modifier = Modifier
) {
    when (state) {
        TrackRatingState.UNRATED -> Icon(
            imageVector = Icons.Rounded.StarOutline,
            contentDescription = contentDescription,
            tint = tint,
            modifier = modifier
        )
        TrackRatingState.LIKED -> Icon(
            imageVector = Icons.Rounded.Star,
            contentDescription = contentDescription,
            tint = tint,
            modifier = modifier
        )
        TrackRatingState.DISLIKED -> SlashedStarIcon(
            contentDescription = contentDescription,
            tint = tint,
            modifier = modifier
        )
    }
}

@Composable
fun TrackRatingIconForMode(
    state: TrackRatingState,
    mode: RatingControlMode,
    contentDescription: String?,
    tint: Color,
    modifier: Modifier = Modifier
) {
    if (mode == RatingControlMode.THUMBS) {
        val vector = when (state) {
            TrackRatingState.UNRATED -> Icons.Rounded.ThumbUpOffAlt
            TrackRatingState.LIKED -> Icons.Rounded.ThumbUp
            TrackRatingState.DISLIKED -> Icons.Rounded.ThumbDown
        }
        Icon(
            imageVector = vector,
            contentDescription = contentDescription,
            tint = tint,
            modifier = modifier
        )
    } else {
        TrackRatingIcon(
            state = state,
            contentDescription = contentDescription,
            tint = tint,
            modifier = modifier
        )
    }
}
