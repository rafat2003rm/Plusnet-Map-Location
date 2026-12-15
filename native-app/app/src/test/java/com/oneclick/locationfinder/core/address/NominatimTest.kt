package com.oneclick.locationfinder.core.address

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NominatimTest {

    @Test
    fun `reverse url carries coordinates only - never a name or note`() {
        val url = Nominatim.buildUrl(23.810332, 90.412518)
        assertTrue(url.startsWith("https://nominatim.openstreetmap.org/reverse?"))
        assertTrue(url.contains("lat=23.810332"))
        assertTrue(url.contains("lon=90.412518"))
        assertTrue(url.contains("format=jsonv2"))
        // Nothing personal can leak: no free-text parameters at all.
        assertTrue(!url.contains("q=", ignoreCase = true))
        assertTrue(!url.contains("name", ignoreCase = true))
    }

    @Test
    fun `cache key rounds to about 11 metres`() {
        assertEquals("23.81033,90.41252", Nominatim.cacheKey(23.810332, 90.412518))
        assertEquals(
            Nominatim.cacheKey(23.810331, 90.412517),
            Nominatim.cacheKey(23.810334, 90.412519),
        )
    }

    @Test
    fun `display_name is extracted from a nominatim response`() {
        val json = """{"place_id":1,"display_name":"Mirpur, Dhaka, Bangladesh"}"""
        assertEquals("Mirpur, Dhaka, Bangladesh", Nominatim.parseDisplayName(json))
        assertNull(Nominatim.parseDisplayName("""{"error":"nope"}"""))
        assertNull(Nominatim.parseDisplayName("not json"))
    }

    @Test
    fun `throttle enforces the one-second minimum interval`() {
        var now = 1_000L
        val sleeps = mutableListOf<Long>()
        val throttle = RequestThrottle(
            minIntervalMs = 1_100L,
            nowMs = { now },
            sleep = { slept ->
                sleeps += slept
                now += slept
            },
        )
        throttle.awaitSlot()
        assertTrue(sleeps.isEmpty()) // first call goes immediately

        throttle.awaitSlot() // immediate second call must wait the interval
        assertEquals(listOf(1_100L), sleeps)

        now += 5_000L // later calls after a quiet period go immediately
        throttle.awaitSlot()
        assertEquals(listOf(1_100L), sleeps)
    }
}
