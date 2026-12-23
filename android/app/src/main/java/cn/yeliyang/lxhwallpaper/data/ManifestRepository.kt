package cn.yeliyang.lxhwallpaper.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

sealed class ManifestFetchResult {
    data class Success(val manifest: Manifest, val rawJson: String) : ManifestFetchResult()
    data class Blocked(val httpCode: Int, val reason: String) : ManifestFetchResult()
    data class InvalidPayload(val reason: String) : ManifestFetchResult()
    data class NetworkError(val reason: String) : ManifestFetchResult()
}

class ManifestRepository(
    private val client: OkHttpClient,
    private val baseUrl: String,
    private val userAgent: String = "LxhWallpaper/1.0 (Android)",
) {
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
}
