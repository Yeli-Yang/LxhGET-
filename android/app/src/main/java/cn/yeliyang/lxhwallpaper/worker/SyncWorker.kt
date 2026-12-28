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
import cn.yeliyang.lxhwallpaper.data.UserSettings
import cn.yeliyang.lxhwallpaper.domain.PollScheduler
import cn.yeliyang.lxhwallpaper.domain.SyncAction
import cn.yeliyang.lxhwallpaper.domain.SyncDecision
import cn.yeliyang.lxhwallpaper.ui.MainActivity
import cn.yeliyang.lxhwallpaper.wallpaper.BackgroundApplyOutcome
import cn.yeliyang.lxhwallpaper.wallpaper.KeepAliveHelper
import kotlinx.coroutines.CancellationException
import java.time.Instant

class SyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as LxhApp
        return app.wallpaperCoordinator.withBackgroundSyncLock {
            val settings = app.prefs.current()
            if (!settings.onboardingDone || !settings.autoUpdate || settings.target == null) {
                app.syncTrigger.cancelAll()
                return@withBackgroundSyncLock Result.success()
            }

            try {
                runSyncAttempt(app, settings)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                app.prefs.setSyncStatus(
                    LastSyncStatus.OFFLINE,
                    "后台同步遇到临时异常，将在稍后自动重试：${t.javaClass.simpleName}",
                )
                val fresh = app.prefs.current()
                retryOrRearm(app, fresh)
            }
        }
    }

    private suspend fun runSyncAttempt(
        app: LxhApp,
        initialSettings: UserSettings,
    ): Result {
        val fetchRes = app.manifestRepository.fetchManifest()
        when (fetchRes) {
            is ManifestFetchResult.Blocked -> {
                app.prefs.setSyncStatus(LastSyncStatus.BLOCKED, fetchRes.reason)
                rearmFallbackIfEnabled(app, app.prefs.current())
                return Result.success()
            }
            is ManifestFetchResult.InvalidPayload -> {
                app.prefs.setSyncStatus(LastSyncStatus.BLOCKED, fetchRes.reason)
                rearmFallbackIfEnabled(app, app.prefs.current())
                return Result.success()
            }
            is ManifestFetchResult.NetworkError -> {
                app.prefs.setSyncStatus(LastSyncStatus.OFFLINE, fetchRes.reason)
                return retryOrRearm(app, app.prefs.current())
            }
            is ManifestFetchResult.Success -> {
                val manifest = fetchRes.manifest
                app.prefs.cacheManifest(fetchRes.rawJson)

                val preDownloadSettings = app.prefs.current()
                if (!preDownloadSettings.onboardingDone || !preDownloadSettings.autoUpdate || preDownloadSettings.target == null) {
                    app.syncTrigger.cancelAll()
                    return Result.success()
                }

                val latestIssue = manifest.latestIssue()
                val decision = SyncDecision.decideBackgroundSync(
                    state = preDownloadSettings.toSyncSnapshot(),
                    manifestLatest = latestIssue?.asRef(),
                )

                var applyFailedNeedsFallbackRearm = false

                when (decision) {
                    is SyncAction.AnchorOnly -> {
                        app.prefs.anchorSaveOnly(decision.latestIssue)
                    }
                    is SyncAction.Apply -> {
                        if (latestIssue != null) {
                            val variant = if (preDownloadSettings.useOriginal) latestIssue.orig else latestIssue.display
                            when (val dlRes = app.imageFetcher.downloadVerified(variant.url, variant.sha256)) {
                                is ImageFetchResult.Success -> {
                                    when (val outcome = app.wallpaperCoordinator.applyBackgroundDownloaded(latestIssue, dlRes.file)) {
                                        is BackgroundApplyOutcome.Applied,
                                        is BackgroundApplyOutcome.Anchored,
                                        is BackgroundApplyOutcome.Skipped,
                                        -> Unit
                                        is BackgroundApplyOutcome.Cancelled -> {
                                            app.syncTrigger.cancelAll()
                                            return Result.success()
                                        }
                                        is BackgroundApplyOutcome.Failed -> {
                                            applyFailedNeedsFallbackRearm = true
                                            postManualFallbackNotification(latestIssue.title)
                                        }
                                    }
                                }
                                is ImageFetchResult.NetworkError -> {
                                    app.prefs.setSyncStatus(LastSyncStatus.OFFLINE, dlRes.reason)
                                    return retryOrRearm(app, app.prefs.current())
                                }
                                is ImageFetchResult.InvalidContentType -> {
                                    app.prefs.setSyncStatus(LastSyncStatus.BLOCKED, "图片响应非图像类型（疑似防护页），已保留当前壁纸")
                                    rearmFallbackIfEnabled(app, app.prefs.current())
                                    return Result.success()
                                }
                                is ImageFetchResult.HttpError -> {
                                    if (dlRes.code == 403 || dlRes.code == 429 || dlRes.code == 503) {
                                        app.prefs.setSyncStatus(LastSyncStatus.BLOCKED, "图片下载触发站点限流（HTTP ${dlRes.code}）")
                                        rearmFallbackIfEnabled(app, app.prefs.current())
                                        return Result.success()
                                    }
                                    return retryOrRearm(app, app.prefs.current())
                                }
                                is ImageFetchResult.ShaMismatch,
                                is ImageFetchResult.SizeLimitExceeded,
                                -> {
                                    app.prefs.setSyncStatus(LastSyncStatus.APPLY_FAILED, "壁纸完整性校验未通过，已保留当前壁纸")
                                    applyFailedNeedsFallbackRearm = true
                                }
                            }
                        }
                    }
                    is SyncAction.Skip -> Unit
                }

                // Always re-read latest user preferences before re-arming so disabling autoUpdate
                // or changing wifiOnly during download is strictly respected.
                val fresh = app.prefs.current()
                if (!fresh.onboardingDone || !fresh.autoUpdate || fresh.target == null) {
                    app.syncTrigger.cancelAll()
                    return Result.success()
                }

                if (applyFailedNeedsFallbackRearm) {
                    // Do NOT pass unapplied remote latestIssue.date into PollScheduler (which would
                    // mistake it for already-fetched and sleep 24h instead of retrying in 120m).
                    app.syncTrigger.scheduleNextFromWorker(
                        delayMinutes = PollScheduler.FALLBACK_REARM_DELAY_MINUTES,
                        wifiOnly = fresh.wifiOnly,
                    )
                    return Result.success()
                }

                val jitter = app.prefs.ensureJitterSeed()
                val delayMin = PollScheduler.computeNextDelayMinutes(
                    now = Instant.now(),
                    nextExpected = manifest.nextExpected,
                    latestIssueDate = latestIssue?.date,
                    poll = manifest.poll,
                    jitterFraction = jitter,
                )
                app.syncTrigger.scheduleNextFromWorker(delayMin, fresh.wifiOnly)
                return Result.success()
            }
        }
    }

    private fun rearmFallbackIfEnabled(app: LxhApp, fresh: UserSettings) {
        if (!fresh.onboardingDone || !fresh.autoUpdate || fresh.target == null) {
            app.syncTrigger.cancelAll()
            return
        }
        app.syncTrigger.scheduleNextFromWorker(
            delayMinutes = PollScheduler.FALLBACK_REARM_DELAY_MINUTES,
            wifiOnly = fresh.wifiOnly,
        )
    }

    private fun retryOrRearm(app: LxhApp, fresh: UserSettings): Result {
        if (!fresh.onboardingDone || !fresh.autoUpdate || fresh.target == null) {
            app.syncTrigger.cancelAll()
            return Result.success()
        }
        return if (PollScheduler.shouldRetryTransientFailure(runAttemptCount)) {
            app.syncTrigger.ensureDailyWatchdog(fresh.wifiOnly, updateConstraints = false)
            Result.retry()
        } else {
            app.syncTrigger.scheduleNextFromWorker(
                delayMinutes = PollScheduler.FALLBACK_REARM_DELAY_MINUTES,
                wifiOnly = fresh.wifiOnly,
            )
            Result.success()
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
