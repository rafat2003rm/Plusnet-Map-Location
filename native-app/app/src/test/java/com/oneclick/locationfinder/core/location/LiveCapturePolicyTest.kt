package com.oneclick.locationfinder.core.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM tests for the v3.3.9 instant-live-capture rules: the phone's own
 * indoor Fused fix must never be thrown away again. No Android classes.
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

    // ---- LiveCaptureState reducer ----

    @Test
    fun `state cannot confirm before any fix or pan but never dead-ends indoors`() {
        val state = LiveCaptureState()
        assertFalse(state.canConfirm)
        assertFalse(state.userPanned)
        // Indoor reality: first fix is 35 m / ages old — accepted like any fix.
        assertTrue(
            state.onFix(
                fix(accuracy = 35f, elapsedNanos = baseNanos - 20_000_000_000L),
            ),
        )
        assertTrue(state.canConfirm)
        val confirmed = state.confirm(23.810332, 90.412518)
        assertEquals("fused_gps", confirmed?.gpsSource)
        assertEquals(35f, confirmed?.accuracyMeters)
        assertEquals(23.810332, confirmed!!.latitude, 0.0)
    }

    @Test
    fun `auto-follow tracks fresher fixes until the user grabs the map`() {
        val state = LiveCaptureState()
        val t0 = baseNanos
        assertTrue(state.onFix(fix(accuracy = 24f, elapsedNanos = t0, lat = 23.810332)))
        assertEquals(23.810332, state.centerLatitude!!, 0.0)
        // A tighter, fresher fix recentres automatically (outdoor lock-on).
        assertTrue(
            state.onFix(
                fix(accuracy = 5f, elapsedNanos = t0 + 1_000_000_000L, lat = 23.810432),
            ),
        )
        assertEquals(23.810432, state.centerLatitude!!, 0.0)

        // Technician drags: fixes keep updating the blue dot (liveFix) but the
        // centre must never yank away from their finger again.
        state.onUserTouch()
        assertTrue(state.userPanned)
        val betterElsewhere = fix(
            accuracy = 3f,
            elapsedNanos = t0 + 2_000_000_000L,
            lat = 23.811000,
        )
        assertTrue(state.onFix(betterElsewhere))
        assertSame(betterElsewhere, state.liveFix)
        assertEquals(23.810432, state.centerLatitude!!, 0.0)
    }

    @Test
    fun `manual pan confirm records manual_pin with null accuracy at the pin`() {
        val state = LiveCaptureState()
        state.onFix(fix(accuracy = 19f, elapsedNanos = baseNanos))
        state.onUserTouch()
        // Technician placed the pin on the exact gate, ~30 m from raw GPS.
        val confirmed = state.confirm(23.810700, 90.412900)
        assertEquals("manual_pin", confirmed?.gpsSource)
        assertNull(confirmed?.accuracyMeters)
        assertEquals(23.810700, confirmed!!.latitude, 0.0)
        assertEquals(90.412900, confirmed.longitude, 0.0)
    }

    @Test
    fun `pan before any fix still confirms manually and recenter restores gps source`() {
        val state = LiveCaptureState()
        state.onUserTouch()
        assertTrue(state.canConfirm)
        assertEquals(
            "manual_pin",
            state.confirm(23.820000, 90.420000)?.gpsSource,
        )

        // Recenter FAB: override dropped, next confirm is the live GPS fix.
        assertTrue(state.onFix(fix(accuracy = 12f, elapsedNanos = baseNanos)))
        state.onRecenter()
        assertFalse(state.userPanned)
        assertEquals(23.810332, state.centerLatitude!!, 0.0)
        val confirmed = state.confirm(0.0, 0.0)
        // (0,0) sheet centre is refused even in auto-follow…
        assertNull(confirmed)
        val gpsConfirmed = state.confirm(23.810332, 90.412518)
        assertEquals("fused_gps", gpsConfirmed?.gpsSource)
        assertEquals(12f, gpsConfirmed?.accuracyMeters)
    }

    @Test
    fun `stale arrivals and mocks never overwrite the live fix`() {
        val state = LiveCaptureState()
        val fresh = fix(accuracy = 8f, elapsedNanos = baseNanos + 5_000_000_000L)
        assertTrue(state.onFix(fresh))
        // An older cached cascade result arriving late must not rewind state.
        assertFalse(state.onFix(fix(accuracy = 4f, elapsedNanos = baseNanos)))
        assertSame(fresh, state.liveFix)
        assertFalse(state.onFix(fix(isMock = true, elapsedNanos = baseNanos + 9_000_000_000L)))
        assertSame(fresh, state.liveFix)
    }

    @Test
    fun `reset clears fix pan and centre for the next capture`() {
        val state = LiveCaptureState()
        state.onFix(fix(elapsedNanos = baseNanos))
        state.onUserTouch()
        state.reset()
        assertNull(state.liveFix)
        assertFalse(state.userPanned)
        assertNull(state.centerLatitude)
        assertFalse(state.canConfirm)
        assertNull(state.confirm(23.810332, 90.412518))
    }
}
