package io.github.wristtunes.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class AppSelfUpdaterChecksumTest {

    private val validHex = "a3f5c8e1d9b2406f7e8c9a1b2c3d4e5f6a7b8c9d0e1f2a3b4c5d6e7f8a9b0c1d"

    @Test
    fun `parseSha256Checksum accepts sha256sum output and rejects invalid text`() {
        assertEquals(validHex, AppSelfUpdater.parseSha256Checksum("$validHex  wrist-tunes-v1.0.0.apk\n"))
        assertEquals(validHex, AppSelfUpdater.parseSha256Checksum(validHex.uppercase()))
        assertNull(AppSelfUpdater.parseSha256Checksum(""))
        assertNull(AppSelfUpdater.parseSha256Checksum("not-a-sha256"))
        assertNull(AppSelfUpdater.parseSha256Checksum("abc123  wrist-tunes-v1.0.0.apk"))
    }

    @Test
    fun `requireSha256Url fails closed when release omits checksum asset`() {
        val url = "https://github.com/bowuu/wrist-tunes/releases/download/v1.1.9/wrist-tunes-v1.1.9.apk.sha256"
        assertEquals(url, AppSelfUpdater.requireSha256Url(" $url "))

        val nullErr = assertThrows(SecurityException::class.java) {
            AppSelfUpdater.requireSha256Url(null)
        }
        assertEquals(AppSelfUpdater.MISSING_CHECKSUM_MESSAGE, nullErr.message)

        val blankErr = assertThrows(SecurityException::class.java) {
            AppSelfUpdater.requireSha256Url("   ")
        }
        assertEquals(AppSelfUpdater.MISSING_CHECKSUM_MESSAGE, blankErr.message)
    }

    @Test
    fun `verifySha256OrThrow accepts matching digest and rejects mismatch or malformed value`() {
        AppSelfUpdater.verifySha256OrThrow(validHex.uppercase(), validHex)

        val wrongHex = "b3f5c8e1d9b2406f7e8c9a1b2c3d4e5f6a7b8c9d0e1f2a3b4c5d6e7f8a9b0c1d"
        val mismatchErr = assertThrows(SecurityException::class.java) {
            AppSelfUpdater.verifySha256OrThrow(validHex, wrongHex)
        }
        assertEquals(AppSelfUpdater.CHECKSUM_MISMATCH_MESSAGE, mismatchErr.message)

        assertThrows(SecurityException::class.java) {
            AppSelfUpdater.verifySha256OrThrow("bad", validHex)
        }
    }
}
