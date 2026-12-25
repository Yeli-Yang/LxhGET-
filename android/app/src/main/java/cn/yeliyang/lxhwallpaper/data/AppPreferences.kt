package cn.yeliyang.lxhwallpaper.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import cn.yeliyang.lxhwallpaper.domain.AppliedBy
import cn.yeliyang.lxhwallpaper.domain.AppliedWallpaper
import cn.yeliyang.lxhwallpaper.domain.IssueRef
import cn.yeliyang.lxhwallpaper.domain.SchemeMode
import cn.yeliyang.lxhwallpaper.domain.SyncStateSnapshot
import cn.yeliyang.lxhwallpaper.domain.WallpaperTarget
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlin.random.Random

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "lxh_wallpaper_prefs")

enum class LastSyncStatus {
    IDLE,
    OK,
    BLOCKED,
    OFFLINE,
    APPLY_FAILED,
}

data class UserSettings(
    val onboardingDone: Boolean = false,
    val target: WallpaperTarget? = null,
    val autoUpdate: Boolean = true,
    val useOriginal: Boolean = false,
    val wifiOnly: Boolean = false,
    val lastAutoHandled: IssueRef? = null,
    val applied: AppliedWallpaper? = null,
    val jitterSeed: Double = 0.5,
    val lastBgSyncOkAtMs: Long = 0L,
    val oemAutostartVisited: Boolean = false,
    val cachedManifestJson: String? = null,
    val lastSyncStatus: LastSyncStatus = LastSyncStatus.IDLE,
    val lastSyncMessage: String? = null,
    val dismissedUpdateVersionCode: Int = 0,
    val pendingSaveOnlyAnchor: Boolean = false,
    val schemeMode: SchemeMode = SchemeMode.AUTO,
    val excludeFromRecents: Boolean = true,
) {
    fun toSyncSnapshot(): SyncStateSnapshot = SyncStateSnapshot(
        onboardingDone = onboardingDone,
        target = target,
        autoUpdate = autoUpdate,
        lastAutoHandled = lastAutoHandled,
        applied = applied,
        pendingSaveOnlyAnchor = pendingSaveOnlyAnchor,
    )
}

class AppPreferences(private val context: Context) {

    private object Keys {
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val TARGET = stringPreferencesKey("target")
        val AUTO_UPDATE = booleanPreferencesKey("auto_update")
        val USE_ORIGINAL = booleanPreferencesKey("use_original")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val LAST_AUTO_ID = stringPreferencesKey("last_auto_id")
        val LAST_AUTO_REV = intPreferencesKey("last_auto_rev")
        val APPLIED_ID = stringPreferencesKey("applied_id")
        val APPLIED_REV = intPreferencesKey("applied_rev")
        val APPLIED_BY = stringPreferencesKey("applied_by")
        val JITTER_SEED = doublePreferencesKey("jitter_seed")
        val LAST_BG_SYNC_OK_AT = longPreferencesKey("last_bg_sync_ok_at")
        val OEM_AUTOSTART_VISITED = booleanPreferencesKey("oem_autostart_visited")
        val CACHED_MANIFEST_JSON = stringPreferencesKey("cached_manifest_json")
        val LAST_SYNC_STATUS = stringPreferencesKey("last_sync_status")
        val LAST_SYNC_MESSAGE = stringPreferencesKey("last_sync_message")
        val DISMISSED_UPDATE_CODE = intPreferencesKey("dismissed_update_code")
        val PENDING_SAVE_ONLY_ANCHOR = booleanPreferencesKey("pending_save_only_anchor")
        val SCHEME_MODE = stringPreferencesKey("scheme_mode")
        val EXCLUDE_FROM_RECENTS = booleanPreferencesKey("exclude_from_recents")
    }

    val settingsFlow: Flow<UserSettings> = context.dataStore.data.map { p ->
        val target = p[Keys.TARGET]?.let { runCatching { WallpaperTarget.valueOf(it) }.getOrNull() }
        val lastAutoId = p[Keys.LAST_AUTO_ID]
        val lastAuto = if (!lastAutoId.isNullOrBlank()) {
            IssueRef(lastAutoId, p[Keys.LAST_AUTO_REV] ?: 1)
        } else {
            null
        }
        val appliedId = p[Keys.APPLIED_ID]
        val appliedBy = p[Keys.APPLIED_BY]?.let { runCatching { AppliedBy.valueOf(it) }.getOrNull() }
        val applied = if (!appliedId.isNullOrBlank() && appliedBy != null) {
            AppliedWallpaper(appliedId, p[Keys.APPLIED_REV] ?: 1, appliedBy)
        } else {
            null
        }
        val status = p[Keys.LAST_SYNC_STATUS]
            ?.let { runCatching { LastSyncStatus.valueOf(it) }.getOrNull() }
            ?: LastSyncStatus.IDLE
        val schemeMode = p[Keys.SCHEME_MODE]
            ?.let { runCatching { SchemeMode.valueOf(it) }.getOrNull() }
            ?: SchemeMode.AUTO

        UserSettings(
            onboardingDone = p[Keys.ONBOARDING_DONE] ?: false,
            target = target,
            autoUpdate = p[Keys.AUTO_UPDATE] ?: true,
            useOriginal = p[Keys.USE_ORIGINAL] ?: false,
            wifiOnly = p[Keys.WIFI_ONLY] ?: false,
            lastAutoHandled = lastAuto,
            applied = applied,
            jitterSeed = p[Keys.JITTER_SEED] ?: 0.5,
            lastBgSyncOkAtMs = p[Keys.LAST_BG_SYNC_OK_AT] ?: 0L,
            oemAutostartVisited = p[Keys.OEM_AUTOSTART_VISITED] ?: false,
            cachedManifestJson = p[Keys.CACHED_MANIFEST_JSON],
            lastSyncStatus = status,
            lastSyncMessage = p[Keys.LAST_SYNC_MESSAGE],
            dismissedUpdateVersionCode = p[Keys.DISMISSED_UPDATE_CODE] ?: 0,
            pendingSaveOnlyAnchor = p[Keys.PENDING_SAVE_ONLY_ANCHOR] ?: false,
            schemeMode = schemeMode,
            excludeFromRecents = p[Keys.EXCLUDE_FROM_RECENTS] ?: true,
        )
    }

    suspend fun current(): UserSettings = settingsFlow.first()

    suspend fun ensureJitterSeed(): Double {
        var seed = 0.5
        context.dataStore.edit { p ->
            val existing = p[Keys.JITTER_SEED]
            if (existing == null) {
                seed = Random.nextDouble(0.0, 1.0)
                p[Keys.JITTER_SEED] = seed
            } else {
                seed = existing
            }
        }
        return seed
    }

    suspend fun completeOnboarding(
        target: WallpaperTarget,
        autoUpdate: Boolean,
        anchorLatest: IssueRef?,
        pendingSaveOnlyAnchor: Boolean = false,
    ) {
        context.dataStore.edit { p ->
            p[Keys.ONBOARDING_DONE] = true
            p[Keys.TARGET] = target.name
            p[Keys.AUTO_UPDATE] = autoUpdate
            if (p[Keys.JITTER_SEED] == null) {
                p[Keys.JITTER_SEED] = Random.nextDouble(0.0, 1.0)
            }
            if (anchorLatest != null) {
                p[Keys.LAST_AUTO_ID] = anchorLatest.id
                p[Keys.LAST_AUTO_REV] = anchorLatest.rev
                p[Keys.PENDING_SAVE_ONLY_ANCHOR] = false
            } else {
                p[Keys.PENDING_SAVE_ONLY_ANCHOR] = pendingSaveOnlyAnchor
            }
        }
    }

    suspend fun anchorSaveOnly(latest: IssueRef) {
        context.dataStore.edit { p ->
            p[Keys.LAST_AUTO_ID] = latest.id
            p[Keys.LAST_AUTO_REV] = latest.rev
            p[Keys.PENDING_SAVE_ONLY_ANCHOR] = false
        }
    }

    suspend fun setTarget(target: WallpaperTarget) {
        context.dataStore.edit { it[Keys.TARGET] = target.name }
    }

    suspend fun setAutoUpdate(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_UPDATE] = enabled }
    }

    suspend fun setUseOriginal(enabled: Boolean) {
        context.dataStore.edit { it[Keys.USE_ORIGINAL] = enabled }
    }

    suspend fun setWifiOnly(enabled: Boolean) {
        context.dataStore.edit { it[Keys.WIFI_ONLY] = enabled }
    }

    suspend fun markOemAutostartVisited() {
        context.dataStore.edit { it[Keys.OEM_AUTOSTART_VISITED] = true }
    }

    suspend fun recordManualApply(applied: AppliedWallpaper, anchorLatest: IssueRef) {
        context.dataStore.edit { p ->
            p[Keys.APPLIED_ID] = applied.id
            p[Keys.APPLIED_REV] = applied.rev
            p[Keys.APPLIED_BY] = applied.by.name
            p[Keys.LAST_AUTO_ID] = anchorLatest.id
            p[Keys.LAST_AUTO_REV] = anchorLatest.rev
            p[Keys.PENDING_SAVE_ONLY_ANCHOR] = false
            p[Keys.LAST_SYNC_STATUS] = LastSyncStatus.OK.name
            p.remove(Keys.LAST_SYNC_MESSAGE)
        }
    }

    suspend fun recordAutoApply(issue: IssueRef, nowMs: Long = System.currentTimeMillis()) {
        context.dataStore.edit { p ->
            p[Keys.APPLIED_ID] = issue.id
            p[Keys.APPLIED_REV] = issue.rev
            p[Keys.APPLIED_BY] = AppliedBy.AUTO.name
            p[Keys.LAST_AUTO_ID] = issue.id
            p[Keys.LAST_AUTO_REV] = issue.rev
            p[Keys.PENDING_SAVE_ONLY_ANCHOR] = false
            p[Keys.LAST_BG_SYNC_OK_AT] = nowMs
            p[Keys.LAST_SYNC_STATUS] = LastSyncStatus.OK.name
            p.remove(Keys.LAST_SYNC_MESSAGE)
        }
    }

    suspend fun cacheManifest(rawJson: String, nowMs: Long = System.currentTimeMillis()) {
        context.dataStore.edit { p ->
            p[Keys.CACHED_MANIFEST_JSON] = rawJson
            p[Keys.LAST_BG_SYNC_OK_AT] = nowMs
            p[Keys.LAST_SYNC_STATUS] = LastSyncStatus.OK.name
            p.remove(Keys.LAST_SYNC_MESSAGE)
        }
    }

    suspend fun setSyncStatus(status: LastSyncStatus, message: String? = null) {
        context.dataStore.edit { p ->
            p[Keys.LAST_SYNC_STATUS] = status.name
            if (message != null) {
                p[Keys.LAST_SYNC_MESSAGE] = message
            } else {
                p.remove(Keys.LAST_SYNC_MESSAGE)
            }
        }
    }

    suspend fun dismissUpdateVersion(versionCode: Int) {
        context.dataStore.edit { it[Keys.DISMISSED_UPDATE_CODE] = versionCode }
    }

    suspend fun setSchemeMode(mode: SchemeMode) {
        context.dataStore.edit { it[Keys.SCHEME_MODE] = mode.name }
    }

    suspend fun setExcludeFromRecents(enabled: Boolean) {
        context.dataStore.edit { it[Keys.EXCLUDE_FROM_RECENTS] = enabled }
    }
}
