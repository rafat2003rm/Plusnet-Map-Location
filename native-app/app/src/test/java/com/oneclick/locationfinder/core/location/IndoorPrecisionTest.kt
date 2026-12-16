package com.oneclick.locationfinder.core.location

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IndoorPrecisionTest {

    @Test
    fun `accuracy exactly eight meters does not trigger roof snap`() {
        assertFalse(IndoorPrecision.shouldOfferRoofSnap(8f, 25.0))
    }

    @Test
    fun `accuracy above eight meters triggers roof snap`() {
        assertTrue(IndoorPrecision.shouldOfferRoofSnap(8.01f, 25.0))
    }

    @Test
    fun `weak cn0 triggers roof snap even with good accuracy`() {
        assertTrue(IndoorPrecision.shouldOfferRoofSnap(5f, 19.99))
    }

    @Test
    fun `cn0 exactly at threshold does not trigger roof snap`() {
        assertFalse(IndoorPrecision.shouldOfferRoofSnap(5f, 20.0))
    }

    @Test
    fun `unknown and invalid telemetry do not trigger roof snap`() {
        assertFalse(IndoorPrecision.shouldOfferRoofSnap(null, null))
        assertFalse(IndoorPrecision.shouldOfferRoofSnap(Float.NaN, Double.NaN))
        assertFalse(IndoorPrecision.shouldOfferRoofSnap(Float.POSITIVE_INFINITY, Double.POSITIVE_INFINITY))
    }
}
