package cn.yeliyang.lxhwallpaper.wallpaper

import cn.yeliyang.lxhwallpaper.data.AppPreferences
import cn.yeliyang.lxhwallpaper.data.ImageFetchResult
import cn.yeliyang.lxhwallpaper.data.ImageFetcher
import cn.yeliyang.lxhwallpaper.data.IssueItem
import cn.yeliyang.lxhwallpaper.data.LastSyncStatus
import cn.yeliyang.lxhwallpaper.data.UserSettings
import cn.yeliyang.lxhwallpaper.domain.AppliedWallpaper
import cn.yeliyang.lxhwallpaper.domain.IssueRef
import cn.yeliyang.lxhwallpaper.domain.SubjectBox
import cn.yeliyang.lxhwallpaper.domain.SyncAction
import cn.yeliyang.lxhwallpaper.domain.SyncDecision
import cn.yeliyang.lxhwallpaper.domain.WallpaperTarget
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

sealed class BackgroundApplyOutcome {
    data class Applied(val freshSettings: UserSettings) : BackgroundApplyOutcome()
    data class Anchored(val freshSettings: UserSettings) : BackgroundApplyOutcome()
    data class Skipped(val freshSettings: UserSettings, val reason: String) : BackgroundApplyOutcome()
    data class Cancelled(val freshSettings: UserSettings) : BackgroundApplyOutcome()
    data class Failed(val freshSettings: UserSettings, val reason: String) : BackgroundApplyOutcome()
}

sealed class ForegroundApplyOutcome {
    data object Applied : ForegroundApplyOutcome()
    data object Skipped : ForegroundApplyOutcome()
    data class DownloadFailed(val result: ImageFetchResult) : ForegroundApplyOutcome()
    data class ApplyFailed(val reason: String) : ForegroundApplyOutcome()
}

/**
 * Storage/applier port so [WallpaperCoordinator] concurrency semantics can be unit-tested on JVM.
 */
interface WallpaperStatePort {
    suspend fun currentSettings(): UserSettings
    suspend fun recordManualApply(applied: AppliedWallpaper, anchorLatest: IssueRef)
    suspend fun recordAutoApply(issue: IssueRef)
    suspend fun anchorSaveOnly(latest: IssueRef)
    suspend fun setSyncStatus(status: LastSyncStatus, message: String? = null)
    suspend fun applyWallpaper(file: File, subjectBox: SubjectBox, target: WallpaperTarget): WallpaperApplyResult
}

class AppWallpaperStatePort(
    private val prefs: AppPreferences,
    private val applier: WallpaperApplier,
) : WallpaperStatePort {
    override suspend fun currentSettings(): UserSettings = prefs.current()
    override suspend fun recordManualApply(applied: AppliedWallpaper, anchorLatest: IssueRef) =
        prefs.recordManualApply(applied, anchorLatest)
    override suspend fun recordAutoApply(issue: IssueRef) = prefs.recordAutoApply(issue)
    override suspend fun anchorSaveOnly(latest: IssueRef) = prefs.anchorSaveOnly(latest)
    override suspend fun setSyncStatus(status: LastSyncStatus, message: String?) =
        prefs.setSyncStatus(status, message)
    override suspend fun applyWallpaper(
        file: File,
        subjectBox: SubjectBox,
        target: WallpaperTarget,
    ): WallpaperApplyResult = applier.apply(file, subjectBox, target)
}

/**
 * Process-wide single-writer coordinator shared by foreground [cn.yeliyang.lxhwallpaper.ui.MainActivity]
 * and background [cn.yeliyang.lxhwallpaper.worker.SyncWorker].
 *
 * Guarantees:
 * 1. Multiple WorkManager queues (`scheduled`, `immediate`, `watchdog`) serialize via [backgroundSyncMutex].
 * 2. Foreground manual wallpaper changes and background auto-apply serialize via [applyMutex].
 * 3. Before calling `WallpaperManager.setBitmap`, background sync re-reads `prefs.current()` inside
 *    [applyMutex] and re-evaluates [SyncDecision.decideBackgroundSync] so a manual pick or turning
 *    off `autoUpdate` mid-download is never overwritten or resurrected.
 */
class WallpaperCoordinator(
    private val statePort: WallpaperStatePort,
    private val imageFetcher: ImageFetcher,
) {
    private val applyMutex = Mutex()
    private val backgroundSyncMutex = Mutex()

    suspend fun <T> withBackgroundSyncLock(block: suspend () -> T): T {
        return backgroundSyncMutex.withLock { block() }
    }

    suspend fun applyManually(
        issue: IssueItem,
        currentManifestLatest: IssueRef?,
    ): ForegroundApplyOutcome {
        val initial = statePort.currentSettings()
        val variant = if (initial.useOriginal) issue.orig else issue.display
        val dl = imageFetcher.downloadVerified(variant.url, variant.sha256)
        if (dl !is ImageFetchResult.Success) {
            return ForegroundApplyOutcome.DownloadFailed(dl)
        }
        return applyMutex.withLock {
            val fresh = statePort.currentSettings()
            val target = fresh.target ?: WallpaperTarget.BOTH
            when (val res = statePort.applyWallpaper(dl.file, issue.subjectBox, target)) {
                WallpaperApplyResult.Success -> {
                    val update = SyncDecision.onManualApply(
                        selected = issue.asRef(),
                        currentManifestLatest = currentManifestLatest,
                    )
                    statePort.recordManualApply(update.applied, update.lastAutoHandled)
                    ForegroundApplyOutcome.Applied
                }
                is WallpaperApplyResult.Failed -> ForegroundApplyOutcome.ApplyFailed(res.reason)
            }
        }
    }

    suspend fun applyForegroundAuto(
        issue: IssueItem,
        forceApply: Boolean = false,
    ): ForegroundApplyOutcome {
        val initial = statePort.currentSettings()
        val variant = if (initial.useOriginal) issue.orig else issue.display
        val dl = imageFetcher.downloadVerified(variant.url, variant.sha256)
        if (dl !is ImageFetchResult.Success) {
            statePort.setSyncStatus(LastSyncStatus.APPLY_FAILED, "壁纸下载校验未通过")
            return ForegroundApplyOutcome.DownloadFailed(dl)
        }
        return applyMutex.withLock {
            val fresh = statePort.currentSettings()
            val target = fresh.target ?: return@withLock ForegroundApplyOutcome.Skipped
            if (!forceApply) {
                val recheck = SyncDecision.decideBackgroundSync(fresh.toSyncSnapshot(), issue.asRef())
                when (recheck) {
                    is SyncAction.AnchorOnly -> {
                        statePort.anchorSaveOnly(recheck.latestIssue)
                        return@withLock ForegroundApplyOutcome.Skipped
                    }
                    is SyncAction.Skip -> return@withLock ForegroundApplyOutcome.Skipped
                    is SyncAction.Apply -> Unit
                }
            }
            when (val res = statePort.applyWallpaper(dl.file, issue.subjectBox, target)) {
                WallpaperApplyResult.Success -> {
                    statePort.recordAutoApply(issue.asRef())
                    ForegroundApplyOutcome.Applied
                }
                is WallpaperApplyResult.Failed -> {
                    statePort.setSyncStatus(LastSyncStatus.APPLY_FAILED, res.reason)
                    ForegroundApplyOutcome.ApplyFailed(res.reason)
                }
            }
        }
    }

    /**
     * Final critical section of background sync after the verified image has been downloaded.
     * Re-reads [UserSettings] under [applyMutex] and re-validates [SyncDecision.decideBackgroundSync].
     */
    suspend fun applyBackgroundDownloaded(
        issue: IssueItem,
        verifiedImageFile: File,
    ): BackgroundApplyOutcome {
        return applyMutex.withLock {
            val fresh = statePort.currentSettings()
            if (!fresh.onboardingDone || !fresh.autoUpdate || fresh.target == null) {
                return@withLock BackgroundApplyOutcome.Cancelled(fresh)
            }
            when (val decision = SyncDecision.decideBackgroundSync(fresh.toSyncSnapshot(), issue.asRef())) {
                is SyncAction.AnchorOnly -> {
                    statePort.anchorSaveOnly(decision.latestIssue)
                    BackgroundApplyOutcome.Anchored(statePort.currentSettings())
                }
                is SyncAction.Skip -> {
                    BackgroundApplyOutcome.Skipped(fresh, decision.reason)
                }
                is SyncAction.Apply -> {
                    when (val applyRes = statePort.applyWallpaper(verifiedImageFile, issue.subjectBox, fresh.target)) {
                        WallpaperApplyResult.Success -> {
                            statePort.recordAutoApply(issue.asRef())
                            BackgroundApplyOutcome.Applied(statePort.currentSettings())
                        }
                        is WallpaperApplyResult.Failed -> {
                            statePort.setSyncStatus(LastSyncStatus.APPLY_FAILED, applyRes.reason)
                            BackgroundApplyOutcome.Failed(statePort.currentSettings(), applyRes.reason)
                        }
                    }
                }
            }
        }
    }
}
