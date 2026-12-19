package com.oneclick.locationfinder.core.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM tests for the accuracy-tier and silent draft-refinement policy
 * layer (v3.3.8 tiers retained; v3.3.10 refinement tightened to 12 s and a
 * >6 m start rule). No Android classes are touched: everything here is plain
 * Kotlin rules. The v3.3.8 warm-burst / fast-spinner policies were removed
 * in v3.3.10 — their tests moved to [RollingPinpointBufferTest] (hot-lock
 * buffer) and the direct-capture rules in [DirectCapturePolicy].
 */
class LocationCapturePolicyTest {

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

    // ---- Silent draft refinement (v3.3.10: 12 s cap, >6 m start) ----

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
    fun `refinement stops on manual adjust save close pause five point five meters or twelve seconds`() {
        // v3.3.10: the silent tightening window shrank from 15 s to 12 s.
        assertEquals(12_000L, DraftRefinementPolicy.STREAM_DURATION_MS)
        assertFalse(DraftRefinementPolicy.shouldStop(11_999L, accuracyMeters = 8f))
        assertTrue(DraftRefinementPolicy.shouldStop(12_000L, accuracyMeters = 8f))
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
    fun `refinement locks the pill at six meters or at the twelve second cap`() {
        assertTrue(DraftRefinementPolicy.shouldDisplayLocked(6.0f, capReached = false))
        assertTrue(DraftRefinementPolicy.shouldDisplayLocked(5.6f, capReached = false))
        assertFalse(DraftRefinementPolicy.shouldDisplayLocked(6.01f, capReached = false))
        assertTrue(DraftRefinementPolicy.shouldDisplayLocked(20f, capReached = true))
        assertTrue(DraftRefinementPolicy.shouldDisplayLocked(null, capReached = true))
        assertFalse(DraftRefinementPolicy.shouldDisplayLocked(null, capReached = false))
        assertTrue(DraftRefinementPolicy.isStopAccuracy(5.5f))
        assertFalse(DraftRefinementPolicy.isStopAccuracy(5.51f))
    }

    @Test
    fun `v3_3_10 tightening starts only for missing accuracy or above six meters`() {
        // Unknown accuracy: tighten silently from the first estimate.
        assertTrue(DraftRefinementPolicy.shouldStart(null))
        assertTrue(DraftRefinementPolicy.shouldStart(Float.NaN))
        // v3.3.10 start rule: strictly above 6.0 m (was: above the 5.5 m
        // stop threshold in v3.3.8).
        assertEquals(6.0f, DraftRefinementPolicy.START_ACCURACY_METERS, 0.0f)
        assertFalse(DraftRefinementPolicy.shouldStart(6.0f))
        assertFalse(DraftRefinementPolicy.shouldStart(5.5f))
        assertFalse(DraftRefinementPolicy.shouldStart(4.0f))
        assertTrue(DraftRefinementPolicy.shouldStart(6.01f))
        assertTrue(DraftRefinementPolicy.shouldStart(13.0f))
    }
}
