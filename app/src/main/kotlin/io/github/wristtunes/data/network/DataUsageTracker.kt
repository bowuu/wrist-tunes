package io.github.wristtunes.data.network

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Call
import okhttp3.EventListener
import java.util.concurrent.atomic.AtomicLong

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
 * Battery-safe byte counter backed by three [AtomicLong] pending-delta accumulators.
 * Never writes to DataStore per chunk; callers flush on lifecycle/playback boundaries or when
 * [shouldAutoFlush] becomes true (>= 1 MiB dirty AND >= 60s since the previous flush).
 */
class DataUsageTracker(
    private val storage: DataUsageStorage,
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
    private val clockElapsedMs: () -> Long = { System.nanoTime() / 1_000_000L },
    onAutoFlushNeeded: (() -> Unit)? = null
) {
    private val pendingWifi = AtomicLong(0L)
    private val pendingCellular = AtomicLong(0L)
    private val pendingOther = AtomicLong(0L)
    private val lastFlushElapsedMs = AtomicLong(0L)
    private val flushMutex = Mutex()

    @Volatile
    private var autoFlushHandler: (() -> Unit)? = onAutoFlushNeeded

    @Volatile
    private var persisted = DataUsageSnapshot()

    private val _snapshot = MutableStateFlow(DataUsageSnapshot())
    val snapshot: StateFlow<DataUsageSnapshot> = _snapshot.asStateFlow()

    val pendingTotalBytes: Long
        get() = pendingWifi.get() + pendingCellular.get() + pendingOther.get()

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
            persisted = ensured
            lastFlushElapsedMs.set(clockElapsedMs())
            _snapshot.value = currentSnapshot()
        }
    }

    fun recordBytes(transport: NetworkTransport, byteCount: Long) {
        if (byteCount <= 0L) return
        when (transport) {
            NetworkTransport.WIFI -> pendingWifi.addAndGet(byteCount)
            NetworkTransport.CELLULAR -> pendingCellular.addAndGet(byteCount)
            NetworkTransport.BLUETOOTH,
            NetworkTransport.OTHER,
            NetworkTransport.OFFLINE -> pendingOther.addAndGet(byteCount)
        }
        _snapshot.value = currentSnapshot()
        val elapsedSinceFlush = clockElapsedMs() - lastFlushElapsedMs.get()
        if (shouldAutoFlush(pendingTotalBytes, elapsedSinceFlush)) {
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
            if (!force) {
                val elapsedSinceFlush = clockElapsedMs() - lastFlushElapsedMs.get()
                if (!shouldAutoFlush(pendingTotalBytes, elapsedSinceFlush)) {
                    return
                }
            }
            val dw = pendingWifi.getAndSet(0L)
            val dc = pendingCellular.getAndSet(0L)
            val doOther = pendingOther.getAndSet(0L)
            if (dw == 0L && dc == 0L && doOther == 0L) return
            try {
                val updated = storage.addDeltasAndEnsureSince(
                    wifiDelta = dw,
                    cellularDelta = dc,
                    otherDelta = doOther,
                    nowEpochMs = clockEpochMs()
                )
                persisted = updated
                lastFlushElapsedMs.set(clockElapsedMs())
                _snapshot.value = currentSnapshot()
            } catch (t: Throwable) {
                if (dw != 0L) pendingWifi.addAndGet(dw)
                if (dc != 0L) pendingCellular.addAndGet(dc)
                if (doOther != 0L) pendingOther.addAndGet(doOther)
                _snapshot.value = currentSnapshot()
                throw t
            }
        }
    }

    suspend fun resetDataUsage() {
        flushMutex.withLock {
            pendingWifi.set(0L)
            pendingCellular.set(0L)
            pendingOther.set(0L)
            val resetSnapshot = storage.reset(clockEpochMs())
            persisted = resetSnapshot
            lastFlushElapsedMs.set(clockElapsedMs())
            _snapshot.value = currentSnapshot()
        }
    }

    private fun currentSnapshot(): DataUsageSnapshot {
        val base = persisted
        return DataUsageSnapshot(
            wifiBytes = base.wifiBytes + pendingWifi.get(),
            cellularBytes = base.cellularBytes + pendingCellular.get(),
            otherBytes = base.otherBytes + pendingOther.get(),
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
