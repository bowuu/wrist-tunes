package io.github.wristtunes.data.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class OfflineFilePathsTest {

    @Test
    fun `safe keys produce readable filenames inside directory`() {
        val dir = Files.createTempDirectory("wristtunes-paths-").toFile()
        try {
            val file = OfflineFilePaths.resolveContainedFile(dir, "101_abc-9", "mp3")
            assertEquals("101_abc-9.mp3", file.name)
            assertTrue(file.canonicalPath.startsWith(dir.canonicalPath + File.separator))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `traversal and special keys are hashed and contained inside directory`() {
        val dir = Files.createTempDirectory("wristtunes-paths-").toFile()
        try {
            val keys = listOf("../../etc/passwd", "a/b\\c", "track:1?x=2")
            keys.forEach { raw ->
                val resolved = OfflineFilePaths.resolveContainedFile(dir, raw, "flac")
                assertTrue(resolved.canonicalPath.startsWith(dir.canonicalPath + File.separator))
                assertTrue(resolved.name.startsWith("k_"))
                assertTrue(resolved.name.endsWith(".flac"))
                assertFalse(resolved.name.contains(".."))
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `sanitizeExtension strips punctuation and falls back to mp3`() {
        assertEquals("flac", OfflineFilePaths.sanitizeExtension("FLAC!"))
        assertEquals("mp3", OfflineFilePaths.sanitizeExtension(null))
        assertEquals("mp3", OfflineFilePaths.sanitizeExtension(".../"))
    }
}
