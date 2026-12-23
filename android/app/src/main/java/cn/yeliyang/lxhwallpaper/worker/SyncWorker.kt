package cn.yeliyang.lxhwallpaper.worker

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import cn.yeliyang.lxhwallpaper.LxhApp
import cn.yeliyang.lxhwallpaper.R
import cn.yeliyang.lxhwallpaper.data.ImageFetchResult
import cn.yeliyang.lxhwallpaper.data.LastSyncStatus
import cn.yeliyang.lxhwallpaper.data.ManifestFetchResult
import cn.yeliyang.lxhwallpaper.domain.PollScheduler
import cn.yeliyang.lxhwallpaper.domain.SyncAction
import cn.yeliyang.lxhwallpaper.domain.SyncDecision
import cn.yeliyang.lxhwallpaper.ui.MainActivity
import cn.yeliyang.lxhwallpaper.wallpaper.KeepAliveHelper
import cn.yeliyang.lxhwallpaper.wallpaper.WallpaperApplyResult
import java.time.Instant

class SyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as LxhApp
        val settings = app.prefs.current()

        if (!settings.onboardingDone || !settings.autoUpdate || settings.target == null) {
            app.syncTrigger.cancelAll()
            return Result.success()
        }

        val fetchRes = app.manifestRepository.fetchManifest()
        when (fetchRes) {
            is ManifestFetchResult.Blocked -> {
                app.prefs.setSyncStatus(LastSyncStatus.BLOCKED, fetchRes.reason)
                app.syncTrigger.scheduleNext(delayMinutes = 120L, wifiOnly = settings.wifiOnly)
                return Result.success()
            }
            is ManifestFetchResult.InvalidPayload -> {
                app.prefs.setSyncStatus(LastSyncStatus.BLOCKED, fetchRes.reason)
                app.syncTrigger.scheduleNext(delayMinutes = 120L, wifiOnly = settings.wifiOnly)
                return Result.success()
            }
            is ManifestFetchResult.NetworkError -> {
                app.prefs.setSyncStatus(LastSyncStatus.OFFLINE, fetchRes.reason)
                return Result.retry()
            }
            is ManifestFetchResult.Success -> {
                val manifest = fetchRes.manifest
                app.prefs.cacheManifest(fetchRes.rawJson)

                val latestIssue = manifest.latestIssue()
                val decision = SyncDecision.decideBackgroundSync(
                    state = settings.toSyncSnapshot(),
                    manifestLatest = latestIssue?.asRef(),
                )

                if (decision is SyncAction.Apply && latestIssue != null) {
                    val variant = if (settings.useOriginal) latestIssue.orig else latestIssue.display
                    val dlRes = app.imageFetcher.downloadVerified(variant.url, variant.sha256)
                    if (dlRes is ImageFetchResult.Success) {
                        val applyRes = app.wallpaperApplier.apply(
                            verifiedImageFile = dlRes.file,
                            subjectBox = latestIssue.subjectBox,
                            target = settings.target,
                        )
                        when (applyRes) {
                            WallpaperApplyResult.Success -> {
                                app.prefs.recordAutoApply(latestIssue.asRef())
                            }
                            is WallpaperApplyResult.Failed -> {
                                app.prefs.setSyncStatus(LastSyncStatus.APPLY_FAILED, applyRes.reason)
                                postManualFallbackNotification(latestIssue.title)
                            }
                        }
                    } else {
                        app.prefs.setSyncStatus(LastSyncStatus.APPLY_FAILED, "壁纸下载校验未通过，已保留当前壁纸")
                    }
                }

                // Always re-arm next check from server-driven manifest policy
                val jitter = app.prefs.ensureJitterSeed()
                val updatedLatestDate = latestIssue?.date
                val delayMin = PollScheduler.computeNextDelayMinutes(
                    now = Instant.now(),
                    nextExpected = manifest.nextExpected,
                    latestIssueDate = updatedLatestDate,
                    poll = manifest.poll,
                    jitterFraction = jitter,
                )
                app.syncTrigger.scheduleNext(delayMin, settings.wifiOnly)
                return Result.success()
            }
        }
    }

    private fun postManualFallbackNotification(issueTitle: String) {
        if (!KeepAliveHelper.isNotificationsGranted(applicationContext)) return
        val nm = applicationContext.getSystemService(NotificationManager::class.java) ?: return
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            applicationContext,
            1001,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = NotificationCompat.Builder(applicationContext, LxhApp.CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("【$issueTitle】新壁纸已备好")
            .setContentText("系统限制了后台直接切换，点此一键换上最新壁纸")
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        nm.notify(1001, notif)
    }
}
