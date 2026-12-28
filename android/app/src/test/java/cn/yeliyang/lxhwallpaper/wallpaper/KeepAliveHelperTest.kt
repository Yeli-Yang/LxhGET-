package cn.yeliyang.lxhwallpaper.wallpaper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeepAliveHelperTest {

    @Test
    fun detectsChineseOemsAndNeutralizesCopyWhenNotSolarTerms() {
        val xiaomi = KeepAliveHelper.profileFor("Xiaomi", "Redmi")
        assertTrue(xiaomi.requiresOemAutostartStep)
        assertTrue(xiaomi.guidanceText.contains("无限制"))

        val honor = KeepAliveHelper.profileFor("HONOR", "HONOR")
        assertTrue(honor.requiresOemAutostartStep)
        assertTrue(honor.vendorLabel.contains("荣耀"))

        val huawei = KeepAliveHelper.profileFor("HUAWEI", "HUAWEI")
        assertTrue(huawei.requiresOemAutostartStep)

        val oppoNeutral = KeepAliveHelper.profileFor("OnePlus", "OnePlus", isSolarTerms = false)
        assertTrue(oppoNeutral.requiresOemAutostartStep)
        assertFalse(oppoNeutral.guidanceText.contains("节气"))

        val vivo = KeepAliveHelper.profileFor("vivo", "iQOO")
        assertTrue(vivo.requiresOemAutostartStep)
    }

    @Test
    fun nativePixelDoesNotRequireOemAutostartStep() {
        val pixel = KeepAliveHelper.profileFor("Google", "google")
        assertFalse(pixel.requiresOemAutostartStep)
    }

    @Test
    fun appHibernationCheckOnlyAppliesOnAndroid11AndAbove() {
        assertFalse(KeepAliveHelper.supportsAppHibernationCheck(26))
        assertFalse(KeepAliveHelper.supportsAppHibernationCheck(29))
        assertTrue(KeepAliveHelper.supportsAppHibernationCheck(30))
        assertTrue(KeepAliveHelper.supportsAppHibernationCheck(35))
    }

    @Test
    fun chineseOemRomsHideUnsupportedNativeHibernationStep() {
        val xiaomi = KeepAliveHelper.profileFor("Xiaomi", "Redmi")
        val honor = KeepAliveHelper.profileFor("HONOR", "HONOR")
        val huawei = KeepAliveHelper.profileFor("HUAWEI", "HUAWEI")
        val oppo = KeepAliveHelper.profileFor("OnePlus", "OnePlus")
        val vivo = KeepAliveHelper.profileFor("vivo", "iQOO")
        val pixel = KeepAliveHelper.profileFor("Google", "google")

        assertFalse(KeepAliveHelper.shouldShowHibernationStep(34, xiaomi))
        assertFalse(KeepAliveHelper.shouldShowHibernationStep(34, honor))
        assertFalse(KeepAliveHelper.shouldShowHibernationStep(34, huawei))
        assertFalse(KeepAliveHelper.shouldShowHibernationStep(34, oppo))
        assertFalse(KeepAliveHelper.shouldShowHibernationStep(34, vivo))
        assertTrue(KeepAliveHelper.shouldShowHibernationStep(34, pixel))
        assertFalse(KeepAliveHelper.shouldShowHibernationStep(29, pixel))
    }

    @Test
    fun autostartCandidatesPrioritizeHonorMagicOsAndOtherVendors() {
        val miList = KeepAliveHelper.autostartComponentsFor("Xiaomi", "Redmi")
        assertTrue(miList.isNotEmpty())
        assertEquals("com.miui.securitycenter", miList.first().first)

        val honorList = KeepAliveHelper.autostartComponentsFor("HONOR", "HONOR")
        assertTrue(honorList.isNotEmpty())
        assertEquals("com.hihonor.systemmanager", honorList.first().first)
        assertTrue(honorList.any { it.first == "com.huawei.systemmanager" })

        val hwList = KeepAliveHelper.autostartComponentsFor("HUAWEI", "HUAWEI")
        assertTrue(hwList.isNotEmpty())
        assertEquals("com.huawei.systemmanager", hwList.first().first)
    }
}
