package cn.yeliyang.lxhwallpaper.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    private fun sampleRelease(
        versionCode: Int = 4,
        versionName: String = "1.3.0",
        apkUrl: String = "/downloads/app/lxh-wallpaper-1.3.0.a1b2c3d4.apk",
        minSdk: Int = 26,
    ) = AppRelease(
        versionCode = versionCode,
        versionName = versionName,
        apkUrl = apkUrl,
        sha256 = "a".repeat(64),
        sizeBytes = 3_500_000L,
        minSdk = minSdk,
        notes = "更新说明",
    )

    @Test
    fun checkUpdateReturnsAvailableWhenNewerAndSdkCompatible() {
        val rel = sampleRelease(versionCode = 4, minSdk = 26)
        val res = AppUpdater.checkUpdate(
            release = rel,
            currentVersionCode = 3,
            baseUrl = "https://lxh.yeliyang.cn",
            currentSdkInt = 34,
        )
        assertTrue("Expected Available, got $res", res is UpdateCheckResult.Available)
        val available = res as UpdateCheckResult.Available
        assertEquals(
            "https://lxh.yeliyang.cn/downloads/app/lxh-wallpaper-1.3.0.a1b2c3d4.apk",
            available.downloadUrl,
        )
    }

    @Test
    fun checkUpdateReturnsUpToDateWhenVersionCodeNotNewer() {
        val rel = sampleRelease(versionCode = 3)
        assertEquals(
            UpdateCheckResult.UpToDate,
            AppUpdater.checkUpdate(rel, currentVersionCode = 3, baseUrl = "https://lxh.yeliyang.cn", currentSdkInt = 34),
        )
        assertEquals(
            UpdateCheckResult.UpToDate,
            AppUpdater.checkUpdate(null, currentVersionCode = 3, baseUrl = "https://lxh.yeliyang.cn", currentSdkInt = 34),
        )
    }

    @Test
    fun checkUpdateRejectsReleaseWithHigherMinSdk() {
        val rel = sampleRelease(versionCode = 5, minSdk = 33)
        val res = AppUpdater.checkUpdate(
            release = rel,
            currentVersionCode = 3,
            baseUrl = "https://lxh.yeliyang.cn",
            currentSdkInt = 29,
        )
        assertTrue("Expected IncompatibleSdk, got $res", res is UpdateCheckResult.IncompatibleSdk)
    }

    @Test
    fun resolveDownloadUrlAllowsRelativeAndSameOriginHttpsOnly() {
        val base = "https://lxh.yeliyang.cn/"
        assertEquals(
            "https://lxh.yeliyang.cn/downloads/app/app.12345678.apk",
            AppUpdater.resolveDownloadUrl(sampleRelease(apkUrl = "/downloads/app/app.12345678.apk"), base),
        )
        assertEquals(
            "https://lxh.yeliyang.cn/downloads/app/app.12345678.apk",
            AppUpdater.resolveDownloadUrl(
                sampleRelease(apkUrl = "https://lxh.yeliyang.cn/downloads/app/app.12345678.apk"),
                base,
            ),
        )
        // Reject cross-origin, cleartext HTTP, path traversal, and non-downloads paths
        assertNull(AppUpdater.resolveDownloadUrl(sampleRelease(apkUrl = "https://evil.example/downloads/app/x.apk"), base))
        assertNull(AppUpdater.resolveDownloadUrl(sampleRelease(apkUrl = "http://lxh.yeliyang.cn/downloads/app/x.apk"), base))
        assertNull(AppUpdater.resolveDownloadUrl(sampleRelease(apkUrl = "/downloads/app/../secret.apk"), base))
        assertNull(AppUpdater.resolveDownloadUrl(sampleRelease(apkUrl = "/other/path/x.apk"), base))
    }
}
