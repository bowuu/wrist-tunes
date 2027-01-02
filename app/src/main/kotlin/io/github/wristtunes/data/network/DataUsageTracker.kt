package io.github.wristtunes.data.network

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Call
import okhttp3.EventListener

data class DataUsageSnapshot(
    val wifiBytes: Long = 0L,
    val cellularBytes: Long = 0L,
    val otherBytes: Long = 0L,
    val sinceEpochMs: Long = 0L
) {
    val totalBytes: Long
        get() = wifiBytes + cellularBytes + otherBytes
}

interface DataUsageStorage {
    suspend fun load(): DataUsageSnapshot
    suspend fun addDeltasAndEnsureSince(
        wifiDelta: Long,
        cellularDelta: Long,
        otherDelta: Long,
        nowEpochMs: Long
    ): DataUsageSnapshot
    suspend fun reset(nowEpochMs: Long): DataUsageSnapshot
}

/**
 * Creates OkHttp [EventListener.Factory] instances that count completed request/response body
 * bytes with zero stream wrapping and without counting local `file://` reads.
 *
 * When [fixedTransport] is provided (for example, on a pinned `WifiNetworkLease`), all calls
 * executed through that client are attributed to [fixedTransport] even if `activeNetwork`
 * still reports Bluetooth or LTE.
 */
object DataUsageEventListenerFactory {
    fun create(
        fixedTransport: NetworkTransport? = null,
        transportProvider: () -> NetworkTransport = { NetworkTransport.OTHER },
        onBytesTransferred: (NetworkTransport, Long) -> Unit
    ): EventListener.Factory = EventListener.Factory { call ->
        val tagged = call.request().tag(NetworkTransport::class.java)
        val resolveTransport = {
            fixedTransport ?: tagged ?: transportProvider()
        }
        object : EventListener() {
            override fun requestBodyEnd(call: Call, byteCount: Long) {
                if (byteCount > 0L) {
                    onBytesTransferred(resolveTransport(), byteCount)
                }
            }

            override fun responseBodyEnd(call: Call, byteCount: Long) {
                if (byteCount > 0L) {
                    onBytesTransferred(resolveTransport(), byteCount)
                }
            }
        }
    }
}

/**
 * Battery-safe byte counter backed by lightweight in-memory pending/in-flight delta accumulators.
 * Never writes to DataStore per chunk; callers flush on lifecycle/playback boundaries or when
 * [shouldAutoFlush] becomes true (>= 1 MiB dirty AND >= 60s since the previous flush).
 */
class DataUsageTracker(
    private val storage: DataUsageStorage,
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
    private val clockElapsedMs: () -> Long = { System.nanoTime() / 1_000_000L },
    onAutoFlushNeeded: (() -> Unit)? = null
) {
    private val deltaLock = Any()
    private var pendingWifi = 0L
    private var pendingCellular = 0L
    private var pendingOther = 0L
    private var inFlightWifi = 0L
    private var inFlightCellular = 0L
    private var inFlightOther = 0L
    private var lastFlushElapsedMs = 0L
    private var persisted = DataUsageSnapshot()
    private val flushMutex = Mutex()

    @Volatile
    private var autoFlushHandler: (() -> Unit)? = onAutoFlushNeeded

    private val _snapshot = MutableStateFlow(DataUsageSnapshot())
    val snapshot: StateFlow<DataUsageSnapshot> = _snapshot.asStateFlow()

    val pendingTotalBytes: Long
        get() = synchronized(deltaLock) {
            pendingWifi + pendingCellular + pendingOther + inFlightWifi + inFlightCellular + inFlightOther
        }

    fun setAutoFlushHandler(handler: (() -> Unit)?) {
        autoFlushHandler = handler
    }

    suspend fun initialize() {
        flushMutex.withLock {
            val loaded = storage.load()
            val ensured = if (loaded.sinceEpochMs <= 0L) {
                storage.addDeltasAndEnsureSince(
                    wifiDelta = 0L,
                    cellularDelta = 0L,
                    otherDelta = 0L,
                    nowEpochMs = clockEpochMs()
                )
            } else {
                loaded
            }
            val updatedSnapshot = synchronized(deltaLock) {
                persisted = ensured
                lastFlushElapsedMs = clockElapsedMs()
                currentSnapshotLocked()
            }
            _snapshot.value = updatedSnapshot
        }
    }

    fun recordBytes(transport: NetworkTransport, byteCount: Long) {
        if (byteCount <= 0L) return
        val shouldFlush: Boolean
        val updatedSnapshot: DataUsageSnapshot
        synchronized(deltaLock) {
            when (transport) {
                NetworkTransport.WIFI -> pendingWifi += byteCount
                NetworkTransport.CELLULAR -> pendingCellular += byteCount
                NetworkTransport.BLUETOOTH,
                NetworkTransport.OTHER,
                NetworkTransport.OFFLINE -> pendingOther += byteCount
            }
            updatedSnapshot = currentSnapshotLocked()
            val dirty = pendingWifi + pendingCellular + pendingOther
            val elapsedSinceFlush = clockElapsedMs() - lastFlushElapsedMs
            shouldFlush = shouldAutoFlush(dirty, elapsedSinceFlush)
        }
        _snapshot.value = updatedSnapshot
        if (shouldFlush) {
            autoFlushHandler?.invoke()
        }
    }

    fun eventListenerFactory(
        fixedTransport: NetworkTransport? = null,
        transportProvider: () -> NetworkTransport
    ): EventListener.Factory = DataUsageEventListenerFactory.create(
        fixedTransport = fixedTransport,
        transportProvider = transportProvider,
        onBytesTransferred = ::recordBytes
    )

    suspend fun flush(force: Boolean = true) {
        flushMutex.withLock {
            val batch = synchronized(deltaLock) {
                val dirty = pendingWifi + pendingCellular + pendingOther
                if (!force) {
                    val elapsedSinceFlush = clockElapsedMs() - lastFlushElapsedMs
                    if (!shouldAutoFlush(dirty, elapsedSinceFlush)) {
                        return@withLock
                    }
                }
                if (dirty == 0L) return@withLock
                val dw = pendingWifi
                val dc = pendingCellular
                val doOther = pendingOther
                pendingWifi = 0L
                pendingCellular = 0L
                pendingOther = 0L
                // Keep flushed deltas in-flight so concurrent recordBytes() calls never emit a
                // transient dip before DataStore persistence completes.
                inFlightWifi = dw
                inFlightCellular = dc
                inFlightOther = doOther
                Triple(dw, dc, doOther)
            }
            val (dw, dc, doOther) = batch
            try {
                val updated = storage.addDeltasAndEnsureSince(
                    wifiDelta = dw,
                    cellularDelta = dc,
                    otherDelta = doOther,
                    nowEpochMs = clockEpochMs()
                )
                val nextSnapshot = synchronized(deltaLock) {
                    persisted = updated
                    inFlightWifi = 0L
                    inFlightCellular = 0L
                    inFlightOther = 0L
                    lastFlushElapsedMs = clockElapsedMs()
                    currentSnapshotLocked()
                }
                _snapshot.value = nextSnapshot
            } catch (t: Throwable) {
                val restoredSnapshot = synchronized(deltaLock) {
                    pendingWifi += dw
                    pendingCellular += dc
                    pendingOther += doOther
                    inFlightWifi = 0L
                    inFlightCellular = 0L
                    inFlightOther = 0L
                    currentSnapshotLocked()
                }
                _snapshot.value = restoredSnapshot
                throw t
            }
        }
    }

    suspend fun resetDataUsage() {
        flushMutex.withLock {
            val resetSnapshot = storage.reset(clockEpochMs())
            val nextSnapshot = synchronized(deltaLock) {
                pendingWifi = 0L
                pendingCellular = 0L
                pendingOther = 0L
                inFlightWifi = 0L
                inFlightCellular = 0L
                inFlightOther = 0L
                persisted = resetSnapshot
                lastFlushElapsedMs = clockElapsedMs()
                currentSnapshotLocked()
            }
            _snapshot.value = nextSnapshot
        }
    }

    private fun currentSnapshotLocked(): DataUsageSnapshot {
        val base = persisted
        return DataUsageSnapshot(
            wifiBytes = base.wifiBytes + pendingWifi + inFlightWifi,
            cellularBytes = base.cellularBytes + pendingCellular + inFlightCellular,
            otherBytes = base.otherBytes + pendingOther + inFlightOther,
            sinceEpochMs = base.sinceEpochMs
        )
    }

    companion object {
        const val AUTO_FLUSH_BYTES_THRESHOLD = 1L * 1024L * 1024L
        const val AUTO_FLUSH_INTERVAL_MS = 60_000L

        fun shouldAutoFlush(dirtyBytes: Long, elapsedSinceLastFlushMs: Long): Boolean =
            dirtyBytes >= AUTO_FLUSH_BYTES_THRESHOLD && elapsedSinceLastFlushMs >= AUTO_FLUSH_INTERVAL_MS
    }
}
