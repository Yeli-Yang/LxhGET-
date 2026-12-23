package cn.yeliyang.lxhwallpaper.data

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.MessageDigest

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
}
