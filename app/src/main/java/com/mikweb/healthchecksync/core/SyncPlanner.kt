package com.mikweb.healthchecksync.core

import java.time.Duration
import java.time.Instant
import java.time.ZoneId

data class Window(val since: Instant, val until: Instant)

/**
 * Decides which time windows to read and send.
 *
 * - First run (no cursor): backfill [backfillDays] back, from local midnight.
 * - Later runs: from the last successful `until` minus 2 h, but never later than the start of yesterday
 *   (contract: re-send at least the current and the previous local day).
 * - The server only accepts data up to 45 days old, so the start is clamped to [MAX_SERVER_DAYS].
 * - Windows are at most 7 days long, oldest first; the cursor advances only after a window was accepted.
 */
object SyncPlanner {
    const val MAX_SERVER_DAYS = 44
    const val MAX_BACKFILL_DAYS = 45
    val OVERLAP: Duration = Duration.ofHours(2)
    const val WINDOW_DAYS = 7L

    fun plan(now: Instant, lastUntil: Instant?, backfillDays: Int, zone: ZoneId): List<Window> {
        val today = now.atZone(zone).toLocalDate()
        val floor = today.minusDays(MAX_SERVER_DAYS.toLong()).atStartOfDay(zone).toInstant()
        var since = if (lastUntil == null) {
            today.minusDays(backfillDays.coerceIn(1, MAX_BACKFILL_DAYS).toLong()).atStartOfDay(zone).toInstant()
        } else {
            val overlapped = lastUntil.minus(OVERLAP)
            val yesterday = today.minusDays(1).atStartOfDay(zone).toInstant()
            if (overlapped.isBefore(yesterday)) overlapped else yesterday
        }
        if (since.isBefore(floor)) since = floor
        if (!since.isBefore(now)) return emptyList()

        val windows = ArrayList<Window>()
        var cur = since
        while (cur.isBefore(now)) {
            val nextMidnight = cur.atZone(zone).toLocalDate().plusDays(WINDOW_DAYS).atStartOfDay(zone).toInstant()
            val end = if (nextMidnight.isBefore(now)) nextMidnight else now
            windows.add(Window(cur, end))
            cur = end
        }
        return windows
    }
}
