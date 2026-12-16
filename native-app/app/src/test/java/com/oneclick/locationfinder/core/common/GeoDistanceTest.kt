package com.oneclick.locationfinder.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoDistanceTest {

    @Test
    fun `identical coordinates have zero distance`() {
        assertEquals(
            0.0,
            GeoDistance.distanceMeters(23.8103, 90.4125, 23.8103, 90.4125),
            0.0001,
        )
    }

    @Test
    fun `one degree latitude is about 111 kilometres`() {
        val distance = GeoDistance.distanceMeters(0.0, 0.0, 1.0, 0.0)
        assertTrue(distance in 111_000.0..111_300.0)
    }

    @Test
    fun `distance between Dhaka and Kolkata is plausible`() {
        val distance = GeoDistance.distanceMeters(
            23.8103,
            90.4125,
            22.5726,
            88.3639,
        )
        assertTrue(distance in 240_000.0..260_000.0)
    }

    @Test
    fun `antimeridian crossing remains short`() {
        val distance = GeoDistance.distanceMeters(0.0, 179.9, 0.0, -179.9)
        assertTrue(distance in 22_000.0..22_500.0)
    }

    @Test
    fun `distance is symmetric`() {
        val forward = GeoDistance.distanceMeters(23.8103, 90.4125, 22.5726, 88.3639)
        val reverse = GeoDistance.distanceMeters(22.5726, 88.3639, 23.8103, 90.4125)
        assertEquals(forward, reverse, 0.0001)
    }

    @Test
    fun `non finite coordinates return nan`() {
        assertTrue(GeoDistance.distanceMeters(Double.NaN, 0.0, 0.0, 0.0).isNaN())
        assertTrue(GeoDistance.distanceMeters(0.0, 0.0, 0.0, Double.POSITIVE_INFINITY).isNaN())
    }
}
