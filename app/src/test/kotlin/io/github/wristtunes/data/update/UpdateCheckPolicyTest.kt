package io.github.wristtunes.data.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckPolicyTest {

    private val dayMs = UpdateCheckPolicy.AUTO_CHECK_INTERVAL_MS

    @Test
    fun `skips check when disabled or without validated internet`() {
        val now = 10L * dayMs
        assertFalse(
            UpdateCheckPolicy.shouldAutoCheck(
                autoCheckEnabled = false,
                hasValidatedInternet = true,
                lastCheckEpochMs = 0L,
                nowEpochMs = now
            )
        )
        assertFalse(
            UpdateCheckPolicy.shouldAutoCheck(
                autoCheckEnabled = true,
                hasValidatedInternet = false,
                lastCheckEpochMs = 0L,
                nowEpochMs = now
            )
        )
    }

    @Test
    fun `allows first foreground check when never checked`() {
        assertTrue(
            UpdateCheckPolicy.shouldAutoCheck(
                autoCheckEnabled = true,
                hasValidatedInternet = true,
                lastCheckEpochMs = 0L,
                nowEpochMs = 1_000L
            )
        )
    }

    @Test
    fun `throttles checks strictly within 24 hours`() {
        val last = 5L * dayMs
        assertFalse(
            UpdateCheckPolicy.shouldAutoCheck(
                autoCheckEnabled = true,
                hasValidatedInternet = true,
                lastCheckEpochMs = last,
                nowEpochMs = last + dayMs - 1L
            )
        )
        assertTrue(
            UpdateCheckPolicy.shouldAutoCheck(
                autoCheckEnabled = true,
                hasValidatedInternet = true,
                lastCheckEpochMs = last,
                nowEpochMs = last + dayMs
            )
        )
        assertTrue(
            UpdateCheckPolicy.shouldAutoCheck(
                autoCheckEnabled = true,
                hasValidatedInternet = true,
                lastCheckEpochMs = last,
                nowEpochMs = last + dayMs + 60_000L
            )
        )
    }

    @Test
    fun `recovers when system clock jumps backward`() {
        assertTrue(
            UpdateCheckPolicy.shouldAutoCheck(
                autoCheckEnabled = true,
                hasValidatedInternet = true,
                lastCheckEpochMs = 10L * dayMs,
                nowEpochMs = 2L * dayMs
            )
        )
    }
}
