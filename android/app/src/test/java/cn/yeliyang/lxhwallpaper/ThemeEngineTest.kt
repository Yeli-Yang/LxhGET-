package cn.yeliyang.lxhwallpaper

import cn.yeliyang.lxhwallpaper.domain.ColorScheme
import cn.yeliyang.lxhwallpaper.domain.GeoLocation
import cn.yeliyang.lxhwallpaper.domain.PaletteSeed
import cn.yeliyang.lxhwallpaper.domain.SchemeMode
import cn.yeliyang.lxhwallpaper.domain.ThemeEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ThemeEngineTest {

    @Test
    fun `computes accurate Beijing and Tokyo and Sydney local sunrise sunset`() {
        val beijing = ThemeEngine.resolveGeoForTimezone("Asia/Shanghai", 480)
        val bjWinter = ThemeEngine.computeSunTimes(beijing, Instant.parse("2026-12-22T04:00:00Z"), 480)
        assertTrue(bjWinter.sunriseMinutes in 450.0..460.0)
        assertTrue(bjWinter.sunsetMinutes in 1008.0..1018.0)

        val tokyo = ThemeEngine.resolveGeoForTimezone("Asia/Tokyo", 540)
        val tyWinter = ThemeEngine.computeSunTimes(tokyo, Instant.parse("2026-12-24T03:00:00Z"), 540)
        assertTrue(tyWinter.sunriseMinutes in 403.0..413.0)
        assertTrue(tyWinter.sunsetMinutes in 988.0..998.0)

        val sydney = ThemeEngine.resolveGeoForTimezone("Australia/Sydney", 660)
        val sySummer = ThemeEngine.computeSunTimes(sydney, Instant.parse("2026-12-24T01:00:00Z"), 660)
        assertTrue(sySummer.sunriseMinutes in 335.0..347.0)
        assertTrue(sySummer.sunsetMinutes in 1201.0..1213.0)
    }

    @Test
    fun `resolves auto day night and polar extremes accurately`() {
        val beijing = ThemeEngine.BEIJING_LOCATION
        assertEquals(
            ColorScheme.NIGHT,
            ThemeEngine.resolveAutoScheme(Instant.parse("2026-12-23T23:00:00Z"), beijing, 480),
        ) // 07:00 CST before 07:35 sunrise
        assertEquals(
            ColorScheme.DAY,
            ThemeEngine.resolveAutoScheme(Instant.parse("2026-12-23T23:50:00Z"), beijing, 480),
        ) // 07:50 CST after sunrise
        assertEquals(
            ColorScheme.NIGHT,
            ThemeEngine.resolveAutoScheme(Instant.parse("2026-12-24T09:15:00Z"), beijing, 480),
        ) // 17:15 CST after 16:54 sunset

        val arctic = GeoLocation(78.22, 15.63, "北极", isFallback = false)
        assertEquals(
            ColorScheme.DAY,
            ThemeEngine.resolveAutoScheme(Instant.parse("2026-06-21T00:00:00Z"), arctic, 120),
        )
        assertEquals(
            ColorScheme.NIGHT,
            ThemeEngine.resolveAutoScheme(Instant.parse("2026-12-22T11:00:00Z"), arctic, 60),
        )

        val winterNight = Instant.parse("2026-12-24T10:00:00Z")
        assertEquals(ColorScheme.NIGHT, ThemeEngine.resolveSchemeForMode(SchemeMode.AUTO, winterNight, beijing, 480))
        assertEquals(ColorScheme.DAY, ThemeEngine.resolveSchemeForMode(SchemeMode.DAY, winterNight, beijing, 480))
        assertEquals(ColorScheme.NIGHT, ThemeEngine.resolveSchemeForMode(SchemeMode.NIGHT, winterNight, beijing, 480))
    }

    @Test
    fun `extracts dominant artwork hue ignoring white margins and builds readable day night palettes`() {
        val pixels = IntArray(120) { idx ->
            if (idx < 80) {
                (0xFF shl 24) or (250 shl 16) or (250 shl 8) or 250 // neutral white
            } else {
                (0xFF shl 24) or (24 shl 16) or (168 shl 8) or 108 // emerald green ~155 deg
            }
        }
        val seed = ThemeEngine.extractPaletteFromArgb(pixels)
        assertTrue("Expected emerald hue, got ${seed.accentHue}", seed.accentHue in 140f..170f)
        assertTrue(seed.accentSat > 40f)

        val day = ThemeEngine.buildPalette(PaletteSeed(156f, 156f, 62f), ColorScheme.DAY)
        val night = ThemeEngine.buildPalette(PaletteSeed(156f, 156f, 62f), ColorScheme.NIGHT)

        // Day background is luminous light, night background is deep dark
        val dayLuma = ((day.bg shr 16) and 0xFF) + ((day.bg shr 8) and 0xFF) + (day.bg and 0xFF)
        val nightLuma = ((night.bg shr 16) and 0xFF) + ((night.bg shr 8) and 0xFF) + (night.bg and 0xFF)
        assertTrue("Day bg should be bright", dayLuma > 660)
        assertTrue("Night bg should be dark", nightLuma < 120)

        // True translucent Liquid Glass alpha (< 60% opaque), never flat solid paint
        val dayClearAlpha = (day.glassClearTop ushr 24) and 0xFF
        val nightClearAlpha = (night.glassClearTop ushr 24) and 0xFF
        val dayAccentAlpha = (day.glassAccentMid ushr 24) and 0xFF
        val nightAccentAlpha = (night.glassAccentMid ushr 24) and 0xFF
        assertTrue("Day clear glass must stay translucent", dayClearAlpha < 80)
        assertTrue("Night clear glass must stay translucent", nightClearAlpha < 80)
        assertTrue("Day accent glass must stay translucent", dayAccentAlpha in 80..150)
        assertTrue("Night accent glass must stay translucent", nightAccentAlpha in 70..145)
    }
}
