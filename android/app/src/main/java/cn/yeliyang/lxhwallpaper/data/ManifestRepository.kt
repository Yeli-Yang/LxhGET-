package cn.yeliyang.lxhwallpaper.data

import cn.yeliyang.lxhwallpaper.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

sealed class ManifestFetchResult {
    data class Success(val manifest: Manifest, val rawJson: String) : ManifestFetchResult()
    data class Blocked(val httpCode: Int, val reason: String) : ManifestFetchResult()
    data class InvalidPayload(val reason: String) : ManifestFetchResult()
    data class NetworkError(val reason: String) : ManifestFetchResult()
}

sealed class YearArchiveFetchResult {
    data class Success(val archive: YearArchive) : YearArchiveFetchResult()
    data class Blocked(val httpCode: Int, val reason: String) : YearArchiveFetchResult()
    data class InvalidPayload(val reason: String) : YearArchiveFetchResult()
    data class NetworkError(val reason: String) : YearArchiveFetchResult()
}

sealed class AppReleaseFetchResult {
    data class Success(val release: AppRelease?) : AppReleaseFetchResult()
    data object NotFound : AppReleaseFetchResult()
    data object Unavailable : AppReleaseFetchResult()
}

class ManifestRepository(
    private val client: OkHttpClient,
    private val baseUrl: String,
    private val userAgent: String = "${BuildConfig.PROJECT_ID}/${BuildConfig.VERSION_NAME} (Android)",
    private val maxJsonBytes: Long = DEFAULT_MAX_JSON_BYTES,
) {
    private val yearCache = ConcurrentHashMap<String, YearArchive>()

    // Year archives carry SHA-256 verification and are cached in memory; never pass them through
    // OkHttp's disk cache where a corrupted 1-year `immutable` response could poison retries.
    private val noCacheClient: OkHttpClient = client.newBuilder().cache(null).build()

    suspend fun fetchManifest(forceNetwork: Boolean = false): ManifestFetchResult = withContext(Dispatchers.IO) {
        val url = "${baseUrl.trimEnd('/')}/v1/manifest.json"
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
        if (forceNetwork) {
            reqBuilder.cacheControl(CacheControl.FORCE_NETWORK)
        }
        val req = reqBuilder.build()

        try {
            client.newCall(req).execute().use { resp ->
                val code = resp.code
                if (code == 403 || code == 429 || code == 503) {
                    return@withContext ManifestFetchResult.Blocked(
                        httpCode = code,
                        reason = "HTTP $code（可能触发站点限流或人机防护）",
                    )
                }
                if (code !in 200..299) {
                    return@withContext ManifestFetchResult.NetworkError("HTTP $code")
                }

                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                if (!contentType.contains("application/json")) {
                    return@withContext ManifestFetchResult.Blocked(
                        httpCode = code,
                        reason = "返回了非 JSON 内容（$contentType），疑似人机质询页",
                    )
                }

                val rawBytes = readBoundedBytes(resp.body, maxJsonBytes)
                    ?: return@withContext ManifestFetchResult.InvalidPayload("清单响应体积超过上限")
                val body = rawBytes.toString(Charsets.UTF_8)
                if (body.isBlank() || body.trimStart().startsWith("<")) {
                    return@withContext ManifestFetchResult.Blocked(
                        httpCode = code,
                        reason = "响应正文疑似 HTML 页面",
                    )
                }

                return@withContext try {
                    val parsed = ManifestParser.parse(body)
                    ManifestFetchResult.Success(parsed, body)
                } catch (e: Exception) {
                    ManifestFetchResult.InvalidPayload(e.message ?: "Manifest Schema 校验失败")
                }
            }
        } catch (e: IOException) {
            ManifestFetchResult.NetworkError(e.message ?: "网络连接失败")
        }
    }

    suspend fun fetchAppRelease(forceNetwork: Boolean = false): AppReleaseFetchResult = withContext(Dispatchers.IO) {
        val url = "${baseUrl.trimEnd('/')}/v1/app-release.json"
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
        if (forceNetwork) {
            reqBuilder.cacheControl(CacheControl.FORCE_NETWORK)
        }
        val req = reqBuilder.build()

        try {
            client.newCall(req).execute().use { resp ->
                val code = resp.code
                if (code == 404) {
                    return@withContext AppReleaseFetchResult.NotFound
                }
                if (code !in 200..299) {
                    return@withContext AppReleaseFetchResult.Unavailable
                }
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                if (!contentType.contains("application/json")) {
                    return@withContext AppReleaseFetchResult.Unavailable
                }
                val rawBytes = readBoundedBytes(resp.body, maxJsonBytes)
                    ?: return@withContext AppReleaseFetchResult.Unavailable
                val body = rawBytes.toString(Charsets.UTF_8)
                if (body.isBlank() || body.trimStart().startsWith("<")) {
                    return@withContext AppReleaseFetchResult.Unavailable
                }
                return@withContext try {
                    AppReleaseFetchResult.Success(ManifestParser.parseAppReleaseDocument(body))
                } catch (_: Exception) {
                    AppReleaseFetchResult.Unavailable
                }
            }
        } catch (_: IOException) {
            AppReleaseFetchResult.Unavailable
        }
    }

    suspend fun resolveAppRelease(
        manifestFallback: AppRelease?,
        forceNetwork: Boolean = false,
    ): AppRelease? {
        return when (val res = fetchAppRelease(forceNetwork = forceNetwork)) {
            is AppReleaseFetchResult.Success -> res.release
            AppReleaseFetchResult.NotFound,
            AppReleaseFetchResult.Unavailable,
            -> manifestFallback
        }
    }

    suspend fun fetchYearArchive(entry: ArchiveYearEntry): YearArchiveFetchResult = withContext(Dispatchers.IO) {
        yearCache[entry.url]?.let { cached ->
            return@withContext YearArchiveFetchResult.Success(cached)
        }
        val url = "${baseUrl.trimEnd('/')}/${entry.url.trimStart('/')}"
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
            .build()

        try {
            noCacheClient.newCall(req).execute().use { resp ->
                val code = resp.code
                if (code == 403 || code == 429 || code == 503) {
                    return@withContext YearArchiveFetchResult.Blocked(code, "HTTP $code")
                }
                if (code !in 200..299) {
                    return@withContext YearArchiveFetchResult.NetworkError("HTTP $code")
                }
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                if (!contentType.contains("application/json")) {
                    return@withContext YearArchiveFetchResult.Blocked(code, "返回非 JSON 内容")
                }
                val body = resp.body
                    ?: return@withContext YearArchiveFetchResult.NetworkError("响应为空")
                val bytes = readBoundedBytes(body, maxJsonBytes)
                    ?: return@withContext YearArchiveFetchResult.InvalidPayload("分年归档响应体积超过上限")
                val actualSha = MessageDigest.getInstance("SHA-256")
                    .digest(bytes)
                    .joinToString("") { "%02x".format(it) }
                if (actualSha != entry.sha256.lowercase()) {
                    return@withContext YearArchiveFetchResult.InvalidPayload("分年归档 SHA-256 校验失败")
                }

                val text = bytes.toString(Charsets.UTF_8)
                return@withContext try {
                    val parsed = ManifestParser.parseYearArchive(text)
                    if (parsed.year != entry.year) {
                        YearArchiveFetchResult.InvalidPayload("分年归档年份不匹配")
                    } else {
                        yearCache[entry.url] = parsed
                        YearArchiveFetchResult.Success(parsed)
                    }
                } catch (e: Exception) {
                    YearArchiveFetchResult.InvalidPayload(e.message ?: "分年归档解析失败")
                }
            }
        } catch (e: IOException) {
            YearArchiveFetchResult.NetworkError(e.message ?: "网络连接失败")
        }
    }

    private fun readBoundedBytes(body: ResponseBody?, limitBytes: Long): ByteArray? {
        if (body == null) return ByteArray(0)
        val declared = body.contentLength()
        if (declared > limitBytes) return null

        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0L
        body.byteStream().use { input ->
            while (true) {
                val read = input.read(buf)
                if (read == -1) break
                total += read
                if (total > limitBytes) return null
                out.write(buf, 0, read)
            }
        }
        return out.toByteArray()
    }

    companion object {
        const val DEFAULT_MAX_JSON_BYTES = 2L * 1024L * 1024L // 2 MiB ceiling for JSON payloads
    }
}
