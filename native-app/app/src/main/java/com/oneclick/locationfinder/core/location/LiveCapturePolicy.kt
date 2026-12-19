package com.oneclick.locationfinder.core.location

import com.oneclick.locationfinder.core.common.Validation

/**
 * Pure v3.3.9 instant-live-capture rules.
 *
 * Root cause fixed here: v3.3.8's strict gates (4 s fix age, <=12 m warm-cache
 * rejection, <=25 m 5 s fallback, 12 s hard failure) threw away perfectly
 * valid stationary indoor FusedLocationProvider fixes (often 15-35 m or
 * 5-20 s old indoors) and dead-ended in "No GPS fix found" even while Home
 * showed a live GPS fix. The v3.3.9 capture path therefore trusts
 * FusedLocationProvider directly: every valid non-mock streamed fix is shown
 * live on the map, and the technician confirms it (or drags the pin) in one
 * tap. No age/accuracy rejection exists on this path.
 */
object LiveCapturePolicy {
    /** Stream interval requested from FusedLocationProvider during capture. */
    const val STREAM_INTERVAL_MS = 500L

    /** Persisted gpsSource when the technician confirms the live GPS fix. */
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

/**
 * What tapping "Confirm Location" persists: the exact map-center coordinate
 * (manual drag) or the live device fix (auto-follow), with the source label
 * stored in Room. Accuracy is null for a manual pin — the technician's thumb
 * on the roof/gate is the measurement, so a stale GPS radius must not lie in
 * the record.
 */
data class LiveCaptureConfirmation(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float?,
    val gpsSource: String,
    val liveFix: LocationFix?,
)

/**
 * Pure reducer behind the Instant Live Map Capture sheet (v3.3.9).
 *
 * - Starts auto-follow (`userPanned = false`): every accepted fresher fix
 *   moves both the blue dot and the map centre onto the improving GPS point.
 * - The instant the technician touches/drags the map, [onUserTouch] flips
 *   `userPanned = true`: fixes keep moving the blue dot but NEVER yank the
 *   map centre away from their finger again.
 * - [onRecenter] (my-location FAB) clears the override and snaps the centre
 *   back onto the latest live fix.
 * - [confirm] is 1-tap: manual pin coordinates + `manual_pin` when panned,
 *   otherwise the live fix itself + `fused_gps` with its real accuracy.
 *
 * There is intentionally no "no fix" failure state here: with no fix yet the
 * sheet simply shows "Locating…" (and lets the technician pan anywhere and
 * confirm manually). Confirmation only refuses an invalid coordinate or an
 * auto-follow confirm before any fix has ever arrived.
 */
class LiveCaptureState {
    var liveFix: LocationFix? = null
        private set

    var userPanned: Boolean = false
        private set

    /** Centre latitude in auto-follow (== liveFix) or last known centre. */
    var centerLatitude: Double? = null
        private set

    var centerLongitude: Double? = null
        private set

    /** Confirm is possible once a fix arrived OR the user grabbed the map. */
    val canConfirm: Boolean
        get() = liveFix != null || userPanned

    fun reset() {
        liveFix = null
        userPanned = false
        centerLatitude = null
        centerLongitude = null
    }

    /**
     * Accept a streamed/immediate fix. Returns false (state untouched) for
     * mock/invalid fixes and for fixes older than the one already shown
     * (a cached cascade result must never overwrite a fresher stream fix).
     */
    fun onFix(fix: LocationFix): Boolean {
        if (!LiveCapturePolicy.isUsableLiveFix(fix)) return false
        val current = liveFix
        if (current != null && fix.elapsedRealtimeNanos < current.elapsedRealtimeNanos) {
            return false
        }
        liveFix = fix
        if (!userPanned) {
            centerLatitude = fix.latitude
            centerLongitude = fix.longitude
        }
        return true
    }

    /** Technician touched/dragged the map: stop auto-following immediately. */
    fun onUserTouch() {
        userPanned = true
    }

    /** My-location FAB: drop the manual override, snap back to the live fix. */
    fun onRecenter() {
        userPanned = false
        liveFix?.let { fix ->
            centerLatitude = fix.latitude
            centerLongitude = fix.longitude
        }
    }

    /**
     * 1-tap confirm. [latitude]/[longitude] is the sheet's current polled map
     * centre; it is authoritative for a manual pin. In auto-follow the live
     * device fix itself is persisted (the centre tracks it exactly).
     */
    fun confirm(latitude: Double, longitude: Double): LiveCaptureConfirmation? {
        if (!Validation.isValidCoordinate(latitude, longitude)) return null
        if (userPanned) {
            return LiveCaptureConfirmation(
                latitude = latitude,
                longitude = longitude,
                accuracyMeters = null,
                gpsSource = LiveCapturePolicy.SOURCE_MANUAL_PIN,
                liveFix = liveFix,
            )
        }
        val fix = liveFix ?: return null
        return LiveCaptureConfirmation(
            latitude = fix.latitude,
            longitude = fix.longitude,
            accuracyMeters = fix.accuracyMeters,
            gpsSource = LiveCapturePolicy.SOURCE_FUSED_GPS,
            liveFix = fix,
        )
    }
}
