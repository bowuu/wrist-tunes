package io.github.wristtunes.ui.util

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder

/**
 * Generates crisp, un-blurred QR code matrices and Android bitmaps via `zxing:core`.
 * [generateQrMatrix] is pure JVM with zero Android framework dependency for fast unit testing.
 */
object QrCodeBitmap {
    const val DEFAULT_QUIET_ZONE_MODULES = 2

    fun generateQrMatrix(
        content: String,
        quietZoneModules: Int = DEFAULT_QUIET_ZONE_MODULES
    ): Array<BooleanArray> {
        require(content.isNotBlank()) { "QR content must not be blank" }
        val quiet = quietZoneModules.coerceAtLeast(0)
        val qrCode = Encoder.encode(content, ErrorCorrectionLevel.M)
        val byteMatrix = qrCode.matrix ?: error("QR matrix generation failed")
        val srcSize = byteMatrix.width
        require(srcSize == byteMatrix.height && srcSize > 0) { "QR matrix must be square and non-empty" }
        val outSize = srcSize + quiet * 2
        return Array(outSize) { y ->
            BooleanArray(outSize) { x ->
                val sy = y - quiet
                val sx = x - quiet
                if (sy in 0 until srcSize && sx in 0 until srcSize) {
                    byteMatrix.get(sx, sy).toInt() == 1
                } else {
                    false
                }
            }
        }
    }

    fun renderBitmap(
        content: String,
        quietZoneModules: Int = DEFAULT_QUIET_ZONE_MODULES
    ): Bitmap {
        val matrix = generateQrMatrix(content, quietZoneModules)
        val size = matrix.size
        val pixels = IntArray(size * size)
        for (y in 0 until size) {
            val row = matrix[y]
            val rowOffset = y * size
            for (x in 0 until size) {
                pixels[rowOffset + x] = if (row[x]) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }
}
