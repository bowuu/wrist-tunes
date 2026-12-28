package io.github.wristtunes.data.update

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.core.content.IntentCompat
import io.github.wristtunes.WristTunesApp

/**
 * Internal-only receiver for explicit `PackageInstaller.Session.commit()` status callbacks.
 */
class UpdateInstallReceiver : BroadcastReceiver() {

    // BroadcastReceiver context (non-Activity) requires FLAG_ACTIVITY_NEW_TASK for the installer prompt.
    @SuppressLint("WearRecents")
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_INSTALL_STATUS) return
        val updater = (context.applicationContext as? WristTunesApp)?.container?.appUpdater as? AppSelfUpdater
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val statusMessage = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent = IntentCompat.getParcelableExtra(
                    intent,
                    Intent.EXTRA_INTENT,
                    Intent::class.java
                )
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    val launched = runCatching { context.startActivity(confirmIntent) }.isSuccess
                    if (launched) {
                        updater?.onInstallStatus(UpdateState.AwaitingUserConfirmation)
                    } else {
                        updater?.onInstallStatus(
                            UpdateState.Error("Unable to open system install prompt.")
                        )
                    }
                } else {
                    updater?.onInstallStatus(
                        UpdateState.Error("System requested confirmation without an intent.")
                    )
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                updater?.onInstallSucceeded()
            }

            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                updater?.onInstallStatus(UpdateState.Error("Update cancelled."))
            }

            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE,
            PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                updater?.onInstallStatus(
                    UpdateState.Error(
                        message = "Signing key mismatch. Uninstall this build once, then install the signed GitHub release APK.",
                        isSignatureMismatch = true
                    )
                )
            }

            PackageInstaller.STATUS_FAILURE_STORAGE -> {
                updater?.onInstallStatus(
                    UpdateState.Error("Not enough watch storage for update.")
                )
            }

            PackageInstaller.STATUS_FAILURE_INVALID -> {
                updater?.onInstallStatus(
                    UpdateState.Error("Update APK is invalid or corrupted.")
                )
            }

            PackageInstaller.STATUS_FAILURE_BLOCKED -> {
                updater?.onInstallStatus(
                    UpdateState.Error("Install blocked by system policy.")
                )
            }

            else -> {
                updater?.onInstallStatus(
                    UpdateState.Error(
                        statusMessage?.takeIf { it.isNotBlank() } ?: "Install failed (code $status)."
                    )
                )
            }
        }
    }

    companion object {
        const val ACTION_INSTALL_STATUS = "io.github.wristtunes.action.INSTALL_STATUS"
    }
}
