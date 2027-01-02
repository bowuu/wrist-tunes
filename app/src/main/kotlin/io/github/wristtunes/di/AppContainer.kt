package io.github.wristtunes.di

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import io.github.wristtunes.data.api.AuthHeaderInterceptor
import io.github.wristtunes.data.api.CrossOriginRedirectTokenGuard
import io.github.wristtunes.data.api.MediaServerApi
import io.github.wristtunes.data.api.ProtocolHeaders
import io.github.wristtunes.data.network.DataUsageTracker
import io.github.wristtunes.data.network.NetworkTransport
import io.github.wristtunes.data.offline.DownloadController
import io.github.wristtunes.data.offline.OfflineRepository
import io.github.wristtunes.data.offline.SyncQueueManager
import io.github.wristtunes.data.offline.WristTunesDatabase
import io.github.wristtunes.data.repository.ServerAuthRepository
import io.github.wristtunes.data.settings.SettingsRepository
import io.github.wristtunes.data.update.AppUpdater
import io.github.wristtunes.data.update.createAppUpdater
import io.github.wristtunes.playback.AudioOffloadRuntimeState
import io.github.wristtunes.playback.AudioRoutingGuard
import io.github.wristtunes.playback.DiagnosticTag
import io.github.wristtunes.playback.PlaybackController
import io.github.wristtunes.playback.PlaybackDiagnosticsStore
import io.github.wristtunes.playback.SleepTimerController
import io.github.wristtunes.playback.StreamCacheManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.EventListener
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Lightweight manual DI container to avoid Hilt/KSP overhead on a single-module watch app.
 */
class AppContainer(context: Context) {
    private data class CachedAuth(
        val clientId: String,
        val baseUrl: String,
        val token: String,
        val allowedOrigins: Set<String> = emptySet()
    )

    private val appContext = context.applicationContext
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initMutex = Mutex()

    @Volatile
    private var cachedAuth = CachedAuth(clientId = "", baseUrl = "", token = "", allowedOrigins = emptySet())

    private val _isInitialized = MutableStateFlow(false)
    val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()

    @Volatile
    private var initialized = false

    val settingsRepository = SettingsRepository(
        context = appContext,
        onAuthChanged = { clientId, baseUrl, token, allowedOrigins ->
            cachedAuth = CachedAuth(
                clientId = clientId,
                baseUrl = baseUrl,
                token = token,
                allowedOrigins = allowedOrigins
            )
        }
    )

    val diagnosticsStore = PlaybackDiagnosticsStore(
        offloadScope = appScope
    )

    val dataUsageTracker = DataUsageTracker(
        storage = settingsRepository.dataUsageStorage
    )

    suspend fun ensureInitialized() {
        if (initialized) return
        initMutex.withLock {
            if (!initialized) {
                val initial = settingsRepository.ensureInitialized()
                cachedAuth = buildCachedAuth(initial)
                try {
                    dataUsageTracker.initialize()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Counter starts fresh in memory if DataStore read fails transiently.
                }
                diagnosticsStore.updateAudioOffloadState(
                    state = if (initial.audioOffloadEnabled) {
                        AudioOffloadRuntimeState.ENABLED_WAITING
                    } else {
                        AudioOffloadRuntimeState.OFF_BY_SETTING
                    },
                    logTransition = false
                )
                refreshDiagnosticsTransport()
                initialized = true
                _isInitialized.value = true
            }
        }
    }

    fun resolveCurrentNetworkTransport(): NetworkTransport = NetworkTransport.current(appContext)

    fun refreshDiagnosticsTransport(): NetworkTransport =
        resolveCurrentNetworkTransport().also { diagnosticsStore.updateTransport(it) }

    init {
        dataUsageTracker.setAutoFlushHandler {
            appScope.launch {
                try {
                    dataUsageTracker.flush(force = false)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Retried on next flush trigger.
                }
            }
        }
        refreshDiagnosticsTransport()
        appScope.launch {
            ensureInitialized()
            settingsRepository.settingsFlow.collectLatest { settings ->
                cachedAuth = buildCachedAuth(settings)
                if (!settings.audioOffloadEnabled) {
                    diagnosticsStore.updateAudioOffloadState(
                        state = AudioOffloadRuntimeState.OFF_BY_SETTING,
                        logTransition = false
                    )
                } else if (diagnosticsStore.audioOffloadRuntimeState.value == AudioOffloadRuntimeState.OFF_BY_SETTING) {
                    diagnosticsStore.updateAudioOffloadState(
                        state = AudioOffloadRuntimeState.ENABLED_WAITING,
                        logTransition = false
                    )
                }
            }
        }
    }

    private fun buildCachedAuth(settings: io.github.wristtunes.data.model.AppSettings): CachedAuth {
        val allowedOrigins = if (settings.hasServerCredentials) {
            ProtocolHeaders.buildVerifiedOrigins(
                activeBaseUrl = settings.activeBaseUrl,
                activeServerId = settings.activeServerId,
                savedServers = settings.savedServers
            )
        } else {
            emptySet()
        }
        return CachedAuth(
            clientId = settings.clientIdentifier,
            baseUrl = settings.activeBaseUrl,
            token = settings.activeToken,
            allowedOrigins = allowedOrigins
        )
    }

    private fun isCellularOnlyNetwork(): Boolean = runCatching {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return@runCatching false
        val active = cm.activeNetwork ?: return@runCatching false
        val caps = cm.getNetworkCapabilities(active) ?: return@runCatching false
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }.getOrDefault(false)

    val authHeaderInterceptor: AuthHeaderInterceptor by lazy {
        AuthHeaderInterceptor(
            clientIdentifierProvider = { cachedAuth.clientId },
            tokenProvider = { cachedAuth.token },
            activeBaseUrlProvider = { cachedAuth.baseUrl },
            allowedOriginsProvider = { cachedAuth.allowedOrigins }
        )
    }

    val wifiDataUsageEventListenerFactory: EventListener.Factory by lazy {
        dataUsageTracker.eventListenerFactory(
            fixedTransport = NetworkTransport.WIFI,
            transportProvider = ::resolveCurrentNetworkTransport
        )
    }

    val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(authHeaderInterceptor)
            .addNetworkInterceptor(CrossOriginRedirectTokenGuard())
            .eventListenerFactory(
                dataUsageTracker.eventListenerFactory(
                    transportProvider = ::resolveCurrentNetworkTransport
                )
            )
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    val mediaServerApi: MediaServerApi by lazy {
        MediaServerApi(httpClient = httpClient)
    }

    // Flavor-provided updater: `github` wires a separate unauthenticated GitHub client;
    // `play` provides a zero-network no-op updater.
    val appUpdater: AppUpdater by lazy {
        createAppUpdater(
            context = appContext,
            settingsRepository = settingsRepository,
            onBytesTransferred = { transport, bytes ->
                dataUsageTracker.recordBytes(transport, bytes)
            },
            onDiagnosticEvent = { message ->
                diagnosticsStore.record(DiagnosticTag.OTA, message)
            },
            onTransferComplete = {
                appScope.launch {
                    try {
                        dataUsageTracker.flush(force = true)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Retried on next flush trigger.
                    }
                }
            }
        )
    }

    val authRepository: ServerAuthRepository by lazy {
        ServerAuthRepository(
            api = mediaServerApi,
            settingsRepository = settingsRepository,
            ensureInitialized = ::ensureInitialized,
            isCellularOnly = ::isCellularOnlyNetwork,
            downloadedPlaylistKeysProvider = { offlineRepository.getDownloadedPlaylistKeys() }
        )
    }

    val database: WristTunesDatabase by lazy {
        WristTunesDatabase.create(appContext)
    }

    val offlineRepository: OfflineRepository by lazy {
        OfflineRepository(
            context = appContext,
            dao = database.offlineDao()
        )
    }

    val syncQueueManager: SyncQueueManager by lazy {
        SyncQueueManager(
            api = mediaServerApi,
            authRepository = authRepository,
            offlineRepository = offlineRepository
        )
    }

    val downloadController: DownloadController by lazy {
        DownloadController(context = appContext)
    }

    val audioRoutingGuard: AudioRoutingGuard by lazy {
        AudioRoutingGuard(context = appContext)
    }

    val sleepTimerController: SleepTimerController by lazy {
        SleepTimerController(scope = appScope)
    }

    // Singleton process-wide 64 MB LRU Media3 SimpleCache shared by PlaybackService,
    // LTE lookahead pre-cacher, OfflineDownloadService promotion, and Settings UI.
    val streamCacheManager: StreamCacheManager by lazy {
        StreamCacheManager(
            context = appContext,
            okHttpClient = httpClient
        )
    }

    val playbackController: PlaybackController by lazy {
        PlaybackController(
            context = appContext,
            offlineRepository = offlineRepository,
            settingsRepository = settingsRepository,
            ensureInitialized = ::ensureInitialized,
            diagnosticsStore = diagnosticsStore
        )
    }
}
