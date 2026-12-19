package com.oneclick.locationfinder.core.location

import com.oneclick.locationfinder.core.common.Validation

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

/** Monotonic timestamped warm-location cache entry (v3.3.8). */
data class WarmFixCache(
    val fix: LocationFix,
    val cachedAtElapsedRealtimeNanos: Long,
)

/**
 * Pure rules for the bounded 10 s warm burst (v3.3.8):
 *
 * - Throttled to at most one launch per 45 s on Home/Map ON_RESUME.
 * - Stops immediately on the first fresh fix <= 8 m.
 * - Hard duration cap is 10 s (enforced by the provider request + timeout).
 * - A cached fix younger than 15 s and <= 12 m allows instant capture without
 *   showing the locating spinner.
 */
object WarmBurstPolicy {
    const val THROTTLE_INTERVAL_MS = 45_000L
    const val BURST_DURATION_MS = 10_000L
    const val UPDATE_INTERVAL_MS = 1_000L
    const val EARLY_STOP_ACCURACY_METERS = 8.0f
    const val INSTANT_CAPTURE_MAX_AGE_MS = 15_000L
    const val INSTANT_CAPTURE_MAX_ACCURACY_METERS = 12.0f

    fun canStart(lastStartElapsedMs: Long?, nowElapsedMs: Long): Boolean {
        if (lastStartElapsedMs == null) return true
        if (nowElapsedMs < lastStartElapsedMs) return false
        return nowElapsedMs - lastStartElapsedMs >= THROTTLE_INTERVAL_MS
    }

    fun isFreshFix(
        fix: LocationFix,
        nowElapsedRealtimeNanos: Long,
        maxAgeMs: Long = PrecisionFixAverager.MAX_FIX_AGE_MS,
    ): Boolean {
        if (!Validation.isValidCoordinate(fix.latitude, fix.longitude)) return false
        if (fix.elapsedRealtimeNanos <= 0L) return false
        val ageMs = BestFixSelector.ageMillis(fix, nowElapsedRealtimeNanos)
        return ageMs <= maxAgeMs
    }

    fun isEarlyStopFix(fix: LocationFix, nowElapsedRealtimeNanos: Long): Boolean {
        if (!isFreshFix(fix, nowElapsedRealtimeNanos)) return false
        val accuracy = fix.accuracyMeters ?: return false
        return accuracy.isFinite() && accuracy > 0f &&
            accuracy <= EARLY_STOP_ACCURACY_METERS
    }

    /** Returns a cache entry for a fresh valid fix, or null to ignore it. */
    fun cacheIfFresh(
        fix: LocationFix,
        nowElapsedRealtimeNanos: Long,
    ): WarmFixCache? {
        if (!isFreshFix(fix, nowElapsedRealtimeNanos)) return null
        val accuracy = fix.accuracyMeters ?: return null
        if (!accuracy.isFinite() || accuracy <= 0f) return null
        return WarmFixCache(fix = fix, cachedAtElapsedRealtimeNanos = nowElapsedRealtimeNanos)
    }

    fun cacheAgeMillis(cache: WarmFixCache, nowElapsedRealtimeNanos: Long): Long =
        BestFixSelector.ageMillis(
            cache.fix.copy(elapsedRealtimeNanos = cache.cachedAtElapsedRealtimeNanos),
            nowElapsedRealtimeNanos,
        )

    fun canInstantCapture(cache: WarmFixCache?, nowElapsedRealtimeNanos: Long): Boolean {
        if (cache == null) return false
        val fix = cache.fix
        if (!Validation.isValidCoordinate(fix.latitude, fix.longitude)) return false
        val accuracy = fix.accuracyMeters ?: return false
        if (!accuracy.isFinite() || accuracy <= 0f) return false
        if (accuracy > INSTANT_CAPTURE_MAX_ACCURACY_METERS) return false
        if (cacheAgeMillis(cache, nowElapsedRealtimeNanos) > INSTANT_CAPTURE_MAX_AGE_MS) return false
        val fixAgeMs = BestFixSelector.ageMillis(fix, nowElapsedRealtimeNanos)
        return fixAgeMs <= INSTANT_CAPTURE_MAX_AGE_MS
    }

    fun instantFix(cache: WarmFixCache?, nowElapsedRealtimeNanos: Long): LocationFix? =
        if (canInstantCapture(cache, nowElapsedRealtimeNanos)) cache?.fix else null
}

/**
 * Pure early-entry rules for the v3.3.8 capture spinner:
 *
 * - Immediate entry when one fresh fix is <= 10 m.
 * - Or when two fresh converged fixes are both <= 12 m (pairwise spread
 *   <= 6 m, distinct sample timestamps), returning their weighted average.
 * - At 5 s, any fresh fix <= 25 m opens the draft form immediately so live
 *   refinement can improve it while the technician types.
 * - The spinner is capped at 12 s; null means no usable fix.
 */
object FastCapturePolicy {
    const val MAX_WAIT_MS = 12_000L
    const val FALLBACK_ENTRY_AT_MS = 5_000L
    const val SINGLE_FIX_MAX_ACCURACY_METERS = 10.0f
    const val CONVERGED_PAIR_MAX_ACCURACY_METERS = 12.0f
    const val CONVERGED_PAIR_MAX_SPREAD_METERS = 6.0
    const val FALLBACK_MAX_ACCURACY_METERS = 25.0f

    fun freshFixes(
        samples: List<LocationFix>,
        nowElapsedRealtimeNanos: Long,
    ): List<LocationFix> = samples
        .filter { fix ->
            WarmBurstPolicy.isFreshFix(fix, nowElapsedRealtimeNanos) &&
                fix.accuracyMeters?.let { it.isFinite() && it > 0f } == true
        }
        .sortedBy { it.elapsedRealtimeNanos }
        .distinctBy { it.elapsedRealtimeNanos }

    private fun spreadMeters(a: LocationFix, b: LocationFix): Double =
        PrecisionFixAverager.distanceMeters(a, b)

    fun selectAcceptedFix(
        samples: List<LocationFix>,
        elapsedMs: Long,
        nowElapsedRealtimeNanos: Long,
    ): LocationFix? {
        val fresh = freshFixes(samples, nowElapsedRealtimeNanos)
        if (fresh.isEmpty()) return null

        // 1) Immediate: any fresh fix at or under 10 m (most recent wins).
        fresh.filter { fix ->
            fix.accuracyMeters!! <= SINGLE_FIX_MAX_ACCURACY_METERS
        }.maxByOrNull { it.elapsedRealtimeNanos }?.let { return it }

        // 2) Immediate: two fresh converged fixes at or under 12 m.
        val near = fresh.filter { fix ->
            fix.accuracyMeters!! <= CONVERGED_PAIR_MAX_ACCURACY_METERS
        }
        if (near.size >= 2) {
            for (i in near.lastIndex downTo 1) {
                val pair = near[i - 1] to near[i]
                if (spreadMeters(pair.first, pair.second) <= CONVERGED_PAIR_MAX_SPREAD_METERS) {
                    return PrecisionFixAverager.average(listOf(pair.first, pair.second))
                        ?: pair.second
                }
            }
        }

        // 3) At 5 s: any fresh fix <= 25 m opens the form + live refinement.
        if (elapsedMs >= FALLBACK_ENTRY_AT_MS) {
            fresh.filter { fix ->
                fix.accuracyMeters!! <= FALLBACK_MAX_ACCURACY_METERS
            }.minByOrNull { it.accuracyMeters!! }?.let { return it }
        }
        return null
    }

    fun isSpinnerCapped(elapsedMs: Long): Boolean = elapsedMs >= MAX_WAIT_MS
}

/**
 * Pure rules for live draft refinement while the PPPoE form is open.
 *
 * - Only strictly better fixes are accepted: newAccuracy < current - 0.5 m.
 * - Bounded to 15 s.
 * - Stops immediately on manual pin adjust, Save/close, ON_PAUSE, accuracy
 *   <= 5.5 m, or the 15 s cap.
 * - The header pill displays "Precision locked" at <= 6 m or at the cap.
 */
object DraftRefinementPolicy {
    const val STREAM_DURATION_MS = 15_000L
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

    fun shouldStart(initialAccuracyMeters: Float?): Boolean =
        !isStopAccuracy(initialAccuracyMeters)
}
