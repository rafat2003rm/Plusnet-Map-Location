package com.oneclick.locationfinder.core.location

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BestFixSelectorTest {

    private fun fix(accuracy: Float?, ageSeconds: Long = 0) = LocationFix(
        latitude = 23.810332,
        longitude = 90.412518,
        accuracyMeters = accuracy,
        source = "gps",
        fixTimeMillis = 1_000_000L,
        elapsedRealtimeNanos = ageSeconds * 1_000_000_000L,
    )

    @Test
    fun `good and acceptable thresholds`() {
        assertTrue(BestFixSelector.isGood(fix(50f)))
        assertTrue(BestFixSelector.isGood(fix(12f)))
        assertFalse(BestFixSelector.isGood(fix(51f)))
        assertFalse(BestFixSelector.isGood(fix(null)))
        assertTrue(BestFixSelector.isAcceptable(fix(100f)))
        assertFalse(BestFixSelector.isAcceptable(fix(101f)))
        assertFalse(BestFixSelector.isAcceptable(fix(null)))
    }

    @Test
    fun `much more accurate fix always wins`() {
        assertTrue(BestFixSelector.isBetter(fix(20f, ageSeconds = 1), fix(80f, ageSeconds = 0)))
    }

    @Test
    fun `newer slightly worse fix beats an old one`() {
        // 30s newer, 20m vs 15m accuracy: recency wins within the 1.5x band.
        assertTrue(BestFixSelector.isBetter(fix(20f, ageSeconds = 30), fix(15f, ageSeconds = 0)))
    }

    @Test
    fun `newer much worse fix does not replace a good one`() {
        assertFalse(BestFixSelector.isBetter(fix(90f, ageSeconds = 60), fix(15f, ageSeconds = 0)))
    }

    @Test
    fun `older worse fix never wins`() {
        assertFalse(BestFixSelector.isBetter(fix(90f, ageSeconds = 0), fix(15f, ageSeconds = 60)))
    }

    @Test
    fun `first fix always becomes best`() {
        assertTrue(BestFixSelector.isBetter(fix(500f), null))
    }

    @Test
    fun `age calculation uses the monotonic clock`() {
        val old = fix(10f, ageSeconds = 10)
        assertTrue(BestFixSelector.ageMillis(old, 40_000_000_000L) == 30_000L)
    }
}
