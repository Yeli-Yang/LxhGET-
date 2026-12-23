package cn.yeliyang.lxhwallpaper.wallpaper

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat

data class OemKeepAliveProfile(
    val vendorLabel: String,
    val requiresOemAutostartStep: Boolean,
    val showLockCarouselTip: Boolean,
    val guidanceText: String,
)

data class KeepAliveChecklistSummary(
    val missingCount: Int,
    val allReady: Boolean,
)

object KeepAliveHelper {

    fun currentProfile(): OemKeepAliveProfile = profileFor(Build.MANUFACTURER, Build.BRAND)

    fun profileFor(manufacturer: String?, brand: String?): OemKeepAliveProfile {
        val m = "${manufacturer.orEmpty()} ${brand.orEmpty()}".lowercase()
        return when {
            listOf("xiaomi", "redmi", "poco").any { it in m } -> OemKeepAliveProfile(
                vendorLabel = "小米 / 澎湃 OS",
                requiresOemAutostartStep = true,
                showLockCarouselTip = true,
                guidanceText = "建议开启「自启动」、将省电策略设为「无限制」，并关闭系统「锁屏画报」，防止后台被清或锁屏壁纸被画报接管。",
            )
            listOf("huawei", "honor").any { it in m } -> OemKeepAliveProfile(
                vendorLabel = "华为 / 荣耀",
                requiresOemAutostartStep = true,
                showLockCarouselTip = false,
                guidanceText = "请在「应用启动管理」中关闭自动管理，并开启「允许自启动」与「允许后台活动」。",
            )
            listOf("oppo", "oneplus", "realme").any { it in m } -> OemKeepAliveProfile(
                vendorLabel = "OPPO / 一加 / realme",
                requiresOemAutostartStep = true,
                showLockCarouselTip = false,
                guidanceText = "请在应用权限中开启「允许自启动」与「允许后台运行」，确保节气窗口内能按时同步。",
            )
            listOf("vivo", "iqoo").any { it in m } -> OemKeepAliveProfile(
                vendorLabel = "vivo / iQOO",
                requiresOemAutostartStep = true,
                showLockCarouselTip = false,
                guidanceText = "请在「后台高耗电 / 自启动」设置中放行本应用，避免后台同步被系统冻结。",
            )
            else -> OemKeepAliveProfile(
                vendorLabel = manufacturer?.ifBlank { "Android" } ?: "Android",
                requiresOemAutostartStep = false,
                showLockCarouselTip = false,
                guidanceText = "保持忽略电池优化白名单即可稳定完成节气自动同步。",
            )
        }
    }

    fun summarizeChecklist(
        notificationsGranted: Boolean,
        batteryOptimizationIgnored: Boolean,
        requiresOemAutostart: Boolean,
        oemAutostartVisited: Boolean,
        hibernationExempt: Boolean = true,
    ): KeepAliveChecklistSummary {
        var missing = 0
        if (!notificationsGranted) missing++
        if (!batteryOptimizationIgnored) missing++
        if (!hibernationExempt) missing++
        if (requiresOemAutostart && !oemAutostartVisited) missing++
        return KeepAliveChecklistSummary(missingCount = missing, allReady = missing == 0)
    }

    /** Android 11 (API 30)+ introduces App Hibernation / Unused App Permission Auto-Revoke. */
    fun supportsAppHibernationCheck(sdkInt: Int = Build.VERSION.SDK_INT): Boolean =
        sdkInt >= Build.VERSION_CODES.R

    /**
     * Returns true if the OS will NOT hibernate this app or auto-revoke its permissions after months
     * of not opening the UI (or on Android < 11 where App Hibernation does not exist).
     */
    fun isAppHibernationExempt(context: Context): Boolean {
        if (!supportsAppHibernationCheck()) return true
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.packageManager.isAutoRevokeWhitelisted
            } else {
                true
            }
        }.getOrDefault(false)
    }

    fun launchUnusedAppRestrictionsSettings(context: Context) {
        val opened = runCatching {
            val intent = IntentCompat
                .createManageUnusedAppRestrictionsIntent(context, context.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }.isSuccess
        if (!opened) {
            runCatching {
                context.startActivity(createAppDetailsIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    fun isNotificationsGranted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun createNotificationSettingsIntent(context: Context): Intent {
        return Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
    }

    fun autostartComponentsFor(manufacturer: String?, brand: String?): List<Pair<String, String>> {
        val m = "${manufacturer.orEmpty()} ${brand.orEmpty()}".lowercase()
        val xiaomi = listOf(
            "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
        )
        val huawei = listOf(
            "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            "com.huawei.systemmanager" to "com.huawei.systemmanager.optimize.process.ProtectActivity",
        )
        val oppo = listOf(
            "com.oplus.safecenter" to "com.oplus.safecenter.permission.startup.StartupAppListActivity",
            "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
        )
        val vivo = listOf(
            "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
            "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity",
        )
        return when {
            listOf("xiaomi", "redmi", "poco").any { it in m } -> xiaomi + huawei + oppo + vivo
            listOf("huawei", "honor").any { it in m } -> huawei + xiaomi + oppo + vivo
            listOf("oppo", "oneplus", "realme").any { it in m } -> oppo + xiaomi + huawei + vivo
            listOf("vivo", "iqoo").any { it in m } -> vivo + xiaomi + huawei + oppo
            else -> xiaomi + huawei + oppo + vivo
        }
    }

    fun isBatteryOptimizationIgnored(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return true
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun createBatteryWhitelistIntent(context: Context): Intent {
        return Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
    }

    fun createAppDetailsIntent(context: Context): Intent {
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
    }

    /**
     * Attempts vendor-prioritized OEM autostart intents directly (exempt from Android 11+
     * package visibility blocks on resolveActivity) and safely falls back to App Details.
     */
    fun launchOemAutostartSettings(context: Context) {
        val candidates = autostartComponentsFor(Build.MANUFACTURER, Build.BRAND)
        for ((pkg, cls) in candidates) {
            val intent = Intent().apply {
                component = ComponentName(pkg, cls)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(intent) }.isSuccess) {
                return
            }
        }
        runCatching {
            context.startActivity(createAppDetailsIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
