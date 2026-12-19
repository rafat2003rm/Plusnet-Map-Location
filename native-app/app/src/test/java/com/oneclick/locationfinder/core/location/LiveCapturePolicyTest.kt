package com.oneclick.locationfinder.core.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM tests for the instant-capture usability rules and the
 * immediate-fix cascade that v3.3.10 direct capture still uses as its 5 s
 * best-available fallback: the phone's own indoor Fused fix must never be
 * thrown away again. No Android classes.
 */
class LiveCapturePolicyTest {

    private val baseNanos = 1_000_000_000_000L

    private fun fix(
        accuracy: Float? = 20f,
        elapsedNanos: Long = baseNanos,
        lat: Double = 23.810332,
        lng: Double = 90.412518,
        source: String = "fused",
        isMock: Boolean = false,
    ) = LocationFix(
        latitude = lat,
        longitude = lng,
        accuracyMeters = accuracy,
        source = source,
        fixTimeMillis = 1_700_000_000_000L,
        elapsedRealtimeNanos = elapsedNanos,
        isMock = isMock,
    )

    // ---- Live stream acceptance: no 4 s / 12 m / 25 m rejections ----

    @Test
    fun `live stream accepts indoor fixes of eighteen to forty meters at any age`() {
        val now = baseNanos + 60_000_000_000L
        // 18-35 m indoor Fused fixes and even a 20 s measurement age: all live.
        assertTrue(LiveCapturePolicy.isUsableLiveFix(fix(accuracy = 18f, elapsedNanos = now)))
        assertTrue(LiveCapturePolicy.isUsableLiveFix(fix(accuracy = 35f, elapsedNanos = now)))
        assertTrue(LiveCapturePolicy.isUsableLiveFix(fix(accuracy = 40f, elapsedNanos = now)))
        assertTrue(
            LiveCapturePolicy.isUsableLiveFix(
                fix(accuracy = 25f, elapsedNanos = now - 20_000_000_000L),
            ),
        )
        // A fix with no reported accuracy still centres the map.
        assertTrue(LiveCapturePolicy.isUsableLiveFix(fix(accuracy = null, elapsedNanos = now)))
    }

    @Test
    fun `live stream rejects only mock invalid-coordinate and bogus-accuracy fixes`() {
        val now = baseNanos
        assertFalse(LiveCapturePolicy.isUsableLiveFix(fix(isMock = true, elapsedNanos = now)))
        assertFalse(
            LiveCapturePolicy.isUsableLiveFix(fix(lat = 0.0, lng = 0.0, elapsedNanos = now)),
        )
        assertFalse(
            LiveCapturePolicy.isUsableLiveFix(fix(lat = 91.0, elapsedNanos = now)),
        )
        assertFalse(LiveCapturePolicy.isUsableLiveFix(fix(accuracy = Float.NaN, elapsedNanos = now)))
        assertFalse(LiveCapturePolicy.isUsableLiveFix(fix(accuracy = 0f, elapsedNanos = now)))
        assertFalse(LiveCapturePolicy.isUsableLiveFix(fix(accuracy = -5f, elapsedNanos = now)))
        assertFalse(LiveCapturePolicy.isUsableLiveFix(fix(elapsedNanos = 0L)))
    }

    // ---- ImmediateFixCascade ----

    @Test
    fun `cascade accepts a twenty second old thirty-five meter memory fix instantly`() {
        val now = baseNanos + 30_000_000_000L
        val memory = fix(accuracy = 35f, elapsedNanos = now - 20_000_000_000L)
        val selected = ImmediateFixCascade.select(
            memoryFix = memory,
            fusedLastLocation = fix(accuracy = 5f, elapsedNanos = now),
            fusedCurrentLocation = null,
            platformGpsFix = null,
            platformNetworkFix = null,
            nowElapsedRealtimeNanos = now,
        )
        // Priority order wins over a later, sharper fix: instant beats perfect,
        // and the live stream improves it on screen within a second or two.
        assertSame(memory, selected)
    }

    @Test
    fun `cascade falls through stale memory to fused last location then current then platform`() {
        val now = baseNanos + 120_000_000_000L
        val staleMemory = fix(accuracy = 10f, elapsedNanos = now - 61_000_000_000L)
        val fusedLast = fix(accuracy = 22f, elapsedNanos = now - 5_000_000_000L)
        assertSame(
            fusedLast,
            ImmediateFixCascade.select(
                listOf(staleMemory, fusedLast),
                nowElapsedRealtimeNanos = now,
            ),
        )

        val fusedCurrent = fix(accuracy = 31f, elapsedNanos = now - 2_000_000_000L)
        assertSame(
            fusedCurrent,
            ImmediateFixCascade.select(
                memoryFix = staleMemory,
                fusedLastLocation = null,
                fusedCurrentLocation = fusedCurrent,
                platformGpsFix = fix(accuracy = 4f, elapsedNanos = now),
                platformNetworkFix = null,
                nowElapsedRealtimeNanos = now,
            ),
        )

        val platformGps = fix(source = "gps", accuracy = 28f, elapsedNanos = now)
        assertSame(
            platformGps,
            ImmediateFixCascade.select(
                listOf(null, null, null, platformGps, fix(source = "network", elapsedNanos = now)),
                nowElapsedRealtimeNanos = now,
            ),
        )
    }

    @Test
    fun `cascade never returns invalid mock or over-sixty-second fixes`() {
        val now = baseNanos + 90_000_000_000L
        assertNull(
            ImmediateFixCascade.select(
                listOf(
                    fix(lat = 0.0, lng = 0.0, elapsedNanos = now),
                    fix(isMock = true, elapsedNanos = now),
                    fix(accuracy = 15f, elapsedNanos = now - 90_000_000_000L),
                    null,
                ),
                nowElapsedRealtimeNanos = now,
            ),
        )
        // Exactly sixty seconds is still inside the window.
        val boundary = fix(accuracy = 35f, elapsedNanos = now - 60_000_000_000L)
        assertTrue(ImmediateFixCascade.isWithinWindow(boundary, now))
        assertFalse(
            ImmediateFixCascade.isWithinWindow(
                boundary.copy(elapsedRealtimeNanos = now - 60_001_000_000L),
                now,
            ),
        )
    }

    // ---- v3.3.10 persisted-source contract ----

    @Test
    fun `direct capture persists fused_gps and pin adjust keeps manual_pin semantics`() {
        // The v3.3.10 direct-capture path labels its weighted pinpoint as
        // fused_gps; the technician-driven PinAdjustMap keeps pin_adjusted
        // (repository) and legacy manual_pin rows keep their refinement-proof
        // meaning.
        assertEquals("fused_gps", LiveCapturePolicy.SOURCE_FUSED_GPS)
        assertEquals("manual_pin", LiveCapturePolicy.SOURCE_MANUAL_PIN)
    }
}
