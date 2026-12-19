package com.oneclick.locationfinder.core.common

import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ValidationTest {

    private fun entity(id: String, name: String, lat: Double, lng: Double, customerCode: String = "") =
        CustomerLocationEntity(
            id = id,
            name = name,
            latitude = lat,
            longitude = lng,
            accuracyMeters = 10f,
            gpsSource = "gps",
            customerCode = customerCode,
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
    fun `name validation trims collapses and allows empty`() {
        assertEquals("Rahim Traders", Validation.validateName("  Rahim   Traders  "))
        assertEquals("রহিম ট্রেডার্স", Validation.validateName("রহিম ট্রেডার্স"))
        assertEquals("", Validation.validateName("   "))
        assertEquals("", Validation.validateName(""))
        assertThrowsIllegal { Validation.validateName("x".repeat(121)) }
    }

    @Test
    fun `customerCode validation requires non-empty and max 60 chars`() {
        assertEquals("rafat_net", Validation.validateCustomerCode("  rafat_net  "))
        assertEquals("ISP-1042", Validation.validateCustomerCode("ISP-1042"))
        assertThrowsIllegal { Validation.validateCustomerCode("   ") }
        assertThrowsIllegal { Validation.validateCustomerCode("") }
        assertThrowsIllegal { Validation.validateCustomerCode("x".repeat(61)) }
    }

    @Test
    fun `duplicate matches on customerCode when present, falls back to name`() {
        val records = listOf(
            entity("1", "Rahim Traders", 23.810332, 90.412518).copy(customerCode = "rafat_net"),
            entity("2", "Other Shop", 23.810332, 90.412518).copy(customerCode = "other_code"),
            entity("3", "Rahim Traders", 23.810332, 90.412518),
        )
        // Match on customerCode (case-insensitive)
        assertNotNull(
            Validation.findDuplicate(records, "Any Name", 23.8103324, 90.4125184, customerCode = "RAFAT_NET"),
        )
        // No customerCode provided, falls back to name match
        assertNotNull(
            Validation.findDuplicate(records, "rahim   traders", 23.8103324, 90.4125184, customerCode = ""),
        )
        // Different customerCode, no match even with same coords
        assertNull(Validation.findDuplicate(records, "Any Name", 23.810332, 90.412518, customerCode = "different_code"))
        // Different name, no customerCode provided, no match
        assertNull(Validation.findDuplicate(records, "Other Shop", 23.810332, 90.412518, customerCode = ""))
        // Different place, no match
        assertNull(Validation.findDuplicate(records, "Rahim Traders", 24.0, 91.0, customerCode = ""))
        // Excluding self (edit flow) never matches itself.
        assertNull(
            Validation.findDuplicate(records, "Rahim Traders", 23.810332, 90.412518, customerCode = "rafat_net", excludeId = "1"),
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
        // UI variant binds number and unit with non-breaking spaces so "m"
        // never wraps onto an orphan line.
        assertEquals("±14.6\u00A0m", Format.accuracyUi(14.6f))
        assertEquals("±12\u00A0m", Format.accuracyUi(12f))
        assertEquals("", Format.accuracyUi(null))
    }

    @Test
    fun `phone validation is optional blank and accepts bd formats`() {
        assertEquals("", Validation.validatePhone(""))
        assertEquals("", Validation.validatePhone("   "))
        assertEquals("01712-345678", Validation.validatePhone(" 01712-345678 "))
        assertEquals("+880 1712-345678", Validation.validatePhone("+880 1712-345678"))
        assertEquals("(02) 1234567", Validation.validatePhone("(02) 1234567"))
    }

    @Test
    fun `phone validation rejects junk, misplaced plus, too short and too long`() {
        assertThrowsIllegal { Validation.validatePhone("01712-ABC") }
        assertThrowsIllegal { Validation.validatePhone("017+123") }
        assertThrowsIllegal { Validation.validatePhone("++8801712") }
        assertThrowsIllegal { Validation.validatePhone("12") }
        assertThrowsIllegal { Validation.validatePhone("1".repeat(33)) }
        assertThrowsIllegal { Validation.validatePhone("01712\t345") }
    }

    @Test
    fun `phone sanitize keeps only phone characters and dialable form is tel-safe`() {
        assertEquals("01712-345", Validation.sanitizePhone("call 01712-345!"))
        assertEquals("+880 (1712)", Validation.sanitizePhone("+880 (1712)"))
        assertEquals("+88017123456", Validation.dialablePhone("+880 1712-3456"))
        assertEquals("017123456", Validation.dialablePhone("(01712) 3456"))
        assertEquals("", Validation.dialablePhone(""))
        assertEquals("01712345", Validation.phoneDigits("01712-345"))
    }

    // ---- v3.3.7 audit H-1: normalised PPPoE / Customer ID ----

    @Test
    fun `normaliseCustomerCode trims lowercases and strips separators`() {
        assertEquals("pncm059", Validation.normaliseCustomerCode("PNCM 059"))
        assertEquals("pncm059", Validation.normaliseCustomerCode("PNCM-059"))
        assertEquals("pncm059", Validation.normaliseCustomerCode("pncm_059"))
        assertEquals("pncm059", Validation.normaliseCustomerCode("PNCM059"))
        assertEquals("pncm059", Validation.normaliseCustomerCode("  pncm - 059  "))
        assertEquals("pncm059", Validation.normaliseCustomerCode("PNCM\t0_5-9"))
        assertEquals("", Validation.normaliseCustomerCode("   "))
        assertEquals("", Validation.normaliseCustomerCode("-_ "))
    }

    @Test
    fun `duplicate detection collides across separator variants of the same customer code`() {
        val records = listOf(
            entity("1", "Rahim Traders", 23.810332, 90.412518).copy(customerCode = "PNCM-059"),
        )
        // "PNCM059", "PNCM-059" and "pncm 059" are the SAME customer id.
        assertNotNull(
            Validation.findDuplicate(records, "Any Name", 23.810332, 90.412518, customerCode = "PNCM059"),
        )
        assertNotNull(
            Validation.findDuplicate(records, "Any Name", 23.810332, 90.412518, customerCode = "PNCM-059"),
        )
        assertNotNull(
            Validation.findDuplicate(records, "Any Name", 23.810332, 90.412518, customerCode = "pncm 059"),
        )
        assertNotNull(
            Validation.findDuplicate(records, "Any Name", 23.810332, 90.412518, customerCode = "pncm_059"),
        )
        // A genuinely different code never collides.
        assertNull(
            Validation.findDuplicate(records, "Any Name", 23.810332, 90.412518, customerCode = "PNCM060"),
        )
    }

    @Test
    fun `customer search matches across separator variants of the same customer code`() {
        // Stored "PNCM-059" is found by "PNCM059" and vice versa.
        assertTrue(
            Validation.matchesCustomerQuery(
                name = "", address = "", notes = "", category = "",
                query = "PNCM059", customerCode = "PNCM-059",
            ),
        )
        assertTrue(
            Validation.matchesCustomerQuery(
                name = "", address = "", notes = "", category = "",
                query = "PNCM-059", customerCode = "PNCM059",
            ),
        )
        assertTrue(
            Validation.matchesCustomerQuery(
                name = "", address = "", notes = "", category = "",
                query = "pncm 059", customerCode = "PNCM_059",
            ),
        )
        // Partial fragments still match.
        assertTrue(
            Validation.matchesCustomerQuery(
                name = "", address = "", notes = "", category = "",
                query = "059", customerCode = "PNCM-059",
            ),
        )
        // A different code does not match.
        assertFalse(
            Validation.matchesCustomerQuery(
                name = "", address = "", notes = "", category = "",
                query = "PNCM060", customerCode = "PNCM-059",
            ),
        )
        // A separator-only query never matches everything.
        assertFalse(
            Validation.matchesCustomerQuery(
                name = "", address = "", notes = "", category = "",
                query = "-_ ", customerCode = "PNCM-059",
            ),
        )
    }

    @Test
    fun `customer search matches phone by display form and by digits`() {
        assertTrue(
            Validation.matchesCustomerQuery(
                name = "Rahim", address = "", notes = "", category = "",
                query = "01712", phone = "01712-345678",
            ),
        )
        assertTrue(
            Validation.matchesCustomerQuery(
                name = "Rahim", address = "", notes = "", category = "",
                query = "345678", phone = "+880 1712-345678",
            ),
        )
        assertFalse(
            Validation.matchesCustomerQuery(
                name = "Rahim", address = "", notes = "", category = "",
                query = "9999", phone = "01712-345678",
            ),
        )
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
