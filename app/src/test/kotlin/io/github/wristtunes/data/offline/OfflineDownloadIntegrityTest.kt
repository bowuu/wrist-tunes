package io.github.wristtunes.data.offline

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class OfflineDownloadIntegrityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `truncated http body fails validation deletes temp and leaves target untouched`() {
        val temp = tempFolder.newFile("harbor_drift.opus.part")
        val target = File(tempFolder.root, "harbor_drift.opus")
        val bytes = ByteArray(1_024) { (it % 127).toByte() }
        temp.writeBytes(bytes)

        val result = OfflineDownloadIntegrity.commitTempFile(
            tempFile = temp,
            targetFile = target,
            copiedBytes = bytes.size.toLong(),
            expectedBytes = 4_096L
        )

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IOException)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("1024"))
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("4096"))
        assertFalse("Temp file must be deleted on truncation", temp.exists())
        assertFalse("Target file must not exist after truncation", target.exists())
    }

    @Test
    fun `oversized mismatch fails validation deletes temp and preserves prior target`() {
        val temp = tempFolder.newFile("cedar_echo.opus.part")
        val target = tempFolder.newFile("cedar_echo.opus")
        val priorBytes = byteArrayOf(1, 2, 3, 4)
        target.writeBytes(priorBytes)
        temp.writeBytes(ByteArray(2_048) { 7 })

        val result = OfflineDownloadIntegrity.commitTempFile(
            tempFile = temp,
            targetFile = target,
            copiedBytes = 2_048L,
            expectedBytes = 1_500L
        )

        assertTrue(result.isFailure)
        assertFalse(temp.exists())
        assertTrue(target.exists())
        assertArrayEquals(priorBytes, target.readBytes())
    }

    @Test
    fun `exact length match commits atomically and preserves payload`() {
        val temp = tempFolder.newFile("lagoon_glow.opus.part")
        val target = File(tempFolder.root, "lagoon_glow.opus")
        val payload = ByteArray(2_048) { (it * 31).toByte() }
        temp.writeBytes(payload)

        val result = OfflineDownloadIntegrity.commitTempFile(
            tempFile = temp,
            targetFile = target,
            copiedBytes = payload.size.toLong(),
            expectedBytes = payload.size.toLong()
        )

        assertTrue(result.isSuccess)
        assertFalse(temp.exists())
        assertTrue(target.exists())
        assertArrayEquals(payload, target.readBytes())
    }

    @Test
    fun `unknown content length accepts non empty and rejects zero byte downloads`() {
        val validTemp = tempFolder.newFile("signal_dawn.mp3.part")
        val validTarget = File(tempFolder.root, "signal_dawn.mp3")
        val payload = byteArrayOf(10, 20, 30, 40)
        validTemp.writeBytes(payload)

        val okResult = OfflineDownloadIntegrity.commitTempFile(
            tempFile = validTemp,
            targetFile = validTarget,
            copiedBytes = payload.size.toLong(),
            expectedBytes = -1L
        )
        assertTrue(okResult.isSuccess)
        assertArrayEquals(payload, validTarget.readBytes())

        val emptyTemp = tempFolder.newFile("empty_track.mp3.part")
        val emptyTarget = File(tempFolder.root, "empty_track.mp3")
        val failResult = OfflineDownloadIntegrity.commitTempFile(
            tempFile = emptyTemp,
            targetFile = emptyTarget,
            copiedBytes = 0L,
            expectedBytes = -1L
        )
        assertTrue(failResult.isFailure)
        assertFalse(emptyTemp.exists())
        assertFalse(emptyTarget.exists())
    }

    @Test
    fun `zero byte existing file and directory are rejected as unusable`() {
        val zeroByte = tempFolder.newFile("zero.opus")
        val nonEmpty = tempFolder.newFile("good.opus").apply { writeBytes(byteArrayOf(42)) }
        val dir = tempFolder.newFolder("not_a_file")
        val missing = File(tempFolder.root, "missing.opus")

        assertFalse(OfflineDownloadIntegrity.isExistingFileUsable(null))
        assertFalse(OfflineDownloadIntegrity.isExistingFileUsable(missing))
        assertFalse(OfflineDownloadIntegrity.isExistingFileUsable(dir))
        assertFalse(OfflineDownloadIntegrity.isExistingFileUsable(zeroByte))
        assertTrue(OfflineDownloadIntegrity.isExistingFileUsable(nonEmpty))
    }

    @Test
    fun `disk size mismatch between copiedBytes and tempFile length fails safely`() {
        val temp = tempFolder.newFile("corrupt.opus.part")
        val target = File(tempFolder.root, "corrupt.opus")
        temp.writeBytes(ByteArray(128))

        val result = OfflineDownloadIntegrity.commitTempFile(
            tempFile = temp,
            targetFile = target,
            copiedBytes = 512L,
            expectedBytes = 512L
        )

        assertTrue(result.isFailure)
        assertFalse(temp.exists())
        assertFalse(target.exists())
    }

    @Test
    fun `orphan temp cleanup removes part and tmp files while preserving completed media`() {
        val musicDir = tempFolder.newFolder("offline_music")
        val artDir = tempFolder.newFolder("offline_art")

        val keptAudio = File(musicDir, "1001.opus").apply { writeBytes(byteArrayOf(1, 2)) }
        val keptMp3 = File(musicDir, "1002.mp3").apply { writeBytes(byteArrayOf(3, 4)) }
        val orphanPart = File(musicDir, "1003.opus.part").apply { writeBytes(byteArrayOf(5)) }
        val orphanTmp = File(musicDir, "1004.opus.tmp").apply { writeBytes(byteArrayOf(6)) }
        val keptArt = File(artDir, "album_9.jpg").apply { writeBytes(byteArrayOf(7, 8)) }
        val orphanArtPart = File(artDir, "album_10.jpg.part").apply { writeBytes(byteArrayOf(9)) }
        val orphanArtTmp = File(artDir, "album_11.jpg.tmp").apply { writeBytes(byteArrayOf(10)) }

        val deletedCount = OfflineDownloadIntegrity.cleanupOrphanTempFiles(musicDir, artDir)

        assertEquals(4, deletedCount)
        assertTrue(keptAudio.exists())
        assertTrue(keptMp3.exists())
        assertTrue(keptArt.exists())
        assertFalse(orphanPart.exists())
        assertFalse(orphanTmp.exists())
        assertFalse(orphanArtPart.exists())
        assertFalse(orphanArtTmp.exists())
    }

    @Test
    fun `notification progress throttle enforces 350ms minimum while allowing start completion and force`() {
        // Start (0%) notifies only when lastNotifiedPercent != 0.
        assertTrue(
            DownloadNotificationThrottle.shouldNotify(
                percent = 0,
                lastNotifiedPercent = -1,
                nowElapsedMs = 1_000L,
                lastNotifiedElapsedMs = -1L
            )
        )
        assertFalse(
            DownloadNotificationThrottle.shouldNotify(
                percent = 0,
                lastNotifiedPercent = 0,
                nowElapsedMs = 1_500L,
                lastNotifiedElapsedMs = 1_000L
            )
        )

        // Rapid ticks inside 350ms window are suppressed.
        assertFalse(
            DownloadNotificationThrottle.shouldNotify(
                percent = 12,
                lastNotifiedPercent = 0,
                nowElapsedMs = 1_349L,
                lastNotifiedElapsedMs = 1_000L
            )
        )

        // Exact 350ms boundary fires.
        assertTrue(
            DownloadNotificationThrottle.shouldNotify(
                percent = 16,
                lastNotifiedPercent = 0,
                nowElapsedMs = 1_350L,
                lastNotifiedElapsedMs = 1_000L
            )
        )

        // Duplicate percentage is suppressed even after interval.
        assertFalse(
            DownloadNotificationThrottle.shouldNotify(
                percent = 16,
                lastNotifiedPercent = 16,
                nowElapsedMs = 2_000L,
                lastNotifiedElapsedMs = 1_350L
            )
        )

        // Completion (100%) always fires immediately once even inside 350ms.
        assertTrue(
            DownloadNotificationThrottle.shouldNotify(
                percent = 100,
                lastNotifiedPercent = 96,
                nowElapsedMs = 1_380L,
                lastNotifiedElapsedMs = 1_350L
            )
        )
        assertFalse(
            DownloadNotificationThrottle.shouldNotify(
                percent = 100,
                lastNotifiedPercent = 100,
                nowElapsedMs = 1_500L,
                lastNotifiedElapsedMs = 1_380L
            )
        )

        // Explicit force bypasses interval and duplicate checks.
        assertTrue(
            DownloadNotificationThrottle.shouldNotify(
                percent = 16,
                lastNotifiedPercent = 16,
                nowElapsedMs = 1_360L,
                lastNotifiedElapsedMs = 1_350L,
                force = true
            )
        )
    }
}
