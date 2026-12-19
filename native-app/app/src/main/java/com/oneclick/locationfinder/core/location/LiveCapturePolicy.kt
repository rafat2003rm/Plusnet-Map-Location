package com.oneclick.locationfinder.core.location

import com.oneclick.locationfinder.core.common.Validation

/**
 * Pure instant-capture rules (v3.3.9, retained for v3.3.10 direct capture).
 *
 * Root cause fixed here: v3.3.8's strict gates (4 s fix age, <=12 m warm-cache
 * rejection, <=25 m 5 s fallback, 12 s hard failure) threw away perfectly
 * valid stationary indoor FusedLocationProvider fixes (often 15-35 m or
 * 5-20 s old indoors) and dead-ended in "No GPS fix found" even while Home
 * showed a live GPS fix. The capture path therefore trusts
 * FusedLocationProvider directly: every valid non-mock streamed fix is
 * usable. v3.3.10 feeds those fixes into the foreground hot-lock buffer and
 * persists the pinpoint directly (no live map sheet); this file keeps the
 * usability rule and the immediate-fix cascade used as the 5 s fallback.
 */
object LiveCapturePolicy {
    /** Persisted gpsSource for a foreground hot-lock pinpoint capture. */
    const val SOURCE_FUSED_GPS = "fused_gps"

    /** Persisted gpsSource when the technician drags the pin themselves. */
    const val SOURCE_MANUAL_PIN = "manual_pin"

    /**
     * A streamed fix is usable for the live blue dot / auto-follow the moment
     * it arrives: valid coordinate, not a mock, sane timestamp, sane accuracy
     * when present. Deliberately NO freshness window and NO accuracy ceiling —
     * a 35 m indoor fix that is 20 s old still centres the map (and can be
     * refined by the next fix or by dragging the pin).
     */
    fun isUsableLiveFix(fix: LocationFix): Boolean {
        if (fix.isMock) return false
        if (!Validation.isValidCoordinate(fix.latitude, fix.longitude)) return false
        if (fix.elapsedRealtimeNanos <= 0L) return false
        val accuracy = fix.accuracyMeters
        return accuracy == null || (accuracy.isFinite() && accuracy > 0f)
    }
}

/**
 * Initial-fix cascade (v3.3.9), evaluated in strict priority order at the
 * instant Capture is tapped:
 *
 * 1. in-memory current / warm fix aged <= 60 s (ANY valid accuracy — indoor
 *    15-40 m fixes are welcome, never rejected),
 * 2. FusedLocationProviderClient.lastLocation,
 * 3. FusedLocationProviderClient.getCurrentLocation (maxUpdateAge 30 s,
 *    duration 3 s — the provider enforces those bounds),
 * 4. platform LocationManager last-known (GPS, then NETWORK).
 *
 * The first usable candidate inside the age window wins; accuracy never
 * disqualifies a candidate at this stage because the live stream keeps
 * improving the fix while the map is already on screen.
 */
object ImmediateFixCascade {
    const val MAX_AGE_MS = 60_000L

    fun isWithinWindow(
        fix: LocationFix?,
        nowElapsedRealtimeNanos: Long,
        maxAgeMs: Long = MAX_AGE_MS,
    ): Boolean {
        if (fix == null || !LiveCapturePolicy.isUsableLiveFix(fix)) return false
        return BestFixSelector.ageMillis(fix, nowElapsedRealtimeNanos) <= maxAgeMs
    }

    /** Ordered-candidate form used by the provider (memory -> platform). */
    fun select(
        candidates: List<LocationFix?>,
        nowElapsedRealtimeNanos: Long,
        maxAgeMs: Long = MAX_AGE_MS,
    ): LocationFix? = candidates.firstOrNull { candidate ->
        isWithinWindow(candidate, nowElapsedRealtimeNanos, maxAgeMs)
    }

    /** Named-step form (memory, fused last, fused current, GPS, NETWORK). */
    fun select(
        memoryFix: LocationFix?,
        fusedLastLocation: LocationFix?,
        fusedCurrentLocation: LocationFix?,
        platformGpsFix: LocationFix?,
        platformNetworkFix: LocationFix?,
        nowElapsedRealtimeNanos: Long,
    ): LocationFix? = select(
        listOf(
            memoryFix,
            fusedLastLocation,
            fusedCurrentLocation,
            platformGpsFix,
            platformNetworkFix,
        ),
        nowElapsedRealtimeNanos,
    )
}
