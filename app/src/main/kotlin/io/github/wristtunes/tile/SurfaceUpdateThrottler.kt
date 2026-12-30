package io.github.wristtunes.tile

import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import io.github.wristtunes.complication.ComplicationUpdateDeduplicator
import io.github.wristtunes.complication.NowPlayingComplicationService
import io.github.wristtunes.complication.NowPlayingSnapshot
import io.github.wristtunes.complication.NowPlayingSnapshotHolder
import java.util.concurrent.atomic.AtomicLong

/**
 * Pure monotonic rate-limiter preventing rapid track skips or download batches from
 * spamming Watch Tile or Watchface Complication binder update requests.
 */
class SurfaceUpdateThrottler(
    private val minIntervalMs: Long = DEFAULT_MIN_INTERVAL_MS
) {
    private val lastUpdateMs = AtomicLong(Long.MIN_VALUE / 2)

    fun tryAcquire(nowMs: Long): Boolean {
        while (true) {
            val prev = lastUpdateMs.get()
            if (prev != Long.MIN_VALUE / 2 && (nowMs - prev) < minIntervalMs) {
                return false
            }
            if (lastUpdateMs.compareAndSet(prev, nowMs)) {
                return true
            }
        }
    }

    companion object {
        const val DEFAULT_MIN_INTERVAL_MS = 1_500L
    }
}

object WristTunesSurfaceUpdater {
    private val tileThrottler = SurfaceUpdateThrottler()
    private val complicationThrottler = SurfaceUpdateThrottler()
    private val complicationDeduplicator = ComplicationUpdateDeduplicator()

    fun requestTileUpdate(context: Context, force: Boolean = false) {
        if (!force && !tileThrottler.tryAcquire(SystemClock.elapsedRealtime())) return
        try {
            TileService.getUpdater(context.applicationContext)
                .requestUpdate(WristTunesTileService::class.java)
        } catch (_: Exception) {
            // Tile updater may be unavailable when no tile is pinned.
        }
    }

    /**
     * Stores [snapshot] synchronously before invoking `requestUpdateAll()` and deduplicates
     * identical `(title, artist, isPlaying)` triples so Wear OS never throttles redundant pushes
     * while real state changes (including buffering-safe play/pause flips) always land immediately.
     */
    fun requestComplicationUpdateIfChanged(
        context: Context,
        snapshot: NowPlayingSnapshot,
        force: Boolean = false
    ) {
        NowPlayingSnapshotHolder.update(snapshot)
        if (!complicationDeduplicator.shouldDispatch(snapshot, force = force)) return
        dispatchComplicationUpdate(context)
    }

    fun requestComplicationUpdate(context: Context, force: Boolean = false) {
        if (!force && !complicationThrottler.tryAcquire(SystemClock.elapsedRealtime())) return
        if (force) {
            complicationDeduplicator.reset()
        }
        dispatchComplicationUpdate(context)
    }

    private fun dispatchComplicationUpdate(context: Context) {
        try {
            val component = ComponentName(
                context.applicationContext,
                NowPlayingComplicationService::class.java
            )
            ComplicationDataSourceUpdateRequester
                .create(context.applicationContext, component)
                .requestUpdateAll()
        } catch (_: Exception) {
            // Complication requester may be unavailable on devices without active slots.
        }
    }

    fun requestAllUpdates(context: Context, force: Boolean = false) {
        requestTileUpdate(context, force)
        requestComplicationUpdate(context, force)
    }
}
