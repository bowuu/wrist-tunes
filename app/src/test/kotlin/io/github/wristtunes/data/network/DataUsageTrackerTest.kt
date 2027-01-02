package io.github.wristtunes.data.network

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicInteger
import javax.net.SocketFactory

class DataUsageTrackerTest {

    private class FakeDataUsageStorage(
        initial: DataUsageSnapshot = DataUsageSnapshot()
    ) : DataUsageStorage {
        var current = initial
        val loadCalls = AtomicInteger(0)
        val addCalls = AtomicInteger(0)
        val resetCalls = AtomicInteger(0)
        var failNextAdd = false

        override suspend fun load(): DataUsageSnapshot {
            loadCalls.incrementAndGet()
            return current
        }

        override suspend fun addDeltasAndEnsureSince(
            wifiDelta: Long,
            cellularDelta: Long,
            otherDelta: Long,
            nowEpochMs: Long
        ): DataUsageSnapshot {
            addCalls.incrementAndGet()
            if (failNextAdd) {
                failNextAdd = false
                throw IOException("Simulated disk error")
            }
            val nextSince = if (current.sinceEpochMs <= 0L) nowEpochMs else current.sinceEpochMs
            current = DataUsageSnapshot(
                wifiBytes = current.wifiBytes + wifiDelta,
                cellularBytes = current.cellularBytes + cellularDelta,
                otherBytes = current.otherBytes + otherDelta,
                sinceEpochMs = nextSince
            )
            return current
        }

        override suspend fun reset(nowEpochMs: Long): DataUsageSnapshot {
            resetCalls.incrementAndGet()
            current = DataUsageSnapshot(0L, 0L, 0L, nowEpochMs)
            return current
        }
    }

    @Test
    fun `accumulates transport buckets in memory without flushing below threshold`() = runTest {
        val storage = FakeDataUsageStorage(DataUsageSnapshot(100L, 200L, 300L, sinceEpochMs = 1_000L))
        var nowEpoch = 5_000L
        var nowElapsed = 0L
        var autoFlushTriggers = 0

        val tracker = DataUsageTracker(
            storage = storage,
            clockEpochMs = { nowEpoch },
            clockElapsedMs = { nowElapsed },
            onAutoFlushNeeded = { autoFlushTriggers++ }
        )
        tracker.initialize()

        tracker.recordBytes(NetworkTransport.WIFI, 1_024L)
        tracker.recordBytes(NetworkTransport.CELLULAR, 2_048L)
        tracker.recordBytes(NetworkTransport.BLUETOOTH, 512L)
        tracker.recordBytes(NetworkTransport.OTHER, 256L)
        tracker.recordBytes(NetworkTransport.OFFLINE, 128L)
        tracker.recordBytes(NetworkTransport.WIFI, 0L)
        tracker.recordBytes(NetworkTransport.CELLULAR, -10L)

        // Live StateFlow reflects persisted + pending deltas with zero disk writes.
        val live = tracker.snapshot.value
        assertEquals(1_124L, live.wifiBytes)
        assertEquals(2_248L, live.cellularBytes)
        assertEquals(1_196L, live.otherBytes)
        assertEquals(1_000L, live.sinceEpochMs)
        assertEquals(0, storage.addCalls.get())
        assertEquals(0, autoFlushTriggers)

        // Auto-flush requires BOTH >= 1 MiB dirty AND >= 60s elapsed.
        assertFalse(
            DataUsageTracker.shouldAutoFlush(
                dirtyBytes = DataUsageTracker.AUTO_FLUSH_BYTES_THRESHOLD,
                elapsedSinceLastFlushMs = DataUsageTracker.AUTO_FLUSH_INTERVAL_MS - 1L
            )
        )
        assertFalse(
            DataUsageTracker.shouldAutoFlush(
                dirtyBytes = DataUsageTracker.AUTO_FLUSH_BYTES_THRESHOLD - 1L,
                elapsedSinceLastFlushMs = DataUsageTracker.AUTO_FLUSH_INTERVAL_MS
            )
        )
        assertTrue(
            DataUsageTracker.shouldAutoFlush(
                dirtyBytes = DataUsageTracker.AUTO_FLUSH_BYTES_THRESHOLD,
                elapsedSinceLastFlushMs = DataUsageTracker.AUTO_FLUSH_INTERVAL_MS
            )
        )

        tracker.recordBytes(NetworkTransport.WIFI, DataUsageTracker.AUTO_FLUSH_BYTES_THRESHOLD)
        assertEquals(0, autoFlushTriggers) // elapsed is still 0ms

        nowElapsed = DataUsageTracker.AUTO_FLUSH_INTERVAL_MS
        tracker.recordBytes(NetworkTransport.WIFI, 1L)
        assertEquals(1, autoFlushTriggers)

        tracker.flush(force = false)
        assertEquals(1, storage.addCalls.get())
        assertEquals(0L, tracker.pendingTotalBytes)
        assertEquals(tracker.snapshot.value, storage.current)
    }

    @Test
    fun `flush restores pending deltas on failure and resetDataUsage zeroes counters and timestamp`() = runTest {
        val storage = FakeDataUsageStorage(DataUsageSnapshot(10L, 20L, 30L, sinceEpochMs = 1_000L))
        var nowEpoch = 9_999L
        val tracker = DataUsageTracker(
            storage = storage,
            clockEpochMs = { nowEpoch },
            clockElapsedMs = { 0L }
        )
        tracker.initialize()

        tracker.recordBytes(NetworkTransport.CELLULAR, 500L)
        storage.failNextAdd = true
        val failed = runCatching { tracker.flush(force = true) }.isFailure
        assertTrue(failed)
        assertEquals(500L, tracker.pendingTotalBytes)
        assertEquals(520L, tracker.snapshot.value.cellularBytes)

        tracker.flush(force = true)
        assertEquals(0L, tracker.pendingTotalBytes)
        assertEquals(520L, storage.current.cellularBytes)

        tracker.recordBytes(NetworkTransport.WIFI, 777L)
        nowEpoch = 42_000L
        tracker.resetDataUsage()
        assertEquals(0L, tracker.pendingTotalBytes)
        assertEquals(DataUsageSnapshot(0L, 0L, 0L, sinceEpochMs = 42_000L), tracker.snapshot.value)
        assertEquals(DataUsageSnapshot(0L, 0L, 0L, sinceEpochMs = 42_000L), storage.current)
        assertEquals(1, storage.resetCalls.get())
    }

    @Test
    fun `pinned WifiNetworkLease attributes transferred bytes strictly to WIFI even when activeNetwork reports BT or LTE`() = runTest {
        val server = MockWebServer()
        val payload = "A".repeat(4_096)
        server.enqueue(MockResponse().setBody(payload))
        server.enqueue(MockResponse().setBody(payload))
        server.start()
        try {
            val storage = FakeDataUsageStorage()
            val tracker = DataUsageTracker(storage = storage, clockEpochMs = { 100L }, clockElapsedMs = { 0L })
            tracker.initialize()

            var reportedTransport = NetworkTransport.BLUETOOTH
            val baseClient = OkHttpClient.Builder()
                .eventListenerFactory(
                    tracker.eventListenerFactory(transportProvider = { reportedTransport })
                )
                .build()

            val handle = object : WifiNetworkHandle {
                override val socketFactory: SocketFactory = SocketFactory.getDefault()
                override fun lookup(hostname: String): List<InetAddress> = listOf(InetAddress.getByName(hostname))
            }
            val transport = object : WifiNetworkTransport {
                override fun isActiveNetworkSatisfied(requireValidated: Boolean): Boolean = false
                override fun requestWifiNetwork(
                    timeoutMs: Long,
                    requireValidated: Boolean,
                    onAvailable: (WifiNetworkHandle) -> Unit,
                    onUnavailable: () -> Unit
                ): () -> Unit {
                    onAvailable(handle)
                    return {}
                }
            }

            val lease = WifiNetworkBinder(transport).acquire(
                baseClient = baseClient,
                timeoutMs = 5_000L,
                requireValidated = false,
                eventListenerFactory = tracker.eventListenerFactory(
                    fixedTransport = NetworkTransport.WIFI,
                    transportProvider = { reportedTransport }
                )
            )
            assertNotNull(lease)

            val request = Request.Builder().url(server.url("/audio.ogg")).get().build()
            lease!!.client.newCall(request).execute().use { resp ->
                assertEquals(payload.length, resp.body.string().length)
            }
            lease.release()

            assertEquals(payload.length.toLong(), tracker.snapshot.value.wifiBytes)
            assertEquals(0L, tracker.snapshot.value.cellularBytes)
            assertEquals(0L, tracker.snapshot.value.otherBytes)

            // Subsequent unpinned call on baseClient while on LTE counts under CELLULAR.
            reportedTransport = NetworkTransport.CELLULAR
            baseClient.newCall(request).execute().use { resp ->
                assertEquals(payload.length, resp.body.string().length)
            }
            assertEquals(payload.length.toLong(), tracker.snapshot.value.wifiBytes)
            assertEquals(payload.length.toLong(), tracker.snapshot.value.cellularBytes)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `snapshot and pendingTotalBytes never dip while flush is in flight`() = runTest {
        val addStarted = CompletableDeferred<Unit>()
        val releaseAdd = CompletableDeferred<Unit>()
        val storage = object : DataUsageStorage {
            private var current = DataUsageSnapshot(100L, 0L, 0L, sinceEpochMs = 1_000L)
            override suspend fun load(): DataUsageSnapshot = current
            override suspend fun addDeltasAndEnsureSince(
                wifiDelta: Long,
                cellularDelta: Long,
                otherDelta: Long,
                nowEpochMs: Long
            ): DataUsageSnapshot {
                if (wifiDelta > 0L) {
                    addStarted.complete(Unit)
                    releaseAdd.await()
                }
                current = DataUsageSnapshot(
                    wifiBytes = current.wifiBytes + wifiDelta,
                    cellularBytes = current.cellularBytes + cellularDelta,
                    otherBytes = current.otherBytes + otherDelta,
                    sinceEpochMs = current.sinceEpochMs
                )
                return current
            }
            override suspend fun reset(nowEpochMs: Long): DataUsageSnapshot =
                DataUsageSnapshot(0L, 0L, 0L, nowEpochMs).also { current = it }
        }
        val tracker = DataUsageTracker(storage = storage, clockEpochMs = { 2_000L }, clockElapsedMs = { 0L })
        tracker.initialize()
        tracker.recordBytes(NetworkTransport.WIFI, 500L)
        assertEquals(600L, tracker.snapshot.value.wifiBytes)

        val flushJob = async { tracker.flush(force = true) }
        addStarted.await()

        // While DataStore write is suspended, in-flight bytes stay visible and new bytes add on top.
        assertEquals(600L, tracker.snapshot.value.wifiBytes)
        assertEquals(500L, tracker.pendingTotalBytes)
        tracker.recordBytes(NetworkTransport.WIFI, 250L)
        assertEquals(850L, tracker.snapshot.value.wifiBytes)
        assertEquals(750L, tracker.pendingTotalBytes)

        releaseAdd.complete(Unit)
        flushJob.await()
        assertEquals(850L, tracker.snapshot.value.wifiBytes)
        assertEquals(250L, tracker.pendingTotalBytes)
    }
}
