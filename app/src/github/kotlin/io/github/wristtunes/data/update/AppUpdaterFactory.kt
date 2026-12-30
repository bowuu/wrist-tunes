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
    val githubOkHttpClient = OkHttpClient.Builder()
        .eventListenerFactory(
            DataUsageEventListenerFactory.create(
                transportProvider = transportProvider,
                onBytesTransferred = onBytesTransferred
            )
        )
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    val releaseChecker = GitHubReleaseChecker(httpClient = githubOkHttpClient)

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
