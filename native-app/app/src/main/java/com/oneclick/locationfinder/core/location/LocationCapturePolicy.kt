package com.oneclick.locationfinder.core.location

/**
 * Unified accuracy tier used everywhere in the capture UI (progress dialog,
 * draft form header, roof-snap highlight) — v3.3.8.
 *
 * <= 8.0 m  : [AccuracyTier.HIGH]         green  "High precision"
 * 8.1..15.0 : [AccuracyTier.FAIR]         amber  "Fair accuracy — refining / check map"
 * > 15.0 m  : [AccuracyTier.INDOOR_DRIFT] amber/red "Indoor drift — pinpoint on Satellite Map"
 */
enum class AccuracyTier { HIGH, FAIR, INDOOR_DRIFT }

object AccuracyTierPolicy {
    const val HIGH_MAX_METERS = 8.0f
    const val FAIR_MAX_METERS = 15.0f

    fun tier(accuracyMeters: Float?): AccuracyTier = when {
        accuracyMeters == null || !accuracyMeters.isFinite() -> AccuracyTier.INDOOR_DRIFT
        accuracyMeters <= HIGH_MAX_METERS -> AccuracyTier.HIGH
        accuracyMeters <= FAIR_MAX_METERS -> AccuracyTier.FAIR
        else -> AccuracyTier.INDOOR_DRIFT
    }

    fun isHighPrecision(accuracyMeters: Float?): Boolean =
        tier(accuracyMeters) == AccuracyTier.HIGH

    fun shouldHighlightRoofSnap(accuracyMeters: Float?): Boolean =
        tier(accuracyMeters) == AccuracyTier.INDOOR_DRIFT
}

/**
 * Pure rules for live draft refinement while the PPPoE form is open
 * (v3.3.10: silent tightening from the hot-lock buffer, up to 12 s).
 *
 * - Only strictly better fixes are accepted: newAccuracy < current - 0.5 m.
 * - Bounded to 12 s; starts only when the draft accuracy is missing or
 *   > 6.0 m.
 * - Stops immediately on manual pin adjust, Save/close, ON_PAUSE, accuracy
 *   <= 5.5 m, or the 12 s cap.
 * - The header pill displays "Precision locked" at <= 6 m or at the cap.
 */
object DraftRefinementPolicy {
    const val STREAM_DURATION_MS = 12_000L
    const val START_ACCURACY_METERS = 6.0f
    const val UPDATE_INTERVAL_MS = 1_000L
    const val MIN_IMPROVEMENT_METERS = 0.5f
    const val STOP_ACCURACY_METERS = 5.5f
    const val LOCKED_DISPLAY_ACCURACY_METERS = 6.0f

    fun shouldAccept(
        newAccuracyMeters: Float?,
        currentAccuracyMeters: Float?,
    ): Boolean {
        if (newAccuracyMeters == null || !newAccuracyMeters.isFinite() || newAccuracyMeters <= 0f) {
            return false
        }
        val current = currentAccuracyMeters
        if (current == null || !current.isFinite() || current <= 0f) return true
        return newAccuracyMeters < current - MIN_IMPROVEMENT_METERS
    }

    fun isStopAccuracy(accuracyMeters: Float?): Boolean =
        accuracyMeters != null &&
            accuracyMeters.isFinite() &&
            accuracyMeters <= STOP_ACCURACY_METERS

    fun shouldDisplayLocked(
        accuracyMeters: Float?,
        capReached: Boolean,
    ): Boolean {
        if (capReached) return true
        return accuracyMeters != null &&
            accuracyMeters.isFinite() &&
            accuracyMeters <= LOCKED_DISPLAY_ACCURACY_METERS
    }

    fun shouldStop(
        elapsedMs: Long,
        accuracyMeters: Float?,
        manuallyAdjusted: Boolean = false,
        savedOrClosed: Boolean = false,
        paused: Boolean = false,
    ): Boolean =
        manuallyAdjusted ||
            savedOrClosed ||
            paused ||
            isStopAccuracy(accuracyMeters) ||
            elapsedMs >= STREAM_DURATION_MS

    fun shouldStart(initialAccuracyMeters: Float?): Boolean {
        if (initialAccuracyMeters == null || !initialAccuracyMeters.isFinite()) return true
        return initialAccuracyMeters > START_ACCURACY_METERS
    }
}
