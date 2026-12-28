package cn.yeliyang.lxhwallpaper.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class ImageFetcherSecurityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var fetcher: ImageFetcher

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        fetcher = ImageFetcher(
            client = OkHttpClient.Builder().build(),
            baseUrl = server.url("/").toString().trimEnd('/'),
            cacheDir = tempFolder.newFolder("img_cache"),
            maxBytes = 4096L,
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun downloadsAndVerifiesMatchingSha256() = runTest {
        val payload = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(64) { 7 }
        val expectedSha = sha256Hex(payload)

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "image/jpeg")
                .setBody(Buffer().write(payload)),
        )

        val res = fetcher.downloadVerified("/assets/issues/2026-12-22-dongzhi/display.12345678.jpg", expectedSha)
        assertTrue("Expected Success, got $res", res is ImageFetchResult.Success)
        val file = (res as ImageFetchResult.Success).file
        assertTrue(file.exists())
        assertEquals(payload.size.toLong(), file.length())
    }

    @Test
    fun rejectsShaMismatchAndCleansUpTempFile() = runTest {
        val payload = ByteArray(128) { 3 }
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "image/jpeg")
                .setBody(Buffer().write(payload)),
        )

        val res = fetcher.downloadVerified("/assets/issues/2026-12-22-dongzhi/display.12345678.jpg", "0".repeat(64))
        assertTrue("Expected ShaMismatch, got $res", res is ImageFetchResult.ShaMismatch)
        assertEquals(0, fetcher.cacheDir.listFiles()?.count { it.name.endsWith(".tmp") } ?: 0)
    }

    @Test
    fun rejectsHtmlDisguisedAsImage() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/html; charset=utf-8")
                .setBody("<html>Challenge</html>"),
        )

        val res = fetcher.downloadVerified("/assets/issues/2026-12-22-dongzhi/display.12345678.jpg", "a".repeat(64))
        assertTrue("Expected InvalidContentType, got $res", res is ImageFetchResult.InvalidContentType)
    }

    @Test
    fun rejectsOversizedPayloadAboveCeiling() = runTest {
        val huge = ByteArray(8192) { 1 }
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "image/png")
                .setBody(Buffer().write(huge)),
        )

        val res = fetcher.downloadVerified("/assets/issues/2026-12-22-dongzhi/orig.12345678.png", sha256Hex(huge))
        assertTrue("Expected SizeLimitExceeded, got $res", res is ImageFetchResult.SizeLimitExceeded)
        assertEquals(0, fetcher.cacheDir.listFiles()?.count { it.name.endsWith(".tmp") } ?: 0)
    }

    @Test
    fun rejectsTruncatedStreamMidBodyAndCleansUpTempFile() = runTest {
        val fullPayload = ByteArray(1024) { 9 }
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "image/jpeg")
                .setBody(Buffer().write(fullPayload))
                .setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY),
        )

        val res = fetcher.downloadVerified(
            "/assets/issues/2026-12-22-dongzhi/display.12345678.jpg",
            sha256Hex(fullPayload),
        )
        assertTrue(
            "Expected NetworkError or ShaMismatch on truncated body, got $res",
            res is ImageFetchResult.NetworkError || res is ImageFetchResult.ShaMismatch,
        )
        assertEquals(0, fetcher.cacheDir.listFiles()?.count { it.name.endsWith(".tmp") } ?: 0)
    }

    @Test
    fun rejectsCrossOriginAndCleartextExternalUrls() = runTest {
        val prodFetcher = ImageFetcher(
            client = OkHttpClient.Builder().build(),
            baseUrl = "https://lxh.yeliyang.cn",
            cacheDir = tempFolder.newFolder("prod_cache"),
        )
        assertNull(prodFetcher.resolveSafeAssetUrl("https://evil.example/assets/issues/x.jpg"))
        assertNull(prodFetcher.resolveSafeAssetUrl("http://lxh.yeliyang.cn/assets/issues/x.jpg"))
        assertNull(prodFetcher.resolveSafeAssetUrl("//evil.example/assets/issues/x.jpg"))
        assertNull(prodFetcher.resolveSafeAssetUrl("/assets/issues/../secret.jpg"))
        assertEquals(
            "https://lxh.yeliyang.cn/assets/issues/2026-12-22-dongzhi/orig.jpg",
            prodFetcher.resolveSafeAssetUrl("/assets/issues/2026-12-22-dongzhi/orig.jpg"),
        )
        assertEquals(
            "https://lxh.yeliyang.cn/assets/issues/2026-12-22-dongzhi/orig.jpg",
            prodFetcher.resolveSafeAssetUrl("https://lxh.yeliyang.cn/assets/issues/2026-12-22-dongzhi/orig.jpg"),
        )

        val blocked = prodFetcher.downloadVerified("https://evil.example/pic.jpg", "a".repeat(64))
        assertTrue("Expected NetworkError for cross-origin URL, got $blocked", blocked is ImageFetchResult.NetworkError)
    }

    @Test
    fun deduplicatesConcurrentSameShaDownloads() = runTest {
        val payload = ByteArray(256) { (it % 251).toByte() }
        val expectedSha = sha256Hex(payload)
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "image/jpeg")
                .setBodyDelay(150, TimeUnit.MILLISECONDS)
                .setBody(Buffer().write(payload)),
        )

        val results = listOf(
            async { fetcher.downloadVerified("/assets/issues/a/orig.jpg", expectedSha) },
            async { fetcher.downloadVerified("/assets/issues/a/orig.jpg", expectedSha) },
        ).awaitAll()

        assertTrue(results.all { it is ImageFetchResult.Success })
        assertEquals(1, server.requestCount)
    }

    @Test
    fun bypassesOkHttpDiskCacheToPreventImmutablePoisoningOnRetry() = runTest {
        val httpCacheDir = tempFolder.newFolder("okhttp_poison_cache")
        val cachedClient = OkHttpClient.Builder()
            .cache(Cache(httpCacheDir, 1024L * 1024L))
            .build()
        val isolatedFetcher = ImageFetcher(
            client = cachedClient,
            baseUrl = server.url("/").toString().trimEnd('/'),
            cacheDir = tempFolder.newFolder("img_poison_cache"),
            maxBytes = 4096L,
        )

        val validBytes = ByteArray(128) { 42 }
        val expectedSha = sha256Hex(validBytes)
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "image/jpeg")
                .addHeader("Cache-Control", "public, max-age=31536000, immutable")
                .setBody(Buffer().write("CORRUPTED".toByteArray())),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "image/jpeg")
                .addHeader("Cache-Control", "public, max-age=31536000, immutable")
                .setBody(Buffer().write(validBytes)),
        )

        val first = isolatedFetcher.downloadVerified("/assets/issues/a/display.jpg", expectedSha)
        assertTrue("Expected ShaMismatch on corrupted first fetch, got $first", first is ImageFetchResult.ShaMismatch)

        val second = isolatedFetcher.downloadVerified("/assets/issues/a/display.jpg", expectedSha)
        assertTrue("Retry must bypass OkHttp cache and succeed, got $second", second is ImageFetchResult.Success)
        assertEquals(2, server.requestCount)
    }
}
