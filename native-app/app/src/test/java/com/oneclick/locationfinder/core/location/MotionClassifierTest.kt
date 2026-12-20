package com.oneclick.locationfinder.core.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM tests for the v3.3.11 motion classifier and heading smoothing.
 * No Android classes: the classifier consumes plain magnitudes/timestamps.
 */
class MotionClassifierTest {

    private val baseNanos = 1_000_000_000_000L
    private val stepNanos = 100_000_000L // 100 ms

    private fun feedQuiet(
        classifier: MotionClassifier,
        steps: Int,
        linearAccel: Double? = 0.10,
        gyro: Double? = 0.10,
        startStep: Int = 0,
    ): MotionState {
        var state = MotionState.UNKNOWN
        for (i in startStep until startStep + steps) {
            state = classifier.onSample(
                timestampNanos = baseNanos + i * stepNanos,
                linearAccelMagnitude = linearAccel,
                gyroMagnitude = gyro,
            )
        }
        return state
    }

    @Test
    fun `no samples yet stays unknown and invalid samples never invent motion`() {
        val classifier = MotionClassifier()
        assertEquals(MotionState.UNKNOWN, classifier.state)
        val state = classifier.onSample(baseNanos, null, null)
        assertEquals(MotionState.UNKNOWN, state)
        val nanState = classifier.onSample(baseNanos + stepNanos, Double.NaN, Double.NaN)
        assertEquals(MotionState.UNKNOWN, nanState)
    }

    @Test
    fun `quiet device is moving until one second of stillness then stationary`() {
        val classifier = MotionClassifier()
        // 0.5 s of quiet samples: not yet provably standing still.
        val early = feedQuiet(classifier, steps = 6)
        assertEquals(MotionState.MOVING, early)
        // Continue to a full 1.5 s of quiet: now stationary.
        val later = feedQuiet(classifier, steps = 10, startStep = 6)
        assertEquals(MotionState.STATIONARY, later)
        assertEquals(MotionState.STATIONARY, classifier.state)
    }

    @Test
    fun `a loud motion sample breaks stationarity immediately`() {
        val classifier = MotionClassifier()
        assertEquals(MotionState.STATIONARY, feedQuiet(classifier, steps = 16))
        // One hard shake (3 m/s²) inside the 1.2 s window lifts the RMS
        // over the 0.35 ceiling: walking/handling, not standing still.
        val state = classifier.onSample(
            timestampNanos = baseNanos + 16 * stepNanos,
            linearAccelMagnitude = 3.0,
            gyroMagnitude = 0.10,
        )
        assertEquals(MotionState.MOVING, state)
    }

    @Test
    fun `gyro only and accelerometer only quiet readings both classify stationary`() {
        val gyroOnly = MotionClassifier()
        assertEquals(
            MotionState.STATIONARY,
            feedQuiet(gyroOnly, steps = 16, linearAccel = null, gyro = 0.05),
        )
        val accelOnly = MotionClassifier()
        assertEquals(
            MotionState.STATIONARY,
            feedQuiet(accelOnly, steps = 16, linearAccel = 0.05, gyro = null),
        )
    }

    @Test
    fun `walking level gyro rms never classifies stationary`() {
        val classifier = MotionClassifier()
        var state = MotionState.UNKNOWN
        for (i in 0 until 20) {
            state = classifier.onSample(
                timestampNanos = baseNanos + i * stepNanos,
                linearAccelMagnitude = 0.10,
                gyroMagnitude = 0.90,
            )
        }
        assertEquals(MotionState.MOVING, state)
    }

    @Test
    fun `reset returns to unknown and clears the rolling window`() {
        val classifier = MotionClassifier()
        feedQuiet(classifier, steps = 16)
        assertEquals(MotionState.STATIONARY, classifier.state)
        classifier.reset()
        assertEquals(MotionState.UNKNOWN, classifier.state)
        // A single fresh quiet sample after reset is not stationary yet.
        val state = classifier.onSample(baseNanos + 100 * stepNanos, 0.05, 0.05)
        assertEquals(MotionState.MOVING, state)
    }

    @Test
    fun `rms helper computes root mean square and rejects empty or non finite`() {
        assertNull(MotionClassifier.rms(emptyList()))
        assertEquals(3.5355, MotionClassifier.rms(listOf(3.0, 4.0))!!, 0.001)
        assertEquals(0.10, MotionClassifier.rms(listOf(0.10, 0.10))!!, 1e-9)
        assertNull(MotionClassifier.rms(listOf(1.0, Double.NaN)))
    }

    @Test
    fun `heading smoothing wraps across north instead of spinning through south`() {
        // 359° -> 1° halfway is 0°, not 180°.
        assertEquals(0f, HeadingFilter.smoothDegrees(359f, 1f, 0.5f), 0.001f)
        assertEquals(15f, HeadingFilter.smoothDegrees(10f, 20f, 0.5f), 0.001f)
        assertEquals(20f, HeadingFilter.shortestTurnDegrees(350f, 10f), 0.001f)
        assertEquals(-20f, HeadingFilter.shortestTurnDegrees(10f, 350f), 0.001f)
        assertEquals(350f, HeadingFilter.normalizeDegrees(-10f), 0.001f)
        assertEquals(0f, HeadingFilter.roundedDegrees(359.6f)!!, 0.001f)
        assertEquals(10f, HeadingFilter.angularDifferenceDegrees(355f, 5f), 0.001f)
        assertTrue(HeadingFilter.smoothDegrees(null, 42f).isFinite())
        assertEquals(42f, HeadingFilter.smoothDegrees(null, 42f), 0.001f)
    }
}
