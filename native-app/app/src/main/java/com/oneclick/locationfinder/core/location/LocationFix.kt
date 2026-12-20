package com.oneclick.locationfinder.core.location

/**
 * One real location fix from the device. Built only from an Android
 * `Location`; this app never fabricates coordinates.
 *
 * @param accuracyMeters GPS accuracy radius in metres, null when the
 *   provider reported none.
 * @param source short provider label persisted with the record
 *   (e.g. "fused_gps", "gps", "network").
 * @param elapsedRealtimeNanos monotonic fix time (for freshness checks).
 * @param cn0DbHz median carrier-to-noise density of GNSS satellites used in
 *   the fix, when fresh satellite telemetry is available.
 * @param isMock true when Android reported the underlying location as a mock
 *   (API 31+ `Location.isMock`, older `isFromMockProvider`). Live capture
 *   never accepts mock fixes (v3.3.9).
 */
data class LocationFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float?,
    val source: String,
    val fixTimeMillis: Long,
    val elapsedRealtimeNanos: Long,
    val cn0DbHz: Double? = null,
    val isMock: Boolean = false,
    /**
     * v3.3.11: used-in-fix dual-frequency (L5/E5a/B2a, 1164-1189 MHz)
     * satellites associated with this fix when GNSS telemetry is fresh;
     * null on devices/APIs without L5 reporting (clean degradation).
     */
    val l5UsedCount: Int? = null,
)

object IndoorPrecision {
    const val ROOF_SNAP_ACCURACY_METERS = 8f
    const val WEAK_CN0_DB_HZ = 20.0

    fun shouldOfferRoofSnap(accuracyMeters: Float?, cn0DbHz: Double?): Boolean {
        val weakAccuracy = accuracyMeters != null &&
            accuracyMeters.isFinite() &&
            accuracyMeters > ROOF_SNAP_ACCURACY_METERS
        val weakSignal = cn0DbHz != null &&
            cn0DbHz.isFinite() &&
            cn0DbHz < WEAK_CN0_DB_HZ
        return weakAccuracy || weakSignal
    }
}

/**
 * Pure "which fix is best / good enough" rules, unit-tested without Android.
 *
 * Capture UX contract:
 * - A fix at or under [GOOD_ACCURACY_METERS] is accepted immediately — a good
 *   location must be captured as quickly as practical.
 * - Fixes worse than [ACCEPTABLE_ACCURACY_METERS] are only saved after the
 *   user confirms a clear low-accuracy warning.
 * - While waiting, a newer fix replaces the best one only when it is not
 *   dramatically worse, and a much more accurate fix always wins.
 */
object BestFixSelector {
    const val GOOD_ACCURACY_METERS = 50f
    const val ACCEPTABLE_ACCURACY_METERS = 100f

    /** How long a cached fix may be reused as the fast path. */
    const val FAST_PATH_MAX_AGE_MS = 60_000L

    /** Older than this, a cached fix is stale and never silently reused. */
    const val LAST_RESORT_MAX_AGE_MS = 5 * 60_000L

    fun isGood(fix: LocationFix): Boolean {
        val acc = fix.accuracyMeters ?: return false
        return acc.isFinite() && acc <= GOOD_ACCURACY_METERS
    }

    fun isAcceptable(fix: LocationFix): Boolean {
        val acc = fix.accuracyMeters ?: return false
        return acc.isFinite() && acc <= ACCEPTABLE_ACCURACY_METERS
    }

    fun accuracyOf(fix: LocationFix): Float = fix.accuracyMeters ?: Float.POSITIVE_INFINITY

    /**
     * True when [candidate] should replace [currentBest] while acquisition
     * is running. Accuracy first, but a fresh fix that is at most ~50% worse
     * beats an old one — recency matters indoors/at a customer site.
     */
    fun isBetter(candidate: LocationFix, currentBest: LocationFix?): Boolean {
        if (currentBest == null) return true
        val candAcc = accuracyOf(candidate)
        val bestAcc = accuracyOf(currentBest)
        if (candAcc <= bestAcc * 0.7f) return true
        val ageDiffMs =
            (candidate.elapsedRealtimeNanos - currentBest.elapsedRealtimeNanos) / 1_000_000L
        if (ageDiffMs > 10_000L && candAcc <= bestAcc * 1.5f) return true
        if (ageDiffMs > 0 && candAcc <= bestAcc) return true
        return false
    }

    /** Age of a fix in ms against a monotonic "now" (same clock as the fix). */
    fun ageMillis(fix: LocationFix, nowElapsedRealtimeNanos: Long): Long =
        ((nowElapsedRealtimeNanos - fix.elapsedRealtimeNanos) / 1_000_000L).coerceAtLeast(0L)
}
