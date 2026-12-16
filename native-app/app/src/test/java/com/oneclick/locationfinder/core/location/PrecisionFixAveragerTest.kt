package com.oneclick.locationfinder.core.location

import com.oneclick.locationfinder.core.preferences.AppLanguage
import com.oneclick.locationfinder.ui.strings.stringsFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrecisionFixAveragerTest {

    private var tick = 0L

    private fun fix(
        lat: Double = 23.810332,
        lng: Double = 90.412518,
        accuracy: Float? = 6f,
        source: String = "gps",
        atSec: Long = (tick++),
    ) = LocationFix(
        latitude = lat,
        longitude = lng,
        accuracyMeters = accuracy,
        source = source,
        fixTimeMillis = atSec * 1000L,
        elapsedRealtimeNanos = atSec * 1_000_000_000L,
    )

    private fun burst(
        count: Int,
        accuracy: Float = 6f,
        lat: Double = 23.810332,
        lng: Double = 90.412518,
        startSec: Long = 100L,
    ): List<LocationFix> = (0 until count).map { i ->
        fix(lat = lat + i * 0.00001, lng = lng - i * 0.00001, accuracy = accuracy, atSec = startSec + i)
    }

    @Test
    fun `weighted average favours more accurate samples`() {
        tick = 0
        val hi = fix(lat = 23.810400, accuracy = 3f, atSec = 10)
        val lo = fix(lat = 23.810000, accuracy = 12f, atSec = 11)
        val averaged = PrecisionFixAverager.average(listOf(hi, lo))!!
        // w_hi = 1/9, w_lo = 1/144 → result sits ~94% of the way to hi.
        val expected = (23.810400 * (1.0 / 9) + 23.810000 * (1.0 / 144)) / ((1.0 / 9) + (1.0 / 144))
        assertEquals(expected, averaged.latitude, 1e-9)
        // Refined accuracy is realistic: better than best σ (3m) via averaging,
        // never faked as 0, and floored at 1.5m.
        assertTrue(averaged.accuracyMeters!! in 1.5f..3f)
        assertEquals(PrecisionFixAverager.SOURCE_AVERAGED, averaged.source)
    }

    @Test
    fun `outlier trim rejects a 150m spike from the burst`() {
        tick = 0
        val good = burst(6, startSec = 200)
        // ~150 m north spike at the same cadence.
        val spike = fix(lat = 23.810332 + 0.00135, lng = 90.412518, accuracy = 5f, atSec = 206)
        val averaged = PrecisionFixAverager.averageCleaned(good + spike)!!
        val distToCluster = PrecisionFixAverager.haversineMeters(
            averaged.latitude, averaged.longitude, 23.810332, 90.412518,
        )
        assertTrue("averaged fix must stay in the good cluster, was ${distToCluster}m", distToCluster < 20.0)
    }

    @Test
    fun `cold start discards first two hardware fixes`() {
        val session = PrecisionSession(warmedUp = false)
        assertTrue(session.onFix(fix(accuracy = 8f, atSec = 300)) is PrecisionEvent.ColdStartDiscarded)
        assertTrue(session.onFix(fix(accuracy = 8f, atSec = 301)) is PrecisionEvent.ColdStartDiscarded)
        val third = session.onFix(fix(accuracy = 8f, atSec = 302))
        assertTrue(third is PrecisionEvent.Accepted)
    }

    @Test
    fun `warmed session skips cold start discard`() {
        val session = PrecisionSession(warmedUp = true)
        assertTrue(session.onFix(fix(accuracy = 8f, atSec = 400)) is PrecisionEvent.Accepted)
    }

    @Test
    fun `stale fixes older than five seconds are rejected`() {
        val session = PrecisionSession(warmedUp = true)
        session.onFix(fix(accuracy = 8f, atSec = 500))
        // 6 s behind the newest streamed fix → stale.
        val stale = fix(accuracy = 7f, atSec = 494)
        assertTrue(session.onFix(stale) is PrecisionEvent.RejectedStale)
        // Batch helper agrees.
        assertEquals(
            1,
            PrecisionFixAverager.filterFreshValid(
                listOf(fix(atSec = 600), fix(atSec = 590)),
                referenceElapsedNanos = 600_000_000_000L,
            ).size,
        )
    }

    @Test
    fun `network provider fixes never auto-lock the burst`() {
        val session = PrecisionSession(warmedUp = true)
        repeat(7) { i ->
            val event = session.onFix(
                fix(accuracy = 5f, source = "network", atSec = 700L + i),
            )
            assertTrue(event is PrecisionEvent.NetworkTracked)
        }
        assertEquals(0, session.burstCount)
        assertNull(session.partialAverageOrNull())
        // …but the best network fix is remembered for explicit consent fallback.
        assertNotNull(session.networkFallbackFix)
        assertEquals("network", session.networkFallbackFix!!.source)
    }

    @Test
    fun `jump filter rejects sudden 100m spike within one second`() {
        tick = 0
        val a = fix(lat = 23.810332, lng = 90.412518, atSec = 800)
        val spike = fix(lat = 23.811200, lng = 90.412518, atSec = 800) // ~96 m, same second
        val next = fix(lat = 23.810340, lng = 90.412520, atSec = 802)
        val kept = PrecisionFixAverager.filterJumps(listOf(a, spike, next))
        assertEquals(listOf(a, next), kept)
    }

    @Test
    fun `satellite gate blocks finalizing below six used satellites`() {
        val session = PrecisionSession(warmedUp = true)
        session.onGnssStatus(usedInFix = 4, visible = 18)
        var last: PrecisionEvent = PrecisionEvent.Accepted(0)
        for (i in 0 until 7) {
            last = session.onFix(fix(accuracy = 6f, atSec = 900L + i))
        }
        assertTrue("must not finalize at 4 used satellites, was $last", last !is PrecisionEvent.Ready)
        // Hardware reports a strong lock → next accepted sample finalizes.
        session.onGnssStatus(usedInFix = 9, visible = 21)
        val ready = session.onFix(fix(accuracy = 6f, atSec = 907))
        assertTrue(ready is PrecisionEvent.Ready)
        assertEquals(PrecisionFixAverager.SOURCE_AVERAGED, (ready as PrecisionEvent.Ready).fix.source)
    }

    @Test
    fun `burst only collects at or below twelve metres and escape needs 25m gps`() {
        val session = PrecisionSession(warmedUp = true)
        session.onFix(fix(accuracy = 30f, atSec = 1000))
        assertEquals(0, session.burstCount)
        assertTrue(!session.canUseNow)
        session.onFix(fix(accuracy = 20f, atSec = 1001))
        assertTrue(session.canUseNow)
        assertEquals(0, session.burstCount) // 20m improves escape, not burst entry
        session.onFix(fix(accuracy = 10f, atSec = 1002))
        assertEquals(1, session.burstCount)
    }

    @Test
    fun `partial average needs at least three burst samples`() {
        val session = PrecisionSession(warmedUp = true)
        session.onFix(fix(accuracy = 6f, atSec = 1100))
        session.onFix(fix(accuracy = 6f, atSec = 1101))
        assertNull(session.partialAverageOrNull())
        session.onFix(fix(accuracy = 6f, atSec = 1102))
        assertNotNull(session.partialAverageOrNull())
    }

    @Test
    fun `gps source labels exist in bangla and english`() {
        val bn = stringsFor(AppLanguage.BANGLA)
        val en = stringsFor(AppLanguage.ENGLISH)
        for (raw in listOf("gps_averaged", "pin_adjusted", "network_fallback", "gps", "network")) {
            assertTrue("bn label for $raw", bn.gpsSourceLabel(raw).isNotBlank())
            assertTrue("bn label for $raw must not echo raw", bn.gpsSourceLabel(raw) != "Unknown" && bn.gpsSourceLabel(raw) != "অজানা")
            assertTrue("en label for $raw", en.gpsSourceLabel(raw).isNotBlank())
            assertTrue("en label for $raw must not echo raw", en.gpsSourceLabel(raw) != "Unknown")
        }
        assertTrue(en.gpsSourceLabel("gps_averaged").contains("averaged", ignoreCase = true))
        assertTrue(en.gpsSourceLabel("pin_adjusted").contains("pin", ignoreCase = true))
        assertTrue(en.gpsSourceLabel("network_fallback").contains("pproximate"))
    }
}
