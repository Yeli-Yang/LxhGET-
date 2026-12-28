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

    @Test
    fun rejectsOversizedManifestJsonAboveCeiling() = runTest {
        val strictRepo = ManifestRepository(
            client = OkHttpClient.Builder().build(),
            baseUrl = server.url("/").toString().trimEnd('/'),
            maxJsonBytes = 512L,
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/json; charset=utf-8")
                .setBody(validJson),
        )
        val res = strictRepo.fetchManifest()
        assertTrue("Expected InvalidPayload for oversized JSON, got $res", res is ManifestFetchResult.InvalidPayload)
    }

    @Test
    fun forceNetworkBypassesProductionMaxAge300Cache() = runTest {
        val cacheDir = java.nio.file.Files.createTempDirectory("okhttp_manifest_maxage").toFile()
        try {
            val cachedClient = OkHttpClient.Builder()
                .cache(okhttp3.Cache(cacheDir, 1024L * 1024L))
                .build()
            val cachedRepo = ManifestRepository(
                client = cachedClient,
                baseUrl = server.url("/").toString().trimEnd('/'),
            )
            val updatedJson = validJson.replace("2026-12-22-dongzhi", "2027-01-05-xiaohan")
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "application/json; charset=utf-8")
                    .addHeader("Cache-Control", "public, max-age=300")
                    .setBody(validJson),
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "application/json; charset=utf-8")
                    .addHeader("Cache-Control", "public, max-age=300")
                    .setBody(updatedJson),
            )

            // First call populates disk cache
            val first = cachedRepo.fetchManifest(forceNetwork = false)
            assertEquals("2026-12-22-dongzhi", (first as ManifestFetchResult.Success).manifest.latestIssueId)
            assertEquals(1, server.requestCount)

            // Non-forced call within 5 min serves from cache
            val cachedHit = cachedRepo.fetchManifest(forceNetwork = false)
            assertEquals("2026-12-22-dongzhi", (cachedHit as ManifestFetchResult.Success).manifest.latestIssueId)
            assertEquals(1, server.requestCount)

            // Manual pull-to-refresh / check-update with forceNetwork=true bypasses max-age=300 cache!
            val forced = cachedRepo.fetchManifest(forceNetwork = true)
            assertEquals("2027-01-05-xiaohan", (forced as ManifestFetchResult.Success).manifest.latestIssueId)
            assertEquals(2, server.requestCount)
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun cachesManifestWithEtagAndHandles304NotModified() = runTest {
        val cacheDir = java.nio.file.Files.createTempDirectory("okhttp_manifest_cache").toFile()
        try {
            val cachedClient = OkHttpClient.Builder()
                .cache(okhttp3.Cache(cacheDir, 1024L * 1024L))
                .build()
            val cachedRepo = ManifestRepository(
                client = cachedClient,
                baseUrl = server.url("/").toString().trimEnd('/'),
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "application/json; charset=utf-8")
                    .addHeader("ETag", "\"v1-dongzhi\"")
                    .addHeader("Cache-Control", "no-cache")
                    .setBody(validJson),
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(304)
                    .addHeader("ETag", "\"v1-dongzhi\""),
            )

            val first = cachedRepo.fetchManifest()
            assertTrue(first is ManifestFetchResult.Success)
            val second = cachedRepo.fetchManifest()
            assertTrue("Expected 304 cache hit to return Success, got $second", second is ManifestFetchResult.Success)
            assertEquals("2026-12-22-dongzhi", (second as ManifestFetchResult.Success).manifest.latestIssueId)

            val req1 = server.takeRequest()
            val req2 = server.takeRequest()
            assertEquals(null, req1.getHeader("If-None-Match"))
            assertEquals("\"v1-dongzhi\"", req2.getHeader("If-None-Match"))
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun yearArchiveDoesNotPoisonOkHttpImmutableCacheOnShaMismatch() = runTest {
        val cacheDir = java.nio.file.Files.createTempDirectory("okhttp_year_poison").toFile()
        try {
            val cachedClient = OkHttpClient.Builder()
                .cache(okhttp3.Cache(cacheDir, 1024L * 1024L))
                .build()
            val cachedRepo = ManifestRepository(
                client = cachedClient,
                baseUrl = server.url("/").toString().trimEnd('/'),
            )
            val yearBody = """{"schema_version":1,"year":2025,"grouping":"solar_term_year","issues":[]}"""
            val digest = java.security.MessageDigest.getInstance("SHA-256")
                .digest(yearBody.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            val entry = ArchiveYearEntry(
                year = 2025,
                label = "2025",
                count = 1,
                url = "/v1/years/2025.${digest.take(8)}.json",
                sha256 = digest,
            )

            // First response is corrupted proxy payload with 1-year immutable header
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "application/json")
                    .addHeader("Cache-Control", "public, max-age=31536000, immutable")
                    .setBody("""{"corrupted":true}"""),
            )
            // Second response is valid
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "application/json")
                    .addHeader("Cache-Control", "public, max-age=31536000, immutable")
                    .setBody(yearBody),
            )

            val first = cachedRepo.fetchYearArchive(entry)
            assertTrue("Expected InvalidPayload on corrupted first fetch, got $first", first is YearArchiveFetchResult.InvalidPayload)
            val retry = cachedRepo.fetchYearArchive(entry)
            assertTrue("Retry must hit network instead of poisoned OkHttp cache, got $retry", retry is YearArchiveFetchResult.Success)
            assertEquals(2, server.requestCount)
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun parsesArchiveYearsAndPaletteAndVerifiesYearArchiveSha256() = runTest {
        val yearBody = """
            {
              "schema_version": 1,
              "year": 2025,
              "grouping": "solar_term_year",
              "issues": [
                {
                  "id": "2025-12-21-dongzhi",
                  "date": "2025-12-21",
                  "title": "冬至",
                  "tags": {"term_key": "dongzhi"},
                  "rev": 1,
                  "published_at": "2025-12-21T09:00:00Z",
                  "source_credit": "官方",
                  "source_url": null,
                  "subject_box": {"x": 0.3, "y": 0.3, "w": 0.4, "h": 0.4},
                  "thumb": {"url": "/assets/issues/2025-12-21-dongzhi/thumb.12345678.webp", "w": 640, "h": 640, "mime": "image/webp", "size_bytes": 1200, "sha256": "${"a".repeat(64)}"},
                  "display": {"url": "/assets/issues/2025-12-21-dongzhi/display.12345678.jpg", "w": 2000, "h": 2000, "mime": "image/jpeg", "size_bytes": 8000, "sha256": "${"b".repeat(64)}"},
                  "orig": {"url": "/assets/issues/2025-12-21-dongzhi/orig.12345678.png", "w": 2000, "h": 2000, "mime": "image/png", "size_bytes": 12000, "sha256": "${"c".repeat(64)}"},
                  "palette": {"ambient_hue": 36, "accent_hue": 40, "accent_sat": 66}
                }
              ]
            }
        """.trimIndent()
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(yearBody.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

        val manifestWithYears = """
            {
              "schema_version": 1,
              "generated_at": "2026-12-22T09:30:00Z",
              "site_url": "https://lxh.yeliyang.cn",
              "latest_issue_id": "2026-12-22-dongzhi",
              "next_expected": null,
              "poll": {
                "window_interval_min": 45,
                "idle_interval_hours": 24,
                "jitter_min": 15,
                "quiet_hours_local": [23, 8],
                "min_interval_min": 30
              },
              "notice": null,
              "app_release": null,
              "archive_years": [
                {"year": 2025, "label": "2025", "count": 1, "url": "/v1/years/2025.${digest.take(8)}.json", "sha256": "$digest"}
              ],
              "issues": []
            }
        """.trimIndent()

        val parsed = ManifestParser.parse(manifestWithYears)
        assertEquals(1, parsed.archiveYears.size)
        val entry = parsed.archiveYears[0]
        assertEquals(2025, entry.year)

        // Valid fetch + cached second call (only 1 server response enqueued)
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/json")
                .setBody(yearBody),
        )
        val res1 = repo.fetchYearArchive(entry)
        assertTrue("Expected Success, got $res1", res1 is YearArchiveFetchResult.Success)
        val archive = (res1 as YearArchiveFetchResult.Success).archive
        assertEquals(2025, archive.year)
        assertEquals(36f, archive.issues[0].palette?.ambientHue ?: -1f, 0.01f)
        assertEquals(40f, archive.issues[0].palette?.accentHue ?: -1f, 0.01f)

        val res2 = repo.fetchYearArchive(entry)
        assertTrue(res2 is YearArchiveFetchResult.Success)
        assertEquals(1, server.requestCount)

        // Tampered year archive must be rejected on SHA-256 mismatch
        val tamperedEntry = entry.copy(url = "/v1/years/2025.deadbeef.json")
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/json")
                .setBody("$yearBody "),
        )
        val tampered = repo.fetchYearArchive(tamperedEntry)
        assertTrue("Expected InvalidPayload on SHA mismatch, got $tampered", tampered is YearArchiveFetchResult.InvalidPayload)
    }

    @Test
    fun fetchesAppReleaseDocumentAndFallsBackOn404OrHtmlChallenge() = runTest {
        val releaseDoc = """
            {
              "schema_version": 1,
              "generated_at": "2026-12-28T08:00:00Z",
              "site_url": "https://lxh.yeliyang.cn",
              "app_release": {
                "version_code": 5,
                "version_name": "1.2.2",
                "apk_url": "/downloads/app/lxh-wallpaper-1.2.2.a1b2c3d4.apk",
                "sha256": "${"f".repeat(64)}",
                "size_bytes": 2300000,
                "min_sdk": 26,
                "notes": "双 Worker 路径分治"
              }
            }
        """.trimIndent()
        val fallback = AppRelease(
            versionCode = 4,
            versionName = "1.2.1",
            apkUrl = "/downloads/app/lxh-wallpaper-1.2.1.12345678.apk",
            sha256 = "e".repeat(64),
            sizeBytes = 2200000,
            minSdk = 26,
            notes = "old",
        )

        // 1. Site Worker /v1/app-release.json overrides manifest fallback
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/json; charset=utf-8")
                .setBody(releaseDoc),
        )
        val resolved = repo.resolveAppRelease(manifestFallback = fallback, forceNetwork = true)
        assertEquals(5, resolved?.versionCode)
        assertEquals("1.2.2", resolved?.versionName)

        // 2. Single-Worker Fork without /v1/app-release.json (404) falls back to manifest.appRelease
        server.enqueue(MockResponse().setResponseCode(404).setBody("Not Found"))
        val resolved404 = repo.resolveAppRelease(manifestFallback = fallback)
        assertEquals(4, resolved404?.versionCode)

        // 3. HTML challenge response is treated as Unavailable and falls back cleanly
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/html")
                .setBody("<!doctype html><html>Challenge</html>"),
        )
        val resolvedHtml = repo.resolveAppRelease(manifestFallback = fallback)
        assertEquals(4, resolvedHtml?.versionCode)

        // 4. Explicit null app_release in valid /v1/app-release.json returns null authoritatively
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/json")
                .setBody("""{"schema_version":1,"generated_at":"2026-12-28T08:00:00Z","site_url":"https://lxh.yeliyang.cn","app_release":null}"""),
        )
        val resolvedNull = repo.resolveAppRelease(manifestFallback = fallback)
        assertEquals(null, resolvedNull)
    }
}
