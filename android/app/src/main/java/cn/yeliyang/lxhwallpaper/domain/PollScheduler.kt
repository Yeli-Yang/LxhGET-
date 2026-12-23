package cn.yeliyang.lxhwallpaper.domain

import cn.yeliyang.lxhwallpaper.data.NextExpected
import cn.yeliyang.lxhwallpaper.data.PollPolicy
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

object PollScheduler {

    /**
     * Cap WorkManager automatic retries before handing back to explicit delayed re-arm
     * so prolonged offline periods or unexpected errors never terminate the sync chain.
     */
    const val MAX_TRANSIENT_RETRIES = 3
    const val FALLBACK_REARM_DELAY_MINUTES = 120L
    const val WATCHDOG_PERIOD_HOURS = 24L
    const val WATCHDOG_FLEX_HOURS = 2L

    fun shouldRetryTransientFailure(runAttemptCount: Int): Boolean =
        runAttemptCount < MAX_TRANSIENT_RETRIES

    /**
     * Computes delay in minutes until next background check strictly from server-driven manifest poll rules.
     * The app carries zero hardcoded solar-term tables.
     */
    fun computeNextDelayMinutes(
        now: Instant,
        nextExpected: NextExpected?,
        latestIssueDate: String?,
        poll: PollPolicy,
        jitterFraction: Double,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Long {
        val minDelay = max(15L, poll.minIntervalMin.toLong())
        val jitterFrac = jitterFraction.coerceIn(0.0, 1.0)
        val jitterMin = (poll.jitterMin.coerceAtLeast(0) * jitterFrac).roundToLong()
        val idleDelay = max(minDelay, poll.idleIntervalHours.toLong() * 60L + jitterMin)

        if (nextExpected == null) {
            return idleDelay
        }

        val windowStart = runCatching { Instant.parse(nextExpected.windowStart) }.getOrNull()
        val windowEnd = runCatching { Instant.parse(nextExpected.windowEnd) }.getOrNull()
        if (windowStart == null || windowEnd == null) {
            return idleDelay
        }

        val alreadyFetched = latestIssueDate != null && latestIssueDate >= nextExpected.date

        // Case 1: Currently inside active release window and the expected date hasn't arrived yet
        if (!alreadyFetched && !now.isBefore(windowStart) && !now.isAfter(windowEnd)) {
            val baseInterval = max(minDelay, poll.windowIntervalMin.toLong())
            val candidateInstant = now.plus(Duration.ofMinutes(baseInterval + jitterMin))
            val adjusted = adjustForQuietHours(
                candidate = candidateInstant,
                quietStartHour = poll.quietStartHour,
                quietEndHour = poll.quietEndHour,
                jitterMin = jitterMin,
                zoneId = zoneId,
            )
            val delay = Duration.between(now, adjusted).toMinutes()
            return max(minDelay, delay)
        }

        // Case 2: Before window start -> wake up at min(idle, windowStart + jitter)
        if (!alreadyFetched && now.isBefore(windowStart)) {
            val untilWindow = Duration.between(now, windowStart).toMinutes() + jitterMin
            return max(minDelay, min(idleDelay, untilWindow))
        }

        // Case 3: Window already passed or issue already fetched -> idle cadence
        return idleDelay
    }

    private fun adjustForQuietHours(
        candidate: Instant,
        quietStartHour: Int,
        quietEndHour: Int,
        jitterMin: Long,
        zoneId: ZoneId,
    ): Instant {
        if (quietStartHour == quietEndHour) return candidate
        val zdt = ZonedDateTime.ofInstant(candidate, zoneId)
        val hour = zdt.hour

        val inQuiet = if (quietStartHour > quietEndHour) {
            // Wraps midnight, e.g., [23, 8] -> 23:00..23:59 or 00:00..07:59
            hour >= quietStartHour || hour < quietEndHour
        } else {
            hour in quietStartHour until quietEndHour
        }

        if (!inQuiet) return candidate

        var wake = zdt.withHour(quietEndHour).withMinute(0).withSecond(0).withNano(0)
        if (quietStartHour > quietEndHour && hour >= quietStartHour) {
            wake = wake.plusDays(1)
        }
        return wake.plusMinutes(jitterMin).toInstant()
    }
}
