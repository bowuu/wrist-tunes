package io.github.wristtunes.data.update

import android.content.Context
import io.github.wristtunes.data.network.NetworkTransport
import io.github.wristtunes.data.settings.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class NoOpAppUpdater : AppUpdater {
    override val isSelfUpdateEnabled: Boolean = false
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    override val state: StateFlow<UpdateState> = _state.asStateFlow()

    override fun checkForUpdates(installedVersion: String) = Unit

    override fun maybeAutoCheckOnForeground(
        hasValidatedInternet: () -> Boolean,
        installedVersion: String,
        nowMs: () -> Long
    ) = Unit

    override fun cancelPendingAutoCheck() = Unit

    override fun syncBackgroundCheckSchedule(enabled: Boolean) = Unit

    override fun startUpdate(release: AvailableUpdate) = Unit
}

internal fun createAppUpdater(
    context: Context,
    settingsRepository: SettingsRepository,
    onBytesTransferred: (NetworkTransport, Long) -> Unit = { _, _ -> },
    onDiagnosticEvent: (String) -> Unit = {},
    onTransferComplete: () -> Unit = {}
): AppUpdater = NoOpAppUpdater()
