package io.github.wristtunes.data.update

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import io.github.wristtunes.WristTunesApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Lightweight, charging + unmetered metadata-only update check job (`github` flavor ONLY).
 *
 * Uses Android's `JobScheduler` directly with `setPersisted(false)` (no WorkManager, no
 * `RECEIVE_BOOT_COMPLETED`). NEVER downloads or installs APKs in the background — only caches
 * release metadata in DataStore so the Home update chip is ready when the user wakes the watch.
 */
class UpdateCheckJobService : JobService() {

    private val jobScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeCheckJob: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val updater = (application as? WristTunesApp)?.container?.appUpdater as? AppSelfUpdater
        if (updater == null) {
            return false
        }
        activeCheckJob?.cancel()
        activeCheckJob = jobScope.launch {
            try {
                updater.runBackgroundMetadataCheck()
            } finally {
                activeCheckJob = null
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        activeCheckJob?.cancel()
        activeCheckJob = null
        return false
    }

    override fun onDestroy() {
        activeCheckJob?.cancel()
        jobScope.cancel()
        super.onDestroy()
    }
}

internal object UpdateCheckJobScheduler {
    const val JOB_ID = 4201
    private const val PERIOD_MS = 24L * 60L * 60L * 1000L
    private const val FLEX_MS = 4L * 60L * 60L * 1000L

    fun sync(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        val jobScheduler = appContext.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
            ?: return
        if (!enabled) {
            try {
                jobScheduler.cancel(JOB_ID)
            } catch (_: Exception) {
                // Best-effort job cancellation.
            }
            return
        }
        val alreadyScheduled = runCatching {
            jobScheduler.getPendingJob(JOB_ID) != null
        }.getOrDefault(false)
        if (alreadyScheduled) return

        val component = ComponentName(appContext, UpdateCheckJobService::class.java)
        val jobInfo = JobInfo.Builder(JOB_ID, component)
            .setRequiresCharging(true)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
            .setPeriodic(PERIOD_MS, FLEX_MS)
            .setPersisted(false)
            .build()
        try {
            jobScheduler.schedule(jobInfo)
        } catch (_: Exception) {
            // Best-effort job scheduling.
        }
    }
}
