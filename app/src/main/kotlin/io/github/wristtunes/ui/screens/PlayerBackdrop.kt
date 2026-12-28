package io.github.wristtunes.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.transformations
import coil3.size.Size
import coil3.transform.Transformation
import io.github.wristtunes.data.api.MediaUrlBuilder
import io.github.wristtunes.data.model.PlayerBackgroundMode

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
    // Key by backgroundMode so switching between SUBTLE_ART and FOCUSED_ART immediately
    // disposes the previous AsyncImagePainter and drawWithCache scrim with zero stale frames.
    key(backgroundMode) {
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
            // Zero-allocation cached gradient scrims tuned for Ambient Glow and
            // Album Art backdrops so artwork colors & details stand out while text stays crisp.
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
}

/**
 * Pure, JVM-testable low-cost pixel processor for the **Ambient Glow**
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
