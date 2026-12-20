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
    /** v3.3.11: latest used-in-fix L5-band satellite count, when reported. */
    val l5UsedCount: Int? = null,
    /** v3.3.11: motion state that fed the sensor-fused Kalman filter. */
    val motionState: MotionState = MotionState.UNKNOWN,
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

    /**
     * v3.3.11 sensor-fused 2D Kalman filter. Fed only when the caller
     * supplies a real [MotionState] (STATIONARY/MOVING from the motion
     * monitor); with `UNKNOWN` the buffer keeps the exact v3.3.10
     * C/N0 + inverse-variance weighted average, so sensor-less phones and
     * existing callers behave identically to before.
     */
    private val kalmanFilter = SensorFusedKalmanFilter()

    @Volatile
    private var lastMotionState: MotionState = MotionState.UNKNOWN

    @Volatile
    private var lastL5UsedCount: Int? = null

    /** Latest motion state offered to the buffer, if any. */
    val motionState: MotionState
        get() = lastMotionState

    /** Latest used-in-fix L5 satellite count reported to the buffer, if any. */
    val l5UsedCount: Int?
        get() = lastL5UsedCount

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

    fun weightFor(fix: LocationFix): Double = weightFor(fix, fix.l5UsedCount)

    /**
     * v3.3.11: the classic C/N0 + inverse-variance weight, plus the
     * dual-frequency bonus — a fix reporting at least two used L5
     * satellites is weighted 1.35x (L5 strongly resists multipath).
     */
    fun weightFor(fix: LocationFix, l5UsedCount: Int?): Double {
        val cn0 = fix.cn0DbHz?.takeIf { it.isFinite() } ?: NEUTRAL_CN0_DB_HZ
        val signalFactor = max(cn0, NEUTRAL_CN0_DB_HZ)
        val sigma = max(rawSigmaMeters(fix), 1.0)
        val base = signalFactor.pow(2) / sigma.pow(2)
        return base * GnssL5Band.weightMultiplier(l5UsedCount ?: fix.l5UsedCount)
    }

    /** Records the latest L5-band used-in-fix count (null clears nothing). */
    @Synchronized
    fun updateL5UsedCount(l5UsedCount: Int?) {
        if (l5UsedCount != null) lastL5UsedCount = l5UsedCount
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
        motionState: MotionState = MotionState.UNKNOWN,
        l5UsedCount: Int? = null,
    ): PinpointEstimate? {
        if (satellitesUsed != null) lastSatellitesUsed = satellitesUsed
        val effectiveL5 = l5UsedCount ?: fix.l5UsedCount
        if (effectiveL5 != null) lastL5UsedCount = effectiveL5
        if (motionState != MotionState.UNKNOWN) lastMotionState = motionState
        if (!isValidSample(fix)) return computeEstimateLocked()
        if (BestFixSelector.ageMillis(fix, nowElapsedRealtimeNanos) > WINDOW_MS) {
            return computeEstimateLocked()
        }
        val reference = max(nowElapsedRealtimeNanos, fix.elapsedRealtimeNanos)
        val wasEmpty = samples.isEmpty()
        pruneLocked(reference)
        if (samples.isEmpty() && !wasEmpty) {
            // Every prior sample aged out of the window: the Kalman state
            // belongs to a previous position epoch — restart it cleanly.
            kalmanFilter.reset()
            lastMotionState = motionState
        }
        if (samples.size >= 3) {
            val medianLat = PrecisionFixAverager.median(samples.map { it.latitude })
            val medianLng = PrecisionFixAverager.median(samples.map { it.longitude })
            val jump = GeoDistance.distanceMeters(
                fix.latitude, fix.longitude, medianLat, medianLng,
            )
            if (jump > OUTLIER_RADIUS_METERS) return computeEstimateLocked()
        }
        // v3.3.11 stationary multipath rejection: while the user stands
        // still with a locked filter, an >8 m jump at >2.5 m/s implied
        // speed is a building bounce — never enter the window.
        var kalmanRejected = false
        if (motionState != MotionState.UNKNOWN) {
            val result = kalmanFilter.update(fix, motionState, effectiveL5)
            if (result != null && result.rejectedAsMultipath) {
                kalmanRejected = true
            }
        }
        if (kalmanRejected) return computeEstimateLocked()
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
        motionState: MotionState = MotionState.UNKNOWN,
        l5UsedCount: Int? = null,
    ): PinpointEstimate? = offer(
        fix, satellitesUsed, nowElapsedRealtimeNanos, motionState, l5UsedCount,
    )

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
        lastL5UsedCount = null
        lastMotionState = MotionState.UNKNOWN
        kalmanFilter.reset()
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
            val weight = weightFor(fix, fix.l5UsedCount ?: lastL5UsedCount)
            sumWeight += weight
            sumLatitude += weight * fix.latitude
            sumLongitude += weight * fix.longitude
            sumWeightedSigmaSquared += weight * sigma * sigma
        }
        if (sumWeight <= 0.0 || !sumWeight.isFinite()) return null
        val weightedAccuracy = if (samples.size == 1) {
            sigmas[0]
        } else {
            val weightedRms = sqrt(sumWeightedSigmaSquared / sumWeight)
            val medianSigma = PrecisionFixAverager.median(sigmas.toList())
            val upperBound = max(medianSigma, MIN_REFINED_ACCURACY_METERS.toDouble())
            weightedRms.coerceIn(MIN_REFINED_ACCURACY_METERS.toDouble(), upperBound)
        }
        val latest = samples.maxByOrNull { it.elapsedRealtimeNanos } ?: samples.last()

        // v3.3.11: when a real motion state has been supplied, the estimate
        // is backed by the sensor-fused Kalman coordinate (stationary:
        // jitter-free tightening; moving: zero-lag tracking). Its accuracy
        // is the filtered sigma honestly clamped to the same rails as the
        // weighted RMS. `UNKNOWN` keeps the exact v3.3.10 weighted mean.
        val kalman = if (lastMotionState != MotionState.UNKNOWN) {
            kalmanFilter.current()
        } else {
            null
        }
        val useKalman = kalman != null && kalmanFilter.isInitialized
        val estimateLatitude = if (useKalman) kalman!!.latitude else sumLatitude / sumWeight
        val estimateLongitude = if (useKalman) kalman!!.longitude else sumLongitude / sumWeight
        val estimateAccuracy = if (useKalman) {
            val medianSigma = PrecisionFixAverager.median(sigmas.toList())
            val upperBound = max(medianSigma, MIN_REFINED_ACCURACY_METERS.toDouble())
            kalman!!.accuracyMeters.coerceIn(
                MIN_REFINED_ACCURACY_METERS.toDouble(), upperBound,
            )
        } else {
            weightedAccuracy
        }
        val effectiveL5 = latest.l5UsedCount ?: lastL5UsedCount
        val estimateFix = LocationFix(
            latitude = estimateLatitude,
            longitude = estimateLongitude,
            accuracyMeters = estimateAccuracy.toFloat(),
            source = PrecisionFixAverager.averagedSource(samples.toList()),
            fixTimeMillis = latest.fixTimeMillis,
            elapsedRealtimeNanos = latest.elapsedRealtimeNanos,
            cn0DbHz = samples.mapNotNull { it.cn0DbHz }
                .takeIf { it.isNotEmpty() }
                ?.let { PrecisionFixAverager.median(it) },
            isMock = false,
            l5UsedCount = effectiveL5,
        )
        return PinpointEstimate(
            fix = estimateFix,
            satellitesUsed = lastSatellitesUsed,
            sampleCount = samples.size,
            l5UsedCount = effectiveL5,
            motionState = lastMotionState,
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
