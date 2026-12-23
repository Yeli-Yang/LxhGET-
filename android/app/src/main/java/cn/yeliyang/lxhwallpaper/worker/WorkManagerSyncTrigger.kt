package cn.yeliyang.lxhwallpaper.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import cn.yeliyang.lxhwallpaper.domain.PollScheduler
import cn.yeliyang.lxhwallpaper.domain.SyncTrigger
import java.util.concurrent.TimeUnit

class WorkManagerSyncTrigger(private val context: Context) : SyncTrigger {

    override fun scheduleNext(delayMinutes: Long, wifiOnly: Boolean) {
        enqueueScheduled(delayMinutes, wifiOnly, ExistingWorkPolicy.REPLACE)
        ensureDailyWatchdog(wifiOnly, updateConstraints = true)
    }

    /**
     * Safe self-rearm called from inside SyncWorker so it never cancels its own executing job.
     */
    fun scheduleNextFromWorker(delayMinutes: Long, wifiOnly: Boolean) {
        enqueueScheduled(delayMinutes, wifiOnly, ExistingWorkPolicy.APPEND_OR_REPLACE)
        ensureDailyWatchdog(wifiOnly, updateConstraints = false)
    }

    /**
     * Independent 24h PeriodicWorkRequest watchdog rail: even if a one-shot job is ever
     * cancelled by an OTA reboot or unexpected failure, this OS-level periodic safety net
     * resurrects the adaptive sync chain automatically within a day.
     */
    fun ensureDailyWatchdog(wifiOnly: Boolean, updateConstraints: Boolean) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()

        val watchdog = PeriodicWorkRequestBuilder<SyncWorker>(
            PollScheduler.WATCHDOG_PERIOD_HOURS,
            TimeUnit.HOURS,
            PollScheduler.WATCHDOG_FLEX_HOURS,
            TimeUnit.HOURS,
        )
            .setInitialDelay(12L, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()

        val policy = if (updateConstraints) {
            ExistingPeriodicWorkPolicy.UPDATE
        } else {
            ExistingPeriodicWorkPolicy.KEEP
        }
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            UNIQUE_WATCHDOG_WORK,
            policy,
            watchdog,
        )
    }

    private fun enqueueScheduled(delayMinutes: Long, wifiOnly: Boolean, policy: ExistingWorkPolicy) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()

        val req = OneTimeWorkRequestBuilder<SyncWorker>()
            .setInitialDelay(delayMinutes.coerceAtLeast(15L), TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_SCHEDULED_WORK,
            policy,
            req,
        )
    }

    override fun triggerImmediateSync(reason: String, wifiOnly: Boolean) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()

        val req = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_IMMEDIATE_WORK,
            ExistingWorkPolicy.KEEP,
            req,
        )
    }

    override fun cancelAll() {
        val wm = WorkManager.getInstance(context)
        wm.cancelUniqueWork(UNIQUE_SCHEDULED_WORK)
        wm.cancelUniqueWork(UNIQUE_IMMEDIATE_WORK)
        wm.cancelUniqueWork(UNIQUE_WATCHDOG_WORK)
    }

    companion object {
        private const val UNIQUE_SCHEDULED_WORK = "lxh_scheduled_wallpaper_sync"
        private const val UNIQUE_IMMEDIATE_WORK = "lxh_immediate_wallpaper_sync"
        private const val UNIQUE_WATCHDOG_WORK = "lxh_daily_watchdog_sync"
    }
}
