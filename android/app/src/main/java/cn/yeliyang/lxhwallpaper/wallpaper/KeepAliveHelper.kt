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
import cn.yeliyang.lxhwallpaper.BuildConfig

data class OemKeepAliveProfile(
    val vendorLabel: String,
    val requiresOemAutostartStep: Boolean,
    val guidanceText: String,
    val supportsNativeHibernationUi: Boolean = true,
)

object KeepAliveHelper {

    fun currentProfile(): OemKeepAliveProfile = profileFor(Build.MANUFACTURER, Build.BRAND)

    fun profileFor(
        manufacturer: String?,
        brand: String?,
        isSolarTerms: Boolean = BuildConfig.CADENCE == "solar_terms",
    ): OemKeepAliveProfile {
        val m = "${manufacturer.orEmpty()} ${brand.orEmpty()}".lowercase()
        val syncNoun = if (isSolarTerms) "节气" else "壁纸"
        return when {
            listOf("xiaomi", "redmi", "poco").any { it in m } -> OemKeepAliveProfile(
                vendorLabel = "小米 / 澎湃 OS",
                requiresOemAutostartStep = true,
                guidanceText = "建议开启「自启动」、将省电策略设为「无限制」，并关闭系统「锁屏画报」，防止后台被清或锁屏壁纸被画报接管。",
                supportsNativeHibernationUi = false,
            )
            listOf("honor").any { it in m } -> OemKeepAliveProfile(
                vendorLabel = "荣耀 MagicOS",
                requiresOemAutostartStep = true,
                guidanceText = "请在「应用启动管理」中关闭自动管理，并开启「允许自启动」与「允许后台活动」。",
                supportsNativeHibernationUi = false,
            )
            listOf("huawei").any { it in m } -> OemKeepAliveProfile(
                vendorLabel = "华为 HarmonyOS / EMUI",
                requiresOemAutostartStep = true,
                guidanceText = "请在「应用启动管理」中关闭自动管理，并开启「允许自启动」与「允许后台活动」。",
                supportsNativeHibernationUi = false,
            )
            listOf("oppo", "oneplus", "realme").any { it in m } -> OemKeepAliveProfile(
                vendorLabel = "OPPO / 一加 / realme",
                requiresOemAutostartStep = true,
                guidanceText = "请在应用权限中开启「允许自启动」与「允许后台运行」，确保更新窗口内能按时同步${syncNoun}。",
                supportsNativeHibernationUi = false,
            )
            listOf("vivo", "iqoo").any { it in m } -> OemKeepAliveProfile(
                vendorLabel = "vivo / iQOO",
                requiresOemAutostartStep = true,
                guidanceText = "请在「后台高耗电 / 自启动」设置中放行本应用，避免后台同步被系统冻结。",
                supportsNativeHibernationUi = false,
            )
            else -> OemKeepAliveProfile(
                vendorLabel = manufacturer?.ifBlank { "Android" } ?: "Android",
                requiresOemAutostartStep = false,
                guidanceText = "保持忽略电池优化白名单即可稳定完成${syncNoun}自动同步。",
                supportsNativeHibernationUi = true,
            )
        }
    }

    /** Android 11 (API 30)+ introduces App Hibernation / Unused App Permission Auto-Revoke. */
    fun supportsAppHibernationCheck(sdkInt: Int = Build.VERSION.SDK_INT): Boolean =
        sdkInt >= Build.VERSION_CODES.R

    /**
     * Only show & enforce native AOSP hibernation settings on ROMs that actually expose the toggle.
     * Chinese OEM ROMs (MIUI/HyperOS, EMUI, MagicOS, ColorOS, OriginOS) strip AOSP's toggle and permanently
     * return false from isAutoRevokeWhitelisted, which previously caused false-positive badges.
     */
    fun shouldShowHibernationStep(
        sdkInt: Int = Build.VERSION.SDK_INT,
        profile: OemKeepAliveProfile = currentProfile(),
    ): Boolean = supportsAppHibernationCheck(sdkInt) && profile.supportsNativeHibernationUi

    fun isAppHibernationExempt(context: Context): Boolean {
        if (!shouldShowHibernationStep()) return true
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
        val honor = listOf(
            "com.hihonor.systemmanager" to "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            "com.hihonor.systemmanager" to "com.hihonor.systemmanager.optimize.process.ProtectActivity",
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
            listOf("xiaomi", "redmi", "poco").any { it in m } -> xiaomi + honor + huawei + oppo + vivo
            "honor" in m -> honor + huawei + xiaomi + oppo + vivo
            "huawei" in m -> huawei + honor + xiaomi + oppo + vivo
            listOf("oppo", "oneplus", "realme").any { it in m } -> oppo + xiaomi + honor + huawei + vivo
            listOf("vivo", "iqoo").any { it in m } -> vivo + xiaomi + honor + huawei + oppo
            else -> xiaomi + honor + huawei + oppo + vivo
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
