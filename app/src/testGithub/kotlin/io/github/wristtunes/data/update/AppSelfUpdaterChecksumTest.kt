package io.github.wristtunes.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppSelfUpdaterChecksumTest {

    @Test
    fun `parseSha256Checksum accepts sha256sum output and rejects invalid text`() {
        val validHex = "a3f5c8e1d9b2406f7e8c9a1b2c3d4e5f6a7b8c9d0e1f2a3b4c5d6e7f8a9b0c1d"
        assertEquals(validHex, AppSelfUpdater.parseSha256Checksum("$validHex  wrist-tunes-v1.0.0.apk\n"))
        assertEquals(validHex, AppSelfUpdater.parseSha256Checksum(validHex.uppercase()))
        assertNull(AppSelfUpdater.parseSha256Checksum(""))
        assertNull(AppSelfUpdater.parseSha256Checksum("not-a-sha256"))
        assertNull(AppSelfUpdater.parseSha256Checksum("abc123  wrist-tunes-v1.0.0.apk"))
    }
}
