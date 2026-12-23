package cn.yeliyang.lxhwallpaper.domain

enum class WallpaperTarget {
    BOTH,
    LOCK,
    HOME,
}

enum class AppliedBy {
    AUTO,
    MANUAL,
}

data class IssueRef(
    val id: String,
    val rev: Int,
)

data class AppliedWallpaper(
    val id: String,
    val rev: Int,
    val by: AppliedBy,
)

data class SyncStateSnapshot(
    val onboardingDone: Boolean,
    val target: WallpaperTarget?,
    val autoUpdate: Boolean,
    val lastAutoHandled: IssueRef?,
    val applied: AppliedWallpaper?,
    val pendingSaveOnlyAnchor: Boolean = false,
)

data class ManualApplyUpdate(
    val applied: AppliedWallpaper,
    val lastAutoHandled: IssueRef,
)

sealed class SyncAction {
    data class Apply(val targetIssue: IssueRef, val reason: String) : SyncAction()
    data class AnchorOnly(val latestIssue: IssueRef) : SyncAction()
    data class Skip(val reason: String) : SyncAction()
}

object SyncDecision {

    /**
     * Authoritative state transition rules (Design Spec §7.3):
     * - Manual choice anchors lastAutoHandled to current latest issue so background sync never reverts it.
     * - Revision bump (same id, rev+) re-applies ONLY when current wallpaper was AUTO-applied.
     * - Turning off autoUpdate or incomplete onboarding always skips.
     */
    fun decideBackgroundSync(
        state: SyncStateSnapshot,
        manifestLatest: IssueRef?,
    ): SyncAction {
        if (!state.onboardingDone || state.target == null) {
            return SyncAction.Skip("onboarding_incomplete")
        }
        if (!state.autoUpdate) {
            return SyncAction.Skip("auto_update_disabled")
        }
        if (manifestLatest == null) {
            return SyncAction.Skip("no_published_issue")
        }

        if (state.pendingSaveOnlyAnchor) {
            return SyncAction.AnchorOnly(manifestLatest)
        }

        val lastHandled = state.lastAutoHandled
        if (lastHandled == null || lastHandled.id != manifestLatest.id) {
            return SyncAction.Apply(manifestLatest, reason = "new_issue")
        }

        if (manifestLatest.rev > lastHandled.rev) {
            val current = state.applied
            if (current != null && current.by == AppliedBy.AUTO && current.id == manifestLatest.id) {
                return SyncAction.Apply(manifestLatest, reason = "issue_revised")
            }
            return SyncAction.Skip("manual_wallpaper_preserved")
        }

        return SyncAction.Skip("already_handled")
    }

    fun onManualApply(
        selected: IssueRef,
        currentManifestLatest: IssueRef?,
    ): ManualApplyUpdate {
        return ManualApplyUpdate(
            applied = AppliedWallpaper(selected.id, selected.rev, AppliedBy.MANUAL),
            lastAutoHandled = currentManifestLatest ?: selected,
        )
    }

    fun onOnboardingSaveOnly(currentManifestLatest: IssueRef?): IssueRef? {
        return currentManifestLatest
    }
}
