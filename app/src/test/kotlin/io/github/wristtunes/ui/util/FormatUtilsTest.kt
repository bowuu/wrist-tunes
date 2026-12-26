package io.github.wristtunes.ui.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class FormatUtilsTest {

    @Test
    fun `formatCount and formatTrackCount use locale thousands separators`() {
        assertEquals("0", FormatUtils.formatCount(-3, Locale.US))
        assertEquals("0 tracks", FormatUtils.formatTrackCount(0, Locale.US))
        assertEquals("1 track", FormatUtils.formatTrackCount(1, Locale.US))
        assertEquals("20,507 tracks", FormatUtils.formatTrackCount(20_507, Locale.US))
        assertEquals("20.507 tracks", FormatUtils.formatTrackCount(20_507, Locale.GERMANY))
    }

    @Test
    fun `formatDuration handles zero negative minutes and hours`() {
        assertEquals("0:00", FormatUtils.formatDuration(-5000L))
        assertEquals("0:00", FormatUtils.formatDuration(0L))
        assertEquals("0:05", FormatUtils.formatDuration(5_000L))
        assertEquals("3:34", FormatUtils.formatDuration(214_000L))
        assertEquals("1:01:01", FormatUtils.formatDuration(3_661_000L))
    }

    @Test
    fun `formatBytes formats boundary values cleanly`() {
        assertEquals("0 B", FormatUtils.formatBytes(-1L))
        assertEquals("0 B", FormatUtils.formatBytes(0L))
        assertEquals("512 B", FormatUtils.formatBytes(512L))
        assertEquals("2 KB", FormatUtils.formatBytes(2048L))
        assertEquals("1.5 MB", FormatUtils.formatBytes((1.5 * 1024 * 1024).toLong()))
        assertEquals("2.0 GB", FormatUtils.formatBytes(2L * 1024 * 1024 * 1024))
    }
}
