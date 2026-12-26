package io.github.wristtunes.data.update

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.wristtunes.BuildConfig
import io.github.wristtunes.WristTunesApp
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Charging-only background checker for GitHub Releases metadata.
 *
 * Uses [NetworkType.CONNECTED] (NOT `UNMETERED`) because Wear OS routinely keeps Wi-Fi off
 * while on the charger and routes traffic over Bluetooth proxy or LTE, which Android marks
 * metered. Only caches release metadata for UI badging — never downloads or installs APKs.
 */
class UpdateCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? WristTunesApp ?: return Result.success()
        val settingsRepository = app.container.settingsRepository
        val settings = settingsRepository.settingsFlow.first()
        if (!settings.autoCheckUpdates) {
            return Result.success()
        }

        when (val check = app.container.releaseChecker.checkForUpdate(BuildConfig.VERSION_NAME)) {
            is ReleaseCheckResult.UpdateAvailable -> {
                settingsRepository.setCachedAvailableUpdate(check.update)
            }
            is ReleaseCheckResult.UpToDate -> {
                settingsRepository.clearCachedAvailableUpdate()
            }
            is ReleaseCheckResult.Failed -> Unit
        }
        return Result.success()
    }

    companion object {
        const val UNIQUE_WORK_NAME = "wristtunes_ota_update_check"

        fun syncSchedule(
            context: Context,
            enabled: Boolean,
            replaceExisting: Boolean = false
        ) {
            runCatching {
                val workManager = WorkManager.getInstance(context.applicationContext)
                if (!enabled) {
                    workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
                    return@runCatching
                }

                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .setRequiresCharging(true)
                    .build()

                val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(24, TimeUnit.HOURS)
                    .setConstraints(constraints)
                    .build()

                val policy = if (replaceExisting) {
                    ExistingPeriodicWorkPolicy.UPDATE
                } else {
                    ExistingPeriodicWorkPolicy.KEEP
                }

                workManager.enqueueUniquePeriodicWork(UNIQUE_WORK_NAME, policy, request)
            }
        }
    }
}
