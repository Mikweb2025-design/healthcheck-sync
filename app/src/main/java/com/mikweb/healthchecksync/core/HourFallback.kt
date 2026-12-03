package com.mikweb.healthchecksync.core

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class RawAmount(val start: Instant, val end: Instant, val origin: String, val value: Double)

/**
 * Fallback when Health Connect's own aggregation returns nothing although records exist (this happens when the
 * writing app is not in Health Connect's priority list, e.g. on a fresh emulator). Records are cut at hour
 * boundaries proportionally and summed per hour and per source app; per hour only the source with the largest sum
 * counts, so two apps recording the same walk are not added up. Normally the aggregate path is used instead.
 */
object HourFallback {
    fun buckets(items: List<RawAmount>, zone: ZoneId): List<HourBucket> {
        val perOrigin = HashMap<Pair<Instant, String>, Double>()
        for (it in items) {
            if (it.value <= 0.0) continue
            val total = Duration.between(it.start, it.end).toMillis().coerceAtLeast(1L).toDouble()
            var cur = it.start
            do {
                val hourStart = cur.atZone(zone).truncatedTo(ChronoUnit.HOURS).toInstant()
                val hourEnd = hourStart.plus(1, ChronoUnit.HOURS)
                val segEnd = if (it.end.isBefore(hourEnd)) it.end else hourEnd
                val part = if (it.end == it.start) 1.0 else Duration.between(cur, segEnd).toMillis() / total
                perOrigin.merge(hourStart to it.origin, it.value * part, Double::plus)
                cur = hourEnd
            } while (cur.isBefore(it.end))
        }
        return perOrigin.entries.groupBy({ it.key.first }, { it.value })
            .map { (hour, sums) -> HourBucket(hour, zone.rules.getOffset(hour), sums.max()) }
            .sortedBy { it.start }
    }
}
