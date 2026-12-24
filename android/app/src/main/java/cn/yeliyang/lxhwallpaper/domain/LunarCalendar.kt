package cn.yeliyang.lxhwallpaper.domain

import android.icu.util.ChineseCalendar
import android.icu.util.TimeZone as IcuTimeZone

/**
 * Formats today's date in Beijing time (Asia/Shanghai) into traditional Chinese lunar calendar
 * notation (e.g. "丙午年冬月十六", "乙巳年闰六月初一") using Android's built-in ICU ChineseCalendar.
 */
object LunarCalendar {

    private val STEMS = arrayOf("甲", "乙", "丙", "丁", "戊", "己", "庚", "辛", "壬", "癸")
    private val BRANCHES = arrayOf("子", "丑", "寅", "卯", "辰", "巳", "午", "未", "申", "酉", "戌", "亥")
    private val MONTHS = arrayOf("正月", "二月", "三月", "四月", "五月", "六月", "七月", "八月", "九月", "十月", "冬月", "腊月")
    private val DAY_DIGITS = arrayOf("十", "一", "二", "三", "四", "五", "六", "七", "八", "九")

    fun formatTodayLunarCst(nowMs: Long = System.currentTimeMillis()): String {
        return runCatching {
            val cal = ChineseCalendar(IcuTimeZone.getTimeZone("Asia/Shanghai"))
            cal.timeInMillis = nowMs
            val yearInCycle = cal.get(ChineseCalendar.YEAR) // 1..60 in sexagenary cycle
            val monthIndex = cal.get(ChineseCalendar.MONTH) // 0..11
            val isLeap = cal.get(ChineseCalendar.IS_LEAP_MONTH) == 1
            val dayOfMonth = cal.get(ChineseCalendar.DAY_OF_MONTH) // 1..30
            formatLunarParts(yearInCycle, monthIndex, isLeap, dayOfMonth)
        }.getOrDefault("")
    }

    fun formatLunarParts(
        yearInCycle: Int,
        monthIndex: Int,
        isLeap: Boolean,
        dayOfMonth: Int,
    ): String {
        val cycleIdx = (((yearInCycle - 1) % 60) + 60) % 60
        val yearZh = "${STEMS[cycleIdx % 10]}${BRANCHES[cycleIdx % 12]}年"
        val monthBase = MONTHS[monthIndex.coerceIn(0, 11)]
        val monthZh = if (isLeap) "闰$monthBase" else monthBase
        val dayZh = when {
            dayOfMonth == 10 -> "初十"
            dayOfMonth == 20 -> "二十"
            dayOfMonth == 30 -> "三十"
            dayOfMonth in 1..9 -> "初${DAY_DIGITS[dayOfMonth]}"
            dayOfMonth in 11..19 -> "十${DAY_DIGITS[dayOfMonth - 10]}"
            dayOfMonth in 21..29 -> "廿${DAY_DIGITS[dayOfMonth - 20]}"
            else -> dayOfMonth.toString()
        }
        return "$yearZh$monthZh$dayZh"
    }
}
