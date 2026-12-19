package com.oneclick.locationfinder.core.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM tests for the v3.3.10 foreground hot-lock pinpoint buffer and
 * the direct-capture lock policy. No Android classes: every rule here is
 * plain Kotlin over [LocationFix] samples.
 */
class RollingPinpointBufferTest {

    private val baseNanos = 1_000_000_000_000L

    private fun fix(
        accuracy: Float? = 6f,
        elapsedNanos: Long = baseNanos,
        lat: Double = 23.810332,
        lng: Double = 90.412518,
        source: String = "fused",
        cn0DbHz: Double? = null,
        isMock: Boolean = false,
    ) = LocationFix(
        latitude = lat,
        longitude = lng,
        accuracyMeters = accuracy,
        source = source,
        fixTimeMillis = 1_700_000_000_000L,
        elapsedRealtimeNanos = elapsedNanos,
        cn0DbHz = cn0DbHz,
        isMock = isMock,
    )

    private fun estimateOf(
        accuracy: Float?,
        elapsedNanos: Long = baseNanos,
        lat: Double = 23.810332,
        lng: Double = 90.412518,
        sats: Int? = null,
        samples: Int = 1,
    ) = PinpointEstimate(
        fix = fix(accuracy = accuracy, elapsedNanos = elapsedNanos, lat = lat, lng = lng),
        satellitesUsed = sats,
        sampleCount = samples,
    )

    // ---- Empty / stale handling ----

    @Test
    fun `empty buffer has no estimate is never ready and has no pair`() {
        val buffer = RollingPinpointBuffer()
        assertNull(buffer.estimate(baseNanos))
        assertFalse(buffer.isPinpointReady(baseNanos))
        assertFalse(buffer.hasConvergedPair(baseNanos))
        assertNull(buffer.latestFix(baseNanos))
        assertEquals(0, buffer.sampleCount(baseNanos))
    }

    @Test
    fun `a fix older than the eight second window is rejected`() {
        val buffer = RollingPinpointBuffer()
        val now = baseNanos + 10_000_000_000L
        // 10 s old: beyond WINDOW_MS (8 s) — never enters the rolling window.
        val stale = buffer.offer(fix(accuracy = 4f, elapsedNanos = now - 10_000_000_000L), null, now)
        assertNull(stale)
        assertNull(buffer.estimate(now))
        assertFalse(buffer.isPinpointReady(now))
    }

    @Test
    fun `samples older than the window are pruned on read`() {
        val buffer = RollingPinpointBuffer()
        val t0 = baseNanos
        buffer.offer(fix(accuracy = 5f, elapsedNanos = t0), null, t0)
        assertEquals(1, buffer.sampleCount(t0))
        // 9 s later the single sample is outside the 8 s window and pruned.
        val later = t0 + 9_000_000_000L
        assertNull(buffer.estimate(later))
        assertEquals(0, buffer.sampleCount(later))
    }

    @Test
    fun `mock invalid-coordinate and bogus-accuracy fixes never enter`() {
        val buffer = RollingPinpointBuffer()
        val now = baseNanos
        assertNull(buffer.offer(fix(isMock = true, elapsedNanos = now), null, now))
        assertNull(buffer.offer(fix(lat = 0.0, lng = 0.0, elapsedNanos = now), null, now))
        assertNull(buffer.offer(fix(lat = 91.0, elapsedNanos = now), null, now))
        assertNull(buffer.offer(fix(accuracy = Float.NaN, elapsedNanos = now), null, now))
        assertNull(buffer.offer(fix(accuracy = 0f, elapsedNanos = now), null, now))
        assertNull(buffer.offer(fix(accuracy = -3f, elapsedNanos = now), null, now))
        assertNull(buffer.offer(fix(elapsedNanos = 0L), null, now))
        // A fix with no reported accuracy IS accepted (default sigma applies).
        assertNotNull(buffer.offer(fix(accuracy = null, elapsedNanos = now), null, now))
    }

    // ---- Rolling window size ----

    @Test
    fun `the rolling window keeps at most six freshest samples`() {
        val buffer = RollingPinpointBuffer()
        var t = baseNanos
        for (i in 0 until 8) {
            buffer.offer(fix(accuracy = 6f, elapsedNanos = t, lat = 23.810332 + i * 1e-6), null, t)
            t += 500_000_000L
        }
        assertEquals(RollingPinpointBuffer.MAX_SAMPLES, buffer.sampleCount(t))
        val snapshot = buffer.snapshot(t)
        assertEquals(6, snapshot.size)
        // Offers landed at t-4.0s .. t-0.5s in 0.5 s steps; the two oldest
        // (t-4.0s, t-3.5s) were evicted, so the window holds t-3.0s .. t-0.5s.
        assertEquals(t - 500_000_000L, snapshot.last().elapsedRealtimeNanos)
        assertEquals(t - 3_000_000_000L, snapshot.first().elapsedRealtimeNanos)
    }

    // ---- Weighted pinpoint coordinate ----

    @Test
    fun `single fresh fix estimates its own honest accuracy`() {
        val buffer = RollingPinpointBuffer()
        val estimate = buffer.offer(fix(accuracy = 5f, elapsedNanos = baseNanos), null, baseNanos)
        assertNotNull(estimate)
        assertEquals(5f, estimate!!.accuracyMeters, 0.001f)
        assertEquals(23.810332, estimate.latitude, 0.0)
        assertEquals(1, estimate.sampleCount)
    }

    @Test
    fun `inverse-variance weighting pulls the pinpoint toward the sharper fix`() {
        val buffer = RollingPinpointBuffer()
        val t0 = baseNanos
        // Sharp 2 m fix vs coarse 20 m fix ~11 m apart (0.0001 deg lat).
        buffer.offer(fix(accuracy = 2f, elapsedNanos = t0, lat = 23.8103), null, t0)
        val estimate = buffer.offer(
            fix(accuracy = 20f, elapsedNanos = t0 + 500_000_000L, lat = 23.8104),
            null,
            t0 + 500_000_000L,
        )
        assertNotNull(estimate)
        // w(2 m) = 15^2/2^2 = 56.25 vs w(20 m) = 15^2/20^2 = 0.5625 -> the
        // weighted mean sits overwhelmingly on the sharp fix's side.
        assertTrue(
            "estimate must hug the sharp fix: ${estimate!!.latitude}",
            kotlin.math.abs(estimate.latitude - 23.8103) <
                kotlin.math.abs(estimate.latitude - 23.8104),
        )
        // Weighted RMS sigma ~2 m, clamped to >= 1.5 m and <= median sigma.
        assertTrue(estimate.accuracyMeters >= 1.5f)
        assertTrue(estimate.accuracyMeters <= 11.0f)
    }

    @Test
    fun `higher cn0 wins the weight at equal accuracy`() {
        val buffer = RollingPinpointBuffer()
        val t0 = baseNanos
        // Same 5 m accuracy; the strong-signal fix (cn0 45) must dominate the
        // weak one (cn0 15, the neutral floor): weights 2025 vs 225 (9:1).
        buffer.offer(
            fix(accuracy = 5f, elapsedNanos = t0, lat = 23.8103, cn0DbHz = 45.0),
            null,
            t0,
        )
        val estimate = buffer.offer(
            fix(accuracy = 5f, elapsedNanos = t0 + 500_000_000L, lat = 23.8105, cn0DbHz = 15.0),
            null,
            t0 + 500_000_000L,
        )
        assertNotNull(estimate)
        val distanceToStrong = kotlin.math.abs(estimate!!.latitude - 23.8103)
        val distanceToWeak = kotlin.math.abs(estimate.latitude - 23.8105)
        assertTrue(
            "cn0-weighted estimate must hug the strong-signal fix",
            distanceToStrong < distanceToWeak / 4,
        )
    }

    @Test
    fun `weight formula is max cn0 squared over max accuracy squared`() {
        val buffer = RollingPinpointBuffer()
        // cn0 below the 15 dB-Hz neutral floor is floored, unknown cn0 is
        // neutral; accuracy is floored at 1 m.
        val weak = buffer.weightFor(fix(accuracy = 4f, cn0DbHz = 5.0))
        val neutral = buffer.weightFor(fix(accuracy = 4f, cn0DbHz = null))
        val strong = buffer.weightFor(fix(accuracy = 4f, cn0DbHz = 30.0))
        assertEquals(neutral, weak, 1e-9) // max(5, 15)^2 == max(15, 15)^2
        assertEquals(
            (30.0 * 30.0) / (4.0 * 4.0),
            strong,
            1e-6,
        )
        val coarseUnknown = buffer.weightFor(fix(accuracy = null))
        assertEquals((15.0 * 15.0) / (25.0 * 25.0), coarseUnknown, 1e-6)
    }

    // ---- Spike outlier rejection ----

    @Test
    fun `spike outliers beyond fifteen meters from the rolling median are rejected`() {
        val buffer = RollingPinpointBuffer()
        var t = baseNanos
        // Three tight samples around (23.8103, 90.4125).
        buffer.offer(fix(accuracy = 5f, elapsedNanos = t, lat = 23.81030, lng = 90.41250), null, t)
        t += 500_000_000L
        buffer.offer(fix(accuracy = 5f, elapsedNanos = t, lat = 23.81033, lng = 90.41252), null, t)
        t += 500_000_000L
        buffer.offer(fix(accuracy = 5f, elapsedNanos = t, lat = 23.81031, lng = 90.41251), null, t)
        assertEquals(3, buffer.sampleCount(t))
        val before = buffer.estimate(t)!!
        // A multipath spike ~33 m north (0.0003 deg) must NOT move the pinpoint.
        t += 500_000_000L
        val afterSpike = buffer.offer(
            fix(accuracy = 3f, elapsedNanos = t, lat = 23.81060, lng = 90.41251),
            null,
            t,
        )
        assertNotNull(afterSpike)
        assertEquals(3, buffer.sampleCount(t))
        assertEquals(before.latitude, afterSpike!!.latitude, 1e-9)
        assertEquals(before.longitude, afterSpike.longitude, 1e-9)
        // A small legitimate step (~2 m) is inside the 15 m radius: accepted.
        t += 500_000_000L
        buffer.offer(fix(accuracy = 4f, elapsedNanos = t, lat = 23.81035, lng = 90.41253), null, t)
        assertEquals(4, buffer.sampleCount(t))
    }

    @Test
    fun `below three samples every fresh fix is accepted even if far away`() {
        val buffer = RollingPinpointBuffer()
        val t0 = baseNanos
        buffer.offer(fix(accuracy = 25f, elapsedNanos = t0, lat = 23.8103), null, t0)
        // Only 2 samples exist: the outlier rule (>= 3 samples) does not fire,
        // so a genuinely moving device is never frozen by the filter.
        val second = buffer.offer(
            fix(accuracy = 25f, elapsedNanos = t0 + 500_000_000L, lat = 23.8110),
            null,
            t0 + 500_000_000L,
        )
        assertNotNull(second)
        assertEquals(2, buffer.sampleCount(t0 + 500_000_000L))
    }

    // ---- isPinpointReady thresholds ----

    @Test
    fun `pinpoint ready requires at or under eight point five meters`() {
        val buffer = RollingPinpointBuffer()
        val t0 = baseNanos
        buffer.offer(fix(accuracy = 8.5f, elapsedNanos = t0), null, t0)
        assertTrue(buffer.isPinpointReady(t0))
        val tooCoarse = RollingPinpointBuffer()
        tooCoarse.offer(fix(accuracy = 8.51f, elapsedNanos = t0), null, t0)
        assertFalse(tooCoarse.isPinpointReady(t0))
    }

    @Test
    fun `pinpoint ready requires a fresh estimate within six seconds`() {
        val buffer = RollingPinpointBuffer()
        val t0 = baseNanos
        buffer.offer(fix(accuracy = 4f, elapsedNanos = t0), null, t0)
        // Exactly 6 s old: still ready (boundary inclusive).
        assertTrue(buffer.isPinpointReady(t0 + 6_000_000_000L))
        // 6.001 s old: stale for the ready rule (though inside the 8 s window).
        assertFalse(buffer.isPinpointReady(t0 + 6_001_000_000L))
        // A fresher fix restores readiness.
        val t2 = t0 + 7_000_000_000L
        buffer.offer(fix(accuracy = 4f, elapsedNanos = t2), null, t2)
        assertTrue(buffer.isPinpointReady(t2))
    }

    @Test
    fun `ready accuracy is the weighted estimate not the raw best sample`() {
        val buffer = RollingPinpointBuffer()
        val t0 = baseNanos
        // One 9 m sample alone is NOT pinpoint-ready (9 > 8.5)...
        buffer.offer(fix(accuracy = 9f, elapsedNanos = t0), null, t0)
        assertFalse(buffer.isPinpointReady(t0))
        // ...but the converged 4 m + 6 m pair refines to a weighted RMS
        // (~4.7 m, strictly between the two sigmas) which IS ready.
        val pair = RollingPinpointBuffer()
        val t2 = t0 + 500_000_000L
        pair.offer(fix(accuracy = 4f, elapsedNanos = t0), null, t0)
        pair.offer(fix(accuracy = 6f, elapsedNanos = t2), null, t2)
        val estimate = pair.estimate(t2)
        assertNotNull(estimate)
        assertTrue(
            "weighted RMS must sit between the sample sigmas: ${estimate!!.accuracyMeters}",
            estimate.accuracyMeters > 4f && estimate.accuracyMeters < 6f,
        )
        assertTrue(pair.isPinpointReady(t2))
    }

    // ---- Converged pair (Path B lock rule) ----

    @Test
    fun `two fresh fixes within five meters form a converged pair`() {
        val buffer = RollingPinpointBuffer()
        val t0 = baseNanos
        buffer.offer(fix(accuracy = 12f, elapsedNanos = t0, lat = 23.81030), null, t0)
        val t2 = t0 + 500_000_000L
        buffer.offer(fix(accuracy = 12f, elapsedNanos = t2, lat = 23.81034), null, t2)
        assertTrue(buffer.hasConvergedPair(t2))
        // ~4.4 m apart: inside the 5 m ceiling.
    }

    @Test
    fun `fixes farther than five meters apart never form a converged pair`() {
        val buffer = RollingPinpointBuffer()
        val t0 = baseNanos
        buffer.offer(fix(accuracy = 12f, elapsedNanos = t0, lat = 23.81030), null, t0)
        val t2 = t0 + 500_000_000L
        buffer.offer(fix(accuracy = 12f, elapsedNanos = t2, lat = 23.81040), null, t2)
        // ~11 m apart: not converged.
        assertFalse(buffer.hasConvergedPair(t2))
        // Identical timestamps are not a "pair" of distinct samples.
        val sameTime = RollingPinpointBuffer()
        val f = fix(accuracy = 5f, elapsedNanos = t0)
        sameTime.offer(f, null, t0)
        sameTime.offer(f.copy(latitude = 23.81031), null, t0)
        assertFalse(sameTime.hasConvergedPair(t0))
        // A single sample is never a pair.
        val single = RollingPinpointBuffer()
        single.offer(f, null, t0)
        assertFalse(single.hasConvergedPair(t0))
    }

    // ---- Satellite telemetry ----

    @Test
    fun `satellite count rides along with the estimate`() {
        val buffer = RollingPinpointBuffer()
        val t0 = baseNanos
        val estimate = buffer.offer(fix(accuracy = 5f, elapsedNanos = t0), 11, t0)
        assertEquals(11, estimate!!.satellitesUsed)
        buffer.updateSatellitesUsed(7)
        assertEquals(7, buffer.satellitesUsed)
        buffer.clear()
        assertNull(buffer.satellitesUsed)
        assertNull(buffer.estimate(t0))
    }

    // ---- DirectCapturePolicy (Path A / Path B rules) ----

    @Test
    fun `path A instant hot-lock needs a fresh estimate at or under eight point five meters`() {
        val fresh = estimateOf(accuracy = 8.5f, elapsedNanos = baseNanos)
        assertTrue(DirectCapturePolicy.isFreshPinpoint(fresh, estimateAgeMs = 6_000L))
        assertTrue(DirectCapturePolicy.isFreshPinpoint(fresh, estimateAgeMs = 0L))
        assertFalse(DirectCapturePolicy.isFreshPinpoint(fresh, estimateAgeMs = 6_001L))
        val coarse = estimateOf(accuracy = 8.51f)
        assertFalse(DirectCapturePolicy.isFreshPinpoint(coarse, estimateAgeMs = 0L))
        val unknown = estimateOf(accuracy = null)
        assertFalse(DirectCapturePolicy.isFreshPinpoint(unknown, estimateAgeMs = 0L))
        assertFalse(DirectCapturePolicy.isFreshPinpoint(null, estimateAgeMs = 0L))
    }

    @Test
    fun `path B locks on ready pinpoint converged pair or the five second cap`() {
        val ready = estimateOf(accuracy = 5f)
        // Instant ready lock at t=0.
        assertTrue(
            DirectCapturePolicy.shouldLock(
                estimate = ready,
                estimateAgeMs = 1_000L,
                hasConvergedPair = false,
                elapsedMs = 0L,
            ),
        )
        // Converged pair locks even while coarse.
        assertTrue(
            DirectCapturePolicy.shouldLock(
                estimate = estimateOf(accuracy = 12f),
                estimateAgeMs = 500L,
                hasConvergedPair = true,
                elapsedMs = 1_000L,
            ),
        )
        // Before the cap, a coarse non-converged estimate keeps tightening.
        assertFalse(
            DirectCapturePolicy.shouldLock(
                estimate = estimateOf(accuracy = 12f),
                estimateAgeMs = 500L,
                hasConvergedPair = false,
                elapsedMs = 4_999L,
            ),
        )
        // At the 5 s cap ANY estimate locks (best-available fallback).
        assertTrue(
            DirectCapturePolicy.shouldLock(
                estimate = estimateOf(accuracy = 30f),
                estimateAgeMs = 500L,
                hasConvergedPair = false,
                elapsedMs = 5_000L,
            ),
        )
        // No estimate at all never "locks" — the caller keeps waiting/falling
        // back to the immediate-fix cascade instead of failing.
        assertFalse(
            DirectCapturePolicy.shouldLock(
                estimate = null,
                estimateAgeMs = Long.MAX_VALUE,
                hasConvergedPair = false,
                elapsedMs = 5_000L,
            ),
        )
        assertEquals(5_000L, DirectCapturePolicy.MAX_TIGHTEN_MS)
    }

    @Test
    fun `five second fallback prefers the buffer then the cascade and never fakes`() {
        val bufferFix = fix(accuracy = 9f, elapsedNanos = baseNanos)
        val cascadeFix = fix(accuracy = 22f, elapsedNanos = baseNanos, source = "network")
        val fromBuffer = DirectCapturePolicy.fallbackFix(estimateOf(accuracy = 9f), cascadeFix)
        assertNotNull(fromBuffer)
        // The buffer estimate wins when usable.
        assertEquals(bufferFix.accuracyMeters, fromBuffer!!.accuracyMeters)
        // Cascade wins when the buffer is empty.
        val fromCascade = DirectCapturePolicy.fallbackFix(null, cascadeFix)
        assertSame(cascadeFix, fromCascade)
        // No fix anywhere: null — the caller must NOT fabricate a coordinate.
        assertNull(DirectCapturePolicy.fallbackFix(null, null))
        // A mock/unusable buffer fix falls through to the cascade.
        val mockEstimate = PinpointEstimate(
            fix = fix(isMock = true, elapsedNanos = baseNanos),
            satellitesUsed = null,
            sampleCount = 1,
        )
        val throughCascade = DirectCapturePolicy.fallbackFix(mockEstimate, cascadeFix)
        assertSame(cascadeFix, throughCascade)
    }
}