package com.oneclick.locationfinder.core.location

import com.oneclick.locationfinder.core.preferences.AppLanguage
import com.oneclick.locationfinder.ui.strings.stringsFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        cn0DbHz: Double? = null,
    ) = LocationFix(
        latitude = lat,
        longitude = lng,
        accuracyMeters = accuracy,
        source = source,
        fixTimeMillis = atSec * 1000L,
        elapsedRealtimeNanos = atSec * 1_000_000_000L,
        cn0DbHz = cn0DbHz,
    )

    @Test
    fun `accuracy and cn0 both influence sample weight`() {
        val accurate = fix(lat = 23.810400, accuracy = 3f, atSec = 10, cn0DbHz = 35.0)
        val weakSignal = fix(lat = 23.810000, accuracy = 12f, atSec = 11, cn0DbHz = 15.0)
        val averaged = PrecisionFixAverager.average(listOf(accurate, weakSignal))!!

        val expected = (
            accurate.latitude * (35.0 * 35.0 / 9.0) +
                weakSignal.latitude * (15.0 * 15.0 / 144.0)
            ) / ((35.0 * 35.0 / 9.0) + (15.0 * 15.0 / 144.0))
        assertEquals(expected, averaged.latitude, 1e-9)
    }

    @Test
    fun `equal accuracy strongly favours the higher cn0 sample`() {
        val strong = fix(lat = 23.810400, accuracy = 6f, atSec = 20, cn0DbHz = 40.0)
        val weak = fix(lat = 23.810000, accuracy = 6f, atSec = 21, cn0DbHz = 15.0)
        val averaged = PrecisionFixAverager.average(listOf(strong, weak))!!
        assertTrue(averaged.latitude > 23.810300)
    }

    @Test
    fun `missing cn0 uses neutral fifteen db hz weighting`() {
        val first = fix(lat = 23.810400, accuracy = 3f, atSec = 30)
        val second = fix(lat = 23.810000, accuracy = 12f, atSec = 31)
        val averaged = PrecisionFixAverager.average(listOf(first, second))!!
        val expected = (
            first.latitude * (15.0 * 15.0 / 9.0) +
                second.latitude * (15.0 * 15.0 / 144.0)
            ) / ((15.0 * 15.0 / 9.0) + (15.0 * 15.0 / 144.0))
        assertEquals(expected, averaged.latitude, 1e-9)
    }

    @Test
    fun `samples beyond twelve metres from the median are trimmed`() {
        val good = listOf(
            fix(lat = 23.810332, atSec = 200),
            fix(lat = 23.810333, atSec = 201),
            fix(lat = 23.810334, atSec = 202),
        )
        val thirteenMetresAway = fix(lat = 23.810449, atSec = 203)
        val cleaned = PrecisionFixAverager.trimOutliers(good + thirteenMetresAway)
        assertEquals(3, cleaned.size)
        assertTrue(cleaned.none { it === thirteenMetresAway })
    }

    @Test
    fun `stale fixes older than four seconds are rejected`() {
        val session = PrecisionSession()
        session.onGnssStatus(usedInFix = 8, visible = 16)
        session.onFix(fix(accuracy = 8f, atSec = 500))
        val stale = fix(accuracy = 7f, atSec = 495)
        assertTrue(session.onFix(stale) is PrecisionEvent.RejectedStale)
        assertEquals(
            1,
            PrecisionFixAverager.filterFreshValid(
                listOf(fix(atSec = 600), fix(atSec = 595)),
                referenceElapsedNanos = 600_000_000_000L,
            ).size,
        )
    }

    @Test
    fun `network fixes never auto lock and remain explicit fallback`() {
        val session = PrecisionSession()
        session.onGnssStatus(usedInFix = 8, visible = 16)
        repeat(5) { index ->
            val event = session.onFix(fix(accuracy = 5f, source = "network", atSec = 700L + index))
            assertTrue(event is PrecisionEvent.NetworkTracked)
        }
        assertEquals(0, session.burstCount)
        assertNotNull(session.networkFallbackFix)
    }

    @Test
    fun `satellite gate requires five used satellites`() {
        val session = PrecisionSession()
        session.onGnssStatus(usedInFix = 4, visible = 18)
        var last: PrecisionEvent = PrecisionEvent.Accepted(0)
        repeat(5) { index ->
            last = session.onFix(fix(accuracy = 6f, atSec = 800L + index))
        }
        assertTrue(last !is PrecisionEvent.Ready)
        session.onGnssStatus(usedInFix = 9, visible = 21)
        var readyEvent: PrecisionEvent = PrecisionEvent.Accepted(0)
        for (index in 0..2) {
            readyEvent = session.onFix(fix(accuracy = 6f, atSec = 806L + index))
        }
        assertTrue(readyEvent is PrecisionEvent.Ready)
    }

    @Test
    fun `three clean samples stabilize after two seconds`() {
        val session = PrecisionSession()
        session.onGnssStatus(usedInFix = 8, visible = 16)
        // 11.5m is over the 10m fast-lock ceiling but inside the 12m fused
        // clean gate, so the samples flow through the stabilization burst path
        // instead of locking immediately.
        assertTrue(session.onFix(fix(accuracy = 11.5f, source = "fused", atSec = 900)) is PrecisionEvent.Accepted)
        assertTrue(session.onFix(fix(accuracy = 11.5f, source = "fused", atSec = 901)) is PrecisionEvent.Accepted)
        val ready = session.onFix(fix(accuracy = 11.5f, source = "fused", atSec = 902))
        assertTrue(ready is PrecisionEvent.Ready)
        assertEquals(
            PrecisionFixAverager.SOURCE_FUSED_AVERAGED,
            (ready as PrecisionEvent.Ready).fix.source,
        )
    }

    @Test
    fun `fused and platform gps are distinct capture sources`() {
        assertTrue(PrecisionFixAverager.isCaptureSource("fused"))
        assertTrue(PrecisionFixAverager.isCaptureSource("gps"))
        assertFalse(PrecisionFixAverager.isCaptureSource("network"))
        val averaged = PrecisionFixAverager.average(
            listOf(
                fix(source = "fused", atSec = 1000),
                fix(source = "fused", atSec = 1001),
                fix(source = "gps", atSec = 1002),
            ),
        )!!
        assertEquals(PrecisionFixAverager.SOURCE_FUSED_AVERAGED, averaged.source)
    }

    @Test
    fun `refined accuracy remains realistic`() {
        val averaged = PrecisionFixAverager.average(
            listOf(
                fix(accuracy = 5f, atSec = 1100),
                fix(accuracy = 6f, atSec = 1101),
                fix(accuracy = 7f, atSec = 1102),
            ),
        )!!
        assertTrue(averaged.accuracyMeters!! >= 1.5f)
        assertTrue(averaged.accuracyMeters!! <= 6.0f)
    }

    @Test
    fun `partial average requires a complete stabilized burst`() {
        val session = PrecisionSession()
        session.onGnssStatus(usedInFix = 8, visible = 16)
        session.onFix(fix(accuracy = 6f, atSec = 1200))
        session.onFix(fix(accuracy = 6f, atSec = 1201))
        assertNull(session.partialAverageOrNull())
        session.onFix(fix(accuracy = 6f, atSec = 1202))
        assertNotNull(session.partialAverageOrNull())
    }

    @Test
    fun `converged average trims spikes until the cluster is stable`() {
        val samples = listOf(
            fix(lat = 23.810332, atSec = 200),
            fix(lat = 23.810333, atSec = 201),
            fix(lat = 23.810334, atSec = 202),
            fix(lat = 23.810449, atSec = 203),
        )
        val averaged = PrecisionFixAverager.convergedAverage(samples)!!
        assertTrue(kotlin.math.abs(averaged.latitude - 23.810333) < 0.00005)
        assertTrue(kotlin.math.abs(averaged.longitude - 90.412518) < 0.00005)
    }

    @Test
    fun `converged average respects maxIterations and still returns a fix`() {
        val samples = listOf(
            fix(lat = 23.810332, atSec = 300),
            fix(lat = 23.810333, atSec = 301),
            fix(lat = 23.810449, atSec = 302),
        )
        val limited = PrecisionFixAverager.convergedAverage(samples, maxIterations = 0)!!
        val untrimmed = PrecisionFixAverager.average(samples)!!
        assertEquals(untrimmed.latitude, limited.latitude, 1e-12)
        assertNotNull(PrecisionFixAverager.convergedAverage(samples, maxIterations = 8))
    }

    @Test
    fun `converged average rejects empty and network-only samples`() {
        assertNull(PrecisionFixAverager.convergedAverage(emptyList()))
        assertNull(
            PrecisionFixAverager.convergedAverage(
                listOf(fix(accuracy = 4f, source = "network", atSec = 400)),
            ),
        )
    }

    @Test
    fun `gps source labels exist in bangla and english`() {
        val bn = stringsFor(AppLanguage.BANGLA)
        val en = stringsFor(AppLanguage.ENGLISH)
        for (raw in listOf("gps_averaged", "fused_averaged", "pin_adjusted", "network_fallback", "gps", "network")) {
            assertTrue("bn label for $raw", bn.gpsSourceLabel(raw).isNotBlank())
            assertTrue("en label for $raw", en.gpsSourceLabel(raw).isNotBlank())
            assertTrue(en.gpsSourceLabel(raw) != "Unknown")
        }
    }

    // ---- Tier-1 fast-lock (2-3 samples <=10.0m, pairwise spread <=6.0m) ----

    @Test
    fun `fast lock converges on two sub-ten-meter fixes with small spread`() {
        val samples = listOf(
            fix(lat = 23.810332, lng = 90.412518, accuracy = 6f, atSec = 500),
            fix(lat = 23.810334, lng = 90.412520, accuracy = 5f, atSec = 501),
        )
        val averaged = PrecisionFixAverager.fastLockConverged(samples)
        assertNotNull(averaged)
        assertTrue(averaged!!.accuracyMeters!! <= 7.5f)
        assertTrue(kotlin.math.abs(averaged.latitude - 23.810333) < 0.0001)
    }

    @Test
    fun `fast lock accepts three converged fixes`() {
        val samples = listOf(
            fix(lat = 23.810332, lng = 90.412518, accuracy = 7f, atSec = 600),
            fix(lat = 23.810333, lng = 90.412519, accuracy = 6f, atSec = 601),
            fix(lat = 23.810331, lng = 90.412517, accuracy = 8f, atSec = 602),
        )
        assertNotNull(PrecisionFixAverager.fastLockConverged(samples))
    }

    @Test
    fun `fast lock rejects fixes with spread over six meters`() {
        val samples = listOf(
            fix(lat = 23.810332, lng = 90.412518, accuracy = 6f, atSec = 700),
            fix(lat = 23.810400, lng = 90.412518, accuracy = 6f, atSec = 701),
        )
        assertNull(PrecisionFixAverager.fastLockConverged(samples))
    }

    @Test
    fun `fast lock rejects accuracy over ten meters`() {
        val samples = listOf(
            fix(lat = 23.810332, lng = 90.412518, accuracy = 10.5f, atSec = 800),
            fix(lat = 23.810333, lng = 90.412519, accuracy = 11f, atSec = 801),
        )
        assertNull(PrecisionFixAverager.fastLockConverged(samples))
    }

    @Test
    fun `fast lock accepts accuracy at the ten meter ceiling`() {
        val samples = listOf(
            fix(lat = 23.810332, lng = 90.412518, accuracy = 10f, atSec = 810),
            fix(lat = 23.810334, lng = 90.412520, accuracy = 9.5f, atSec = 811),
        )
        assertNotNull(PrecisionFixAverager.fastLockConverged(samples))
    }

    @Test
    fun `fast lock needs at least two samples`() {
        assertNull(
            PrecisionFixAverager.fastLockConverged(
                listOf(fix(lat = 23.810332, accuracy = 5f, atSec = 900)),
            ),
        )
        assertNull(PrecisionFixAverager.fastLockConverged(emptyList()))
    }

    @Test
    fun `fast lock requires a capture source not a network fix`() {
        val samples = listOf(
            fix(lat = 23.810332, lng = 90.412518, accuracy = 6f, source = "network", atSec = 1000),
            fix(lat = 23.810334, lng = 90.412520, accuracy = 5f, source = "network", atSec = 1001),
        )
        assertNull(PrecisionFixAverager.fastLockConverged(samples))
    }

    // ---- v3.3.3 regression fixes: cold-start timeout, coarse gate, escape ----

    @Test
    fun `v3_3_10 direct capture tightens for at most five seconds with no dead-end`() {
        // v3.3.9 replaced the 12 s spinner timeout with an instant live map;
        // v3.3.10 replaces that map with the continuous foreground hot-lock
        // engine: capture Path B tightens for at most 5 s
        // (DirectCapturePolicy.MAX_TIGHTEN_MS) against the rolling buffer and
        // never times out into a "no fix" dead-end while a valid fix exists.
        assertEquals(5_000L, DirectCapturePolicy.MAX_TIGHTEN_MS)
        assertEquals(8.5f, DirectCapturePolicy.PINPOINT_MAX_ACCURACY_METERS, 0.0f)
        assertEquals(6_000L, DirectCapturePolicy.PINPOINT_MAX_AGE_MS)
        assertEquals(5.0, DirectCapturePolicy.CONVERGED_PAIR_MAX_METERS, 0.0)
    }

    @Test
    fun `coarse finalize gate blocks fixes over fifteen meters before twelve seconds`() {
        assertEquals(12_000L, PrecisionFixAverager.COARSE_FINALIZE_MIN_ELAPSED_MS)
        assertEquals(15.0f, PrecisionFixAverager.AUTO_FINALIZE_MAX_ACCURACY_METERS, 0.0f)
    }

    @Test
    fun `manual escape appears after eight seconds and only inside twenty meters`() {
        assertEquals(8_000L, PrecisionFixAverager.MANUAL_ESCAPE_MIN_ELAPSED_MS)
        assertEquals(20.0f, PrecisionFixAverager.MANUAL_ESCAPE_MAX_ACCURACY_METERS, 0.0f)
    }

    @Test
    fun `fused fast lock ceilings are ten meters and six meters`() {
        assertEquals(10.0f, PrecisionFixAverager.FAST_LOCK_MAX_ACCURACY_METERS, 0.0f)
        assertEquals(6.0, PrecisionFixAverager.FAST_LOCK_MAX_SPREAD_METERS, 0.0)
        assertEquals(12.0f, PrecisionFixAverager.FUSED_CLEAN_ACCURACY_METERS, 0.0f)
    }

    @Test
    fun `escape stays blocked on cold start coarse fixes`() {
        val coarse = PrecisionSession()
        coarse.onGnssStatus(usedInFix = 3, visible = 7)
        val coarseEvent = coarse.onFix(fix(accuracy = 24f, atSec = 1_300))
        assertTrue(coarseEvent is PrecisionEvent.RejectedAccuracy)
        assertFalse(coarse.canUseNow)
    }

    @Test
    fun `escape allows a usable fix within twenty meters`() {
        val usable = PrecisionSession()
        usable.onGnssStatus(usedInFix = 3, visible = 7)
        usable.onFix(fix(accuracy = 19f, atSec = 1_400))
        assertTrue(usable.canUseNow)
    }

    // ---- v3.3.5: indoor fused capture is never satellite-gated ----

    @Test
    fun `fused indoor fix with zero used satellites locks cleanly`() {
        val session = PrecisionSession()
        // Real indoor telemetry from a device: 42 satellites visible, none
        // used in a raw platform fix.
        session.onGnssStatus(usedInFix = 0, visible = 42)
        val first = session.onFix(
            fix(accuracy = 8.5f, source = PrecisionFixAverager.SOURCE_FUSED, atSec = 1_500),
        )
        assertTrue(
            "a fused indoor fix must not be blocked by the satellite gate",
            first is PrecisionEvent.Accepted,
        )
        val second = session.onFix(
            fix(accuracy = 8.5f, source = PrecisionFixAverager.SOURCE_FUSED, atSec = 1_501),
        )
        assertTrue(second is PrecisionEvent.Ready)
        val locked = (second as PrecisionEvent.Ready).fix
        assertEquals(PrecisionFixAverager.SOURCE_FUSED_AVERAGED, locked.source)
        assertTrue(locked.accuracyMeters!! <= 10.0f)
    }

    @Test
    fun `platform gps fix stays blocked until five satellites are used`() {
        val session = PrecisionSession()
        session.onGnssStatus(usedInFix = 3, visible = 42)
        val event = session.onFix(fix(accuracy = 8.5f, atSec = 1_600))
        assertTrue(event is PrecisionEvent.RejectedSatellites)
    }

    @Test
    fun `fused fixes stay eligible up to twelve meters`() {
        val fusedSession = PrecisionSession()
        fusedSession.onGnssStatus(usedInFix = 0, visible = 42)
        val fusedEvent = fusedSession.onFix(
            fix(accuracy = 11.5f, source = PrecisionFixAverager.SOURCE_FUSED, atSec = 1_700),
        )
        assertTrue(fusedEvent is PrecisionEvent.Accepted)

        val gpsSession = PrecisionSession()
        gpsSession.onGnssStatus(usedInFix = 6, visible = 12)
        val gpsEvent = gpsSession.onFix(fix(accuracy = 11.5f, atSec = 1_800))
        assertTrue(gpsEvent is PrecisionEvent.RejectedAccuracy)
    }

    @Test
    fun `a falling satellite count never clears a fused indoor burst`() {
        val session = PrecisionSession()
        session.onGnssStatus(usedInFix = 0, visible = 42)
        session.onFix(fix(accuracy = 11.5f, source = "fused", atSec = 1_900))
        session.onFix(fix(accuracy = 11.5f, source = "fused", atSec = 1_901))
        // Satellite telemetry refreshed mid-capture while still at zero used.
        session.onGnssStatus(usedInFix = 0, visible = 42)
        assertEquals(2, session.burstCount)
        val ready = session.onFix(fix(accuracy = 11.5f, source = "fused", atSec = 1_902))
        assertTrue(ready is PrecisionEvent.Ready)
    }

    @Test
    fun `fused indoor burst is finalized at the hard cap without the satellite gate`() {
        val session = PrecisionSession()
        session.onGnssStatus(usedInFix = 0, visible = 42)
        repeat(3) { index ->
            session.onFix(
                fix(accuracy = 11.5f, source = "fused", atSec = 1_900L + index),
            )
        }
        assertFalse(session.satelliteGatePassed)
        assertTrue(session.canFinalizePartial)
        assertNotNull(session.partialAverageOrNull())
    }

    @Test
    fun `fused and platform gps sources are classified apart`() {
        assertTrue(PrecisionFixAverager.isFusedFix(fix(source = "fused")))
        assertTrue(PrecisionFixAverager.isFusedFix(fix(source = "fused_averaged")))
        assertFalse(PrecisionFixAverager.isFusedFix(fix(source = "gps")))
        assertTrue(PrecisionFixAverager.isPlatformGpsFix(fix(source = "gps")))
        assertFalse(PrecisionFixAverager.isPlatformGpsFix(fix(source = "fused")))
    }
}
