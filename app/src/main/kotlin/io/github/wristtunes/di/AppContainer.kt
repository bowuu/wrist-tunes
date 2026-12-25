package io.github.wristtunes.di

import android.content.Context
import io.github.wristtunes.data.api.AuthHeaderInterceptor
import io.github.wristtunes.data.api.MediaServerApi
import io.github.wristtunes.data.offline.DownloadController
import io.github.wristtunes.data.offline.OfflineRepository
import io.github.wristtunes.data.offline.WristTunesDatabase
import io.github.wristtunes.data.repository.ServerAuthRepository
import io.github.wristtunes.data.settings.SettingsRepository
import io.github.wristtunes.playback.AudioRoutingGuard
import io.github.wristtunes.playback.PlaybackController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Lightweight manual DI container to avoid Hilt/KSP overhead on a single-module watch app.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var cachedClientId: String = ""

    @Volatile
    private var cachedToken: String = ""

    val settingsRepository = SettingsRepository(appContext)

    init {
        scope.launch {
            val initial = settingsRepository.ensureInitialized()
            cachedClientId = initial.clientIdentifier
            cachedToken = initial.activeToken
            settingsRepository.settingsFlow.collectLatest { settings ->
                cachedClientId = settings.clientIdentifier
                cachedToken = settings.activeToken
            }
        }
    }

    val authHeaderInterceptor = AuthHeaderInterceptor(
        clientIdentifierProvider = { cachedClientId },
        tokenProvider = { cachedToken }
    )

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(authHeaderInterceptor)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    val mediaServerApi = MediaServerApi(httpClient = httpClient)

    val authRepository = ServerAuthRepository(
        api = mediaServerApi,
        settingsRepository = settingsRepository
    )

    val database = WristTunesDatabase.create(appContext)

    val offlineRepository = OfflineRepository(
        context = appContext,
        dao = database.offlineDao()
    )

    val downloadController = DownloadController(context = appContext)

    val audioRoutingGuard = AudioRoutingGuard(context = appContext)

    val playbackController = PlaybackController(
        context = appContext,
        offlineRepository = offlineRepository,
        settingsRepository = settingsRepository
    )
}
