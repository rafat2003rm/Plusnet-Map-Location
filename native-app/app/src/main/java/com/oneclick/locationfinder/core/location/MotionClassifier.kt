package com.oneclick.locationfinder.core.location

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * v3.3.11 sensor-fused motion classification (pure, JVM-unit-tested).
 *
 * The Android monitor (`MotionSensorMonitor`) feeds this classifier with
 * rolling magnitudes from `TYPE_LINEAR_ACCELERATION` (fallback:
 * `TYPE_ACCELEROMETER` high-pass deviation) and `TYPE_GYROSCOPE`. No gyro
 * double-integration is ever performed (that drifts); the classifier only
 * measures how much motion energy exists in the last [WINDOW_MS].
 */
enum class MotionState {
    /** No usable sensor samples yet (no sensors, or monitor not started). */
    UNKNOWN,

    /** Quiet for at least [MotionClassifier.STATIONARY_MIN_DURATION_MS]. */
    STATIONARY,

    /** Walking / riding / handling the phone. */
    MOVING,
}

/**
 * Rolling RMS motion classifier.
 *
 * `STATIONARY` requires linear-acceleration RMS < 0.35 m/s² AND gyro RMS
 * < 0.25 rad/s sustained for at least 1.0 s. A missing sensor simply drops
 * out of the test (a cheap phone without a gyroscope still classifies from
 * the accelerometer alone, and vice versa) — it never invents motion.
 *
 * All entry points are synchronized: sensor callbacks and the hot-lock
 * engine may run their reads on different threads.
 */
class MotionClassifier {

    private data class Sample(
        val timestampNanos: Long,
        val linearAccelMagnitude: Double?,
        val gyroMagnitude: Double?,
    )

    private val samples = ArrayDeque<Sample>()
    private var quietSinceNanos: Long? = null

    @Volatile
    var state: MotionState = MotionState.UNKNOWN
        private set

    /**
     * Offers one sensor reading and returns the current classification.
     * At least one magnitude must be present and finite; otherwise the
     * previous state is returned unchanged.
     */
    @Synchronized
    fun onSample(
        timestampNanos: Long,
        linearAccelMagnitude: Double?,
        gyroMagnitude: Double?,
    ): MotionState {
        val linear = linearAccelMagnitude?.takeIf { it.isFinite() && it >= 0.0 }
        val gyro = gyroMagnitude?.takeIf { it.isFinite() && it >= 0.0 }
        if (linear == null && gyro == null) return state
        if (timestampNanos <= 0L) return state
        // Ignore out-of-order timestamps (clock hiccups must not rewind the window).
        val last = samples.lastOrNull()
        if (last != null && timestampNanos < last.timestampNanos) return state

        samples.addLast(Sample(timestampNanos, linear, gyro))
        pruneLocked(timestampNanos)

        val linearRms = rms(samples.mapNotNull { it.linearAccelMagnitude })
        val gyroRms = rms(samples.mapNotNull { it.gyroMagnitude })
        val quiet = (linearRms == null || linearRms < STATIONARY_LINEAR_RMS_MAX) &&
            (gyroRms == null || gyroRms < STATIONARY_GYRO_RMS_MAX)
        if (quiet) {
            if (quietSinceNanos == null) quietSinceNanos = timestampNanos
            val quietForMs = (timestampNanos - quietSinceNanos!!) / 1_000_000L
            state = if (quietForMs >= STATIONARY_MIN_DURATION_MS) {
                MotionState.STATIONARY
            } else {
                MotionState.MOVING
            }
        } else {
            quietSinceNanos = null
            state = MotionState.MOVING
        }
        return state
    }

    /** Clears the rolling window (monitor stopped / engine torn down). */
    @Synchronized
    fun reset() {
        samples.clear()
        quietSinceNanos = null
        state = MotionState.UNKNOWN
    }

    private fun pruneLocked(nowNanos: Long) {
        val windowNanos = WINDOW_MS * 1_000_000L
        samples.removeAll { nowNanos - it.timestampNanos > windowNanos }
    }

    companion object {
        /** Rolling window the RMS is measured over. */
        const val WINDOW_MS = 1_200L

        /** Linear-acceleration RMS ceiling for "quiet" (m/s²). */
        const val STATIONARY_LINEAR_RMS_MAX = 0.35

        /** Gyroscope RMS ceiling for "quiet" (rad/s). */
        const val STATIONARY_GYRO_RMS_MAX = 0.25

        /** How long the device must stay quiet before STATIONARY (ms). */
        const val STATIONARY_MIN_DURATION_MS = 1_000L

        fun rms(values: List<Double>): Double? {
            if (values.isEmpty()) return null
            var sumSquares = 0.0
            for (value in values) {
                if (!value.isFinite()) return null
                sumSquares += value * value
            }
            return sqrt(sumSquares / values.size)
        }

        /** True when [state] may feed the stationary multipath rejection. */
        fun isStationary(state: MotionState): Boolean = state == MotionState.STATIONARY
    }
}

/**
 * v3.3.11 pure circular heading smoothing for the fused rotation-vector
 * heading. Angles wrap at 360°, so smoothing goes through the shortest
 * signed angular difference — a heading oscillating 359° ↔ 1° settles near
 * 0° instead of spinning through 180°.
 */
object HeadingFilter {

    /** Default smoothing factor (0 = never move, 1 = snap to the new sample). */
    const val DEFAULT_ALPHA = 0.25f

    fun normalizeDegrees(degrees: Float): Float {
        if (!degrees.isFinite()) return Float.NaN
        var value = degrees % 360f
        if (value < 0f) value += 360f
        return value
    }

    /** Shortest signed turn from [from] to [to], in (-180, 180]. */
    fun shortestTurnDegrees(from: Float, to: Float): Float {
        var diff = (normalizeDegrees(to) - normalizeDegrees(from)) % 360f
        if (diff > 180f) diff -= 360f
        if (diff <= -180f) diff += 360f
        return diff
    }

    fun smoothDegrees(
        previous: Float?,
        current: Float,
        alpha: Float = DEFAULT_ALPHA,
    ): Float {
        val target = normalizeDegrees(current)
        if (!target.isFinite()) return previous ?: Float.NaN
        val prev = previous?.let { normalizeDegrees(it) }
        if (prev == null || !prev.isFinite()) return target
        val clampedAlpha = alpha.coerceIn(0f, 1f)
        return normalizeDegrees(prev + clampedAlpha * shortestTurnDegrees(prev, target))
    }

    /** Whole-degree value for change detection (avoids recomposition churn). */
    fun roundedDegrees(degrees: Float?): Float? {
        val value = degrees?.let { normalizeDegrees(it) } ?: return null
        if (!value.isFinite()) return null
        val rounded = value.roundToInt() % 360
        return rounded.toFloat()
    }

    fun angularDifferenceDegrees(a: Float, b: Float): Float =
        abs(shortestTurnDegrees(a, b))
}

/**
 * v3.3.11 dual-frequency GNSS (L5 / E5a / B2a) band helpers (pure).
 *
 * L5-band carriers live at 1164-1189 MHz (GPS L5 1176.45 MHz, Galileo E5a
 * 1176.45 MHz, BeiDou B2a 1176.45 MHz). Their wider-bandwidth signals resist
 * urban/building multipath, so fixtures locked with at least two used L5
 * satellites earn a small confidence boost in the pinpoint weighting.
 */
object GnssL5Band {

    const val L5_MIN_FREQUENCY_HZ = 1_164_000_000.0
    const val L5_MAX_FREQUENCY_HZ = 1_189_000_000.0

    /** Used-L5 count at/above which the confidence boost applies. */
    const val BOOST_MIN_L5_SATELLITES = 2

    /** Weight multiplier when the boost applies (1.35x confidence). */
    const val BOOST_WEIGHT_MULTIPLIER = 1.35

    fun isL5FrequencyHz(carrierFrequencyHz: Double): Boolean =
        carrierFrequencyHz.isFinite() &&
            carrierFrequencyHz >= L5_MIN_FREQUENCY_HZ &&
            carrierFrequencyHz <= L5_MAX_FREQUENCY_HZ

    fun weightMultiplier(l5UsedCount: Int?): Double =
        if (l5UsedCount != null && l5UsedCount >= BOOST_MIN_L5_SATELLITES) {
            BOOST_WEIGHT_MULTIPLIER
        } else {
            1.0
        }

    /** Effective sigma after the L5 boost: a stronger fix, honestly scaled. */
    fun effectiveSigmaMeters(sigmaMeters: Double, l5UsedCount: Int?): Double {
        if (!sigmaMeters.isFinite() || sigmaMeters <= 0.0) return sigmaMeters
        return sigmaMeters / weightMultiplier(l5UsedCount)
    }
}
