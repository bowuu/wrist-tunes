package io.github.wristtunes.playback

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import io.github.wristtunes.data.api.MediaUrlBuilder
import io.github.wristtunes.data.model.DownloadQuality
import io.github.wristtunes.data.model.StreamQuality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.FileOutputStream
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit

/**
 * Produces stable, origin- and token-independent Media3 cache keys so rotating `X-Plex-Token`
 * headers or changing `plex.direct` hosts still hit the rolling stream cache cleanly.
 */
object StreamCacheKeys {
    const val PREFIX = "plex_stream_"
    const val VARIANT_MP3_FALLBACK = "mp3fb"
    const val VARIANT_DIRECT_FALLBACK = "directfb"

    fun forTrack(
        ratingKey: String,
        qualityTier: String,
        variant: String? = null
    ): String {
        val safeKey = ratingKey.trim()
        val safeTier = qualityTier.trim().uppercase()
        return if (variant.isNullOrBlank()) {
            "${PREFIX}${safeKey}_${safeTier}"
        } else {
            "${PREFIX}${safeKey}_${safeTier}_${variant.trim().lowercase()}"
        }
    }

    fun qualityTierForStream(quality: StreamQuality): String = quality.name

    fun qualityTierForDownload(quality: DownloadQuality): String = quality.name

    fun isLocalScheme(scheme: String?): Boolean = when (scheme?.lowercase()) {
        "file", "content", "android.resource", "asset" -> true
        else -> false
    }

    fun isRemoteScheme(scheme: String?): Boolean = when (scheme?.lowercase()) {
        "http", "https" -> true
        else -> false
    }
}

/**
 * Abstraction for reading fully-cached entries out of Media3 [SimpleCache], kept pure so
 * cache-to-offline promotion logic is directly unit-testable on the JVM.
 */
interface CachePromotionSource {
    fun cachedContentLength(cacheKey: String): Long?
    fun isFullyCached(cacheKey: String, contentLength: Long): Boolean
    fun copyCachedToFile(cacheKey: String, contentLength: Long, output: FileOutputStream): Long
}

object CachePromotionHelper {
    /**
     * Copies a fully cached entry into [targetFile] via [tempFile] without touching the network.
     * Returns `true` only when the full known content length was written and atomically renamed.
     */
    fun promoteIfFullyCached(
        source: CachePromotionSource,
        cacheKey: String,
        tempFile: File,
        targetFile: File
    ): Boolean {
        if (cacheKey.isBlank()) return false
        val contentLength = source.cachedContentLength(cacheKey) ?: return false
        if (contentLength <= 0L || !source.isFullyCached(cacheKey, contentLength)) {
            return false
        }
        tempFile.delete()
        var finalized = false
        return try {
            val copied = FileOutputStream(tempFile).use { output ->
                val count = source.copyCachedToFile(cacheKey, contentLength, output)
                output.fd.sync()
                count
            }
            if (copied != contentLength || tempFile.length() != contentLength) {
                return false
            }
            if (targetFile.exists()) {
                targetFile.delete()
            }
            finalized = tempFile.renameTo(targetFile)
            finalized
        } catch (_: Exception) {
            false
        } finally {
            if (!finalized) {
                tempFile.delete()
            }
        }
    }
}

/**
 * Routes local URIs (`file://`, `content://`, `asset://`, `android.resource://`) straight
 * through [DefaultDataSource] so offline tracks NEVER touch [SimpleCache], routes live Plex
 * universal transcode streams directly through [upstreamRemoteDataSource] (preventing corrupt
 * partial-prefix `Range` stitching on non-seekable chunked FFmpeg outputs), and sends direct
 * HTTP(S) files through [cachedRemoteDataSource].
 */
@OptIn(UnstableApi::class)
private class SchemeAwareCacheDataSource(
    private val localDataSource: DataSource,
    private val upstreamRemoteDataSource: DataSource,
    private val cachedRemoteDataSource: DataSource
) : DataSource {

    private var activeSource: DataSource? = null
    private val listeners = ArrayList<TransferListener>()

    override fun addTransferListener(transferListener: TransferListener) {
        listeners.add(transferListener)
        localDataSource.addTransferListener(transferListener)
        upstreamRemoteDataSource.addTransferListener(transferListener)
        cachedRemoteDataSource.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val uri = dataSpec.uri
        val chosen = when {
            !StreamCacheKeys.isRemoteScheme(uri.scheme) -> localDataSource
            MediaUrlBuilder.isUniversalTranscodeUrl(uri.toString()) -> upstreamRemoteDataSource
            else -> cachedRemoteDataSource
        }
        activeSource = chosen
        return chosen.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val source = activeSource ?: error("DataSource is not open")
        return source.read(buffer, offset, length)
    }

    override fun getUri(): Uri? = activeSource?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        activeSource?.responseHeaders.orEmpty()

    override fun close() {
        try {
            activeSource?.close()
        } finally {
            activeSource = null
        }
    }
}

/**
 * Process-wide manager owning the singleton 64 MB LRU Media3 [SimpleCache], scheme-aware
 * playback [DataSource.Factory], LTE lookahead pre-cacher, and cache-to-offline promoter.
 *
 * NEVER instantiate more than one [SimpleCache] on the same cache directory.
 */
@OptIn(UnstableApi::class)
class StreamCacheManager(
    context: Context,
    private val okHttpClient: OkHttpClient
) {
    private val appContext = context.applicationContext
    private val cacheDir = File(appContext.cacheDir, CACHE_DIR_NAME)
    private val databaseProvider by lazy { StandaloneDatabaseProvider(appContext) }
    private val cacheEvictor by lazy { LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES) }

    val cache: SimpleCache by lazy {
        cacheDir.mkdirs()
        SimpleCache(cacheDir, cacheEvictor, databaseProvider)
    }

    private val cacheKeyFactory = CacheKeyFactory { dataSpec ->
        dataSpec.key?.takeIf { it.isNotBlank() } ?: dataSpec.uri.toString()
    }

    private val _usedBytes = MutableStateFlow(0L)
    val usedBytes: StateFlow<Long> = _usedBytes.asStateFlow()

    // Derived streaming client shares the parent ConnectionPool and EventListener.Factory
    // (preserving pool eviction and data-usage counting) while using tighter timeouts so dead
    // sockets after LTE <-> Wi-Fi/BT handoffs fail quickly instead of stalling 30s.
    private val streamingOkHttpClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .connectTimeout(STREAM_CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(STREAM_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    private val upstreamHttpFactory: OkHttpDataSource.Factory by lazy {
        OkHttpDataSource.Factory(streamingOkHttpClient)
    }

    private val cacheDataSourceFactory: CacheDataSource.Factory by lazy {
        CacheDataSource.Factory()
            .setCache(cache)
            .setCacheKeyFactory(cacheKeyFactory)
            .setUpstreamDataSourceFactory(upstreamHttpFactory)
            .setCacheReadDataSourceFactory(FileDataSource.Factory())
            .setCacheWriteDataSinkFactory(
                CacheDataSink.Factory()
                    .setCache(cache)
                    .setFragmentSize(CACHE_FRAGMENT_BYTES)
            )
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    private val cacheReadOnlyFactory: CacheDataSource.Factory by lazy {
        CacheDataSource.Factory()
            .setCache(cache)
            .setCacheKeyFactory(cacheKeyFactory)
            .setUpstreamDataSourceFactory(null)
            .setCacheReadDataSourceFactory(FileDataSource.Factory())
            .setCacheWriteDataSinkFactory(null)
            .setFlags(CacheDataSource.FLAG_BLOCK_ON_CACHE)
    }

    private val localDataSourceFactory: DefaultDataSource.Factory by lazy {
        DefaultDataSource.Factory(appContext, FileDataSource.Factory())
    }

    val playbackDataSourceFactory: DataSource.Factory = DataSource.Factory {
        SchemeAwareCacheDataSource(
            localDataSource = localDataSourceFactory.createDataSource(),
            upstreamRemoteDataSource = upstreamHttpFactory.createDataSource(),
            cachedRemoteDataSource = cacheDataSourceFactory.createDataSource()
        )
    }

    private val promotionSource = object : CachePromotionSource {
        override fun cachedContentLength(cacheKey: String): Long? {
            val len = ContentMetadata.getContentLength(cache.getContentMetadata(cacheKey))
            return len.takeIf { it != C.LENGTH_UNSET.toLong() && it > 0L }
        }

        override fun isFullyCached(cacheKey: String, contentLength: Long): Boolean =
            cache.isCached(cacheKey, 0L, contentLength)

        override fun copyCachedToFile(
            cacheKey: String,
            contentLength: Long,
            output: FileOutputStream
        ): Long {
            val dataSource = cacheReadOnlyFactory.createDataSource()
            val dataSpec = DataSpec.Builder()
                .setUri("cache:///$cacheKey".toUri())
                .setKey(cacheKey)
                .setPosition(0L)
                .setLength(contentLength)
                .build()
            var copied = 0L
            val buffer = ByteArray(COPY_BUFFER_BYTES)
            try {
                dataSource.open(dataSpec)
                while (copied < contentLength) {
                    val toRead = minOf(buffer.size.toLong(), contentLength - copied).toInt()
                    val read = dataSource.read(buffer, 0, toRead)
                    if (read == C.RESULT_END_OF_INPUT) break
                    output.write(buffer, 0, read)
                    copied += read
                }
            } finally {
                try {
                    dataSource.close()
                } catch (_: Exception) {
                    // Best-effort close on read-only cache source.
                }
            }
            return copied
        }
    }

    fun refreshUsedBytes(): Long {
        val bytes = runCatching { cache.cacheSpace.coerceAtLeast(0L) }.getOrDefault(0L)
        _usedBytes.value = bytes
        return bytes
    }

    /**
     * Checks whether any bytes for [cacheKey] are present in the rolling direct-play cache.
     * Call off the main thread to avoid SimpleCache lock contention.
     */
    fun hasAnyCachedBytes(cacheKey: String): Boolean {
        if (cacheKey.isBlank()) return false
        return runCatching { cache.getCachedSpans(cacheKey).isNotEmpty() }.getOrDefault(false)
    }

    suspend fun clear(): Long = withContext(Dispatchers.IO) {
        try {
            val keys = cache.keys.toList()
            keys.forEach { key ->
                try {
                    cache.removeResource(key)
                } catch (_: Exception) {
                    // Entry may have been evicted concurrently.
                }
            }
        } catch (_: Exception) {
            // Cache may already be empty or unavailable.
        }
        refreshUsedBytes()
    }

    suspend fun tryPromoteToFile(
        cacheKey: String,
        tempFile: File,
        targetFile: File
    ): Boolean = withContext(Dispatchers.IO) {
        val promoted = runCatching {
            CachePromotionHelper.promoteIfFullyCached(
                source = promotionSource,
                cacheKey = cacheKey,
                tempFile = tempFile,
                targetFile = targetFile
            )
        }.getOrDefault(false)
        if (promoted) {
            refreshUsedBytes()
        }
        promoted
    }

    /**
     * Pre-fetches up to [maxBytes] (or full track when smaller) into [SimpleCache] using Media3
     * [CacheWriter] while the LTE modem is already active. Cancels immediately when the caller's
     * coroutine job is cancelled.
     */
    suspend fun preCacheTrack(
        uri: Uri,
        cacheKey: String,
        maxBytes: Long = DEFAULT_PRECACHE_MAX_BYTES
    ) = withContext(Dispatchers.IO) {
        if (!StreamCacheKeys.isRemoteScheme(uri.scheme) ||
            cacheKey.isBlank() ||
            MediaUrlBuilder.isUniversalTranscodeUrl(uri.toString())
        ) {
            return@withContext
        }

        val knownLength = runCatching {
            ContentMetadata.getContentLength(cache.getContentMetadata(cacheKey))
                .takeIf { it != C.LENGTH_UNSET.toLong() && it > 0L }
        }.getOrNull()

        val targetLength = if (knownLength != null) minOf(knownLength, maxBytes) else maxBytes
        if (runCatching { cache.isCached(cacheKey, 0L, targetLength) }.getOrDefault(false)) {
            return@withContext
        }

        val dataSpec = DataSpec.Builder()
            .setUri(uri)
            .setKey(cacheKey)
            .setPosition(0L)
            .setLength(targetLength)
            .build()

        val cacheDataSource = cacheDataSourceFactory.createDataSource()
        val writer = CacheWriter(
            cacheDataSource,
            dataSpec,
            ByteArray(COPY_BUFFER_BYTES),
            null
        )

        val job = coroutineContext[kotlinx.coroutines.Job]
        val handle = job?.invokeOnCompletion { cause ->
            if (cause != null) {
                writer.cancel()
            }
        }
        try {
            writer.cache()
            refreshUsedBytes()
        } catch (cancelled: CancellationException) {
            writer.cancel()
            throw cancelled
        } catch (_: InterruptedIOException) {
            // Cancelled mid-transfer by a newer track transition or pause.
        } catch (_: Exception) {
            // Best-effort pre-cache must never disrupt active playback.
        } finally {
            handle?.dispose()
        }
    }

    companion object {
        const val CACHE_DIR_NAME = "media3_stream_cache"
        const val MAX_CACHE_BYTES = 64L * 1024L * 1024L
        const val HEAD_PRECACHE_MAX_BYTES = 256L * 1024L
        const val DEFAULT_PRECACHE_MAX_BYTES = 8L * 1024L * 1024L
        private const val CACHE_FRAGMENT_BYTES = 2L * 1024L * 1024L
        private const val COPY_BUFFER_BYTES = 16 * 1024
        private const val STREAM_CONNECT_TIMEOUT_SECONDS = 10L
        private const val STREAM_READ_TIMEOUT_SECONDS = 15L
    }
}

object LookaheadPreCachePolicy {
    const val HEAD_DEBOUNCE_MS = 3_000L
    const val HEAD_PRECACHE_MAX_BYTES = StreamCacheManager.HEAD_PRECACHE_MAX_BYTES
    const val END_LOOKAHEAD_WINDOW_MS = 20_000L

    fun delayBeforeFullLookaheadMs(
        positionMs: Long,
        playerDurationMs: Long,
        metadataDurationMs: Long,
        streamOffsetMs: Long = 0L
    ): Long? {
        val effectiveDuration = PlaybackDurationResolver.resolveDurationMs(
            playerDurationMs = playerDurationMs,
            metadataDurationMs = metadataDurationMs,
            streamOffsetMs = streamOffsetMs
        )
        if (effectiveDuration <= 0L) return null
        val safePos = positionMs.coerceAtLeast(0L)
        return (effectiveDuration - safePos - END_LOOKAHEAD_WINDOW_MS).coerceAtLeast(0L)
    }
}

/**
 * Two-stage lookahead pre-cache scheduler:
 * 1. After [debounceMs] (3.0s) of continuous playback on Track N, triggers a lightweight
 *    256 KB head pre-warm of Track N+1 while the LTE modem is still awake from starting Track N.
 *    Rapid skips cancel before [debounceMs] elapses so zero transcodes or bytes are wasted.
 * 2. Near the end of Track N (~20s remaining), triggers full lookahead caching for Track N+1.
 */
class DebouncedHeadPreWarmController(
    private val scope: CoroutineScope,
    private val debounceMs: Long = LookaheadPreCachePolicy.HEAD_DEBOUNCE_MS,
    private val preWarmHead: suspend (mediaId: String) -> Unit,
    private val preCacheFull: suspend (mediaId: String) -> Unit
) {
    private var activeJob: Job? = null
    private var activeMediaId: String? = null

    fun schedule(
        mediaId: String,
        delayToFullLookaheadMs: Long?,
        forceReschedule: Boolean = false
    ) {
        if (!forceReschedule && activeJob?.isActive == true && activeMediaId == mediaId) {
            return
        }
        cancel()
        activeMediaId = mediaId
        activeJob = scope.launch {
            delay(debounceMs)
            preWarmHead(mediaId)

            val remainingToEndWindow = delayToFullLookaheadMs
                ?.let { (it - debounceMs).coerceAtLeast(0L) }
                ?: return@launch
            if (remainingToEndWindow > 0L) {
                delay(remainingToEndWindow)
            }
            preCacheFull(mediaId)
        }
    }

    fun cancelIfDifferent(mediaId: String?) {
        if (mediaId != activeMediaId) {
            cancel()
        }
    }

    fun cancel() {
        activeJob?.cancel()
        activeJob = null
        activeMediaId = null
    }
}
