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
import androidx.core.content.ContextCompat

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
                guidanceText = "建议开启「自启动」并关闭系统「锁屏画报」，防止后台被清或锁屏壁纸被画报接管。",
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
    ): KeepAliveChecklistSummary {
        var missing = 0
        if (!notificationsGranted) missing++
        if (!batteryOptimizationIgnored) missing++
        if (requiresOemAutostart && !oemAutostartVisited) missing++
        return KeepAliveChecklistSummary(missingCount = missing, allReady = missing == 0)
    }

    fun isNotificationsGranted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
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
     * Tries known OEM autostart management screens first, gracefully falling back
     * to standard App Details settings so it never crashes on any ROM.
     */
    fun launchOemAutostartSettings(context: Context) {
        val candidates = listOf(
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
            ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
            ComponentName("com.oplus.safecenter", "com.oplus.safecenter.permission.startup.StartupAppListActivity"),
            ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"),
            ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
        )

        for (comp in candidates) {
            val intent = Intent().apply {
                component = comp
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent.resolveActivity(context.packageManager) != null) {
                val launched = runCatching { context.startActivity(intent) }.isSuccess
                if (launched) return
            }
        }

        context.startActivity(createAppDetailsIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
