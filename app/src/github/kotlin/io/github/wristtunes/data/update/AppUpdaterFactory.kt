package io.github.wristtunes.data.update

import android.content.Context
import io.github.wristtunes.data.settings.SettingsRepository
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

internal fun createAppUpdater(
    context: Context,
    settingsRepository: SettingsRepository
): AppUpdater {
    // Strictly unauthenticated client for GitHub Releases API and APK downloads
    // so media server tokens and client headers NEVER leak to github.com / githubusercontent.com.
    val githubOkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    val releaseChecker = GitHubReleaseChecker(httpClient = githubOkHttpClient)

    return AppSelfUpdater(
        context = context,
        httpClient = githubOkHttpClient,
        releaseChecker = releaseChecker,
        settingsRepository = settingsRepository
    )
}
