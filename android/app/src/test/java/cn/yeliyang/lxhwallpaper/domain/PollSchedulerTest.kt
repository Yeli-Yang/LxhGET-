package cn.yeliyang.lxhwallpaper.domain

import cn.yeliyang.lxhwallpaper.data.NextExpected
import cn.yeliyang.lxhwallpaper.data.PollPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class PollSchedulerTest {

    private val cst = ZoneId.of("Asia/Shanghai")
    private val defaultPoll = PollPolicy(
        windowIntervalMin = 45,
        idleIntervalHours = 24,
        jitterMin = 15,
        quietStartHour = 23,
        quietEndHour = 8,
        minIntervalMin = 30,
    )

    @Test
    fun insideWindowBeforeReleaseSchedulesWindowIntervalPlusJitter() {
        val next = NextExpected(
            date = "2027-01-05",
            windowStart = "2027-01-04T00:00:00Z", // 2027-01-04 08:00 CST
            windowEnd = "2027-01-07T15:00:00Z",   // 2027-01-07 23:00 CST
            label = "小寒",
        )
        val now = Instant.parse("2027-01-05T02:00:00Z") // 10:00 CST
        val delayMin = PollScheduler.computeNextDelayMinutes(
            now = now,
            nextExpected = next,
            latestIssueDate = "2026-12-22",
            poll = defaultPoll,
            jitterFraction = 0.5, // +7.5 -> 7 or 8 min
            zoneId = cst,
        )
        assertTrue("Expected 52..53 min, got $delayMin", delayMin in 52L..53L)
    }

    @Test
    fun insideWindowDuringQuietHoursDefersUntilQuietEnd() {
        val next = NextExpected(
            date = "2027-01-05",
            windowStart = "2027-01-04T00:00:00Z",
            windowEnd = "2027-01-07T15:00:00Z",
            label = "小寒",
        )
        // 2027-01-05 23:30 CST = 15:30 UTC -> quiet hours [23, 8] -> next morning 08:00 CST (+8h30m = 510m)
        val now = Instant.parse("2027-01-05T15:30:00Z")
        val delayMin = PollScheduler.computeNextDelayMinutes(
            now = now,
            nextExpected = next,
            latestIssueDate = "2026-12-22",
            poll = defaultPoll,
            jitterFraction = 0.0,
            zoneId = cst,
        )
        assertEquals(510L, delayMin)
    }

    @Test
    fun insideWindowAlreadyPublishedDropsBackToIdle() {
        val next = NextExpected(
            date = "2027-01-05",
            windowStart = "2027-01-04T00:00:00Z",
            windowEnd = "2027-01-07T15:00:00Z",
            label = "小寒",
        )
        val now = Instant.parse("2027-01-05T04:00:00Z")
        val delayMin = PollScheduler.computeNextDelayMinutes(
            now = now,
            nextExpected = next,
            latestIssueDate = "2027-01-05", // already fetched!
            poll = defaultPoll,
            jitterFraction = 0.0,
            zoneId = cst,
        )
        assertEquals(24L * 60L, delayMin)
    }

    @Test
    fun beforeWindowClampsToWindowStartWhenCloserThanIdle() {
        val next = NextExpected(
            date = "2027-01-05",
            windowStart = "2027-01-04T00:00:00Z",
            windowEnd = "2027-01-07T15:00:00Z",
            label = "小寒",
        )
        // 6 hours before window_start
        val now = Instant.parse("2027-01-03T18:00:00Z")
        val delayMin = PollScheduler.computeNextDelayMinutes(
            now = now,
            nextExpected = next,
            latestIssueDate = "2026-12-22",
            poll = defaultPoll,
            jitterFraction = 0.0,
            zoneId = cst,
        )
        assertEquals(360L, delayMin)
    }

    @Test
    fun nullOrExpiredNextExpectedFallsBackToIdleAndRespectsMinInterval() {
        val now = Instant.parse("2027-01-10T02:00:00Z")
        val expired = NextExpected(
            date = "2027-01-05",
            windowStart = "2027-01-04T00:00:00Z",
            windowEnd = "2027-01-07T15:00:00Z",
        )
        assertEquals(
            24L * 60L,
            PollScheduler.computeNextDelayMinutes(now, null, null, defaultPoll, 0.0, cst),
        )
        assertEquals(
            24L * 60L,
            PollScheduler.computeNextDelayMinutes(now, expired, "2026-12-22", defaultPoll, 0.0, cst),
        )

        val aggressivePoll = defaultPoll.copy(windowIntervalMin = 15, minIntervalMin = 30)
        val active = NextExpected("2027-01-10", "2027-01-09T00:00:00Z", "2027-01-12T15:00:00Z")
        val clamped = PollScheduler.computeNextDelayMinutes(now, active, "2026-12-22", aggressivePoll, 0.0, cst)
        assertEquals(30L, clamped)
    }

    @Test
    fun transientRetryBudgetCapsRetriesSoChainRearmsInsteadOfDying() {
        assertTrue(PollScheduler.shouldRetryTransientFailure(0))
        assertTrue(PollScheduler.shouldRetryTransientFailure(1))
        assertTrue(PollScheduler.shouldRetryTransientFailure(2))
        assertEquals(false, PollScheduler.shouldRetryTransientFailure(PollScheduler.MAX_TRANSIENT_RETRIES))
        assertEquals(false, PollScheduler.shouldRetryTransientFailure(PollScheduler.MAX_TRANSIENT_RETRIES + 2))
        assertEquals(24L, PollScheduler.WATCHDOG_PERIOD_HOURS)
    }
}
