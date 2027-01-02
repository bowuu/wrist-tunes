package io.github.wristtunes.playback

import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import io.github.wristtunes.data.network.NetworkTransport
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.random.Random

class NetworkChaosStressTest {

    @Test
    fun `radio flap chaos walk verifies pool eviction and retry invariants across 1000 transitions`() {
        val rng = Random(20270102L)
        val transports = NetworkTransport.entries
        var prev = NetworkTransport.WIFI

        repeat(1_000) {
            val next = transports[rng.nextInt(transports.size)]
            val networkSwitched = rng.nextInt(5) == 0
            val regainedInternet = rng.nextInt(6) == 0
            val regainedRetryable = rng.nextInt(6) == 0
            val isRetryable = next != NetworkTransport.OFFLINE && rng.nextBoolean()
            val restoredFromOffline = prev == NetworkTransport.OFFLINE && next != NetworkTransport.OFFLINE

            val evict = NetworkHandoffPolicy.shouldEvictConnectionPool(
                networkSwitched = networkSwitched,
                prevTransport = prev,
                newTransport = next,
                regainedInternet = regainedInternet,
                regainedRetryable = regainedRetryable
            )
            val retry = NetworkHandoffPolicy.shouldRetryPendingStream(
                networkSwitched = networkSwitched,
                prevTransport = prev,
                newTransport = next,
                regainedInternet = regainedInternet,
                regainedRetryable = regainedRetryable,
                restoredFromOffline = restoredFromOffline,
                isRetryable = isRetryable
            )

            // Same-transport capability tick with no switch/regain must never thrash the pool or retry.
            if (!networkSwitched && !regainedInternet && !regainedRetryable && prev == next) {
                assertFalse("Unexpected pool eviction on steady $next", evict)
                assertFalse("Unexpected stream retry on steady $next", retry)
            }

            // Dropping from Wi-Fi/LTE to OFFLINE without a switch/regain must not trigger eviction.
            if (!networkSwitched && !regainedInternet && !regainedRetryable && next == NetworkTransport.OFFLINE) {
                assertFalse("Unexpected eviction when going offline", evict)
                assertFalse("Unexpected retry when going offline", retry)
            }

            // Genuine handoff to a live transport always evicts stale sockets.
            if (prev != next && next != NetworkTransport.OFFLINE) {
                assertTrue("Expected eviction on $prev -> $next", evict)
                if (isRetryable) {
                    assertTrue("Expected retry on $prev -> $next", retry)
                }
            }

            prev = next
        }
    }

    @Test
    fun `direct retry policy enforces bounded fast retries and skips relay lan-on-lte and offline`() {
        assertEquals(
            600L,
            DirectRetryPolicy.nextDirectRetryDelayMs(
                isDirectNonRelay = true,
                isUnreachableLanOnCellular = false,
                hasRetryableNetwork = true,
                directRetriesUsed = 0
            )
        )
        assertEquals(
            1_200L,
            DirectRetryPolicy.nextDirectRetryDelayMs(
                isDirectNonRelay = true,
                isUnreachableLanOnCellular = false,
                hasRetryableNetwork = true,
                directRetriesUsed = 1
            )
        )
        assertNull(
            DirectRetryPolicy.nextDirectRetryDelayMs(
                isDirectNonRelay = true,
                isUnreachableLanOnCellular = false,
                hasRetryableNetwork = true,
                directRetriesUsed = DirectRetryPolicy.MAX_DIRECT_RETRIES
            )
        )
        assertNull(
            DirectRetryPolicy.nextDirectRetryDelayMs(
                isDirectNonRelay = true,
                isUnreachableLanOnCellular = false,
                hasRetryableNetwork = true,
                directRetriesUsed = -1
            )
        )
        // Relay, unreachable LAN on cellular, and offline never delay failover.
        assertNull(
            DirectRetryPolicy.nextDirectRetryDelayMs(
                isDirectNonRelay = false,
                isUnreachableLanOnCellular = false,
                hasRetryableNetwork = true,
                directRetriesUsed = 0
            )
        )
        assertNull(
            DirectRetryPolicy.nextDirectRetryDelayMs(
                isDirectNonRelay = true,
                isUnreachableLanOnCellular = true,
                hasRetryableNetwork = true,
                directRetriesUsed = 0
            )
        )
        assertNull(
            DirectRetryPolicy.nextDirectRetryDelayMs(
                isDirectNonRelay = true,
                isUnreachableLanOnCellular = false,
                hasRetryableNetwork = false,
                directRetriesUsed = 0
            )
        )
    }

    @Test
    fun `relay direct retest policy enforces exact cooldown and handles clock jumps safely`() {
        // First retest allowed on Wi-Fi or BT proxy when currently on Relay.
        assertTrue(
            RelayDirectRetestPolicy.shouldTriggerRetest(
                isWifiOrBluetooth = true,
                isCurrentlyRelay = true,
                lastRetestElapsedMs = -1L,
                nowElapsedMs = 1_000L
            )
        )
        // Denied just before cooldown expires (59_999 ms).
        assertFalse(
            RelayDirectRetestPolicy.shouldTriggerRetest(
                isWifiOrBluetooth = true,
                isCurrentlyRelay = true,
                lastRetestElapsedMs = 10_000L,
                nowElapsedMs = 69_999L
            )
        )
        // Allowed at exact cooldown boundary (60_000 ms).
        assertTrue(
            RelayDirectRetestPolicy.shouldTriggerRetest(
                isWifiOrBluetooth = true,
                isCurrentlyRelay = true,
                lastRetestElapsedMs = 10_000L,
                nowElapsedMs = 70_000L
            )
        )
        // Clock backwards (now < last) does not lock out forever.
        assertTrue(
            RelayDirectRetestPolicy.shouldTriggerRetest(
                isWifiOrBluetooth = true,
                isCurrentlyRelay = true,
                lastRetestElapsedMs = 500_000L,
                nowElapsedMs = 1_000L
            )
        )
        // Never retests on cellular/offline or when already Direct.
        assertFalse(
            RelayDirectRetestPolicy.shouldTriggerRetest(
                isWifiOrBluetooth = false,
                isCurrentlyRelay = true,
                lastRetestElapsedMs = -1L,
                nowElapsedMs = 100_000L
            )
        )
        assertFalse(
            RelayDirectRetestPolicy.shouldTriggerRetest(
                isWifiOrBluetooth = true,
                isCurrentlyRelay = false,
                lastRetestElapsedMs = -1L,
                nowElapsedMs = 100_000L
            )
        )
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    @Test
    fun `stale error guard and failover classifier reject cancelled races and superseded tracks`() {
        // Track A transcode error arriving while Track B plays is stale.
        assertTrue(
            PlaybackErrorStaleGuard.isStaleError(
                currentMediaId = "2002",
                currentMediaUri = "https://media.example.test/music/:/transcode/universal/start.ogg?path=%2Flibrary%2Fmetadata%2F2002&session=s2",
                failedDataSpecUri = "https://media.example.test/music/:/transcode/universal/start.ogg?path=%2Flibrary%2Fmetadata%2F1001&session=s1",
                causes = listOf(IOException("reset"))
            )
        )
        // Matching current track error is NOT stale.
        assertFalse(
            PlaybackErrorStaleGuard.isStaleError(
                currentMediaId = "2002",
                currentMediaUri = "https://media.example.test/library/parts/2002/file.flac",
                failedDataSpecUri = "https://media.example.test/library/parts/2002/file.flac",
                causes = listOf(IOException("reset"))
            )
        )
        // Overlapping failover cancellation is always ignored as stale.
        assertTrue(
            PlaybackErrorStaleGuard.isStaleError(
                currentMediaId = "2002",
                currentMediaUri = "https://media.example.test/library/parts/2002/file.flac",
                failedDataSpecUri = "https://media.example.test/library/parts/2002/file.flac",
                causes = listOf(CancellationException("superseded"))
            )
        )
        // Replaced player error reference is stale.
        assertTrue(
            PlaybackErrorStaleGuard.isStaleError(
                currentMediaId = "2002",
                currentMediaUri = "https://media.example.test/library/parts/2002/file.flac",
                failedDataSpecUri = "https://media.example.test/library/parts/2002/file.flac",
                causes = listOf(IOException("old")),
                samePlayerErrorReference = false
            )
        )
        // Container parse errors never trigger origin failover.
        val parseErr = ParserException.createForMalformedContainer("bad ogg", null)
        assertFalse(
            PlaybackServiceHelpers.isFailoverEligibleError(
                errorCode = PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
                causes = listOf(parseErr),
                failoverHttpCodes = setOf(502, 503, 504)
            )
        )
        // Near-EOF and queue navigation remain consistent under repeat/shuffle flaps.
        assertTrue(
            QueueNavigationPolicy.computeHasNext(
                mediaItemCount = 5,
                currentIndex = 4,
                repeatMode = Player.REPEAT_MODE_ALL,
                shuffleEnabled = true,
                playerHasNext = false
            )
        )
        assertFalse(
            QueueNavigationPolicy.computeHasNext(
                mediaItemCount = 1,
                currentIndex = 0,
                repeatMode = Player.REPEAT_MODE_ALL,
                shuffleEnabled = false,
                playerHasNext = false
            )
        )
    }
}
