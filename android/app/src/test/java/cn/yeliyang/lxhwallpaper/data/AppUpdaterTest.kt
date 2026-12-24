package cn.yeliyang.lxhwallpaper.data

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

class AppUpdaterTest {

    private lateinit var server: MockWebServer
    private lateinit var cacheDir: File
    private lateinit var updater: AppUpdater

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        cacheDir = Files.createTempDirectory("lxh_updater_test").toFile()
        updater = AppUpdater(
            client = OkHttpClient.Builder().build(),
            baseUrl = server.url("/").toString().trimEnd('/'),
            updatesDir = cacheDir,
            maxApkBytes = 512 * 1024L,
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
        cacheDir.deleteRecursively()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun downloadsVerifiesSha256ReportsProgressAndReusesCache() = runTest {
        val fakeApk = ByteArray(40_000) { (it % 251).toByte() }
        val expectedSha = sha256(fakeApk)
        val rel = AppRelease(
            versionCode = 2,
            versionName = "1.1.0",
            apkUrl = "/downloads/app/lxh-wallpaper-1.1.0.apk",
            sha256 = expectedSha,
            sizeBytes = fakeApk.size.toLong(),
            minSdk = 26,
            notes = "v1.1.0",
        )

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/vnd.android.package-archive")
                .setBody(Buffer().write(fakeApk)),
        )

        var lastProgress = 0L
        val res = updater.downloadVerifiedApk(rel) { done, _ -> lastProgress = done }
        assertTrue("Expected Success, got $res", res is ApkDownloadResult.Success)
        val file = (res as ApkDownloadResult.Success).file
        assertTrue(file.exists())
        assertEquals(fakeApk.size.toLong(), file.length())
        assertEquals(fakeApk.size.toLong(), lastProgress)

        // Second call reuses verified cached APK without hitting network
        val cachedRes = updater.downloadVerifiedApk(rel)
        assertTrue(cachedRes is ApkDownloadResult.Success)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun rejectsTamperedSha256AndDeletesCorruptedFile() = runTest {
        val fakeApk = "CORRUPTED_APK_BYTES".toByteArray()
        val rel = AppRelease(
            versionCode = 3,
            versionName = "1.2.0",
            apkUrl = "/downloads/app/lxh-wallpaper-1.2.0.apk",
            sha256 = "0".repeat(64),
            sizeBytes = fakeApk.size.toLong(),
            minSdk = 26,
            notes = "v1.2.0",
        )

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(fakeApk)),
        )

        val res = updater.downloadVerifiedApk(rel)
        assertTrue("Expected ShaMismatch, got $res", res is ApkDownloadResult.ShaMismatch)
        assertFalse(File(cacheDir, "lxh-update-3.apk").exists())
    }

    @Test
    fun rejectsOversizedApkPayload() = runTest {
        val huge = ByteArray(600 * 1024) // exceeds 512 KiB test limit
        val rel = AppRelease(
            versionCode = 4,
            versionName = "1.3.0",
            apkUrl = "/downloads/app/lxh-wallpaper-1.3.0.apk",
            sha256 = sha256(huge),
            sizeBytes = huge.size.toLong(),
            minSdk = 26,
            notes = "v1.3.0",
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(huge)),
        )

        val res = updater.downloadVerifiedApk(rel)
        assertTrue("Expected SizeLimitExceeded, got $res", res is ApkDownloadResult.SizeLimitExceeded)
    }
}
