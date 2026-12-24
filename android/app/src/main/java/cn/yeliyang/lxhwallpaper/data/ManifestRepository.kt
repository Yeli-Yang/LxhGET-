package cn.yeliyang.lxhwallpaper.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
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

class ManifestRepository(
    private val client: OkHttpClient,
    private val baseUrl: String,
    private val userAgent: String = "LxhWallpaper/1.1 (Android)",
) {
    private val yearCache = ConcurrentHashMap<String, YearArchive>()

    suspend fun fetchManifest(): ManifestFetchResult = withContext(Dispatchers.IO) {
        val url = "${baseUrl.trimEnd('/')}/v1/manifest.json"
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
            .build()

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

                val body = resp.body?.string().orEmpty()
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
            client.newCall(req).execute().use { resp ->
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
                val bytes = resp.body?.bytes()
                    ?: return@withContext YearArchiveFetchResult.NetworkError("响应为空")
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
}
