package com.oneclick.locationfinder.core.location

import com.oneclick.locationfinder.core.common.Validation
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Pure, motion-adaptive 2D Kalman filter for GPS fixes (v3.3.11).
 *
 * The filter works in a local tangent plane (metres east/north of the first
 * accepted fix) with a single isotropic position variance — the classic
 * scalar-per-axis GPS Kalman formulation:
 *
 * - Predict: `P += Q * dt`, where `Q` is the process noise. While
 *   `STATIONARY`, `Q ≈ 0.08 m²/s` so repeated fixes tighten the variance
 *   smoothly onto the true centre without jitter. While `MOVING` (or
 *   `UNKNOWN` — no sensors), `Q ≈ 4.5 m²/s` so the estimate tracks walking
 *   movement immediately with no trailing lag.
 * - Update: measurement noise `R = sigma_eff²`, where `sigma_eff` is the
 *   fix's reported accuracy shrunk by the L5 confidence boost
 *   ([GnssL5Band]) when at least two L5 satellites were used. Gain
 *   `K = P / (P + R)`; `P = (1 - K) * P`.
 *
 * **Stationary multipath rejection:** when the motion classifier says the
 * user is standing still and the filter is locked (accuracy ≤ 12 m), a new
 * fix that jumps > 8 m from the filtered position at an implied speed
 * > 2.5 m/s is physically impossible for a standing person — it is a
 * building multipath bounce and is rejected untouched (the state, variance
 * and timestamp all stay exactly as they were).
 *
 * No Android imports and no gyro double-integration: the estimate depends
 * only on GNSS fixes, their reported accuracies, the motion *state* and
 * honest timestamps. JVM-unit-tested.
 */
class SensorFusedKalmanFilter {

    /** Outcome of one [update] call (or the current state via [current]). */
    data class Result(
        val fix: LocationFix,
        /** True when the measurement was fused in (false for rejections/invalid). */
        val accepted: Boolean,
        /** True when the stationary multipath rule rejected the measurement. */
        val rejectedAsMultipath: Boolean,
        /** Filtered 1-sigma accuracy (`sqrt(P)`), metres. */
        val accuracyMeters: Double,
        val motionState: MotionState,
        val l5UsedCount: Int?,
    ) {
        val latitude: Double get() = fix.latitude
        val longitude: Double get() = fix.longitude
    }

    companion object {
        /** Process noise while standing still (m²/s). */
        const val PROCESS_NOISE_STATIONARY_M2_PER_S = 0.08

        /** Process noise while moving / unknown (m²/s). */
        const val PROCESS_NOISE_MOVING_M2_PER_S = 4.5

        /** Stationary multipath: minimum jump from the filtered state (m). */
        const val MULTIPATH_MIN_JUMP_METERS = 8.0

        /** Stationary multipath: minimum implied speed (m/s). */
        const val MULTIPATH_MIN_SPEED_MPS = 2.5

        /** Stationary multipath only fires from a locked state at/below this (m). */
        const val MULTIPATH_LOCKED_MAX_ACCURACY_METERS = 12.0

        private const val DEFAULT_SIGMA_METERS = 25.0
        private const val METERS_PER_DEGREE_LATITUDE = 110_574.0
        private const val METERS_PER_DEGREE_LONGITUDE_AT_EQUATOR = 111_320.0
    }

    private var initialized = false
    private var originLatitude = 0.0
    private var originLongitude = 0.0
    private var metersPerDegreeLongitude = METERS_PER_DEGREE_LONGITUDE_AT_EQUATOR

    // Filtered position in the tangent plane (metres from the origin).
    private var xMeters = 0.0
    private var yMeters = 0.0

    /** Isotropic per-axis position variance (m²). */
    private var variance = 0.0

    private var lastTimestampNanos = 0L
    private var lastResult: Result? = null

    val isInitialized: Boolean get() = initialized

    /** Current filtered accuracy (`sqrt(P)`), or null before the first fix. */
    val accuracyMeters: Double?
        get() = if (initialized) sqrt(variance) else null

    /** Current filtered coordinate, or null before the first fix. */
    fun currentCoordinate(): Pair<Double, Double>? {
        if (!initialized) return null
        return toLatLng(xMeters, yMeters)
    }

    /** The latest filtered result (last accepted or rejected-as-multipath fix). */
    fun current(): Result? = lastResult

    fun reset() {
        initialized = false
        xMeters = 0.0
        yMeters = 0.0
        variance = 0.0
        lastTimestampNanos = 0L
        lastResult = null
    }

    /**
     * Fuses one fix. Returns the filtered result, or null when the fix is
     * invalid/mock and no state exists yet. A stationary multipath bounce
     * returns [Result] with `accepted = false, rejectedAsMultipath = true`
     * and leaves the state untouched.
     */
    @Synchronized
    fun update(
        fix: LocationFix,
        motionState: MotionState = MotionState.UNKNOWN,
        l5UsedCount: Int? = fix.l5UsedCount,
    ): Result? {
        if (fix.isMock || !Validation.isValidCoordinate(fix.latitude, fix.longitude)) {
            return lastResult
        }
        if (fix.elapsedRealtimeNanos <= 0L) return lastResult
        val reportedAccuracy = fix.accuracyMeters?.toDouble()
        val sigma = if (reportedAccuracy != null &&
            reportedAccuracy.isFinite() && reportedAccuracy > 0.0
        ) {
            reportedAccuracy
        } else {
            DEFAULT_SIGMA_METERS
        }
        val effectiveSigma = GnssL5Band.effectiveSigmaMeters(sigma, l5UsedCount)
        val measurementR = effectiveSigma.pow(2)

        if (!initialized) {
            originLatitude = fix.latitude
            originLongitude = fix.longitude
            metersPerDegreeLongitude =
                METERS_PER_DEGREE_LONGITUDE_AT_EQUATOR * cos(Math.toRadians(fix.latitude))
                    .coerceAtLeast(0.01)
            xMeters = 0.0
            yMeters = 0.0
            variance = measurementR
            lastTimestampNanos = fix.elapsedRealtimeNanos
            initialized = true
            return record(fix, accepted = true, rejected = false, motionState, l5UsedCount)
                .also { lastResult = it }
        }

        val dtSeconds = ((fix.elapsedRealtimeNanos - lastTimestampNanos) / 1_000_000_000.0)
            .coerceAtLeast(0.0)
        val (measuredX, measuredY) = toLocalMeters(fix.latitude, fix.longitude)
        val jumpMeters = sqrt(
            (measuredX - xMeters).pow(2) + (measuredY - yMeters).pow(2),
        )
        val impliedSpeed = if (dtSeconds > 0.0) {
            jumpMeters / dtSeconds
        } else {
            Double.POSITIVE_INFINITY
        }

        // Stationary multipath rejection: a standing-still user cannot jump.
        if (motionState == MotionState.STATIONARY &&
            sqrt(variance) <= MULTIPATH_LOCKED_MAX_ACCURACY_METERS &&
            jumpMeters > MULTIPATH_MIN_JUMP_METERS &&
            impliedSpeed > MULTIPATH_MIN_SPEED_MPS
        ) {
            val rejected = record(
                fix = lastResult?.fix ?: fix,
                accepted = false,
                rejected = true,
                motionState = motionState,
                l5UsedCount = l5UsedCount,
            )
            lastResult = rejected
            return rejected
        }

        // Predict: grow the variance by the motion-adaptive process noise.
        val processNoise = if (motionState == MotionState.STATIONARY) {
            PROCESS_NOISE_STATIONARY_M2_PER_S
        } else {
            PROCESS_NOISE_MOVING_M2_PER_S
        }
        variance += processNoise * dtSeconds
        if (variance <= 0.0 || !variance.isFinite()) variance = measurementR

        // Update: fuse the measurement with the scalar Kalman gain.
        val gain = variance / (variance + measurementR)
        xMeters += gain * (measuredX - xMeters)
        yMeters += gain * (measuredY - yMeters)
        variance = (1.0 - gain) * variance
        lastTimestampNanos = fix.elapsedRealtimeNanos
        return record(fix, accepted = true, rejected = false, motionState, l5UsedCount)
            .also { lastResult = it }
    }

    private fun record(
        fix: LocationFix,
        accepted: Boolean,
        rejected: Boolean,
        motionState: MotionState,
        l5UsedCount: Int?,
    ): Result {
        val (lat, lng) = toLatLng(xMeters, yMeters)
        val accuracy = sqrt(variance)
        val filteredFix = LocationFix(
            latitude = lat,
            longitude = lng,
            accuracyMeters = accuracy.toFloat(),
            source = fix.source,
            fixTimeMillis = fix.fixTimeMillis,
            elapsedRealtimeNanos = fix.elapsedRealtimeNanos,
            cn0DbHz = fix.cn0DbHz,
            isMock = false,
            l5UsedCount = l5UsedCount ?: fix.l5UsedCount,
        )
        return Result(
            fix = filteredFix,
            accepted = accepted,
            rejectedAsMultipath = rejected,
            accuracyMeters = accuracy,
            motionState = motionState,
            l5UsedCount = l5UsedCount ?: fix.l5UsedCount,
        )
    }

    private fun toLocalMeters(latitude: Double, longitude: Double): Pair<Double, Double> =
        Pair(
            (longitude - originLongitude) * metersPerDegreeLongitude,
            (latitude - originLatitude) * METERS_PER_DEGREE_LATITUDE,
        )

    private fun toLatLng(x: Double, y: Double): Pair<Double, Double> = Pair(
        originLatitude + y / METERS_PER_DEGREE_LATITUDE,
        originLongitude + x / metersPerDegreeLongitude,
    )
}
