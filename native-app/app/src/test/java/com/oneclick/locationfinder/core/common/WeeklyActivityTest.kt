package com.oneclick.locationfinder.core.common

import org.junit.Assert.assertEquals
import org.junit.Test

class WeeklyActivityTest {

    // Fixed "now": 2026-12-16 12:00 local. Day buckets are local-calendar
    // based, so tests build timestamps relative to start-of-day instead of
    // hard-coding zone-sensitive instants.
    private val now: Long = Format.startOfDay(1_700_000_000_000L) + 12L * 3_600_000L

    @Test
    fun `seven day starts end at today`() {
        val starts = WeeklyActivity.dayStarts(now)
        assertEquals(7, starts.size)
        assertEquals(Format.startOfDay(now), starts.last())
        assertEquals(Format.startOfDay(now) - 6L * 86_400_000L, starts.first())
    }

    @Test
    fun `counts bucket today yesterday and window edges`() {
        val today = Format.startOfDay(now)
        val created = listOf(
            today + 1_000L, // today
            today + 60_000L, // today
            today - 86_400_000L + 5_000L, // yesterday
            today - 6L * 86_400_000L + 5_000L, // oldest day in window
            today - 7L * 86_400_000L + 5_000L, // outside window (ignored)
            today + 86_400_000L, // tomorrow (ignored)
        )
        val counts = WeeklyActivity.counts(created, now)
        assertEquals(listOf(1, 0, 0, 0, 0, 1, 2), counts)
    }

    @Test
    fun `empty input yields seven zero buckets`() {
        assertEquals(List(7) { 0 }, WeeklyActivity.counts(emptyList(), now))
    }
}
