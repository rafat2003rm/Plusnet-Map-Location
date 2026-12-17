package com.oneclick.locationfinder.core.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class CustomerDisplayStateTest {

    private fun customer(
        name: String = "",
        customerCode: String = "PNCM001",
        isDraft: Boolean = false,
    ) = CustomerLocationEntity(
        id = "pppoe-only",
        name = name,
        latitude = 23.810332,
        longitude = 90.412518,
        accuracyMeters = 8f,
        gpsSource = "gps",
        isDraft = isDraft,
        createdAt = 1_700_000_000_000L,
        updatedAt = 1_700_000_000_000L,
        customerCode = customerCode,
    )

    @Test
    fun `finalized pppoe only record is not pending and has no secondary label`() {
        val state = customer().toDisplayState()

        assertFalse(state.isPending)
        assertEquals("PNCM001", state.primaryLabel)
        assertNull(state.secondaryLabel)
    }

    @Test
    fun `draft with a customer code remains pending`() {
        val state = customer(isDraft = true).toDisplayState()

        assertEquals(true, state.isPending)
        assertEquals("PNCM001", state.primaryLabel)
    }

    @Test
    fun `legacy incomplete finalized record is pending`() {
        val state = customer(name = "", customerCode = "").toDisplayState()

        assertEquals(true, state.isPending)
        assertEquals("", state.primaryLabel)
        assertNull(state.secondaryLabel)
    }

    @Test
    fun `code and name use code primary with name secondary`() {
        val state = customer(name = "Rahim Traders").toDisplayState()

        assertFalse(state.isPending)
        assertEquals("PNCM001", state.primaryLabel)
        assertEquals("Rahim Traders", state.secondaryLabel)
    }
}
