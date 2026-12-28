package cn.yeliyang.lxhwallpaper.data

import cn.yeliyang.lxhwallpaper.domain.IssueRef
import cn.yeliyang.lxhwallpaper.domain.PaletteSeed
import cn.yeliyang.lxhwallpaper.domain.SubjectBox
import org.json.JSONObject

data class ImageVariant(
    val url: String,
    val w: Int,
    val h: Int,
    val mime: String,
    val sizeBytes: Long,
    val sha256: String,
)

data class IssueItem(
    val id: String,
    val date: String,
    val title: String,
    val rev: Int,
    val publishedAt: String,
    val sourceCredit: String,
    val sourceUrl: String?,
    val subjectBox: SubjectBox,
    val thumb: ImageVariant,
    val display: ImageVariant,
    val orig: ImageVariant,
    val palette: PaletteSeed? = null,
) {
    fun asRef(): IssueRef = IssueRef(id = id, rev = rev)
}

data class ArchiveYearEntry(
    val year: Int,
    val label: String,
    val count: Int,
    val url: String,
    val sha256: String,
)

data class YearArchive(
    val year: Int,
    val grouping: String,
    val issues: List<IssueItem>,
)

data class NextExpected(
    val date: String,
    val windowStart: String,
    val windowEnd: String,
    val label: String? = null,
)

data class PollPolicy(
    val windowIntervalMin: Int = 45,
    val idleIntervalHours: Int = 24,
    val jitterMin: Int = 15,
    val quietStartHour: Int = 23,
    val quietEndHour: Int = 8,
    val minIntervalMin: Int = 30,
)

data class AppRelease(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val sizeBytes: Long,
    val minSdk: Int,
    val notes: String,
)

data class Manifest(
    val schemaVersion: Int,
    val generatedAt: String,
    val siteUrl: String,
    val latestIssueId: String?,
    val nextExpected: NextExpected?,
    val poll: PollPolicy,
    val notice: String?,
    val appRelease: AppRelease?,
    val issues: List<IssueItem>,
    val archiveYears: List<ArchiveYearEntry> = emptyList(),
) {
    fun latestIssue(): IssueItem? {
        if (issues.isEmpty()) return null
        return issues.firstOrNull { it.id == latestIssueId } ?: issues.first()
    }
}

object ManifestParser {

    private val SHA_REGEX = Regex("^[0-9a-f]{64}$")

    fun parse(rawJson: String): Manifest {
        val root = JSONObject(rawJson)
        val schemaVersion = root.optInt("schema_version", -1)
        require(schemaVersion == 1) { "Unsupported manifest schema_version=$schemaVersion" }

        val issuesArr = root.getJSONArray("issues")
        val issues = ArrayList<IssueItem>(issuesArr.length())
        for (i in 0 until issuesArr.length()) {
            issues.add(parseIssue(issuesArr.getJSONObject(i)))
        }

        val archiveYears = ArrayList<ArchiveYearEntry>()
        val yearsArr = root.optJSONArray("archive_years")
        if (yearsArr != null) {
            for (i in 0 until yearsArr.length()) {
                archiveYears.add(parseArchiveYearEntry(yearsArr.getJSONObject(i)))
            }
            archiveYears.sortByDescending { it.year }
        }

        val nextObj = root.optJSONObject("next_expected")
        val nextExpected = nextObj?.let {
            NextExpected(
                date = it.getString("date"),
                windowStart = it.getString("window_start"),
                windowEnd = it.getString("window_end"),
                label = it.optString("label", "").ifBlank { null },
            )
        }

        val pollObj = root.optJSONObject("poll")
        val poll = if (pollObj != null) {
            val quiet = pollObj.optJSONArray("quiet_hours_local")
            val qStart = if (quiet != null && quiet.length() == 2) quiet.optInt(0, 23) else 23
            val qEnd = if (quiet != null && quiet.length() == 2) quiet.optInt(1, 8) else 8
            PollPolicy(
                windowIntervalMin = pollObj.optInt("window_interval_min", 45),
                idleIntervalHours = pollObj.optInt("idle_interval_hours", 24),
                jitterMin = pollObj.optInt("jitter_min", 15),
                quietStartHour = qStart,
                quietEndHour = qEnd,
                minIntervalMin = pollObj.optInt("min_interval_min", 30),
            )
        } else {
            PollPolicy()
        }

        val relObj = root.optJSONObject("app_release")
        val appRelease = relObj?.let { parseAppReleaseObject(it) }

        val latestId = if (root.isNull("latest_issue_id")) null else root.optString("latest_issue_id", "").ifBlank { null }
        val notice = if (root.isNull("notice")) null else root.optString("notice", "").ifBlank { null }

        return Manifest(
            schemaVersion = schemaVersion,
            generatedAt = root.optString("generated_at", ""),
            siteUrl = root.optString("site_url", ""),
            latestIssueId = latestId,
            nextExpected = nextExpected,
            poll = poll,
            notice = notice,
            appRelease = appRelease,
            issues = issues,
            archiveYears = archiveYears,
        )
    }

    fun parseAppReleaseDocument(rawJson: String): AppRelease? {
        val root = JSONObject(rawJson)
        val schemaVersion = root.optInt("schema_version", -1)
        require(schemaVersion == 1) { "Unsupported app-release schema_version=$schemaVersion" }
        if (root.isNull("app_release")) return null
        val relObj = root.optJSONObject("app_release")
            ?: throw IllegalArgumentException("Invalid app_release object")
        return parseAppReleaseObject(relObj)
    }

    private fun parseAppReleaseObject(obj: JSONObject): AppRelease {
        return AppRelease(
            versionCode = obj.getInt("version_code"),
            versionName = obj.getString("version_name"),
            apkUrl = requireRelativePath(obj.getString("apk_url"), "/downloads/app/"),
            sha256 = requireSha256(obj.getString("sha256")),
            sizeBytes = obj.getLong("size_bytes"),
            minSdk = obj.optInt("min_sdk", 26),
            notes = obj.optString("notes", ""),
        )
    }

    fun parseYearArchive(rawJson: String): YearArchive {
        val root = JSONObject(rawJson)
        val schemaVersion = root.optInt("schema_version", -1)
        require(schemaVersion == 1) { "Unsupported year archive schema_version=$schemaVersion" }
        val year = root.getInt("year")
        require(year in 1900..2200) { "Invalid archive year=$year" }
        val grouping = root.optString("grouping", "solar_term_year")
        val issuesArr = root.getJSONArray("issues")
        val issues = ArrayList<IssueItem>(issuesArr.length())
        for (i in 0 until issuesArr.length()) {
            issues.add(parseIssue(issuesArr.getJSONObject(i)))
        }
        return YearArchive(year = year, grouping = grouping, issues = issues)
    }

    private fun parseArchiveYearEntry(obj: JSONObject): ArchiveYearEntry {
        val year = obj.getInt("year")
        require(year in 1900..2200) { "Invalid archive year=$year" }
        val count = obj.getInt("count")
        require(count >= 1) { "Invalid archive year count=$count" }
        return ArchiveYearEntry(
            year = year,
            label = obj.optString("label", "").ifBlank { year.toString() },
            count = count,
            url = requireRelativePath(obj.getString("url"), "/v1/years/"),
            sha256 = requireSha256(obj.getString("sha256")),
        )
    }

    private fun parsePalette(obj: JSONObject?): PaletteSeed? {
        if (obj == null) return null
        if (!obj.has("ambient_hue") || !obj.has("accent_hue") || !obj.has("accent_sat")) return null
        val amb = obj.optDouble("ambient_hue", Double.NaN)
        val acc = obj.optDouble("accent_hue", Double.NaN)
        val sat = obj.optDouble("accent_sat", Double.NaN)
        if (amb.isNaN() || acc.isNaN() || sat.isNaN()) return null
        return PaletteSeed(
            ambientHue = (((amb.toFloat() % 360f) + 360f) % 360f),
            accentHue = (((acc.toFloat() % 360f) + 360f) % 360f),
            accentSat = sat.toFloat().coerceIn(0f, 100f),
        )
    }

    private fun parseIssue(obj: JSONObject): IssueItem {
        val sb = obj.getJSONObject("subject_box")
        val x = sb.getDouble("x")
        val y = sb.getDouble("y")
        val w = sb.getDouble("w")
        val h = sb.getDouble("h")
        require(x in 0.0..1.0 && y in 0.0..1.0 && w > 0.0 && h > 0.0 && x + w <= 1.0001 && y + h <= 1.0001) {
            "Invalid subject_box bounds"
        }

        val rawSourceUrl = if (obj.isNull("source_url")) null else obj.optString("source_url", "").ifBlank { null }
        val safeSourceUrl = rawSourceUrl?.takeIf { it.startsWith("https://") }

        return IssueItem(
            id = obj.getString("id"),
            date = obj.getString("date"),
            title = obj.getString("title"),
            rev = obj.optInt("rev", 1).coerceAtLeast(1),
            publishedAt = obj.optString("published_at", ""),
            sourceCredit = obj.optString("source_credit", ""),
            sourceUrl = safeSourceUrl,
            subjectBox = SubjectBox(x = x, y = y, w = w, h = h),
            thumb = parseVariant(obj.getJSONObject("thumb")),
            display = parseVariant(obj.getJSONObject("display")),
            orig = parseVariant(obj.getJSONObject("orig")),
            palette = parsePalette(obj.optJSONObject("palette")),
        )
    }

    private fun parseVariant(obj: JSONObject): ImageVariant {
        val url = requireRelativePath(obj.getString("url"), "/assets/issues/")
        val w = obj.getInt("w")
        val h = obj.getInt("h")
        val sizeBytes = obj.getLong("size_bytes")
        require(w > 0 && h > 0 && sizeBytes > 0) { "Invalid image variant metrics" }
        return ImageVariant(
            url = url,
            w = w,
            h = h,
            mime = obj.getString("mime"),
            sizeBytes = sizeBytes,
            sha256 = requireSha256(obj.getString("sha256")),
        )
    }

    private fun requireRelativePath(path: String, prefix: String): String {
        require(path.startsWith(prefix) && !path.contains("..")) { "Unsafe asset path: $path" }
        return path
    }

    private fun requireSha256(hex: String): String {
        val lower = hex.lowercase()
        require(SHA_REGEX.matches(lower)) { "Invalid sha256: $hex" }
        return lower
    }
}
