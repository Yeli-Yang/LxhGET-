package cn.yeliyang.lxhwallpaper.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class SyncDecisionTest {

    @Test
    fun disabledAutoUpdateOrUnselectedTargetAlwaysSkips() {
        val stateOff = SyncStateSnapshot(
            onboardingDone = true,
            target = WallpaperTarget.BOTH,
            autoUpdate = false,
            lastAutoHandled = null,
            applied = null,
        )
        assertEquals(
            SyncAction.Skip("auto_update_disabled"),
            SyncDecision.decideBackgroundSync(stateOff, IssueRef("2026-12-22-dongzhi", 1)),
        )

        val stateNoTarget = stateOff.copy(autoUpdate = true, target = null, onboardingDone = false)
        assertEquals(
            SyncAction.Skip("onboarding_incomplete"),
            SyncDecision.decideBackgroundSync(stateNoTarget, IssueRef("2026-12-22-dongzhi", 1)),
        )
    }

    @Test
    fun manualSelectionAnchorsLatestAndIgnoresSameIssueAndSameIssueRevision() {
        val afterManual = SyncDecision.onManualApply(
            selected = IssueRef("2026-11-07-lidong", 1),
            currentManifestLatest = IssueRef("2026-12-22-dongzhi", 1),
        )
        val state = SyncStateSnapshot(
            onboardingDone = true,
            target = WallpaperTarget.LOCK,
            autoUpdate = true,
            lastAutoHandled = afterManual.lastAutoHandled,
            applied = afterManual.applied,
        )

        // Same latest issue -> DO NOT overwrite user's manually picked old wallpaper
        assertEquals(
            SyncAction.Skip("already_handled"),
            SyncDecision.decideBackgroundSync(state, IssueRef("2026-12-22-dongzhi", 1)),
        )

        // Revision bump on the current latest issue while user manually chose an older wallpaper -> STILL DO NOT overwrite
        assertEquals(
            SyncAction.Skip("manual_wallpaper_preserved"),
            SyncDecision.decideBackgroundSync(state, IssueRef("2026-12-22-dongzhi", 2)),
        )

        // Truly NEW issue published -> NOW auto switch!
        assertEquals(
            SyncAction.Apply(IssueRef("2027-01-05-xiaohan", 1), reason = "new_issue"),
            SyncDecision.decideBackgroundSync(state, IssueRef("2027-01-05-xiaohan", 1)),
        )
    }

    @Test
    fun revisionBumpReappliesWhenCurrentWallpaperWasAutoApplied() {
        val state = SyncStateSnapshot(
            onboardingDone = true,
            target = WallpaperTarget.BOTH,
            autoUpdate = true,
            lastAutoHandled = IssueRef("2026-12-22-dongzhi", 1),
            applied = AppliedWallpaper("2026-12-22-dongzhi", 1, AppliedBy.AUTO),
        )

        assertEquals(
            SyncAction.Apply(IssueRef("2026-12-22-dongzhi", 2), reason = "issue_revised"),
            SyncDecision.decideBackgroundSync(state, IssueRef("2026-12-22-dongzhi", 2)),
        )
    }

    @Test
    fun onboardingSaveOnlyAnchorsWithoutOverwritingCurrentScreen() {
        val anchored = SyncDecision.onOnboardingSaveOnly(
            currentManifestLatest = IssueRef("2026-12-22-dongzhi", 1),
        )
        val state = SyncStateSnapshot(
            onboardingDone = true,
            target = WallpaperTarget.BOTH,
            autoUpdate = true,
            lastAutoHandled = anchored,
            applied = null,
        )
        assertEquals(
            SyncAction.Skip("already_handled"),
            SyncDecision.decideBackgroundSync(state, IssueRef("2026-12-22-dongzhi", 1)),
        )
        assertEquals(
            SyncAction.Apply(IssueRef("2027-01-05-xiaohan", 1), reason = "new_issue"),
            SyncDecision.decideBackgroundSync(state, IssueRef("2027-01-05-xiaohan", 1)),
        )
    }

    @Test
    fun onboardingSaveOnlyWhileOfflineAnchorsFirstManifestWithoutOverwriting() {
        val state = SyncStateSnapshot(
            onboardingDone = true,
            target = WallpaperTarget.BOTH,
            autoUpdate = true,
            lastAutoHandled = null,
            applied = null,
            pendingSaveOnlyAnchor = true,
        )
        assertEquals(
            SyncAction.AnchorOnly(IssueRef("2026-12-22-dongzhi", 1)),
            SyncDecision.decideBackgroundSync(state, IssueRef("2026-12-22-dongzhi", 1)),
        )
    }
}
