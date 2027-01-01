package io.github.wristtunes.ui.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QrCodeBitmapTest {

    @Test
    fun `generates square non-empty matrix with quiet zone border for LAN walk log url`() {
        val matrix = QrCodeBitmap.generateQrMatrix(
            content = "http://192.168.1.42:54321/log/a1b2c3d4",
            quietZoneModules = 2
        )

        val size = matrix.size
        assertTrue("Expected matrix size >= 25, got $size", size >= 25)
        for (row in matrix) {
            assertEquals(size, row.size)
        }

        // Outer 2-module quiet zone must remain entirely white (false).
        for (i in 0 until size) {
            assertFalse(matrix[0][i])
            assertFalse(matrix[1][i])
            assertFalse(matrix[size - 1][i])
            assertFalse(matrix[size - 2][i])
            assertFalse(matrix[i][0])
            assertFalse(matrix[i][1])
            assertFalse(matrix[i][size - 1])
            assertFalse(matrix[i][size - 2])
        }

        val darkModules = matrix.sumOf { row -> row.count { it } }
        val lightModules = size * size - darkModules
        assertTrue("Expected dark modules", darkModules > 50)
        assertTrue("Expected light modules", lightModules > 50)
    }
}
