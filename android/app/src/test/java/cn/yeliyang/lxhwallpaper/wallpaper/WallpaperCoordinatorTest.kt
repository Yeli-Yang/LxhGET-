package cn.yeliyang.lxhwallpaper.wallpaper

import cn.yeliyang.lxhwallpaper.data.ImageFetcher
import cn.yeliyang.lxhwallpaper.data.ImageVariant
import cn.yeliyang.lxhwallpaper.data.IssueItem
import cn.yeliyang.lxhwallpaper.data.LastSyncStatus
import cn.yeliyang.lxhwallpaper.data.UserSettings
import cn.yeliyang.lxhwallpaper.domain.AppliedBy
import cn.yeliyang.lxhwallpaper.domain.AppliedWallpaper
import cn.yeliyang.lxhwallpaper.domain.IssueRef
import cn.yeliyang.lxhwallpaper.domain.SubjectBox
import cn.yeliyang.lxhwallpaper.domain.SyncDecision
import cn.yeliyang.lxhwallpaper.domain.WallpaperTarget
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WallpaperCoordinatorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeStatePort(var settings: UserSettings) : WallpaperStatePort {
        var applyCalls = 0
        var nextApplyResult: WallpaperApplyResult = WallpaperApplyResult.Success

        override suspend fun currentSettings(): UserSettings = settings

        override suspend fun recordManualApply(applied: AppliedWallpaper, anchorLatest: IssueRef) {
            settings = settings.copy(
                applied = applied,
                lastAutoHandled = anchorLatest,
                pendingSaveOnlyAnchor = false,
                lastSyncStatus = LastSyncStatus.OK,
            )
        }

        override suspend fun recordAutoApply(issue: IssueRef) {
            settings = settings.copy(
                applied = AppliedWallpaper(issue.id, issue.rev, AppliedBy.AUTO),
                lastAutoHandled = issue,
                pendingSaveOnlyAnchor = false,
                lastSyncStatus = LastSyncStatus.OK,
            )
        }

        override suspend fun anchorSaveOnly(latest: IssueRef) {
            settings = settings.copy(lastAutoHandled = latest, pendingSaveOnlyAnchor = false)
        }

        override suspend fun setSyncStatus(status: LastSyncStatus, message: String?) {
            settings = settings.copy(lastSyncStatus = status, lastSyncMessage = message)
        }

        override suspend fun applyWallpaper(
            file: File,
            subjectBox: SubjectBox,
            target: WallpaperTarget,
        ): WallpaperApplyResult {
            applyCalls++
            return nextApplyResult
        }
    }

    private fun sampleIssue(id: String = "2027-01-05-xiaohan", rev: Int = 1): IssueItem {
        val v = ImageVariant(
            url = "/assets/issues/$id/display.12345678.jpg",
            w = 1080,
            h = 2400,
            mime = "image/jpeg",
            sizeBytes = 1000L,
            sha256 = "a".repeat(64),
        )
        return IssueItem(
            id = id,
            date = id.take(10),
            title = "小寒",
            rev = rev,
            publishedAt = "2027-01-05T08:05:00Z",
            sourceCredit = "官方",
            sourceUrl = null,
            subjectBox = SubjectBox(0.2, 0.2, 0.6, 0.6),
            thumb = v,
            display = v,
            orig = v,
        )
    }

    @Test
    fun backgroundApplySkipsWhenUserManuallyPickedOlderWallpaperMidDownload() = runTest {
        val statePort = FakeStatePort(
            UserSettings(
                onboardingDone = true,
                target = WallpaperTarget.BOTH,
                autoUpdate = true,
                lastAutoHandled = IssueRef("2026-12-22-dongzhi", 1),
                applied = AppliedWallpaper("2026-12-22-dongzhi", 1, AppliedBy.AUTO),
            ),
        )
        val coordinator = WallpaperCoordinator(
            statePort = statePort,
            imageFetcher = ImageFetcher(OkHttpClient(), "https://lxh.yeliyang.cn", tempFolder.newFolder("c1")),
        )
        val latest = sampleIssue("2027-01-05-xiaohan", rev = 1)
        val downloadedFile = tempFolder.newFile("xiaohan.img")

        // Simulate user manually choosing an older wallpaper while SyncWorker was downloading latest
        val manualUpdate = SyncDecision.onManualApply(
            selected = IssueRef("2026-11-07-lidong", 1),
            currentManifestLatest = latest.asRef(),
        )
        statePort.recordManualApply(manualUpdate.applied, manualUpdate.lastAutoHandled)

        // SyncWorker now finishes download and enters critical section: MUST NOT overwrite manual wallpaper!
        val outcome = coordinator.applyBackgroundDownloaded(latest, downloadedFile)
        assertTrue("Expected Skipped, got $outcome", outcome is BackgroundApplyOutcome.Skipped)
        assertEquals(0, statePort.applyCalls)
        assertEquals(AppliedBy.MANUAL, statePort.settings.applied?.by)
        assertEquals("2026-11-07-lidong", statePort.settings.applied?.id)
    }

    @Test
    fun backgroundApplyCancelsWhenUserDisablesAutoUpdateMidDownload() = runTest {
        val statePort = FakeStatePort(
            UserSettings(
                onboardingDone = true,
                target = WallpaperTarget.BOTH,
                autoUpdate = true,
                lastAutoHandled = IssueRef("2026-12-22-dongzhi", 1),
            ),
        )
        val coordinator = WallpaperCoordinator(
            statePort = statePort,
            imageFetcher = ImageFetcher(OkHttpClient(), "https://lxh.yeliyang.cn", tempFolder.newFolder("c2")),
        )
        val latest = sampleIssue("2027-01-05-xiaohan", rev = 1)
        val downloadedFile = tempFolder.newFile("xiaohan2.img")

        // User turns off autoUpdate while download is in flight
        statePort.settings = statePort.settings.copy(autoUpdate = false)

        val outcome = coordinator.applyBackgroundDownloaded(latest, downloadedFile)
        assertTrue("Expected Cancelled, got $outcome", outcome is BackgroundApplyOutcome.Cancelled)
        assertEquals(0, statePort.applyCalls)
        assertEquals(false, (outcome as BackgroundApplyOutcome.Cancelled).freshSettings.autoUpdate)
    }

    @Test
    fun backgroundApplyRecordsAutoApplyOnSuccessAndFailedStatusOnError() = runTest {
        val statePort = FakeStatePort(
            UserSettings(
                onboardingDone = true,
                target = WallpaperTarget.LOCK,
                autoUpdate = true,
                lastAutoHandled = IssueRef("2026-12-22-dongzhi", 1),
            ),
        )
        val coordinator = WallpaperCoordinator(
            statePort = statePort,
            imageFetcher = ImageFetcher(OkHttpClient(), "https://lxh.yeliyang.cn", tempFolder.newFolder("c3")),
        )
        val latest = sampleIssue("2027-01-05-xiaohan", rev = 1)
        val downloadedFile = tempFolder.newFile("xiaohan3.img")

        // First simulate ROM failure
        statePort.nextApplyResult = WallpaperApplyResult.Failed("ROM locked")
        val failed = coordinator.applyBackgroundDownloaded(latest, downloadedFile)
        assertTrue("Expected Failed, got $failed", failed is BackgroundApplyOutcome.Failed)
        assertEquals(LastSyncStatus.APPLY_FAILED, statePort.settings.lastSyncStatus)
        assertEquals("2026-12-22-dongzhi", statePort.settings.lastAutoHandled?.id)

        // Next retry succeeds
        statePort.nextApplyResult = WallpaperApplyResult.Success
        val ok = coordinator.applyBackgroundDownloaded(latest, downloadedFile)
        assertTrue("Expected Applied, got $ok", ok is BackgroundApplyOutcome.Applied)
        assertEquals(AppliedBy.AUTO, statePort.settings.applied?.by)
        assertEquals("2027-01-05-xiaohan", statePort.settings.lastAutoHandled?.id)
    }
}
