package cn.yeliyang.lxhwallpaper.data

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ManifestRepositoryTest {

    private lateinit var server: MockWebServer
    private lateinit var repo: ManifestRepository

    private val validJson = """
        {
          "schema_version": 1,
          "generated_at": "2026-12-22T09:30:00Z",
          "site_url": "https://lxh.yeliyang.cn",
          "latest_issue_id": "2026-12-22-dongzhi",
          "next_expected": {
            "date": "2027-01-05",
            "window_start": "2027-01-04T00:00:00Z",
            "window_end": "2027-01-07T15:00:00Z",
            "label": "小寒"
          },
          "poll": {
            "window_interval_min": 45,
            "idle_interval_hours": 24,
            "jitter_min": 15,
            "quiet_hours_local": [23, 8],
            "min_interval_min": 30
          },
          "notice": null,
          "app_release": null,
          "issues": [
            {
              "id": "2026-12-22-dongzhi",
              "date": "2026-12-22",
              "title": "冬至",
              "tags": {"term_key": "dongzhi"},
              "rev": 1,
              "published_at": "2026-12-22T09:30:00Z",
              "source_credit": "官方",
              "source_url": null,
              "subject_box": {"x": 0.3, "y": 0.3, "w": 0.4, "h": 0.4},
              "thumb": {"url": "/assets/issues/2026-12-22-dongzhi/thumb.12345678.webp", "w": 640, "h": 640, "mime": "image/webp", "size_bytes": 1200, "sha256": "${"a".repeat(64)}"},
              "display": {"url": "/assets/issues/2026-12-22-dongzhi/display.12345678.jpg", "w": 2000, "h": 2000, "mime": "image/jpeg", "size_bytes": 8000, "sha256": "${"b".repeat(64)}"},
              "orig": {"url": "/assets/issues/2026-12-22-dongzhi/orig.12345678.png", "w": 2000, "h": 2000, "mime": "image/png", "size_bytes": 12000, "sha256": "${"c".repeat(64)}"}
            }
          ]
        }
    """.trimIndent()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        repo = ManifestRepository(
            client = OkHttpClient.Builder().build(),
            baseUrl = server.url("/").toString().trimEnd('/'),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun parsesValidManifest() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/json; charset=utf-8")
                .setBody(validJson),
        )
        val res = repo.fetchManifest()
        assertTrue(res is ManifestFetchResult.Success)
        val manifest = (res as ManifestFetchResult.Success).manifest
        assertEquals("2026-12-22-dongzhi", manifest.latestIssueId)
        assertEquals(1, manifest.issues.size)
        assertEquals(45, manifest.poll.windowIntervalMin)
    }

    @Test
    fun interceptsCloudflareHtmlChallengeDisguisedAsHttp200() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/html; charset=utf-8")
                .setBody("<!doctype html><html><title>Just a moment...</title></html>"),
        )
        val res = repo.fetchManifest()
        assertTrue("Expected Blocked, got $res", res is ManifestFetchResult.Blocked)
    }

    @Test
    fun treats403And429AsBlocked() = runTest {
        server.enqueue(MockResponse().setResponseCode(403).setBody("Forbidden"))
        assertTrue(repo.fetchManifest() is ManifestFetchResult.Blocked)

        server.enqueue(MockResponse().setResponseCode(429).setBody("Rate Limited"))
        assertTrue(repo.fetchManifest() is ManifestFetchResult.Blocked)
    }

    @Test
    fun rejectsMalformedOrWrongSchemaJson() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/json")
                .setBody("""{"schema_version": 99, "issues": []}"""),
        )
        assertTrue(repo.fetchManifest() is ManifestFetchResult.InvalidPayload)
    }
}
