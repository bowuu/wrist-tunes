package io.github.wristtunes.ui.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerPagerBackPolicyTest {

    @Test
    fun `exits normally on Now Playing when resting at page 0`() {
        assertFalse(
            PlayerPagerBackPolicy.shouldInterceptBackToNowPlaying(
                currentPage = 0,
                targetPage = 0,
                hasActiveOverlay = false,
                isAmbient = false
            )
        )
    }

    @Test
    fun `intercepts back on Up Next page and while scrolling back to page 0`() {
        assertTrue(
            PlayerPagerBackPolicy.shouldInterceptBackToNowPlaying(
                currentPage = 1,
                targetPage = 1,
                hasActiveOverlay = false,
                isAmbient = false
            )
        )
        // Mid-animation back to page 0 still intercepts so accidental double-taps don't exit player.
        assertTrue(
            PlayerPagerBackPolicy.shouldInterceptBackToNowPlaying(
                currentPage = 1,
                targetPage = 0,
                hasActiveOverlay = false,
                isAmbient = false
            )
        )
        // Mid-swipe toward Up Next returns cleanly to Now Playing.
        assertTrue(
            PlayerPagerBackPolicy.shouldInterceptBackToNowPlaying(
                currentPage = 0,
                targetPage = 1,
                hasActiveOverlay = false,
                isAmbient = false
            )
        )
    }

    @Test
    fun `yields hardware back to modal overlays and ambient mode`() {
        assertFalse(
            PlayerPagerBackPolicy.shouldInterceptBackToNowPlaying(
                currentPage = 1,
                targetPage = 1,
                hasActiveOverlay = true,
                isAmbient = false
            )
        )
        assertFalse(
            PlayerPagerBackPolicy.shouldInterceptBackToNowPlaying(
                currentPage = 1,
                targetPage = 1,
                hasActiveOverlay = false,
                isAmbient = true
            )
        )
    }

    @Test
    fun `prevents rapid double-tap from restarting an active scroll back to page 0`() {
        assertTrue(
            PlayerPagerBackPolicy.shouldStartBackScroll(
                currentPage = 1,
                targetPage = 1,
                isScrollInProgress = false
            )
        )
        assertTrue(
            PlayerPagerBackPolicy.shouldStartBackScroll(
                currentPage = 0,
                targetPage = 1,
                isScrollInProgress = true
            )
        )
        assertFalse(
            PlayerPagerBackPolicy.shouldStartBackScroll(
                currentPage = 1,
                targetPage = 0,
                isScrollInProgress = true
            )
        )
        assertFalse(
            PlayerPagerBackPolicy.shouldStartBackScroll(
                currentPage = 0,
                targetPage = 0,
                isScrollInProgress = false
            )
        )
    }
}
