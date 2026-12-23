package cn.yeliyang.lxhwallpaper.domain

import java.time.Instant
import java.time.ZoneOffset
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

enum class SchemeMode {
    AUTO,
    DAY,
    NIGHT,
}

enum class ColorScheme {
    DAY,
    NIGHT,
}

enum class PolarState {
    NORMAL,
    POLAR_DAY,
    POLAR_NIGHT,
}

data class GeoLocation(
    val lat: Double,
    val lon: Double,
    val label: String,
    val isFallback: Boolean = false,
)

data class SunTimes(
    val sunriseMinutes: Double,
    val sunsetMinutes: Double,
    val sunriseText: String,
    val sunsetText: String,
    val polarState: PolarState,
    val location: GeoLocation,
)

data class PaletteSeed(
    val ambientHue: Float,
    val accentHue: Float,
    val accentSat: Float,
)

data class AppPalette(
    val scheme: ColorScheme,
    val bg: Int,
    val bgGlow1: Int,
    val bgGlow2: Int,
    val surface: Int,
    val surfaceStrong: Int,
    val surfaceBorder: Int,
    val surfaceHighlight: Int,
    val ink: Int,
    val inkSoft: Int,
    val inkFaint: Int,
    val accent: Int,
    val accentSoft: Int,
    val accentFg: Int,
    val glassAccentTop: Int,
    val glassAccentMid: Int,
    val glassAccentBot: Int,
    val glassAccentRim: Int,
    val glassClearTop: Int,
    val glassClearBot: Int,
    val glassRim: Int,
    val glassRimOuter: Int,
    val glassSpecular: Int,
    val glassCaustic: Int,
    val segTrack: Int,
    val segThumbTop: Int,
    val segThumbBot: Int,
    val warnBg: Int,
    val warnInk: Int,
)

/**
 * Unified artwork-adaptive palette + NOAA local sunrise/sunset engine,
 * mirroring web/src/theme.ts so Web and Android share one cohesive visual identity.
 */
object ThemeEngine {

    val DEFAULT_SEED = PaletteSeed(ambientHue = 158f, accentHue = 156f, accentSat = 58f)
    val BEIJING_LOCATION = GeoLocation(lat = 39.9042, lon = 116.4074, label = "东八区")

    private const val MS_PER_DAY = 86_400_000.0
    private const val DEG_TO_RAD = PI / 180.0
    private const val RAD_TO_DEG = 180.0 / PI
    private const val OFFICIAL_ZENITH_RAD = 90.833 * DEG_TO_RAD

    private val TIMEZONE_COORDS: Map<String, Triple<Double, Double, String>> = mapOf(
        "Asia/Shanghai" to Triple(39.9042, 116.4074, "东八区"),
        "Asia/Chongqing" to Triple(29.563, 106.5516, "重庆"),
        "Asia/Harbin" to Triple(45.8038, 126.535, "哈尔滨"),
        "Asia/Urumqi" to Triple(43.8256, 87.6168, "乌鲁木齐"),
        "Asia/Hong_Kong" to Triple(22.3193, 114.1694, "香港"),
        "Asia/Macau" to Triple(22.1987, 113.5439, "澳门"),
        "Asia/Taipei" to Triple(25.033, 121.5654, "台北"),
        "Asia/Tokyo" to Triple(35.6762, 139.6503, "东京"),
        "Asia/Seoul" to Triple(37.5665, 126.978, "首尔"),
        "Asia/Singapore" to Triple(1.3521, 103.8198, "新加坡"),
        "Asia/Kuala_Lumpur" to Triple(3.139, 101.6869, "吉隆坡"),
        "Asia/Bangkok" to Triple(13.7563, 100.5018, "曼谷"),
        "Asia/Ho_Chi_Minh" to Triple(10.8231, 106.6297, "胡志明市"),
        "Asia/Jakarta" to Triple(-6.2088, 106.8456, "雅加达"),
        "Asia/Manila" to Triple(14.5995, 120.9842, "马尼拉"),
        "Asia/Kolkata" to Triple(28.6139, 77.209, "新德里"),
        "Asia/Dubai" to Triple(25.2048, 55.2708, "迪拜"),
        "Europe/London" to Triple(51.5074, -0.1278, "伦敦"),
        "Europe/Paris" to Triple(48.8566, 2.3522, "巴黎"),
        "Europe/Berlin" to Triple(52.52, 13.405, "柏林"),
        "Europe/Amsterdam" to Triple(52.3676, 4.9041, "阿姆斯特丹"),
        "Europe/Zurich" to Triple(47.3769, 8.5417, "苏黎世"),
        "Europe/Rome" to Triple(41.9028, 12.4964, "罗马"),
        "Europe/Madrid" to Triple(40.4168, -3.7038, "马德里"),
        "Europe/Moscow" to Triple(55.7558, 37.6173, "莫斯科"),
        "America/New_York" to Triple(40.7128, -74.006, "纽约"),
        "America/Toronto" to Triple(43.6532, -79.3832, "多伦多"),
        "America/Chicago" to Triple(41.8781, -87.6298, "芝加哥"),
        "America/Denver" to Triple(39.7392, -104.9903, "丹佛"),
        "America/Los_Angeles" to Triple(34.0522, -118.2437, "洛杉矶"),
        "America/Vancouver" to Triple(49.2827, -123.1207, "温哥华"),
        "America/Sao_Paulo" to Triple(-23.5505, -46.6333, "圣保罗"),
        "Australia/Sydney" to Triple(-33.8688, 151.2093, "悉尼"),
        "Australia/Melbourne" to Triple(-37.8136, 144.9631, "墨尔本"),
        "Australia/Perth" to Triple(-31.9505, 115.8605, "珀斯"),
        "Pacific/Auckland" to Triple(-36.8485, 174.7633, "奥克兰"),
    )

    private val SOUTHERN_PREFIXES = listOf(
        "Australia/",
        "Antarctica/",
        "Pacific/Auckland",
        "America/Argentina",
        "America/Santiago",
        "America/Sao_Paulo",
        "Africa/Johannesburg",
    )

    fun formatMinutesHHMM(totalMinutes: Double): String {
        val rounded = ((totalMinutes.roundToInt() % 1440) + 1440) % 1440
        val hh = rounded / 60
        val mm = rounded % 60
        return "%02d:%02d".format(hh, mm)
    }

    fun resolveGeoForTimezone(tzId: String?, utcOffsetMinutes: Int): GeoLocation {
        if (tzId != null) {
            TIMEZONE_COORDS[tzId]?.let { (lat, lon, label) ->
                return GeoLocation(lat = lat, lon = lon, label = label, isFallback = false)
            }
        }
        val rawLon = (utcOffsetMinutes / 60.0) * 15.0
        val lon = ((((rawLon + 180.0) % 360.0) + 360.0) % 360.0) - 180.0
        val isSouth = tzId != null && SOUTHERN_PREFIXES.any { tzId.startsWith(it) }
        return GeoLocation(
            lat = if (isSouth) -30.0 else 35.0,
            lon = (lon * 10.0).roundToInt() / 10.0,
            label = "当地时区",
            isFallback = true,
        )
    }

    fun currentLocalGeo(now: Instant = Instant.now()): GeoLocation {
        val tz = TimeZone.getDefault()
        val offsetMin = tz.getOffset(now.toEpochMilli()) / 60_000
        return resolveGeoForTimezone(tz.id, offsetMin)
    }

    fun currentLocalSunTimes(now: Instant = Instant.now()): SunTimes {
        val tz = TimeZone.getDefault()
        val offsetMin = tz.getOffset(now.toEpochMilli()) / 60_000
        return computeSunTimes(resolveGeoForTimezone(tz.id, offsetMin), now, offsetMin)
    }

    fun computeSunTimes(
        location: GeoLocation,
        now: Instant = Instant.now(),
        utcOffsetMinutes: Int? = null,
    ): SunTimes {
        val offsetMin = utcOffsetMinutes ?: (TimeZone.getDefault().getOffset(now.toEpochMilli()) / 60_000)
        val localDateTime = now.atOffset(ZoneOffset.ofTotalSeconds(offsetMin * 60))
        val noonUtcMs = localDateTime.toLocalDate()
            .atTime(12, 0)
            .toInstant(ZoneOffset.ofTotalSeconds(offsetMin * 60))
            .toEpochMilli()

        val jd = noonUtcMs / MS_PER_DAY + 2440587.5
        val jc = (jd - 2451545.0) / 36525.0

        val l0Deg = (((280.46646 + jc * (36000.76983 + jc * 0.0003032)) % 360.0) + 360.0) % 360.0
        val mDeg = 357.52911 + jc * (35999.05029 - 0.0001537 * jc)
        val mRad = mDeg * DEG_TO_RAD
        val l0Rad = l0Deg * DEG_TO_RAD
        val e = 0.016708634 - jc * (0.000042037 + 0.0000001267 * jc)

        val cDeg =
            sin(mRad) * (1.914602 - jc * (0.004817 + 0.000014 * jc)) +
                sin(2.0 * mRad) * (0.019993 - 0.000101 * jc) +
                sin(3.0 * mRad) * 0.000289
        val sunTrueLon = l0Deg + cDeg
        val omegaRad = (125.04 - 1934.136 * jc) * DEG_TO_RAD
        val sunAppLonRad = (sunTrueLon - 0.00569 - 0.00478 * sin(omegaRad)) * DEG_TO_RAD

        val meanObliqDeg =
            23.0 + (26.0 + (21.448 - jc * (46.815 + jc * (0.00059 - jc * 0.001813))) / 60.0) / 60.0
        val obliqCorrRad = (meanObliqDeg + 0.00256 * cos(omegaRad)) * DEG_TO_RAD
        val declRad = asin(sin(obliqCorrRad) * sin(sunAppLonRad))

        val tanHalf = tan(obliqCorrRad / 2.0)
        val y = tanHalf * tanHalf
        val eqTimeMin =
            4.0 * RAD_TO_DEG * (
                y * sin(2.0 * l0Rad) -
                    2.0 * e * sin(mRad) +
                    4.0 * e * y * sin(mRad) * cos(2.0 * l0Rad) -
                    0.5 * y * y * sin(4.0 * l0Rad) -
                    1.25 * e * e * sin(2.0 * mRad)
                )

        val latRad = location.lat.coerceIn(-89.9, 89.9) * DEG_TO_RAD
        val cosHa =
            cos(OFFICIAL_ZENITH_RAD) / (cos(latRad) * cos(declRad)) - tan(latRad) * tan(declRad)

        if (cosHa < -1.0) {
            return SunTimes(0.0, 1440.0, "00:00", "24:00", PolarState.POLAR_DAY, location)
        }
        if (cosHa > 1.0) {
            return SunTimes(720.0, 720.0, "--:--", "--:--", PolarState.POLAR_NIGHT, location)
        }

        val haDeg = acos(cosHa) * RAD_TO_DEG
        val solarNoonMin = 720.0 - 4.0 * location.lon - eqTimeMin + offsetMin
        val sunrise = solarNoonMin - 4.0 * haDeg
        val sunset = solarNoonMin + 4.0 * haDeg
        return SunTimes(
            sunriseMinutes = sunrise,
            sunsetMinutes = sunset,
            sunriseText = formatMinutesHHMM(sunrise),
            sunsetText = formatMinutesHHMM(sunset),
            polarState = PolarState.NORMAL,
            location = location,
        )
    }

    fun resolveAutoScheme(
        now: Instant = Instant.now(),
        location: GeoLocation? = null,
        utcOffsetMinutes: Int? = null,
    ): ColorScheme {
        val offsetMin = utcOffsetMinutes ?: (TimeZone.getDefault().getOffset(now.toEpochMilli()) / 60_000)
        val loc = location ?: resolveGeoForTimezone(TimeZone.getDefault().id, offsetMin)
        val sun = computeSunTimes(loc, now, offsetMin)
        if (sun.polarState == PolarState.POLAR_DAY) return ColorScheme.DAY
        if (sun.polarState == PolarState.POLAR_NIGHT) return ColorScheme.NIGHT

        val local = now.atOffset(ZoneOffset.ofTotalSeconds(offsetMin * 60))
        val localMin = local.hour * 60.0 + local.minute + local.second / 60.0
        val inDay =
            (localMin >= sun.sunriseMinutes && localMin < sun.sunsetMinutes) ||
                (sun.sunsetMinutes > 1440.0 && localMin + 1440.0 < sun.sunsetMinutes) ||
                (sun.sunriseMinutes < 0.0 && localMin - 1440.0 >= sun.sunriseMinutes)
        return if (inDay) ColorScheme.DAY else ColorScheme.NIGHT
    }

    fun resolveSchemeForMode(
        mode: SchemeMode,
        now: Instant = Instant.now(),
        location: GeoLocation? = null,
        utcOffsetMinutes: Int? = null,
    ): ColorScheme {
        return when (mode) {
            SchemeMode.AUTO -> resolveAutoScheme(now, location, utcOffsetMinutes)
            SchemeMode.DAY -> ColorScheme.DAY
            SchemeMode.NIGHT -> ColorScheme.NIGHT
        }
    }

    fun extractPaletteFromArgb(pixels: IntArray): PaletteSeed {
        val buckets = 24
        val accentWeights = DoubleArray(buckets)
        val ambientWeights = DoubleArray(buckets)
        val satSums = DoubleArray(buckets)

        for (argb in pixels) {
            val a = (argb ushr 24) and 0xFF
            if (a < 128) continue
            val r = ((argb ushr 16) and 0xFF) / 255.0
            val g = ((argb ushr 8) and 0xFF) / 255.0
            val b = (argb and 0xFF) / 255.0

            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            val l = (maxC + minC) / 2.0
            if (l < 0.08 || l > 0.94 || maxC == minC) continue

            val d = maxC - minC
            val s = if (l > 0.5) d / (2.0 - maxC - minC) else d / (maxC + minC)
            val h = when (maxC) {
                r -> ((g - b) / d + if (g < b) 6.0 else 0.0) * 60.0
                g -> ((b - r) / d + 2.0) * 60.0
                else -> ((r - g) / d + 4.0) * 60.0
            }

            val midLightWeight = 1.0 - abs(l - 0.52) * 1.4
            if (midLightWeight <= 0.0) continue

            val bucket = floor((((h % 360.0) + 360.0) % 360.0) / (360.0 / buckets)).toInt() % buckets
            if (s > 0.1) {
                ambientWeights[bucket] += (0.25 + s) * midLightWeight
            }
            if (s > 0.22) {
                val w = s.pow(1.35) * midLightWeight
                accentWeights[bucket] += w
                satSums[bucket] += s * w
            }
        }

        var bestAccent = -1
        var bestAccentW = 0.0
        var bestAmbient = -1
        var bestAmbientW = 0.0
        for (b in 0 until buckets) {
            if (accentWeights[b] > bestAccentW) {
                bestAccentW = accentWeights[b]
                bestAccent = b
            }
            if (ambientWeights[b] > bestAmbientW) {
                bestAmbientW = ambientWeights[b]
                bestAmbient = b
            }
        }

        if (bestAccent == -1 && bestAmbient == -1) return DEFAULT_SEED

        val chosenAccent = if (bestAccent != -1) bestAccent else bestAmbient
        val chosenAmbient = if (bestAmbient != -1) bestAmbient else chosenAccent
        val accentHue = (((chosenAccent + 0.5) * (360.0 / buckets)).roundToInt() % 360).toFloat()
        val ambientHue = (((chosenAmbient + 0.5) * (360.0 / buckets)).roundToInt() % 360).toFloat()
        val avgSat = if (bestAccent != -1 && bestAccentW > 0.0) {
            ((satSums[bestAccent] / bestAccentW) * 100.0).roundToInt().coerceIn(38, 82).toFloat()
        } else {
            54f
        }
        return PaletteSeed(ambientHue = ambientHue, accentHue = accentHue, accentSat = avgSat)
    }

    fun buildPalette(seed: PaletteSeed, scheme: ColorScheme): AppPalette {
        val h = seed.ambientHue
        val ah = seed.accentHue
        val sat = seed.accentSat

        if (scheme == ColorScheme.DAY) {
            val btnSat = sat.coerceIn(44f, 72f)
            return AppPalette(
                scheme = ColorScheme.DAY,
                bg = hsla(h, 24f, 95.5f, 1f),
                bgGlow1 = hsla(ah, 68f, 74f, 0.34f),
                bgGlow2 = hsla(h, 50f, 82f, 0.28f),
                surface = hsla(h, 26f, 100f, 0.78f),
                surfaceStrong = hsla(h, 24f, 100f, 0.94f),
                surfaceBorder = hsla(h, 20f, 14f, 0.09f),
                surfaceHighlight = hsla(h, 30f, 100f, 0.90f),
                ink = hsla(h, 26f, 11f, 1f),
                inkSoft = hsla(h, 14f, 42f, 1f),
                inkFaint = hsla(h, 10f, 56f, 1f),
                accent = hsla(ah, btnSat, 36f, 1f),
                accentSoft = hsla(ah, btnSat, 42f, 0.13f),
                accentFg = 0xFFFFFFFF.toInt(),
                glassAccentTop = hsla(ah, min(80f, btnSat + 8f), 45f, 0.88f),
                glassAccentMid = hsla(ah, btnSat, 36f, 0.92f),
                glassAccentBot = hsla(ah, min(78f, btnSat + 4f), 27f, 0.96f),
                glassAccentRim = hsla(ah, 75f, 86f, 0.60f),
                glassClearTop = hsla(h, 40f, 100f, 0.84f),
                glassClearBot = hsla(h, 26f, 97f, 0.62f),
                glassRim = 0xE6FFFFFF.toInt(),
                glassRimOuter = hsla(h, 22f, 14f, 0.12f),
                glassSpecular = 0x80FFFFFF.toInt(),
                glassCaustic = hsla(ah, 58f, 78f, 0.34f),
                segTrack = hsla(h, 22f, 14f, 0.07f),
                segThumbTop = hsla(h, 30f, 100f, 0.98f),
                segThumbBot = hsla(h, 26f, 97f, 0.90f),
                warnBg = 0xE8FDF5E6.toInt(),
                warnInk = 0xFF6A430B.toInt(),
            )
        }

        val nightSat = (sat + 6f).coerceIn(52f, 82f)
        return AppPalette(
            scheme = ColorScheme.NIGHT,
            bg = hsla(h, 26f, 7.5f, 1f),
            bgGlow1 = hsla(ah, 72f, 52f, 0.26f),
            bgGlow2 = hsla(h, 56f, 34f, 0.20f),
            surface = hsla(h, 22f, 15f, 0.80f),
            surfaceStrong = hsla(h, 22f, 14f, 0.95f),
            surfaceBorder = hsla(h, 35f, 88f, 0.13f),
            surfaceHighlight = hsla(h, 40f, 92f, 0.18f),
            ink = hsla(h, 18f, 94f, 1f),
            inkSoft = hsla(h, 12f, 64f, 1f),
            inkFaint = hsla(h, 10f, 48f, 1f),
            accent = hsla(ah, nightSat, 62f, 1f),
            accentSoft = hsla(ah, nightSat, 60f, 0.19f),
            accentFg = hsla(ah, 36f, 8f, 1f),
            glassAccentTop = hsla(ah, min(88f, nightSat + 6f), 69f, 0.90f),
            glassAccentMid = hsla(ah, nightSat, 59f, 0.93f),
            glassAccentBot = hsla(ah, min(86f, nightSat + 2f), 48f, 0.96f),
            glassAccentRim = hsla(ah, 90f, 90f, 0.62f),
            glassClearTop = hsla(h, 28f, 32f, 0.62f),
            glassClearBot = hsla(h, 24f, 17f, 0.48f),
            glassRim = 0x55FFFFFF,
            glassRimOuter = hsla(h, 34f, 86f, 0.17f),
            glassSpecular = 0x45FFFFFF,
            glassCaustic = hsla(ah, 76f, 68f, 0.24f),
            segTrack = hsla(h, 26f, 12f, 0.72f),
            segThumbTop = hsla(h, 26f, 34f, 0.90f),
            segThumbBot = hsla(h, 24f, 24f, 0.84f),
            warnBg = 0xCC3A2810.toInt(),
            warnInk = 0xFFF7D59C.toInt(),
        )
    }

    /** Pure-Kotlin HSL(0..360, 0..100, 0..100, alpha 0..1) -> ARGB Int (JVM unit-testable). */
    fun hsla(hDeg: Float, sPct: Float, lPct: Float, alpha: Float): Int {
        val h = ((hDeg % 360f) + 360f) % 360f
        val s = (sPct / 100f).coerceIn(0f, 1f)
        val l = (lPct / 100f).coerceIn(0f, 1f)
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs(((h / 60f) % 2f) - 1f))
        val m = l - c / 2f
        val (rf, gf, bf) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        val r = ((rf + m) * 255f).roundToInt().coerceIn(0, 255)
        val g = ((gf + m) * 255f).roundToInt().coerceIn(0, 255)
        val b = ((bf + m) * 255f).roundToInt().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }
}
