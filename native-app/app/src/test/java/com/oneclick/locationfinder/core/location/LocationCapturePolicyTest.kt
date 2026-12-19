package com.oneclick.locationfinder.core.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM tests for the v3.3.8 capture/warm-burst/refinement policy layer.
 * No Android classes are touched: everything here is plain Kotlin rules.
 */
class LocationCapturePolicyTest {

    private val baseNanos = 1_000_000_000_000L

    private fun fix(
        accuracy: Float? = 6f,
        elapsedNanos: Long = baseNanos,
        lat: Double = 23.810332,
        lng: Double = 90.412518,
        source: String = "fused",
    ) = LocationFix(
        latitude = lat,
        longitude = lng,
        accuracyMeters = accuracy,
        source = source,
        fixTimeMillis = 1_700_000_000_000L,
        elapsedRealtimeNanos = elapsedNanos,
    )

    // ---- Unified accuracy tiers (Task 2.3) ----

    @Test
    fun `accuracy tiers use unified eight and fifteen meter boundaries`() {
        assertEquals(AccuracyTier.HIGH, AccuracyTierPolicy.tier(0.1f))
        assertEquals(AccuracyTier.HIGH, AccuracyTierPolicy.tier(8.0f))
        assertEquals(AccuracyTier.FAIR, AccuracyTierPolicy.tier(8.01f))
        assertEquals(AccuracyTier.FAIR, AccuracyTierPolicy.tier(15.0f))
        assertEquals(AccuracyTier.INDOOR_DRIFT, AccuracyTierPolicy.tier(15.01f))
        assertEquals(AccuracyTier.INDOOR_DRIFT, AccuracyTierPolicy.tier(null))
        assertEquals(AccuracyTier.INDOOR_DRIFT, AccuracyTierPolicy.tier(Float.NaN))
        assertEquals(AccuracyTier.INDOOR_DRIFT, AccuracyTierPolicy.tier(Float.POSITIVE_INFINITY))
    }

    @Test
    fun `roof snap highlight is based on the over-fifteen-meter indoor tier`() {
        assertTrue(AccuracyTierPolicy.shouldHighlightRoofSnap(15.1f))
        assertTrue(AccuracyTierPolicy.shouldHighlightRoofSnap(null))
        assertFalse(AccuracyTierPolicy.shouldHighlightRoofSnap(15.0f))
        assertFalse(AccuracyTierPolicy.shouldHighlightRoofSnap(8.1f))
        assertFalse(AccuracyTierPolicy.shouldHighlightRoofSnap(8.0f))
        assertTrue(AccuracyTierPolicy.isHighPrecision(8.0f))
        assertFalse(AccuracyTierPolicy.isHighPrecision(8.01f))
    }

    // ---- Bounded 10 s warm burst (Task 1) ----

    @Test
    fun `warm burst launch is throttled to once per forty-five seconds`() {
        assertTrue(WarmBurstPolicy.canStart(null, nowElapsedMs = 1_000L))
        assertFalse(WarmBurstPolicy.canStart(1_000L, nowElapsedMs = 1_000L))
        assertFalse(WarmBurstPolicy.canStart(1_000L, nowElapsedMs = 45_999L))
        assertTrue(WarmBurstPolicy.canStart(1_000L, nowElapsedMs = 46_000L))
        // Clock going backwards never allows a restart.
        assertFalse(WarmBurstPolicy.canStart(46_000L, nowElapsedMs = 45_999L))
    }

    @Test
    fun `warm burst stops early only on a fresh fix at or under eight meters`() {
        val now = baseNanos + 1_000_000_000L
        assertTrue(WarmBurstPolicy.isEarlyStopFix(fix(accuracy = 8.0f, elapsedNanos = now), now))
        assertTrue(WarmBurstPolicy.isEarlyStopFix(fix(accuracy = 4.5f, elapsedNanos = now), now))
        assertFalse(WarmBurstPolicy.isEarlyStopFix(fix(accuracy = 8.01f, elapsedNanos = now), now))
        assertFalse(WarmBurstPolicy.isEarlyStopFix(fix(accuracy = null, elapsedNanos = now), now))
        // Older than the 4 s freshness window is ignored.
        val stale = fix(accuracy = 5f, elapsedNanos = now - 5_000_000_000L)
        assertFalse(WarmBurstPolicy.isEarlyStopFix(stale, now))
        // Invalid coordinate is ignored even if the accuracy is good.
        assertFalse(
            WarmBurstPolicy.isEarlyStopFix(
                fix(accuracy = 5f, elapsedNanos = now, lat = 0.0, lng = 0.0),
                now,
            ),
        )
    }

    @Test
    fun `warm cache stores fresh valid fixes with a timestamp`() {
        val now = baseNanos + 2_000_000_000L
        val fresh = fix(accuracy = 10f, elapsedNanos = now - 1_000_000_000L)
        val cached = WarmBurstPolicy.cacheIfFresh(fresh, now)
        assertNotNull(cached)
        assertEquals(now, cached!!.cachedAtElapsedRealtimeNanos)
        assertSame(fresh, cached.fix)

        assertNull(
            WarmBurstPolicy.cacheIfFresh(
                fix(accuracy = 10f, elapsedNanos = now - 6_000_000_000L),
                now,
            ),
        )
        assertNull(WarmBurstPolicy.cacheIfFresh(fix(accuracy = 0f, elapsedNanos = now), now))
        assertNull(WarmBurstPolicy.cacheIfFresh(fix(accuracy = Float.NaN, elapsedNanos = now), now))
        assertNull(WarmBurstPolicy.cacheIfFresh(fix(accuracy = null, elapsedNanos = now), now))
    }

    @Test
    fun `warm cache enables instant capture only within fifteen seconds and twelve meters`() {
        val now = baseNanos + 20_000_000_000L
        val fresh = fix(accuracy = 12.0f, elapsedNanos = now - 1_000_000_000L)
        val cache = WarmFixCache(fix = fresh, cachedAtElapsedRealtimeNanos = now - 2_000_000_000L)
        assertTrue(WarmBurstPolicy.canInstantCapture(cache, now))
        assertSame(fresh, WarmBurstPolicy.instantFix(cache, now))

        val tooCoarse = cache.copy(fix = fresh.copy(accuracyMeters = 12.01f))
        assertFalse(WarmBurstPolicy.canInstantCapture(tooCoarse, now))
        assertNull(WarmBurstPolicy.instantFix(tooCoarse, now))

        // Cache timestamp at the exact 15 s boundary is still allowed; 15.001 s is not.
        val boundary = cache.copy(
            fix = fresh.copy(elapsedRealtimeNanos = now - 15_000_000_000L),
            cachedAtElapsedRealtimeNanos = now - 15_000_000_000L,
        )
        assertTrue(WarmBurstPolicy.canInstantCapture(boundary, now))
        val expired = boundary.copy(cachedAtElapsedRealtimeNanos = now - 15_001_000_000L)
        assertFalse(WarmBurstPolicy.canInstantCapture(expired, now))

        // The fix measurement itself must also be freshly within 15 s.
        val oldMeasurement = cache.copy(fix = fresh.copy(elapsedRealtimeNanos = now - 15_500_000_000L))
        assertFalse(WarmBurstPolicy.canInstantCapture(oldMeasurement, now))
        assertFalse(WarmBurstPolicy.canInstantCapture(null, now))
    }

    // ---- Fast 12 s spinner + 5 s fallback entry (Task 2) ----

    @Test
    fun `fast capture accepts a single fresh fix at or under ten meters immediately`() {
        val now = baseNanos + 10_000_000_000L
        val good = fix(accuracy = 10.0f, elapsedNanos = now - 500_000_000L)
        assertSame(
            good,
            FastCapturePolicy.selectAcceptedFix(listOf(good), elapsedMs = 0L, nowElapsedRealtimeNanos = now),
        )
        val coarse = fix(accuracy = 10.01f, elapsedNanos = now - 500_000_000L)
        assertNull(
            FastCapturePolicy.selectAcceptedFix(
                listOf(coarse),
                elapsedMs = 1_000L,
                nowElapsedRealtimeNanos = now,
            ),
        )
        // Stale fixes never satisfy acceptance.
        val stale = fix(accuracy = 5f, elapsedNanos = now - 5_000_000_000L)
        assertNull(
            FastCapturePolicy.selectAcceptedFix(listOf(stale), elapsedMs = 0L, nowElapsedRealtimeNanos = now),
        )
    }

    @Test
    fun `fast capture accepts two converged fresh fixes at or under twelve meters`() {
        val now = baseNanos + 10_000_000_000L
        // ~1.1 m latitude delta: well within the 6 m convergence spread.
        val first = fix(accuracy = 12.0f, elapsedNanos = now - 2_000_000_000L, lat = 23.810332)
        val second = fix(accuracy = 11.5f, elapsedNanos = now - 1_000_000_000L, lat = 23.810342)
        val accepted = FastCapturePolicy.selectAcceptedFix(
            listOf(first, second),
            elapsedMs = 1_000L,
            nowElapsedRealtimeNanos = now,
        )
        assertNotNull(accepted)
        // The merged pair is closer to both fixes than either raw edge.
        assertTrue(accepted!!.accuracyMeters!! <= 12.0f)

        // Too far apart (~11 m) ⇒ not converged; before 5 s neither is accepted.
        val farApart = fix(accuracy = 11.5f, elapsedNanos = now - 1_000_000_000L, lat = 23.810432)
        assertNull(
            FastCapturePolicy.selectAcceptedFix(
                listOf(first, farApart),
                elapsedMs = 1_000L,
                nowElapsedRealtimeNanos = now,
            ),
        )
        // Fixes individually above 12 m never form a converged pair.
        val aboveTwelve = first.copy(accuracyMeters = 12.5f)
        val aboveTwelve2 = second.copy(accuracyMeters = 12.5f)
        assertNull(
            FastCapturePolicy.selectAcceptedFix(
                listOf(aboveTwelve, aboveTwelve2),
                elapsedMs = 4_999L,
                nowElapsedRealtimeNanos = now,
            ),
        )
    }

    @Test
    fun `fast capture opens the form at five seconds with any usable fix up to twenty-five meters`() {
        val now = baseNanos + 10_000_000_000L
        val twenty = fix(accuracy = 20.0f, elapsedNanos = now - 1_000_000_000L)
        assertNull(
            FastCapturePolicy.selectAcceptedFix(
                listOf(twenty),
                elapsedMs = 4_999L,
                nowElapsedRealtimeNanos = now,
            ),
        )
        assertSame(
            twenty,
            FastCapturePolicy.selectAcceptedFix(
                listOf(twenty),
                elapsedMs = 5_000L,
                nowElapsedRealtimeNanos = now,
            ),
        )
        val twentyFive = twenty.copy(accuracyMeters = 25.0f)
        assertSame(
            twentyFive,
            FastCapturePolicy.selectAcceptedFix(
                listOf(twentyFive),
                elapsedMs = 6_000L,
                nowElapsedRealtimeNanos = now,
            ),
        )
        val tooCoarse = twenty.copy(accuracyMeters = 25.01f)
        assertNull(
            FastCapturePolicy.selectAcceptedFix(
                listOf(tooCoarse),
                elapsedMs = 11_000L,
                nowElapsedRealtimeNanos = now,
            ),
        )
        // At 5 s the best fresh fix is chosen when several are usable.
        val coarse = twenty.copy(accuracyMeters = 24f)
        val better = twenty.copy(
            accuracyMeters = 16f,
            elapsedRealtimeNanos = now - 500_000_000L,
        )
        assertSame(
            better,
            FastCapturePolicy.selectAcceptedFix(
                listOf(coarse, better),
                elapsedMs = 5_000L,
                nowElapsedRealtimeNanos = now,
            ),
        )
    }

    @Test
    fun `capture spinner is capped at twelve seconds with no usable fix`() {
        assertFalse(FastCapturePolicy.isSpinnerCapped(11_999L))
        assertTrue(FastCapturePolicy.isSpinnerCapped(12_000L))
        assertEquals(12_000L, FastCapturePolicy.MAX_WAIT_MS)
        assertNull(
            FastCapturePolicy.selectAcceptedFix(
                emptyList(),
                elapsedMs = 12_000L,
                nowElapsedRealtimeNanos = baseNanos,
            ),
        )
    }

    // ---- Live draft refinement (Task 2) ----

    @Test
    fun `refinement accepts only a strictly better fix half a meter beyond current`() {
        assertTrue(DraftRefinementPolicy.shouldAccept(11.49f, 12.0f))
        assertFalse(DraftRefinementPolicy.shouldAccept(11.5f, 12.0f))
        assertFalse(DraftRefinementPolicy.shouldAccept(11.51f, 12.0f))
        assertFalse(DraftRefinementPolicy.shouldAccept(12.0f, 12.0f))
        assertFalse(DraftRefinementPolicy.shouldAccept(13.0f, 12.0f))
        // Any valid accuracy is an improvement over a missing/unknown baseline.
        assertTrue(DraftRefinementPolicy.shouldAccept(20f, null))
        assertTrue(DraftRefinementPolicy.shouldAccept(4f, 0f))
        // Invalid incoming accuracy is always rejected.
        assertFalse(DraftRefinementPolicy.shouldAccept(null, 12.0f))
        assertFalse(DraftRefinementPolicy.shouldAccept(Float.NaN, 12.0f))
        assertFalse(DraftRefinementPolicy.shouldAccept(0f, 12.0f))
        assertFalse(DraftRefinementPolicy.shouldAccept(-3f, 12.0f))
        assertFalse(DraftRefinementPolicy.shouldAccept(Float.POSITIVE_INFINITY, 12.0f))
    }

    @Test
    fun `refinement stops on manual adjust save close pause five point five meters or fifteen seconds`() {
        assertEquals(15_000L, DraftRefinementPolicy.STREAM_DURATION_MS)
        assertFalse(DraftRefinementPolicy.shouldStop(14_999L, accuracyMeters = 8f))
        assertTrue(DraftRefinementPolicy.shouldStop(15_000L, accuracyMeters = 8f))
        assertTrue(
            DraftRefinementPolicy.shouldStop(
                1_000L,
                accuracyMeters = 8f,
                manuallyAdjusted = true,
            ),
        )
        assertTrue(
            DraftRefinementPolicy.shouldStop(
                1_000L,
                accuracyMeters = 8f,
                savedOrClosed = true,
            ),
        )
        assertTrue(
            DraftRefinementPolicy.shouldStop(
                1_000L,
                accuracyMeters = 8f,
                paused = true,
            ),
        )
        assertTrue(DraftRefinementPolicy.shouldStop(1_000L, accuracyMeters = 5.5f))
        assertTrue(DraftRefinementPolicy.shouldStop(1_000L, accuracyMeters = 4.9f))
        assertFalse(DraftRefinementPolicy.shouldStop(1_000L, accuracyMeters = 5.51f))
        assertFalse(DraftRefinementPolicy.shouldStop(1_000L, accuracyMeters = null))
    }

    @Test
    fun `refinement locks the pill at six meters or at the fifteen second cap`() {
        assertTrue(DraftRefinementPolicy.shouldDisplayLocked(6.0f, capReached = false))
        assertTrue(DraftRefinementPolicy.shouldDisplayLocked(5.6f, capReached = false))
        assertFalse(DraftRefinementPolicy.shouldDisplayLocked(6.01f, capReached = false))
        assertTrue(DraftRefinementPolicy.shouldDisplayLocked(20f, capReached = true))
        assertTrue(DraftRefinementPolicy.shouldDisplayLocked(null, capReached = true))
        assertFalse(DraftRefinementPolicy.shouldDisplayLocked(null, capReached = false))
        assertTrue(DraftRefinementPolicy.isStopAccuracy(5.5f))
        assertFalse(DraftRefinementPolicy.isStopAccuracy(5.51f))
        assertTrue(DraftRefinementPolicy.shouldStart(null))
        assertTrue(DraftRefinementPolicy.shouldStart(6.0f))
        assertFalse(DraftRefinementPolicy.shouldStart(5.5f))
    }
}
