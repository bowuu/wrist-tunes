package io.github.wristtunes.data.update

import io.github.wristtunes.BuildConfig
import kotlinx.coroutines.flow.StateFlow

/**
 * Flavor-scoped update seam: `github` provides signed GitHub Releases self-updates via
 * `PackageInstaller`, while `play` provides a zero-network no-op implementation.
 */
interface AppUpdater {
    val isSelfUpdateEnabled: Boolean
    val state: StateFlow<UpdateState>

    fun checkForUpdates(installedVersion: String = BuildConfig.VERSION_NAME)

    fun maybeAutoCheckOnForeground(
        hasValidatedInternet: () -> Boolean,
        installedVersion: String = BuildConfig.VERSION_NAME,
        nowMs: () -> Long = { System.currentTimeMillis() }
    )

    fun cancelPendingAutoCheck()

    fun syncBackgroundCheckSchedule(enabled: Boolean) = Unit

    fun startUpdate(release: AvailableUpdate)
}
