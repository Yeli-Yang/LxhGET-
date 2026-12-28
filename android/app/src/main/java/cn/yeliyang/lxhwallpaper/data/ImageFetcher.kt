package cn.yeliyang.lxhwallpaper.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

sealed class ImageFetchResult {
    data class Success(val file: File) : ImageFetchResult()
    data class HttpError(val code: Int) : ImageFetchResult()
    data class InvalidContentType(val contentType: String) : ImageFetchResult()
    data class SizeLimitExceeded(val limitBytes: Long) : ImageFetchResult()
    data class ShaMismatch(val expected: String, val actual: String) : ImageFetchResult()
    data class NetworkError(val reason: String) : ImageFetchResult()
}

class ImageFetcher(
    client: OkHttpClient,
    private val baseUrl: String,
    val cacheDir: File,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val maxCacheTotalBytes: Long = 60L * 1024L * 1024L,
) {
    // Dedicated no-disk-cache client: verified images live in our SHA-256 verified cacheDir,
    // preventing double-caching and 1-year `immutable` cache poisoning on corrupted responses.
    private val noCacheClient: OkHttpClient = client.newBuilder().cache(null).build()

    // Per-SHA256 in-flight lock deduplicates concurrent downloads of the same asset and prevents
    // rename/read races between foreground UI actions and background SyncWorker.
    private val inFlightLocks = ConcurrentHashMap<String, Mutex>()

    suspend fun downloadVerified(
        assetUrl: String,
        expectedSha256: String,
    ): ImageFetchResult = withContext(Dispatchers.IO) {
        val normalizedSha = expectedSha256.lowercase()
        val fullUrl = resolveSafeAssetUrl(assetUrl)
            ?: return@withContext ImageFetchResult.NetworkError("拒绝非同源或非 HTTPS 图片地址")

        val lock = inFlightLocks.computeIfAbsent(normalizedSha) { Mutex() }
        lock.withLock {
            cacheDir.mkdirs()

            val finalFile = File(cacheDir, "$normalizedSha.img")
            if (finalFile.exists() && finalFile.length() > 0L) {
                if (sha256OfFile(finalFile) == normalizedSha) {
                    finalFile.setLastModified(System.currentTimeMillis())
                    return@withLock ImageFetchResult.Success(finalFile)
                } else {
                    finalFile.delete()
                }
            }

            val req = Request.Builder().url(fullUrl).build()
            val tmpFile = File(cacheDir, "${normalizedSha}_${System.nanoTime()}.tmp")

            try {
                noCacheClient.newCall(req).execute().use { resp ->
                    if (resp.code !in 200..299) {
                        return@withLock ImageFetchResult.HttpError(resp.code)
                    }

                    val ct = resp.header("Content-Type").orEmpty().lowercase()
                    if (!ct.startsWith("image/")) {
                        return@withLock ImageFetchResult.InvalidContentType(ct)
                    }

                    val declaredLen = resp.body?.contentLength() ?: -1L
                    if (declaredLen > maxBytes) {
                        return@withLock ImageFetchResult.SizeLimitExceeded(maxBytes)
                    }

                    val stream = resp.body?.byteStream()
                        ?: return@withLock ImageFetchResult.NetworkError("Empty response body")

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
                                return@withLock ImageFetchResult.SizeLimitExceeded(maxBytes)
                            }
                            digest.update(buf, 0, read)
                            fos.write(buf, 0, read)
                        }
                    }

                    val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                    if (actualSha != normalizedSha) {
                        tmpFile.delete()
                        return@withLock ImageFetchResult.ShaMismatch(normalizedSha, actualSha)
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
    }

    internal fun resolveSafeAssetUrl(assetUrl: String): String? {
        val trimmed = assetUrl.trim()
        if (trimmed.isEmpty() || trimmed.contains("..")) return null

        val parsedBase = baseUrl.trim().trimEnd('/').toHttpUrlOrNull() ?: return null

        // Relative path (e.g. "/assets/issues/..." or "assets/issues/...")
        if (!trimmed.contains("://")) {
            if (trimmed.startsWith("//")) return null
            val normalizedPath = if (trimmed.startsWith("/")) trimmed else "/$trimmed"
            val candidate = "${baseUrl.trim().trimEnd('/')}$normalizedPath"
            val parsedCandidate = candidate.toHttpUrlOrNull() ?: return null
            if (!sameOrigin(parsedBase, parsedCandidate)) return null
            return parsedCandidate.toString()
        }

        // Absolute URL: allow HTTPS same-origin only (permit HTTP loopback strictly when baseUrl is local test server)
        val parsedTarget = trimmed.toHttpUrlOrNull() ?: return null
        val isLocalLoopbackBase = !parsedBase.isHttps &&
            (parsedBase.host == "localhost" || parsedBase.host == "127.0.0.1" || parsedBase.host == "::1")
        if (!parsedTarget.isHttps && !isLocalLoopbackBase) return null
        if (!sameOrigin(parsedBase, parsedTarget)) return null
        return parsedTarget.toString()
    }

    private fun sameOrigin(a: okhttp3.HttpUrl, b: okhttp3.HttpUrl): Boolean {
        return a.scheme.equals(b.scheme, ignoreCase = true) &&
            a.host.equals(b.host, ignoreCase = true) &&
            a.port == b.port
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
