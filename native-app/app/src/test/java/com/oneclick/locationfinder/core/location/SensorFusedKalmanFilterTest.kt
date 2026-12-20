package com.oneclick.locationfinder.core.location

import com.oneclick.locationfinder.core.common.GeoDistance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM tests for the v3.3.11 sensor-fused Kalman filter, stationary
 * multipath rejection, L5 GNSS weighting and their integration into
 * [RollingPinpointBuffer]. No Android classes.
 */
class SensorFusedKalmanFilterTest {

    private val baseNanos = 1_000_000_000_000L
    private val baseLat = 23.810332
    private val baseLng = 90.412518

    /** Latitude `meters` north of [baseLat] (110574 m per degree). */
    private fun northLat(meters: Double): Double = baseLat + meters / 110_574.0

    private fun fix(
        elapsedNanos: Long,
        lat: Double = baseLat,
        lng: Double = baseLng,
        accuracy: Float? = 6f,
        cn0DbHz: Double? = null,
        l5UsedCount: Int? = null,
        isMock: Boolean = false,
    ) = LocationFix(
        latitude = lat,
        longitude = lng,
        accuracyMeters = accuracy,
        source = "fused",
        fixTimeMillis = 1_700_000_000_000L,
        elapsedRealtimeNanos = elapsedNanos,
        cn0DbHz = cn0DbHz,
        isMock = isMock,
        l5UsedCount = l5UsedCount,
    )

    private fun distanceMeters(
        lat1: Double, lng1: Double, lat2: Double, lng2: Double,
    ): Double = GeoDistance.distanceMeters(lat1, lng1, lat2, lng2)

    // ---- Initialisation / invalid input ----

    @Test
    fun `first fix initializes the filter at its own coordinate`() {
        val filter = SensorFusedKalmanFilter()
        assertNull(filter.current())
        assertNull(filter.accuracyMeters)
        val result = filter.update(fix(baseNanos, accuracy = 6f), MotionState.STATIONARY)
        assertNotNull(result)
        assertTrue(result!!.accepted)
        assertFalse(result.rejectedAsMultipath)
        assertEquals(6.0, result.accuracyMeters, 0.001)
        assertEquals(baseLat, result.latitude, 1e-9)
        assertEquals(baseLng, result.longitude, 1e-9)
    }

    @Test
    fun `mock and invalid fixes never enter the filter`() {
        val filter = SensorFusedKalmanFilter()
        assertNull(filter.update(fix(baseNanos, isMock = true), MotionState.MOVING))
        assertNull(filter.update(fix(baseNanos, lat = 0.0, lng = 0.0), MotionState.MOVING))
        assertNull(filter.update(fix(0L), MotionState.MOVING))
        assertFalse(filter.isInitialized)
    }

    // ---- Stationary multipath rejection ----

    @Test
    fun `stationary twelve meter spike is rejected as a multipath bounce`() {
        val filter = SensorFusedKalmanFilter()
        filter.update(fix(baseNanos, accuracy = 6f), MotionState.STATIONARY)
        val second = filter.update(
            fix(baseNanos + 1_000_000_000L, accuracy = 6f), MotionState.STATIONARY,
        )
        assertNotNull(second)
        assertTrue(second!!.accepted)
        val lockedAccuracy = second.accuracyMeters
        assertTrue("locked state must be <= 12 m: $lockedAccuracy", lockedAccuracy <= 12.0)

        // 12 m north in 1 s while STATIONARY: implied speed 12 m/s from a
        // standing-still user — physically a building bounce, not movement.
        val spike = filter.update(
            fix(
                baseNanos + 2_000_000_000L,
                lat = northLat(12.0),
                accuracy = 5f,
            ),
            MotionState.STATIONARY,
        )
        assertNotNull(spike)
        assertFalse(spike!!.accepted)
        assertTrue(spike.rejectedAsMultipath)
        // State untouched: filtered coordinate and accuracy are unchanged.
        assertEquals(baseLat, spike.latitude, 1e-6)
        assertEquals(baseLng, spike.longitude, 1e-6)
        assertEquals(lockedAccuracy, spike.accuracyMeters, 1e-9)
    }

    @Test
    fun `the same twelve meter jump is accepted while actually moving`() {
        val filter = SensorFusedKalmanFilter()
        filter.update(fix(baseNanos, accuracy = 6f), MotionState.MOVING)
        filter.update(fix(baseNanos + 1_000_000_000L, accuracy = 6f), MotionState.MOVING)
        val jumped = filter.update(
            fix(baseNanos + 2_000_000_000L, lat = northLat(12.0), accuracy = 5f),
            MotionState.MOVING,
        )
        assertNotNull(jumped)
        assertTrue(jumped!!.accepted)
        assertFalse(jumped.rejectedAsMultipath)
        assertTrue(
            "moving filter must follow the jump north: ${jumped.latitude}",
            jumped.latitude > baseLat + 4.0 / 110_574.0,
        )
    }

    @Test
    fun `small stationary jitter inside eight meters is still fused`() {
        val filter = SensorFusedKalmanFilter()
        filter.update(fix(baseNanos, accuracy = 6f), MotionState.STATIONARY)
        filter.update(fix(baseNanos + 1_000_000_000L, accuracy = 6f), MotionState.STATIONARY)
        // 3 m north in 1 s: inside the multipath jump gate, fused normally.
        val small = filter.update(
            fix(baseNanos + 2_000_000_000L, lat = northLat(3.0), accuracy = 6f),
            MotionState.STATIONARY,
        )
        assertNotNull(small)
        assertTrue(small!!.accepted)
        assertFalse(small.rejectedAsMultipath)
    }

    // ---- Stationary convergence / moving tracking ----

    @Test
    fun `stationary variance converges tighter than individual raw samples`() {
        val filter = SensorFusedKalmanFilter()
        var result: SensorFusedKalmanFilter.Result? = null
        for (i in 0 until 12) {
            // ±1 m of honest GPS jitter around the true standing point.
            val jitter = if (i % 2 == 0) 1.0 else -1.0
            result = filter.update(
                fix(
                    baseNanos + i * 1_000_000_000L,
                    lat = northLat(jitter),
                    accuracy = 6f,
                ),
                MotionState.STATIONARY,
            )
        }
        assertNotNull(result)
        assertTrue(
            "filtered accuracy ${result!!.accuracyMeters} must beat raw 6 m",
            result.accuracyMeters < 3.0,
        )
        assertTrue(
            "filtered position must stay at the standing point",
            distanceMeters(result.latitude, result.longitude, baseLat, baseLng) < 1.5,
        )
    }

    @Test
    fun `moving filter tracks a walking path immediately without lag`() {
        val filter = SensorFusedKalmanFilter()
        var result: SensorFusedKalmanFilter.Result? = null
        var latestLat = baseLat
        for (i in 0 until 8) {
            latestLat = northLat(i * 1.5) // 1.5 m per 1 s step, walking pace
            // 3 m fixes: the honest accuracy of an outdoor moving fused fix.
            result = filter.update(
                fix(baseNanos + i * 1_000_000_000L, lat = latestLat, accuracy = 3f),
                MotionState.MOVING,
            )
        }
        assertNotNull(result)
        val finalResult = result!!
        val lagMeters = distanceMeters(
            finalResult.latitude, finalResult.longitude, latestLat, baseLng,
        )
        assertTrue(
            "moving estimate must hug the latest fix (lag ${lagMeters} m)",
            lagMeters < 2.0,
        )
        assertTrue(finalResult.accepted)
    }

    // ---- L5 dual-frequency weighting ----

    @Test
    fun `l5 band detection matches the 1164 to 1189 megahertz window`() {
        assertTrue(GnssL5Band.isL5FrequencyHz(1_176_450_000.0)) // GPS L5 / Galileo E5a
        assertTrue(GnssL5Band.isL5FrequencyHz(1_164_000_000.0)) // lower edge inclusive
        assertTrue(GnssL5Band.isL5FrequencyHz(1_189_000_000.0)) // upper edge inclusive
        assertFalse(GnssL5Band.isL5FrequencyHz(1_575_420_000.0)) // GPS L1, not L5
        assertFalse(GnssL5Band.isL5FrequencyHz(1_190_000_000.0))
        assertFalse(GnssL5Band.isL5FrequencyHz(Double.NaN))
    }

    @Test
    fun `l5 boost applies at two or more satellites and degrades to neutral`() {
        assertEquals(1.35, GnssL5Band.weightMultiplier(2), 1e-9)
        assertEquals(1.35, GnssL5Band.weightMultiplier(7), 1e-9)
        assertEquals(1.0, GnssL5Band.weightMultiplier(1), 1e-9)
        assertEquals(1.0, GnssL5Band.weightMultiplier(0), 1e-9)
        assertEquals(1.0, GnssL5Band.weightMultiplier(null), 1e-9)
        assertEquals(
            6.0 / 1.35,
            GnssL5Band.effectiveSigmaMeters(6.0, 3),
            1e-9,
        )
        assertEquals(6.0, GnssL5Band.effectiveSigmaMeters(6.0, null), 1e-9)
    }

    @Test
    fun `buffer weight carries the one point three five l5 multiplier`() {
        val buffer = RollingPinpointBuffer()
        val plain = buffer.weightFor(fix(baseNanos, accuracy = 4f, l5UsedCount = 0))
        val boosted = buffer.weightFor(fix(baseNanos, accuracy = 4f, l5UsedCount = 3))
        val unknown = buffer.weightFor(fix(baseNanos, accuracy = 4f, l5UsedCount = null))
        assertEquals(plain * 1.35, boosted, 1e-9)
        assertEquals(plain, unknown, 1e-9) // no L5 reported: exact v3.3.10 weight
    }

    @Test
    fun `l5 fixes tighten the filtered accuracy faster than l1 only fixes`() {
        fun run(l5: Int?): Double {
            val filter = SensorFusedKalmanFilter()
            var accuracy = Double.POSITIVE_INFINITY
            for (i in 0 until 4) {
                accuracy = filter.update(
                    fix(baseNanos + i * 1_000_000_000L, accuracy = 6f, l5UsedCount = l5),
                    MotionState.STATIONARY,
                )!!.accuracyMeters
            }
            return accuracy
        }
        assertTrue("l5 accuracy ${run(4)} must beat l1-only ${run(0)}", run(4) < run(0))
        assertEquals(run(0), run(null), 1e-9) // unknown L5 degrades identically
    }

    // ---- RollingPinpointBuffer integration ----

    @Test
    fun `buffer rejects a stationary twelve meter spike and keeps its pinpoint`() {
        val buffer = RollingPinpointBuffer()
        var t = baseNanos
        repeat(3) {
            buffer.offer(fix(t, accuracy = 6f), null, t, MotionState.STATIONARY)
            t += 1_000_000_000L
        }
        assertEquals(3, buffer.sampleCount(t))
        val before = buffer.estimate(t)!!
        val after = buffer.offer(
            fix(t, lat = northLat(12.0), accuracy = 5f),
            null, t, MotionState.STATIONARY,
        )
        assertNotNull(after)
        assertEquals(3, buffer.sampleCount(t))
        assertEquals(before.latitude, after!!.latitude, 1e-9)
        assertEquals(before.longitude, after.longitude, 1e-9)
        assertEquals(MotionState.STATIONARY, after.motionState)
    }

    @Test
    fun `buffer moving estimate tracks walking fixes and reports l5 count`() {
        val buffer = RollingPinpointBuffer()
        var t = baseNanos
        var latestLat = baseLat
        var estimate: PinpointEstimate? = null
        for (i in 0 until 6) {
            latestLat = northLat(i * 1.5)
            estimate = buffer.offer(
                fix(t, lat = latestLat, accuracy = 5f, l5UsedCount = 3),
                11, t, MotionState.MOVING, 3,
            )
            t += 1_000_000_000L
        }
        assertNotNull(estimate)
        assertEquals(3, estimate!!.l5UsedCount)
        assertEquals(11, estimate.satellitesUsed)
        assertEquals(MotionState.MOVING, estimate.motionState)
        val lag = distanceMeters(estimate.latitude, estimate.longitude, latestLat, baseLng)
        assertTrue("buffer moving estimate lag ${lag} m must stay under 2 m", lag < 2.0)
    }

    @Test
    fun `buffer without motion input keeps the classic weighted pinpoint`() {
        val buffer = RollingPinpointBuffer()
        buffer.offer(fix(baseNanos, accuracy = 2f, lat = baseLat), null, baseNanos)
        val estimate = buffer.offer(
            fix(baseNanos + 500_000_000L, accuracy = 20f, lat = northLat(11.0)),
            null, baseNanos + 500_000_000L,
        )
        assertNotNull(estimate)
        // UNKNOWN motion: exact v3.3.10 inverse-variance behaviour.
        assertEquals(MotionState.UNKNOWN, estimate!!.motionState)
        assertTrue(
            "estimate must hug the sharp fix: ${estimate.latitude}",
            distanceMeters(estimate.latitude, estimate.longitude, baseLat, baseLng) <
                distanceMeters(
                    estimate.latitude, estimate.longitude, northLat(11.0), baseLng,
                ),
        )
    }
}
