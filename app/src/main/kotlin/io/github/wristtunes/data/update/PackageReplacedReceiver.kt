package io.github.wristtunes.data.update

import android.app.job.JobScheduler
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.wristtunes.BuildConfig
import io.github.wristtunes.WristTunesApp
import io.github.wristtunes.tile.WristTunesSurfaceUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Protected system broadcast receiver run after app updates so stale update badges
 * are cleared and the Quick Resume tile / complication refresh cleanly.
 */
class PackageReplacedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val appContext = context.applicationContext
        val pendingResult = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                // Clean up any orphaned WorkManager JobScheduler jobs / DB left over from <= v0.2.0.
                try {
                    val jobScheduler = appContext.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
                    jobScheduler?.allPendingJobs
                        ?.filter { it.service.className.startsWith("androidx.work.") }
                        ?.forEach { jobScheduler.cancel(it.id) }
                    appContext.noBackupFilesDir.listFiles()
                        ?.filter { it.name.startsWith("androidx.work.workdb") }
                        ?.forEach { it.delete() }
                } catch (_: Exception) {
                    // Best-effort legacy cleanup.
                }
                WristTunesSurfaceUpdater.requestAllUpdates(appContext, force = true)
                val app = appContext as? WristTunesApp
                val settingsRepo = app?.container?.settingsRepository
                if (settingsRepo != null) {
                    val settings = settingsRepo.settingsFlow.first()
                    val cached = settings.cachedAvailableUpdate
                    if (cached != null && !VersionComparator.isNewer(cached.tagName, BuildConfig.VERSION_NAME)) {
                        settingsRepo.clearCachedAvailableUpdate()
                    }
                    app.container.appUpdater.syncBackgroundCheckSchedule(settings.autoCheckUpdates)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
