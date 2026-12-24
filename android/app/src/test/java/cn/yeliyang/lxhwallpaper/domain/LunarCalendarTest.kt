package cn.yeliyang.lxhwallpaper.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class LunarCalendarTest {

    @Test
    fun `formats sexagenary year, traditional month names, leap months, and lunar days`() {
        // 2026 is 丙午年 (cycle year 43: stem idx 2 = 丙, branch idx 6 = 午), 冬月十六
        assertEquals("丙午年冬月十六", LunarCalendar.formatLunarParts(yearInCycle = 43, monthIndex = 10, isLeap = false, dayOfMonth = 16))
        // 正月初一
        assertEquals("丙午年正月初一", LunarCalendar.formatLunarParts(yearInCycle = 43, monthIndex = 0, isLeap = false, dayOfMonth = 1))
        // 腊月三十
        assertEquals("丙午年腊月三十", LunarCalendar.formatLunarParts(yearInCycle = 43, monthIndex = 11, isLeap = false, dayOfMonth = 30))
        // 2025 乙巳年 (cycle year 42) 闰六月初一
        assertEquals("乙巳年闰六月初一", LunarCalendar.formatLunarParts(yearInCycle = 42, monthIndex = 5, isLeap = true, dayOfMonth = 1))
        // 初十 / 二十 / 廿一
        assertEquals("丙午年正月初十", LunarCalendar.formatLunarParts(yearInCycle = 43, monthIndex = 0, isLeap = false, dayOfMonth = 10))
        assertEquals("丙午年正月二十", LunarCalendar.formatLunarParts(yearInCycle = 43, monthIndex = 0, isLeap = false, dayOfMonth = 20))
        assertEquals("丙午年正月廿一", LunarCalendar.formatLunarParts(yearInCycle = 43, monthIndex = 0, isLeap = false, dayOfMonth = 21))
    }
}
