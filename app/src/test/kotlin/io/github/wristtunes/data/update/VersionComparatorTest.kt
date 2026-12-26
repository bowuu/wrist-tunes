package io.github.wristtunes.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionComparatorTest {

    @Test
    fun `patch minor and major comparisons work numerically`() {
        assertTrue(VersionComparator.isNewer("v1.0.1", "1.0.0"))
        assertTrue(VersionComparator.isNewer("v1.10.0", "1.2.9"))
        assertTrue(VersionComparator.isNewer("V2.0.0", "1.9.9"))
        assertTrue(VersionComparator.isNewer("1.0.1", "v1.0.0"))
        assertFalse(VersionComparator.isNewer("1.0.0", "1.0.1"))
        assertFalse(VersionComparator.isNewer("1.2.9", "1.10.0"))
    }

    @Test
    fun `equal versions including v prefix and trailing zero return false`() {
        assertFalse(VersionComparator.isNewer("1.0.0", "v1.0.0"))
        assertFalse(VersionComparator.isNewer("v1.0.0", "1.0.0"))
        assertFalse(VersionComparator.isNewer("1.2.0", "1.2"))
        assertFalse(VersionComparator.isNewer("1.0.0+build.42", "1.0.0"))
    }

    @Test
    fun `final release ranks above prerelease and prerelease identifiers compare properly`() {
        assertTrue(VersionComparator.isNewer("1.0.0", "1.0.0-rc1"))
        assertFalse(VersionComparator.isNewer("1.0.0-rc1", "1.0.0"))
        assertTrue(VersionComparator.isNewer("1.0.0-rc.10", "1.0.0-rc.2"))
        assertTrue(VersionComparator.isNewer("1.0.0-beta.1", "1.0.0-alpha.9"))
        assertFalse(VersionComparator.isNewer("1.0.0-alpha.1", "1.0.0-alpha.1"))
    }

    @Test
    fun `malformed tags are handled safely without throwing`() {
        assertFalse(VersionComparator.isNewer("", "1.0.0"))
        assertFalse(VersionComparator.isNewer("   ", "1.0.0"))
        assertFalse(VersionComparator.isNewer("v", "1.0.0"))
        assertFalse(VersionComparator.isNewer("v-rc1", "1.0.0"))
        assertFalse(VersionComparator.isNewer("release-latest", "1.0.0"))
        assertFalse(VersionComparator.isNewer("1.2.x", "1.0.0"))
        assertFalse(VersionComparator.isNewer("1..2", "1.0.0"))
        assertFalse(VersionComparator.isNewer("1.0.1", "not-a-version"))
    }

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
