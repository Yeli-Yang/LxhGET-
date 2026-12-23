package cn.yeliyang.lxhwallpaper.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import cn.yeliyang.lxhwallpaper.domain.SyncTrigger
import java.util.concurrent.TimeUnit

class WorkManagerSyncTrigger(private val context: Context) : SyncTrigger {

    override fun scheduleNext(delayMinutes: Long, wifiOnly: Boolean) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()

        val req = OneTimeWorkRequestBuilder<SyncWorker>()
            .setInitialDelay(delayMinutes.coerceAtLeast(15L), TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_SCHEDULED_WORK,
            ExistingWorkPolicy.REPLACE,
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
    }

    companion object {
        private const val UNIQUE_SCHEDULED_WORK = "lxh_scheduled_wallpaper_sync"
        private const val UNIQUE_IMMEDIATE_WORK = "lxh_immediate_wallpaper_sync"
    }
}
