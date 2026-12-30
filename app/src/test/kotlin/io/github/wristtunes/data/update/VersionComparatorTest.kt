package io.github.wristtunes.data.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionComparatorTest {

    @Test
    fun `patch minor and major comparisons work numerically`() {
        assertTrue(VersionComparator.isNewer("1.0.0", "0.9.13"))
        assertTrue(VersionComparator.isNewer("v1.0.0", "0.9.13"))
        assertTrue(VersionComparator.isNewer("1.0.10", "1.0.9"))
        assertTrue(VersionComparator.isNewer("v1.0.10", "v1.0.9"))
        assertTrue(VersionComparator.isNewer("v1.0.1", "1.0.0"))
        assertTrue(VersionComparator.isNewer("v1.10.0", "1.2.9"))
        assertTrue(VersionComparator.isNewer("V2.0.0", "1.9.9"))
        assertTrue(VersionComparator.isNewer("1.0.1", "v1.0.0"))
        assertFalse(VersionComparator.isNewer("1.0.0", "1.0.0"))
        assertFalse(VersionComparator.isNewer("1.0.0", "1.0.1"))
        assertFalse(VersionComparator.isNewer("1.0.9", "1.0.10"))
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
}
