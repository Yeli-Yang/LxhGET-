package cn.yeliyang.lxhwallpaper.data

import android.content.Intent
import android.net.Uri
import android.os.Build
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

sealed class UpdateCheckResult {
    data class Available(val release: AppRelease, val downloadUrl: String) : UpdateCheckResult()
    data class IncompatibleSdk(val release: AppRelease) : UpdateCheckResult()
    data object UpToDate : UpdateCheckResult()
}

/**
 * Zero-installer-permission update helper:
 * checks manifest release versionCode & minSdk compatibility and hands off the
 * verified same-origin HTTPS download URL to the system browser for download/install.
 */
object AppUpdater {

    fun checkUpdate(
        release: AppRelease?,
        currentVersionCode: Int,
        baseUrl: String,
        currentSdkInt: Int = Build.VERSION.SDK_INT,
    ): UpdateCheckResult {
        if (release == null || release.versionCode <= currentVersionCode) {
            return UpdateCheckResult.UpToDate
        }
        if (release.minSdk > currentSdkInt) {
            return UpdateCheckResult.IncompatibleSdk(release)
        }
        val downloadUrl = resolveDownloadUrl(release, baseUrl) ?: return UpdateCheckResult.UpToDate
        return UpdateCheckResult.Available(release = release, downloadUrl = downloadUrl)
    }

    fun isUpdateAvailable(
        release: AppRelease?,
        currentVersionCode: Int,
        baseUrl: String,
        currentSdkInt: Int = Build.VERSION.SDK_INT,
    ): Boolean = checkUpdate(release, currentVersionCode, baseUrl, currentSdkInt) is UpdateCheckResult.Available

    /**
     * Resolves [release.apkUrl] strictly against [baseUrl]:
     * - Relative paths must start with `/downloads/app/` and contain no `..` segments
     * - Absolute URLs must be `https://` and match the exact origin of [baseUrl]
     */
    fun resolveDownloadUrl(release: AppRelease, baseUrl: String): String? {
        val raw = release.apkUrl.trim()
        if (raw.isEmpty() || raw.contains("..")) return null

        val parsedBase = baseUrl.trim().trimEnd('/').toHttpUrlOrNull() ?: return null
        if (raw.startsWith("/")) {
            if (!raw.startsWith("/downloads/app/")) return null
            return "${baseUrl.trim().trimEnd('/')}$raw"
        }

        val parsedTarget = raw.toHttpUrlOrNull() ?: return null
        if (!parsedTarget.isHttps) return null
        if (!parsedTarget.host.equals(parsedBase.host, ignoreCase = true) || parsedTarget.port != parsedBase.port) {
            return null
        }
        if (!parsedTarget.encodedPath.startsWith("/downloads/app/")) return null
        return parsedTarget.toString()
    }

    fun createBrowserDownloadIntent(downloadUrl: String): Intent {
        return Intent(Intent.ACTION_VIEW, Uri.parse(downloadUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
