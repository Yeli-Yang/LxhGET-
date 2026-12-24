package cn.yeliyang.lxhwallpaper.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

sealed class ApkDownloadResult {
    data class Success(val file: File) : ApkDownloadResult()
    data class HttpError(val code: Int) : ApkDownloadResult()
    data class SizeLimitExceeded(val limitBytes: Long) : ApkDownloadResult()
    data class ShaMismatch(val expected: String, val actual: String) : ApkDownloadResult()
    data class NetworkError(val reason: String) : ApkDownloadResult()
}

/**
 * In-app APK updater with streaming progress, strict 25 MiB ceiling, mandatory SHA-256
 * verification before exposing to Android's package installer via FileProvider.
 */
class AppUpdater(
    private val client: OkHttpClient,
    private val baseUrl: String,
    private val updatesDir: File,
    private val maxApkBytes: Long = DEFAULT_MAX_APK_BYTES,
) {
    suspend fun downloadVerifiedApk(
        release: AppRelease,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): ApkDownloadResult = withContext(Dispatchers.IO) {
        val expectedSha = release.sha256.lowercase()
        updatesDir.mkdirs()

        val targetFile = File(updatesDir, "lxh-update-${release.versionCode}.apk")
        if (targetFile.exists() && targetFile.length() > 0L) {
            if (sha256OfFile(targetFile) == expectedSha) {
                onProgress(targetFile.length(), targetFile.length())
                return@withContext ApkDownloadResult.Success(targetFile)
            } else {
                targetFile.delete()
            }
        }

        val fullUrl = if (release.apkUrl.startsWith("https://")) {
            release.apkUrl
        } else {
            "${baseUrl.trimEnd('/')}/${release.apkUrl.trimStart('/')}"
        }
        val req = Request.Builder().url(fullUrl).build()
        val tmpFile = File(updatesDir, "lxh-update-${release.versionCode}_${System.nanoTime()}.tmp")

        try {
            client.newCall(req).execute().use { resp ->
                if (resp.code !in 200..299) {
                    return@withContext ApkDownloadResult.HttpError(resp.code)
                }
                val contentLength = resp.body?.contentLength() ?: -1L
                val totalExpected = if (contentLength > 0L) contentLength else release.sizeBytes
                if (contentLength > maxApkBytes) {
                    return@withContext ApkDownloadResult.SizeLimitExceeded(maxApkBytes)
                }
                val stream = resp.body?.byteStream()
                    ?: return@withContext ApkDownloadResult.NetworkError("空响应体")

                val digest = MessageDigest.getInstance("SHA-256")
                val buf = ByteArray(16 * 1024)
                var downloaded = 0L
                var lastReportBytes = 0L

                FileOutputStream(tmpFile).use { fos ->
                    while (true) {
                        val read = stream.read(buf)
                        if (read == -1) break
                        downloaded += read
                        if (downloaded > maxApkBytes) {
                            fos.close()
                            tmpFile.delete()
                            return@withContext ApkDownloadResult.SizeLimitExceeded(maxApkBytes)
                        }
                        digest.update(buf, 0, read)
                        fos.write(buf, 0, read)
                        if (downloaded - lastReportBytes >= 32 * 1024L || downloaded == totalExpected) {
                            lastReportBytes = downloaded
                            onProgress(downloaded, totalExpected)
                        }
                    }
                }
                onProgress(downloaded, if (totalExpected > 0L) totalExpected else downloaded)

                val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                if (actualSha != expectedSha) {
                    tmpFile.delete()
                    return@withContext ApkDownloadResult.ShaMismatch(expectedSha, actualSha)
                }

                // Clean up older update APKs before finalizing
                updatesDir.listFiles()?.forEach { f ->
                    if (f.isFile && f.name.endsWith(".apk") && f.name != targetFile.name) {
                        f.delete()
                    }
                }
                if (targetFile.exists()) targetFile.delete()
                if (!tmpFile.renameTo(targetFile)) {
                    tmpFile.copyTo(targetFile, overwrite = true)
                    tmpFile.delete()
                }
                ApkDownloadResult.Success(targetFile)
            }
        } catch (e: IOException) {
            tmpFile.delete()
            ApkDownloadResult.NetworkError(e.message ?: "下载安装包失败")
        } finally {
            if (tmpFile.exists()) tmpFile.delete()
        }
    }

    private fun sha256OfFile(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val r = input.read(buf)
                if (r == -1) break
                digest.update(buf, 0, r)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val DEFAULT_MAX_APK_BYTES = 25L * 1024L * 1024L

        fun canRequestPackageInstalls(context: Context): Boolean =
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)

        fun createUnknownSourcesSettingsIntent(context: Context): Intent {
            return Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }

        fun createInstallApkIntent(context: Context, apkFile: File): Intent {
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile,
            )
            return Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }
}
