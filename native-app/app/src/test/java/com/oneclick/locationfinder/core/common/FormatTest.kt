package com.oneclick.locationfinder.core.common

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * v3.3.7 audit L-3: [Format.endOfDay] must be DST-safe. The tests pin the
 * default time zone to America/New_York, which observes both a
 * spring-forward day (2026-03-08, 23 local hours) and a fall-back day
 * (2026-11-01, 25 local hours) — exactly the days where the old fixed
 * `startOfDay + 86_400_000 - 1` produced wrong bounds.
 */
class FormatTest {

    private val originalTimeZone = TimeZone.getDefault()

    @After
    fun restoreDefaultTimeZone() {
        TimeZone.setDefault(originalTimeZone)
    }

    private fun localMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Long {
        val cal = Calendar.getInstance()
        cal.set(year, month - 1, day, hour, minute, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    @Test
    fun `endOfDay on a normal day is the last millisecond of the same local day`() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        val noon = localMillis(2026, 6, 15, 12)
        val end = Format.endOfDay(noon)
        assertEquals(localMillis(2026, 6, 15, 23, 59) + 59_999L, end)
        // The next millisecond belongs to the following local day.
        assertEquals(localMillis(2026, 6, 16, 0), Format.startOfDay(end + 1))
    }

    @Test
    fun `endOfDay is DST-safe on the spring-forward day (v3_3_7 L-3)`() {
        // 2026-03-08 in America/New_York: clocks jump 02:00 -> 03:00
        // (EST -> EDT), so the local day is only 23 hours long. The old
        // fixed +86_400_000 leaked up to 00:59:59.999 into the NEXT day.
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        val noon = localMillis(2026, 3, 8, 12)
        val start = Format.startOfDay(noon)
        val end = Format.endOfDay(noon)
        assertEquals(localMillis(2026, 3, 8, 0), start)
        assertEquals(localMillis(2026, 3, 8, 23, 59) + 59_999L, end)
        // Exactly one 23-hour local day is covered — not 24 hours.
        assertEquals(23L * 3_600_000L - 1L, end - start)
    }

    @Test
    fun `endOfDay is DST-safe on the fall-back day (v3_3_7 L-3)`() {
        // 2026-11-01 in America/New_York: clocks fall back 02:00 -> 01:00
        // (EDT -> EST), so the local day is 25 hours long. The old fixed
        // +86_400_000 cut off the last real hour (23:00-23:59:59.999
        // local), silently dropping late-evening captures from "today".
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        val noon = localMillis(2026, 11, 1, 12)
        val start = Format.startOfDay(noon)
        val end = Format.endOfDay(noon)
        assertEquals(localMillis(2026, 11, 1, 0), start)
        assertEquals(localMillis(2026, 11, 1, 23, 59) + 59_999L, end)
        // Exactly one 25-hour local day is covered — not 24 hours.
        assertEquals(25L * 3_600_000L - 1L, end - start)
    }
}