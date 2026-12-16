package com.oneclick.locationfinder.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the v3.2.1 search fixes:
 *  - LIKE wildcards typed by the user must match literally (ESCAPE '\').
 *  - The offline map/home predicate is partial and case-insensitive over
 *    name and saved address.
 */
class SearchQueryTest {

    @Test
    fun `escapeForLike escapes percent underscore and backslash`() {
        assertEquals("50\\%", Validation.escapeForLike("50%"))
        assertEquals("a\\_b", Validation.escapeForLike("a_b"))
        assertEquals("a\\\\b", Validation.escapeForLike("a\\b"))
        assertEquals("plain", Validation.escapeForLike("plain"))
        assertEquals("", Validation.escapeForLike(""))
    }

    @Test
    fun `matchesCustomerQuery is partial and case-insensitive on name`() {
        assertTrue(
            Validation.matchesCustomerQuery(
                name = "Rahim Traders",
                address = "",
                notes = "",
                category = "",
                query = "rahim",
            ),
        )
        assertTrue(
            Validation.matchesCustomerQuery(
                name = "Rahim Traders",
                address = "",
                notes = "",
                category = "",
                query = "  TRADERS ",
            ),
        )
    }

    @Test
    fun `matchesCustomerQuery searches saved address`() {
        assertTrue(
            Validation.matchesCustomerQuery(
                name = "Rahim Traders",
                address = "House 12, Road 5, Dhaka",
                notes = "",
                category = "",
                query = "road 5",
            ),
        )
    }

    @Test
    fun `matchesCustomerQuery rejects non-matches and blank queries`() {
        assertFalse(
            Validation.matchesCustomerQuery(
                name = "Karim Store",
                address = "Chattogram",
                notes = "closed on friday",
                category = "Shop",
                query = "rahim",
            ),
        )
        assertFalse(
            Validation.matchesCustomerQuery(
                name = "Karim Store",
                address = "Chattogram",
                notes = "",
                category = "",
                query = "   ",
            ),
        )
    }

    @Test
    fun `matchesCustomerQuery covers ISP identity fields`() {
        assertTrue(
            Validation.matchesCustomerQuery(
                name = "",
                address = "",
                notes = "",
                category = "",
                query = "rafat",
                customerCode = "rafat_net",
            ),
        )
        assertTrue(
            Validation.matchesCustomerQuery(
                name = "",
                address = "",
                notes = "",
                category = "",
                query = "left window",
                floorFlat = "2nd Floor, Left Window",
            ),
        )
        assertTrue(
            Validation.matchesCustomerQuery(
                name = "",
                address = "",
                notes = "",
                category = "",
                query = "tj-14",
                boxInfo = "TJ-14, Port 3",
            ),
        )
    }

    @Test
    fun `matchesCustomerQuery also covers notes and category`() {
        assertTrue(
            Validation.matchesCustomerQuery(
                name = "Karim Store",
                address = "",
                notes = "Paid in full",
                category = "",
                query = "paid",
            ),
        )
        assertTrue(
            Validation.matchesCustomerQuery(
                name = "Karim Store",
                address = "",
                notes = "",
                category = "Warehouse",
                query = "ware",
            ),
        )
    }
}
