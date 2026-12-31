package io.github.wristtunes.data.update

import android.content.Context
import io.github.wristtunes.data.network.DataUsageEventListenerFactory
import io.github.wristtunes.data.network.NetworkTransport
import io.github.wristtunes.data.settings.SettingsRepository
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

internal fun createAppUpdater(
    context: Context,
    settingsRepository: SettingsRepository,
    onBytesTransferred: (NetworkTransport, Long) -> Unit = { _, _ -> },
    onDiagnosticEvent: (String) -> Unit = {},
    onTransferComplete: () -> Unit = {}
): AppUpdater {
    val appContext = context.applicationContext
    val transportProvider: () -> NetworkTransport = { NetworkTransport.current(appContext) }

    // Strictly unauthenticated client for GitHub Releases API and APK downloads
    // so media server tokens and client headers NEVER leak to github.com / githubusercontent.com.
    // Keep generous transfer timeouts for APK downloads while enabling Happy Eyeballs fast fallback
    // so stalled IPv6 routes on Wear OS BT proxy / cold LTE fail over immediately.
    val githubOkHttpClient = OkHttpClient.Builder()
        .eventListenerFactory(
            DataUsageEventListenerFactory.create(
                transportProvider = transportProvider,
                onBytesTransferred = onBytesTransferred
            )
        )
        .fastFallback(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    // Dedicated metadata client shares pool/dispatcher/eventListener with githubOkHttpClient
    // (still unauthenticated, zero extra threads) but enforces snappy deadlines for tiny ~2 KB
    // releases/latest JSON probes so the watch screen never blacks out waiting on a cold stall.
    val metadataOkHttpClient = githubOkHttpClient.newBuilder()
        .connectTimeout(GitHubReleaseChecker.DEFAULT_CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(GitHubReleaseChecker.DEFAULT_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(GitHubReleaseChecker.DEFAULT_WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .callTimeout(GitHubReleaseChecker.DEFAULT_CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    val releaseChecker = GitHubReleaseChecker(
        httpClient = metadataOkHttpClient,
        metadataTimeoutMs = GitHubReleaseChecker.DEFAULT_METADATA_TIMEOUT_MS
    )

    return AppSelfUpdater(
        context = appContext,
        httpClient = githubOkHttpClient,
        releaseChecker = releaseChecker,
        settingsRepository = settingsRepository,
        transportProvider = transportProvider,
        onBytesTransferred = onBytesTransferred,
        onDiagnosticEvent = onDiagnosticEvent,
        onTransferComplete = onTransferComplete
    )
}
