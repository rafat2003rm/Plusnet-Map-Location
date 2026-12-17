package com.oneclick.locationfinder.core.export

import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PppoeOnlyExportTest {

    private val customer = CustomerLocationEntity(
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
    fun `csv keeps the pppoe id and never adds an unnamed placeholder`() {
        val csv = CsvExporter.buildCsv(listOf(customer))

        assertTrue(csv.contains("PNCM001"))
        assertFalse(csv.contains("Unnamed location"))
    }

    @Test
    fun `kml keeps the pppoe id and never adds an unnamed placeholder`() {
        val kml = KmlExporter.buildKml(listOf(customer.toKmlCustomer()))

        assertTrue(kml.contains("PNCM001"))
        assertFalse(kml.contains("Unnamed location"))
    }

    @Test
    fun `pdf row keeps the pppoe id and never adds an unnamed placeholder`() {
        val row = buildPdfExportRow(customer, 1)

        assertEquals("PNCM001", row[1])
        assertEquals("—", row[2])
        assertFalse(row.any { it.contains("Unnamed location") })
    }
}
