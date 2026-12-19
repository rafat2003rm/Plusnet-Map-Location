package com.oneclick.locationfinder.core.location

import com.oneclick.locationfinder.core.common.GeoDistance
import com.oneclick.locationfinder.core.common.Validation
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * One converged pinpoint estimate produced by [RollingPinpointBuffer].
 * [fix] carries the weighted latitude/longitude and the honest refined
 * accuracy; [satellitesUsed] is the latest GNSS `usedInFix` count reported
 * alongside the samples (null when no GNSS telemetry has arrived yet).
 */
data class PinpointEstimate(
    val fix: LocationFix,
    val satellitesUsed: Int?,
    val sampleCount: Int,
) {
    val latitude: Double get() = fix.latitude
    val longitude: Double get() = fix.longitude
    val accuracyMeters: Float get() = fix.accuracyMeters ?: Float.POSITIVE_INFINITY
    val latestElapsedRealtimeNanos: Long get() = fix.elapsedRealtimeNanos
}

/**
 * Pure rolling pinpoint buffer (v3.3.10 foreground hot-lock engine).
 *
 * Keeps only the latest fresh (age <= [WINDOW_MS]) valid non-mock fixes, at
 * most [MAX_SAMPLES]. A new sample that jumps more than
 * [OUTLIER_RADIUS_METERS] from the rolling 2-D median is rejected as a spike
 * outlier once at least 3 samples exist. The pinpoint coordinate is the
 * C/N0 + inverse-variance weighted average
 * (`w = max(cn0, 15)^2 / max(accuracy, 1)^2`, neutral C/N0 when unknown), and
 * the reported accuracy is the weighted RMS sigma clamped to
 * `[MIN_REFINED_ACCURACY_METERS, median sigma]` — averaging never claims a
 * wildly better radius than the samples themselves reported.
 *
 * [isPinpointReady] is true only for a converged estimate that is fresh
 * (latest sample aged <= [READY_MAX_AGE_MS]) with accuracy
 * <= [READY_MAX_ACCURACY_METERS]. No Android imports: JVM-unit-testable.
 * All entry points are synchronized — fused, GPS and GNSS callbacks may
 * arrive on the main looper while the ViewModel reads on the same thread,
 * but the guard keeps the buffer safe regardless.
 */
class RollingPinpointBuffer {

    companion object {
        const val MAX_SAMPLES = 6
        const val WINDOW_MS = 8_000L
        const val READY_MAX_AGE_MS = 6_000L
        const val READY_MAX_ACCURACY_METERS = 8.5f
        const val OUTLIER_RADIUS_METERS = 15.0
        const val CONVERGED_PAIR_MAX_METERS = 5.0
        const val MIN_REFINED_ACCURACY_METERS = 1.5f
        private const val DEFAULT_SIGMA_METERS = 25.0
        private const val NEUTRAL_CN0_DB_HZ = 15.0
    }

    private val samples = ArrayDeque<LocationFix>()

    @Volatile
    private var lastSatellitesUsed: Int? = null

    /** Latest used-in-fix satellite count reported to the buffer, if any. */
    val satellitesUsed: Int?
        get() = lastSatellitesUsed

    @Synchronized
    fun updateSatellitesUsed(usedInFix: Int?) {
        if (usedInFix != null) lastSatellitesUsed = usedInFix
    }

    /** Alias kept for call-site readability (`setSatellitesUsed(11)`). */
    fun setSatellitesUsed(usedInFix: Int?) = updateSatellitesUsed(usedInFix)

    fun weightFor(fix: LocationFix): Double {
        val cn0 = fix.cn0DbHz?.takeIf { it.isFinite() } ?: NEUTRAL_CN0_DB_HZ
        val signalFactor = max(cn0, NEUTRAL_CN0_DB_HZ)
        val sigma = max(rawSigmaMeters(fix), 1.0)
        return signalFactor.pow(2) / sigma.pow(2)
    }

    private fun rawSigmaMeters(fix: LocationFix): Double {
        val accuracy = fix.accuracyMeters?.toDouble() ?: return DEFAULT_SIGMA_METERS
        return if (accuracy.isFinite() && accuracy > 0.0) accuracy else DEFAULT_SIGMA_METERS
    }

    private fun isValidSample(fix: LocationFix): Boolean {
        if (fix.isMock) return false
        if (!Validation.isValidCoordinate(fix.latitude, fix.longitude)) return false
        if (fix.elapsedRealtimeNanos <= 0L) return false
        val accuracy = fix.accuracyMeters
        return accuracy == null || (accuracy.isFinite() && accuracy > 0f)
    }

    /**
     * Offers one fix to the rolling window and returns the converged
     * estimate afterwards (or the estimate of the samples already held when
     * the new fix is stale/invalid/a spike outlier, or null when empty).
     */
    @Synchronized
    fun offer(
        fix: LocationFix,
        satellitesUsed: Int? = null,
        nowElapsedRealtimeNanos: Long = fix.elapsedRealtimeNanos,
    ): PinpointEstimate? {
        if (satellitesUsed != null) lastSatellitesUsed = satellitesUsed
        if (!isValidSample(fix)) return computeEstimateLocked()
        if (BestFixSelector.ageMillis(fix, nowElapsedRealtimeNanos) > WINDOW_MS) {
            return computeEstimateLocked()
        }
        val reference = max(nowElapsedRealtimeNanos, fix.elapsedRealtimeNanos)
        pruneLocked(reference)
        if (samples.size >= 3) {
            val medianLat = PrecisionFixAverager.median(samples.map { it.latitude })
            val medianLng = PrecisionFixAverager.median(samples.map { it.longitude })
            val jump = GeoDistance.distanceMeters(
                fix.latitude, fix.longitude, medianLat, medianLng,
            )
            if (jump > OUTLIER_RADIUS_METERS) return computeEstimateLocked()
        }
        samples.addLast(fix)
        val sorted = samples.sortedBy { it.elapsedRealtimeNanos }
        samples.clear()
        samples.addAll(sorted)
        while (samples.size > MAX_SAMPLES) samples.removeFirst()
        pruneLocked(reference)
        return computeEstimateLocked()
    }

    /** Alias for [offer]. */
    fun addFix(
        fix: LocationFix,
        satellitesUsed: Int? = null,
        nowElapsedRealtimeNanos: Long = fix.elapsedRealtimeNanos,
    ): PinpointEstimate? = offer(fix, satellitesUsed, nowElapsedRealtimeNanos)

    /** Current converged estimate after pruning samples older than the window. */
    @Synchronized
    fun estimate(nowElapsedRealtimeNanos: Long): PinpointEstimate? {
        pruneLocked(nowElapsedRealtimeNanos)
        return computeEstimateLocked()
    }

    /** True when a fresh (<= [READY_MAX_AGE_MS]) estimate is at/below 8.5 m. */
    @Synchronized
    fun isPinpointReady(nowElapsedRealtimeNanos: Long): Boolean {
        val estimate = estimate(nowElapsedRealtimeNanos) ?: return false
        if (estimate.accuracyMeters > READY_MAX_ACCURACY_METERS) return false
        val ageMs = BestFixSelector.ageMillis(
            estimate.fix, nowElapsedRealtimeNanos,
        )
        return ageMs <= READY_MAX_AGE_MS
    }

    /**
     * True when the two newest distinct fresh samples sit within
     * [maxSpreadMeters] of each other (the capture fast-lock pair rule).
     */
    @Synchronized
    fun hasConvergedPair(
        nowElapsedRealtimeNanos: Long,
        maxSpreadMeters: Double = CONVERGED_PAIR_MAX_METERS,
    ): Boolean {
        pruneLocked(nowElapsedRealtimeNanos)
        if (samples.size < 2) return false
        val second = samples[samples.size - 2]
        val latest = samples[samples.size - 1]
        if (latest.elapsedRealtimeNanos <= second.elapsedRealtimeNanos) return false
        val spread = GeoDistance.distanceMeters(
            second.latitude, second.longitude, latest.latitude, latest.longitude,
        )
        return spread <= maxSpreadMeters
    }

    @Synchronized
    fun latestFix(nowElapsedRealtimeNanos: Long): LocationFix? {
        pruneLocked(nowElapsedRealtimeNanos)
        return samples.lastOrNull()
    }

    @Synchronized
    fun sampleCount(nowElapsedRealtimeNanos: Long): Int {
        pruneLocked(nowElapsedRealtimeNanos)
        return samples.size
    }

    @Synchronized
    fun snapshot(nowElapsedRealtimeNanos: Long): List<LocationFix> {
        pruneLocked(nowElapsedRealtimeNanos)
        return samples.toList()
    }

    @Synchronized
    fun clear() {
        samples.clear()
        lastSatellitesUsed = null
    }

    private fun pruneLocked(referenceElapsedRealtimeNanos: Long) {
        samples.removeAll { sample ->
            BestFixSelector.ageMillis(sample, referenceElapsedRealtimeNanos) > WINDOW_MS
        }
    }

    private fun computeEstimateLocked(): PinpointEstimate? {
        if (samples.isEmpty()) return null
        var sumWeight = 0.0
        var sumLatitude = 0.0
        var sumLongitude = 0.0
        var sumWeightedSigmaSquared = 0.0
        val sigmas = DoubleArray(samples.size)
        samples.forEachIndexed { index, fix ->
            val sigma = max(rawSigmaMeters(fix), 1.0)
            sigmas[index] = rawSigmaMeters(fix)
            val weight = weightFor(fix)
            sumWeight += weight
            sumLatitude += weight * fix.latitude
            sumLongitude += weight * fix.longitude
            sumWeightedSigmaSquared += weight * sigma * sigma
        }
        if (sumWeight <= 0.0 || !sumWeight.isFinite()) return null
        val refinedAccuracy = if (samples.size == 1) {
            sigmas[0]
        } else {
            val weightedRms = sqrt(sumWeightedSigmaSquared / sumWeight)
            val medianSigma = PrecisionFixAverager.median(sigmas.toList())
            val upperBound = max(medianSigma, MIN_REFINED_ACCURACY_METERS.toDouble())
            weightedRms.coerceIn(MIN_REFINED_ACCURACY_METERS.toDouble(), upperBound)
        }
        val latest = samples.maxByOrNull { it.elapsedRealtimeNanos } ?: samples.last()
        val estimateFix = LocationFix(
            latitude = sumLatitude / sumWeight,
            longitude = sumLongitude / sumWeight,
            accuracyMeters = refinedAccuracy.toFloat(),
            source = PrecisionFixAverager.averagedSource(samples.toList()),
            fixTimeMillis = latest.fixTimeMillis,
            elapsedRealtimeNanos = latest.elapsedRealtimeNanos,
            cn0DbHz = samples.mapNotNull { it.cn0DbHz }
                .takeIf { it.isNotEmpty() }
                ?.let { PrecisionFixAverager.median(it) },
            isMock = false,
        )
        return PinpointEstimate(
            fix = estimateFix,
            satellitesUsed = lastSatellitesUsed,
            sampleCount = samples.size,
        )
    }
}

/**
 * Pure direct-capture lock rules (v3.3.10): instant hot-lock entry, the
 * bounded precision-tighten window, and the 5 s best-available fallback.
 * Permission-denied and Location-OFF are handled by the caller before this
 * policy is consulted — there is intentionally no "no fix" failure here.
 */
object DirectCapturePolicy {
    const val MAX_TIGHTEN_MS = 5_000L
    const val PINPOINT_MAX_ACCURACY_METERS = 8.5f
    const val PINPOINT_MAX_AGE_MS = 6_000L
    const val CONVERGED_PAIR_MAX_METERS = 5.0

    /** True when [estimate] alone is a fresh pinpoint fix (Path A). */
    fun isFreshPinpoint(estimate: PinpointEstimate?, estimateAgeMs: Long): Boolean =
        estimate != null &&
            estimateAgeMs <= PINPOINT_MAX_AGE_MS &&
            estimate.accuracyMeters.isFinite() &&
            estimate.accuracyMeters <= PINPOINT_MAX_ACCURACY_METERS

    /**
     * True when a warming capture should lock and open the PPPoE review
     * sheet now: pinpoint-ready, or a converged pair, or the 5 s cap with
     * any estimate available (never a dead-end while a fix exists).
     */
    fun shouldLock(
        estimate: PinpointEstimate?,
        estimateAgeMs: Long,
        hasConvergedPair: Boolean,
        elapsedMs: Long,
    ): Boolean {
        if (isFreshPinpoint(estimate, estimateAgeMs)) return true
        if (hasConvergedPair && estimate != null) return true
        return elapsedMs >= MAX_TIGHTEN_MS && estimate != null
    }

    /** Best available coordinate at the cap: buffer estimate wins. */
    fun fallbackFix(estimate: PinpointEstimate?, cascadeFix: LocationFix?): LocationFix? {
        val fromBuffer = estimate?.fix
        if (fromBuffer != null && LiveCapturePolicy.isUsableLiveFix(fromBuffer)) {
            return fromBuffer
        }
        return cascadeFix?.takeIf { LiveCapturePolicy.isUsableLiveFix(it) }
    }
}
