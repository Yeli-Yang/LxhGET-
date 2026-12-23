package cn.yeliyang.lxhwallpaper.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

sealed class ImageFetchResult {
    data class Success(val file: File) : ImageFetchResult()
    data class HttpError(val code: Int) : ImageFetchResult()
    data class InvalidContentType(val contentType: String) : ImageFetchResult()
    data class SizeLimitExceeded(val limitBytes: Long) : ImageFetchResult()
    data class ShaMismatch(val expected: String, val actual: String) : ImageFetchResult()
    data class NetworkError(val reason: String) : ImageFetchResult()
}

class ImageFetcher(
    private val client: OkHttpClient,
    private val baseUrl: String,
    val cacheDir: File,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val maxCacheTotalBytes: Long = 60L * 1024L * 1024L,
) {
    suspend fun downloadVerified(
        assetUrl: String,
        expectedSha256: String,
    ): ImageFetchResult = withContext(Dispatchers.IO) {
        val normalizedSha = expectedSha256.lowercase()
        cacheDir.mkdirs()

        val finalFile = File(cacheDir, "$normalizedSha.img")
        if (finalFile.exists() && finalFile.length() > 0L) {
            if (sha256OfFile(finalFile) == normalizedSha) {
                finalFile.setLastModified(System.currentTimeMillis())
                return@withContext ImageFetchResult.Success(finalFile)
            } else {
                finalFile.delete()
            }
        }

        val fullUrl = if (assetUrl.startsWith("https://") || assetUrl.startsWith("http://")) {
            assetUrl
        } else {
            "${baseUrl.trimEnd('/')}/${assetUrl.trimStart('/')}"
        }

        val req = Request.Builder().url(fullUrl).build()
        val tmpFile = File(cacheDir, "${normalizedSha}_${System.nanoTime()}.tmp")

        try {
            client.newCall(req).execute().use { resp ->
                if (resp.code !in 200..299) {
                    return@withContext ImageFetchResult.HttpError(resp.code)
                }

                val ct = resp.header("Content-Type").orEmpty().lowercase()
                if (!ct.startsWith("image/")) {
                    return@withContext ImageFetchResult.InvalidContentType(ct)
                }

                val declaredLen = resp.body?.contentLength() ?: -1L
                if (declaredLen > maxBytes) {
                    return@withContext ImageFetchResult.SizeLimitExceeded(maxBytes)
                }

                val stream = resp.body?.byteStream()
                    ?: return@withContext ImageFetchResult.NetworkError("Empty response body")

                val digest = MessageDigest.getInstance("SHA-256")
                var total = 0L
                val buf = ByteArray(16 * 1024)

                FileOutputStream(tmpFile).use { fos ->
                    while (true) {
                        val read = stream.read(buf)
                        if (read == -1) break
                        total += read
                        if (total > maxBytes) {
                            fos.close()
                            tmpFile.delete()
                            return@withContext ImageFetchResult.SizeLimitExceeded(maxBytes)
                        }
                        digest.update(buf, 0, read)
                        fos.write(buf, 0, read)
                    }
                }

                val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                if (actualSha != normalizedSha) {
                    tmpFile.delete()
                    return@withContext ImageFetchResult.ShaMismatch(normalizedSha, actualSha)
                }

                if (finalFile.exists()) finalFile.delete()
                if (!tmpFile.renameTo(finalFile)) {
                    tmpFile.copyTo(finalFile, overwrite = true)
                    tmpFile.delete()
                }
                trimCacheIfNeeded(keep = finalFile)
                ImageFetchResult.Success(finalFile)
            }
        } catch (e: IOException) {
            tmpFile.delete()
            ImageFetchResult.NetworkError(e.message ?: "下载失败")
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

    private fun trimCacheIfNeeded(keep: File) {
        val files = cacheDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") } ?: return
        var total = files.sumOf { it.length() }
        if (total <= maxCacheTotalBytes) return
        for (f in files.sortedBy { it.lastModified() }) {
            if (f == keep) continue
            total -= f.length()
            f.delete()
            if (total <= maxCacheTotalBytes) break
        }
    }

    companion object {
        const val DEFAULT_MAX_BYTES = 25L * 1024L * 1024L // 25 MiB Cloudflare ceiling
    }
}
