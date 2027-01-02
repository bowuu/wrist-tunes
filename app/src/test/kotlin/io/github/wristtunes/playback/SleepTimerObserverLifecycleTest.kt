package io.github.wristtunes.playback

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class SleepTimerObserverLifecycleTest {

    @Test
    fun `unobserved sleep timer skips 1s polling and expires accurately at endElapsedMs`() = runTest {
        var clockReads = 0
        var expireCount = 0
        val controller = SleepTimerController(
            scope = backgroundScope,
            clockMs = {
                clockReads++
                testScheduler.currentTime
            },
            tickIntervalMs = 1_000L
        )
        controller.setOnExpireListener { expireCount++ }

        controller.start(SleepTimerPreset.MIN_15)
        runCurrent()
        assertTrue(controller.state.value.isActive)
        assertEquals(0, expireCount)

        // Advance 14 minutes with zero subscribers: zero 1-second loop wakes.
        advanceTimeBy(14L * 60L * 1_000L)
        runCurrent()
        assertEquals(0, expireCount)
        assertTrue(controller.state.value.isActive)
        assertTrue("Expected <= 3 clock reads while unobserved, got $clockReads", clockReads <= 3)

        // Advance final minute: expires cleanly at 15:00.
        advanceTimeBy(60L * 1_000L)
        runCurrent()
        assertEquals(1, expireCount)
        assertFalse(controller.state.value.isActive)
        assertTrue("Expected <= 5 total clock reads for full 15m unobserved timer, got $clockReads", clockReads <= 5)
    }

    @Test
    fun `subscribing mid timer wakes immediately resumes 1s ticks and stops waking after unsubscribe`() = runTest {
        var clockReads = 0
        var expireCount = 0
        val controller = SleepTimerController(
            scope = backgroundScope,
            clockMs = {
                clockReads++
                testScheduler.currentTime
            },
            tickIntervalMs = 1_000L
        )
        controller.setOnExpireListener { expireCount++ }

        controller.start(SleepTimerPreset.MIN_15)
        runCurrent()

        // Sleep 2 minutes unobserved.
        advanceTimeBy(2L * 60L * 1_000L)
        runCurrent()
        val readsBeforeSubscribe = clockReads
        assertTrue(readsBeforeSubscribe <= 3)

        // Attach a UI observer: wakes immediately with 13:00.
        val observed = mutableListOf<String>()
        val collectJob = launch {
            controller.state.collect { observed.add(it.formattedBadge()) }
        }
        runCurrent()
        assertEquals("13:00", controller.state.value.formattedBadge())

        // Advance 3 seconds while observed: ticks once per second.
        advanceTimeBy(3_000L)
        runCurrent()
        assertEquals("12:57", controller.state.value.formattedBadge())
        assertTrue(observed.contains("12:59"))
        assertTrue(observed.contains("12:58"))
        assertTrue(observed.contains("12:57"))

        // Detach observer: wakes drop back to zero until expiry.
        collectJob.cancel()
        runCurrent()
        advanceTimeBy(1_000L)
        runCurrent()
        val readsAfterUnsubscribe = clockReads

        // 2m + 3s + 1s elapsed = 12m56s remaining; advance remaining 12m56s to exact expiry.
        advanceTimeBy(12L * 60L * 1_000L + 56_000L)
        runCurrent()
        assertTrue(
            "Expected minimal clock reads after unsubscribe, delta=${clockReads - readsAfterUnsubscribe}",
            (clockReads - readsAfterUnsubscribe) <= 4
        )
        assertEquals(1, expireCount)
        assertFalse(controller.state.value.isActive)
    }

    @Test
    fun `rapid start cancel and preset switches never leak or double fire`() = runTest {
        var expireCount = 0
        val controller = SleepTimerController(
            scope = backgroundScope,
            clockMs = { testScheduler.currentTime },
            tickIntervalMs = 1_000L
        )
        controller.setOnExpireListener { expireCount++ }

        controller.start(SleepTimerPreset.MIN_15)
        runCurrent()
        controller.start(SleepTimerPreset.MIN_30)
        runCurrent()
        controller.start(SleepTimerPreset.OFF)
        runCurrent()
        advanceTimeBy(40L * 60L * 1_000L)
        runCurrent()
        assertEquals(0, expireCount)

        controller.start(SleepTimerPreset.MIN_15)
        runCurrent()
        advanceTimeBy(10L * 60L * 1_000L)
        runCurrent()
        controller.start(SleepTimerPreset.MIN_15)
        runCurrent()
        // Old timer deadline (15m total) must NOT expire the restarted timer.
        advanceTimeBy(10L * 60L * 1_000L)
        runCurrent()
        assertEquals(0, expireCount)
        assertTrue(controller.state.value.isActive)

        // New timer deadline expires exactly once.
        advanceTimeBy(5L * 60L * 1_000L)
        runCurrent()
        assertEquals(1, expireCount)
        assertFalse(controller.state.value.isActive)
    }

    @Test
    fun `formatRemaining uses Locale US ASCII digits regardless of default locale`() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG"))
            assertEquals("14:55", SleepTimerState.formatRemaining(14L * 60_000L + 55_000L))
            assertEquals("0:05", SleepTimerState.formatRemaining(4_001L))
            assertEquals("59:59", SleepTimerState.formatRemaining(59L * 60_000L + 59_000L))
            assertEquals("0:00", SleepTimerState.formatRemaining(0L))
            assertEquals("0:00", SleepTimerState.formatRemaining(-5_000L))
        } finally {
            Locale.setDefault(previous)
        }
    }
}
