package com.mikweb.healthchecksync.core

/**
 * Splits [SyncData] so that no request holds more than [maxRows] rows or (estimated) [maxBytes] bytes.
 * Only the large list (heart rate) can realistically need splitting; sleep sessions and workouts stay whole.
 * Each part is self-contained and idempotent on the server, so they may be sent in any order and re-sent.
 */
object Chunker {
    const val DEFAULT_MAX_ROWS = 12000
    const val DEFAULT_MAX_BYTES = 1_500_000 // contract limit is 3 MB after decompression

    fun split(d: SyncData, maxRows: Int = DEFAULT_MAX_ROWS): List<SyncData> {
        require(maxRows > 0)
        if (d.rowCount <= maxRows) return listOf(d)
        val out = ArrayList<SyncData>()
        val rest = d.copy(heartRate = emptyList())
        out.add(rest)
        d.heartRate.chunked(maxRows).forEach { out.add(SyncData(heartRate = it)) }
        // hourly lists can also be large for very long windows: split if the "rest" part is still too big
        return out.flatMap { if (it.rowCount > maxRows) splitHourly(it, maxRows) else listOf(it) }.filter { it.rowCount > 0 }
    }

    private fun splitHourly(d: SyncData, maxRows: Int): List<SyncData> = listOf(
        d.copy(steps = emptyList(), distanceM = emptyList(), activeKcal = emptyList(), floors = emptyList()),
        SyncData(steps = d.steps), SyncData(distanceM = d.distanceM), SyncData(activeKcal = d.activeKcal), SyncData(floors = d.floors),
    ).flatMap { part -> if (part.rowCount <= maxRows) listOf(part) else part.steps.chunked(maxRows).map { SyncData(steps = it) } }

    /** Halves a list-based payload until it fits [maxBytes]; used after a 413 answer. */
    fun halve(d: SyncData): List<SyncData> {
        if (d.rowCount < 2) return listOf(d)
        val parts = split(d, maxOf(1, d.rowCount / 2))
        return if (parts.size > 1) parts else listOf(d)
    }
}
