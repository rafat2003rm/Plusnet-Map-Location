package com.oneclick.locationfinder.core.common

/**
 * Pure 7-day capture bucketing for the Home activity chart (v3.2.4).
 * Local calendar days (device timezone via [Format.startOfDay]):
 * index 0 is six days ago, index 6 is today. JVM-unit-tested; allocation
 * is a single fixed 7-slot list per call, never per-frame.
 */
object WeeklyActivity {

    const val DAYS = 7

    /** Start-of-day millis for each of the last [DAYS] days, oldest first. */
    fun dayStarts(nowMillis: Long): List<Long> {
        val todayStart = Format.startOfDay(nowMillis)
        return List(DAYS) { index -> todayStart - (DAYS - 1 - index) * 86_400_000L }
    }

    /**
     * Count of records created on each of the last [DAYS] days.
     * Records older than the window or in the future are ignored.
     */
    fun counts(createdAtMillis: Iterable<Long>, nowMillis: Long): List<Int> {
        val starts = dayStarts(nowMillis)
        val windowStart = starts.first()
        val windowEnd = starts.last() + 86_400_000L - 1L
        val result = IntArray(DAYS)
        for (createdAt in createdAtMillis) {
            if (createdAt < windowStart || createdAt > windowEnd) continue
            // Calendar days can be 23/25h across DST; locate by start-of-day
            // bucket rather than pure arithmetic so each record lands once.
            val dayStart = Format.startOfDay(createdAt)
            val index = starts.indexOf(dayStart)
            if (index >= 0) result[index]++
        }
        return result.toList()
    }
}
