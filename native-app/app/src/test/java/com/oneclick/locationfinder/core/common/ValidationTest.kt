package com.oneclick.locationfinder.core.common

import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ValidationTest {

    private fun entity(id: String, name: String, lat: Double, lng: Double) =
        CustomerLocationEntity(
            id = id,
            name = name,
            latitude = lat,
            longitude = lng,
            accuracyMeters = 10f,
            gpsSource = "gps",
            createdAt = 1_000L,
            updatedAt = 1_000L,
        )

    @Test
    fun `real coordinates are accepted`() {
        assertTrue(Validation.isValidCoordinate(23.810332, 90.412518))
        assertTrue(Validation.isValidCoordinate(-33.8568, 151.2153))
        assertTrue(Validation.isValidCoordinate(0.0, 90.412518)) // equator is real
    }

    @Test
    fun `zero-zero and out of range coordinates are rejected`() {
        assertFalse(Validation.isValidCoordinate(0.0, 0.0))
        assertFalse(Validation.isValidCoordinate(91.0, 90.0))
        assertFalse(Validation.isValidCoordinate(23.0, 181.0))
        assertFalse(Validation.isValidCoordinate(Double.NaN, 90.0))
        assertFalse(Validation.isValidCoordinate(23.0, Double.POSITIVE_INFINITY))
    }

    @Test
    fun `name validation trims collapses and requires`() {
        assertEquals("Rahim Traders", Validation.validateName("  Rahim   Traders  "))
        assertEquals("রহিম ট্রেডার্স", Validation.validateName("রহিম ট্রেডার্স"))
        assertThrowsIllegal { Validation.validateName("   ") }
        assertThrowsIllegal { Validation.validateName("x".repeat(121)) }
    }

    @Test
    fun `duplicate needs same coordinates and same name ignoring case`() {
        val records = listOf(entity("1", "Rahim Traders", 23.810332, 90.412518))
        assertNotNull(
            Validation.findDuplicate(records, "rahim   traders", 23.8103324, 90.4125184),
        )
        // Same place, genuinely different name: allowed (v2 rule).
        assertNull(Validation.findDuplicate(records, "Other Shop", 23.810332, 90.412518))
        // Same name, different place: allowed.
        assertNull(Validation.findDuplicate(records, "Rahim Traders", 24.0, 91.0))
        // Excluding self (edit flow) never matches itself.
        assertNull(
            Validation.findDuplicate(records, "Rahim Traders", 23.810332, 90.412518, excludeId = "1"),
        )
    }

    @Test
    fun `coordinate formatting is fixed 6 decimals`() {
        assertEquals("23.810332", Format.coordinate(23.810332))
        assertEquals("90.412518", Format.coordinate(90.412518))
        assertEquals("-33.856800", Format.coordinate(-33.8568))
    }

    @Test
    fun `accuracy formatting drops trailing dot-zero`() {
        assertEquals("±12 m", Format.accuracy(12f))
        assertEquals("12.5 m", Format.accuracy(12.5f, includeSign = false))
        assertEquals("", Format.accuracy(null))
    }

    private fun assertThrowsIllegal(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            // expected
        }
    }
}
