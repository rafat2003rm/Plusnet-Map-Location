package com.oneclick.locationfinder.feature.customers

import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import com.oneclick.locationfinder.core.preferences.AppLanguage
import com.oneclick.locationfinder.ui.strings.stringsFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomerDetailRowsTest {

    private val strings = stringsFor(AppLanguage.ENGLISH)

    private val pppoeOnly = CustomerLocationEntity(
        id = "pppoe-only",
        name = "",
        latitude = 23.810332,
        longitude = 90.412518,
        accuracyMeters = 8f,
        gpsSource = "gps",
        isDraft = false,
        createdAt = 1_700_000_000_000L,
        updatedAt = 1_700_000_000_000L,
        customerCode = "PNCM001",
    )

    @Test
    fun `pppoe id appears exactly once and optional blank name is omitted`() {
        val rows = buildCustomerDetailRows(pppoeOnly, strings)

        assertEquals(1, rows.count { it.type == CustomerDetailRowType.CUSTOMER_CODE })
        assertEquals(0, rows.count { it.type == CustomerDetailRowType.CUSTOMER_NAME })
        assertEquals("PPPoE / Customer ID", rows.single().label)
        assertEquals("PNCM001", rows.single().value)
        assertFalse(rows.any { it.value.contains("Unnamed location") })
    }

    @Test
    fun `optional name is rendered only when present`() {
        val rows = buildCustomerDetailRows(pppoeOnly.copy(name = "Rahim Traders"), strings)

        assertEquals(1, rows.count { it.type == CustomerDetailRowType.CUSTOMER_CODE })
        assertEquals(1, rows.count { it.type == CustomerDetailRowType.CUSTOMER_NAME })
        assertEquals("Customer Name (optional)", rows.first { it.type == CustomerDetailRowType.CUSTOMER_NAME }.label)
        assertTrue(rows.none { it.label.contains("PPPoE ID (optional)") })
    }
}
