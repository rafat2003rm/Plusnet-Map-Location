package com.oneclick.locationfinder.core.location

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * v3.3.11 foreground-only motion & heading sensor monitor.
 *
 * Registers the phone's built-in fused sensors at `SENSOR_DELAY_UI`
 * (< 1 mA, no measurable heat):
 *
 * - `TYPE_LINEAR_ACCELERATION` (fallback: `TYPE_ACCELEROMETER` with a
 *   gravity high-pass, i.e. `|a| - 9.81`) + `TYPE_GYROSCOPE` feed the pure
 *   [MotionClassifier], which outputs the rolling `STATIONARY`/`MOVING`
 *   state the Kalman filter consumes.
 * - `TYPE_ROTATION_VECTOR` (gyro + accelerometer + magnetometer fused by
 *   Android's own sensor fusion — never naive gyro integration) outputs a
 *   smoothed magnetic heading (`0f..360f`) for the Map blue-dot compass
 *   beam. The heading is circularly smoothed via [HeadingFilter].
 *
 * **Strict lifecycle safety (hard contract):** [start] is called only from
 * `startHotLockEngine()` / the bounded draft-refinement stream while the
 * app is resumed on Home/Map, and [stop] unregisters **every** sensor
 * listener from `stopHotLockEngine()` / `stopLiveRefinement()` — i.e. the
 * instant the app hits `ON_PAUSE`, leaves Home/Map, or `onCleared()` runs.
 * Zero background sensors, ever. A cheap phone without a gyroscope (or
 * without a rotation-vector sensor) simply never delivers those samples;
 * the classifier and the heading degrade cleanly to `UNKNOWN` / null.
 */
class MotionSensorMonitor(
    context: Context,
    private val onHeadingDegrees: (Float?) -> Unit = {},
) {
    private val appContext: Context = context.applicationContext
    private val sensorManager: SensorManager? by lazy {
        appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    }

    /** Pure rolling classifier (no Android types — JVM tested). */
    val classifier = MotionClassifier()

    private val running = AtomicBoolean(false)

    @Volatile
    var motionState: MotionState = MotionState.UNKNOWN
        private set

    /** Latest smoothed heading in degrees (0f..360f), or null when unavailable. */
    @Volatile
    var headingDegrees: Float? = null
        private set

    private var lastReportedHeading: Float? = null

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (!running.get()) return
            val values = event.values ?: return
            when (event.sensor.type) {
                Sensor.TYPE_LINEAR_ACCELERATION -> {
                    onMotionSample(
                        timestampNanos = event.timestamp,
                        linearAccelMagnitude = magnitude(values),
                        gyroMagnitude = null,
                    )
                }

                Sensor.TYPE_ACCELEROMETER -> {
                    // Fallback high-pass: deviation of |a| from gravity.
                    val magnitude = magnitude(values) ?: return
                    onMotionSample(
                        timestampNanos = event.timestamp,
                        linearAccelMagnitude = abs(magnitude - STANDARD_GRAVITY),
                        gyroMagnitude = null,
                    )
                }

                Sensor.TYPE_GYROSCOPE -> {
                    // Gyro-only sample: the classifier keeps each axis'
                    // samples in the same rolling window and RMS-tests
                    // whichever axes are present.
                    val gyroMagnitude = magnitude(values) ?: return
                    onMotionSample(
                        timestampNanos = event.timestamp,
                        linearAccelMagnitude = null,
                        gyroMagnitude = gyroMagnitude,
                    )
                }

                Sensor.TYPE_ROTATION_VECTOR -> {
                    onRotationVector(values)
                }

                else -> Unit
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private fun onMotionSample(
        timestampNanos: Long,
        linearAccelMagnitude: Double?,
        gyroMagnitude: Double?,
    ) {
        motionState = classifier.onSample(
            timestampNanos = timestampNanos,
            linearAccelMagnitude = linearAccelMagnitude,
            gyroMagnitude = gyroMagnitude,
        )
    }

    private fun onRotationVector(values: FloatArray) {
        sensorManager ?: return
        val rotationMatrix = FloatArray(9)
        val orientation = FloatArray(3)
        val ok = try {
            SensorManager.getRotationMatrixFromVector(rotationMatrix, values)
            SensorManager.getOrientation(rotationMatrix, orientation)
            true
        } catch (e: Exception) {
            false
        }
        if (!ok) return
        val azimuthDegrees = Math.toDegrees(orientation[0].toDouble()).toFloat()
        if (!azimuthDegrees.isFinite()) return
        val smoothed = HeadingFilter.smoothDegrees(headingDegrees, azimuthDegrees)
        headingDegrees = smoothed
        val rounded = HeadingFilter.roundedDegrees(smoothed)
        if (rounded != lastReportedHeading) {
            lastReportedHeading = rounded
            onHeadingDegrees(rounded)
        }
    }

    /**
     * Starts listening (idempotent). Missing sensors are skipped silently —
     * a phone without a gyro/rotation-vector sensor still runs the engine.
     */
    fun start() {
        if (!running.compareAndSet(false, true)) return
        val manager = sensorManager
        if (manager == null) {
            running.set(false)
            return
        }
        var anyRegistered = false
        // Prefer true linear acceleration; fall back to raw accelerometer.
        val linearAccel = manager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        val accel = linearAccel
            ?: manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (accel != null) {
            anyRegistered = tryRegister(manager, accel) || anyRegistered
        }
        val gyro = try {
            manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        } catch (e: Exception) {
            null
        }
        if (gyro != null) {
            anyRegistered = tryRegister(manager, gyro) || anyRegistered
        }
        val rotationVector = try {
            manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        } catch (e: Exception) {
            null
        }
        if (rotationVector != null) {
            anyRegistered = tryRegister(manager, rotationVector) || anyRegistered
        }
        if (!anyRegistered) {
            running.set(false)
        }
    }

    private fun tryRegister(manager: SensorManager, sensor: Sensor): Boolean = try {
        manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
    } catch (e: Exception) {
        false
    }

    /**
     * Unregisters **every** sensor listener (idempotent). Called from
     * `stopHotLockEngine()` / `stopLiveRefinement()` — the instant the app
     * pauses, leaves Home/Map, or clears. Heading resets to null so the
     * blue-dot compass beam can never show a stale bearing afterwards.
     */
    fun stop() {
        if (!running.compareAndSet(true, false)) {
            // Still clear stale state even if start() never ran.
            classifier.reset()
            motionState = MotionState.UNKNOWN
            headingDegrees = null
            lastReportedHeading = null
            return
        }
        try {
            sensorManager?.unregisterListener(listener)
        } catch (e: Exception) {
            // Teardown must never throw.
        }
        classifier.reset()
        motionState = MotionState.UNKNOWN
        headingDegrees = null
        lastReportedHeading = null
        onHeadingDegrees(null)
    }

    private fun magnitude(values: FloatArray): Double? {
        if (values.size < 3) return null
        val x = values[0].toDouble()
        val y = values[1].toDouble()
        val z = values[2].toDouble()
        if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return null
        return sqrt(x * x + y * y + z * z)
    }

    private companion object {
        const val STANDARD_GRAVITY = 9.80665
    }
}
