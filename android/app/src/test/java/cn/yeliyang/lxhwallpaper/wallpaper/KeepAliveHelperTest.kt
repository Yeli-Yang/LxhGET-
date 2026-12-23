package cn.yeliyang.lxhwallpaper.wallpaper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeepAliveHelperTest {

    @Test
    fun detectsChineseOemsAndHyperOsLockCarouselTip() {
        val xiaomi = KeepAliveHelper.profileFor("Xiaomi", "Redmi")
        assertTrue(xiaomi.requiresOemAutostartStep)
        assertTrue(xiaomi.showLockCarouselTip)
        assertTrue(xiaomi.guidanceText.contains("无限制"))

        val huawei = KeepAliveHelper.profileFor("HUAWEI", "HUAWEI")
        assertTrue(huawei.requiresOemAutostartStep)
        assertFalse(huawei.showLockCarouselTip)

        val oppo = KeepAliveHelper.profileFor("OnePlus", "OnePlus")
        assertTrue(oppo.requiresOemAutostartStep)

        val vivo = KeepAliveHelper.profileFor("vivo", "iQOO")
        assertTrue(vivo.requiresOemAutostartStep)
    }

    @Test
    fun nativePixelDoesNotRequireOemAutostartStep() {
        val pixel = KeepAliveHelper.profileFor("Google", "google")
        assertFalse(pixel.requiresOemAutostartStep)
        assertFalse(pixel.showLockCarouselTip)
    }

    @Test
    fun checklistSummaryCountsRemainingItemsAccurately() {
        val summary = KeepAliveHelper.summarizeChecklist(
            notificationsGranted = true,
            batteryOptimizationIgnored = false,
            requiresOemAutostart = true,
            oemAutostartVisited = false,
        )
        assertEquals(2, summary.missingCount)
        assertFalse(summary.allReady)

        val ready = KeepAliveHelper.summarizeChecklist(
            notificationsGranted = true,
            batteryOptimizationIgnored = true,
            requiresOemAutostart = false,
            oemAutostartVisited = false,
            hibernationExempt = true,
        )
        assertEquals(0, ready.missingCount)
        assertTrue(ready.allReady)

        val hibernating = KeepAliveHelper.summarizeChecklist(
            notificationsGranted = true,
            batteryOptimizationIgnored = true,
            requiresOemAutostart = false,
            oemAutostartVisited = false,
            hibernationExempt = false,
        )
        assertEquals(1, hibernating.missingCount)
        assertFalse(hibernating.allReady)
    }

    @Test
    fun appHibernationCheckOnlyAppliesOnAndroid11AndAbove() {
        assertFalse(KeepAliveHelper.supportsAppHibernationCheck(26))
        assertFalse(KeepAliveHelper.supportsAppHibernationCheck(29))
        assertTrue(KeepAliveHelper.supportsAppHibernationCheck(30))
        assertTrue(KeepAliveHelper.supportsAppHibernationCheck(35))
    }

    @Test
    fun autostartCandidatesPrioritizeDetectedVendor() {
        val miList = KeepAliveHelper.autostartComponentsFor("Xiaomi", "Redmi")
        assertTrue(miList.isNotEmpty())
        assertEquals("com.miui.securitycenter", miList.first().first)

        val hwList = KeepAliveHelper.autostartComponentsFor("HUAWEI", "HONOR")
        assertTrue(hwList.isNotEmpty())
        assertEquals("com.huawei.systemmanager", hwList.first().first)
    }
}
