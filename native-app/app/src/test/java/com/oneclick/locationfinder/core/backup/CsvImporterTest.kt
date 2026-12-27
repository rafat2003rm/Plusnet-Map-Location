package com.oneclick.locationfinder.core.backup

import com.oneclick.locationfinder.core.data.CustomerMergePolicy
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import com.oneclick.locationfinder.core.export.CsvExporter
import com.oneclick.locationfinder.core.location.ManualPlacementPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * v3.3.13: the pure CSV (Excel) importer — RFC 4180 quoting, header aliases
 * (our own exporter output + common ISP spreadsheets), honest invalid-row
 * skipping, and clean merge integration through [CustomerMergePolicy] so an
 * updated ISP spreadsheet never duplicates existing subscribers.
 */
class CsvImporterTest {

    private val ourHeaders = CsvExporter.HEADERS.joinToString(",")

    private fun rowOf(
        code: String,
        name: String,
        phone: String,
        floor: String,
        box: String,
        lat: String,
        lng: String,
        accuracy: String,
        address: String,
        notes: String,
        date: String,
        time: String,
    ) = listOf(
        "1", code, name, phone, floor, box, lat, lng, accuracy, address, notes, date, time,
    ).joinToString(",") { CsvExporter.escapeField(it) }

    @Test
    fun `our own exporter output round-trips through the importer`() {
        val csv = listOf(
            ourHeaders,
            rowOf("PNCM059", "Rahim Traders", "01711-123456", "3A", "BOX-12",
                "23.467039", "91.165739", "±8 m", "Mirpur 10", "night visit",
                "2026-12-01", "10:00:00"),
        ).joinToString("\r\n")

        val result = CsvImporter.parse(csv, nowMillis = 5_000L)

        assertEquals(1, result.entities.size)
        assertEquals(0, result.invalidSkipped)
        val row = result.entities.single()
        assertEquals("PNCM059", row.customerCode)
        assertEquals("Rahim Traders", row.name)
        assertEquals("01711-123456", row.phone)
        assertEquals("3A", row.floorFlat)
        assertEquals("BOX-12", row.boxInfo)
        assertEquals(23.467039, row.latitude, 1e-9)
        assertEquals(91.165739, row.longitude, 1e-9)
        assertEquals("Mirpur 10", row.address)
        assertEquals("night visit", row.notes)
        assertEquals(ManualPlacementPolicy.SOURCE_CSV_IMPORT, row.gpsSource)
        assertEquals(null, row.accuracyMeters)
        assertFalse(row.isDraft) // has a PPPoE code → finalized
        assertEquals(5_000L, row.createdAt)
    }

    @Test
    fun `common ISP spreadsheet aliases map case-insensitively`() {
        val csv = "pppoe id,Name,Mobile,Lat,Lon,Site Address,Floor,TJ Box,Remarks,Cat\r\n" +
            "PNCM077,Karim,01811,23.5,91.2,Dhaka,5B,BOX-9,call first,FTTH\r\n"

        val result = CsvImporter.parse(csv)

        val row = result.entities.single()
        assertEquals("PNCM077", row.customerCode)
        assertEquals("Karim", row.name)
        assertEquals("01811", row.phone)
        assertEquals(23.5, row.latitude, 1e-9)
        assertEquals(91.2, row.longitude, 1e-9)
        assertEquals("Dhaka", row.address)
        assertEquals("5B", row.floorFlat)
        assertEquals("BOX-9", row.boxInfo)
        assertEquals("call first", row.notes)
        assertEquals("FTTH", row.category)
    }

    @Test
    fun `uppercase headers and Latitude Longitude aliases work`() {
        val csv = "CUSTOMER CODE,CUSTOMER NAME,PHONE NUMBER,LATITUDE,LONGITUDE\r\n" +
            "PNCM100,Rahim,01711,23.467039,91.165739\r\n"

        val row = CsvImporter.parse(csv).entities.single()
        assertEquals("PNCM100", row.customerCode)
        assertEquals("Rahim", row.name)
        assertEquals(23.467039, row.latitude, 1e-9)
        assertEquals(91.165739, row.longitude, 1e-9)
    }

    @Test
    fun `specific header wins when a bare ID row-number column also exists`() {
        // "ID" (row number) and "Customer Code" both alias the code field —
        // the longer, more specific canonical header must win.
        val csv = "SL,ID,Customer Code,Name,Latitude,Longitude\r\n" +
            "1,42,PNCM059,Rahim,23.467039,91.165739\r\n"

        val row = CsvImporter.parse(csv).entities.single()
        assertEquals("PNCM059", row.customerCode)
    }

    @Test
    fun `rfc 4180 quotes commas embedded quotes and newlines are honoured`() {
        val csv = "Customer Code,Name,Notes,Latitude,Longitude\r\n" +
            "PNCM059,\"Rahim, \"\"Big\"\" House\",\"line one\r\nline two, with comma\",23.467039,91.165739\r\n"

        val result = CsvImporter.parse(csv)

        val row = result.entities.single()
        assertEquals("Rahim, \"Big\" House", row.name)
        assertEquals("line one\r\nline two, with comma", row.notes)
        assertEquals(23.467039, row.latitude, 1e-9)
    }

    @Test
    fun `utf-8 bom and bare LF line endings are handled`() {
        val csv = "\uFEFFCustomer Code,Name,Latitude,Longitude\n" +
            "PNCM059,Rahim,23.467039,91.165739\n"

        val row = CsvImporter.parse(csv).entities.single()
        assertEquals("PNCM059", row.customerCode)
        assertEquals("Rahim", row.name)
    }

    @Test
    fun `invalid rows are skipped with an honest count`() {
        val csv = "Customer Code,Name,Latitude,Longitude\r\n" +
            "PNCM059,Rahim,23.467039,91.165739\r\n" +      // valid
            "PNCM060,Karim,,91.165739\r\n" +               // missing lat
            "PNCM061,Amin,abc,91.165739\r\n" +             // non-numeric
            "PNCM062,Babu,95.0,91.165739\r\n" +            // lat out of range
            "PNCM063,Chai,23.467039,181.0\r\n" +           // lng out of range
            "PNCM064,Dalu,0.0,0.0\r\n" +                   // (0,0) rejected
            "\r\n" +                                        // empty line — not data
            "PNCM065,Elias,23.467039,91.165739\r\n"        // valid

        val result = CsvImporter.parse(csv)

        assertEquals(2, result.entities.size)
        assertEquals(5, result.invalidSkipped)
        assertEquals(7, result.dataRows)
        assertEquals(listOf("PNCM059", "PNCM065"), result.entities.map { it.customerCode })
    }

    @Test
    fun `rows without any identity become drafts, coordinate-only rows too`() {
        val csv = "Phone,Latitude,Longitude\r\n01711,23.467039,91.165739\r\n"

        val row = CsvImporter.parse(csv).entities.single()
        assertTrue(row.isDraft) // no code and no name → still a draft
        assertEquals("", row.customerCode)
        assertEquals("", row.name)
        assertEquals(ManualPlacementPolicy.SOURCE_CSV_IMPORT, row.gpsSource)
    }

    @Test
    fun `missing lat lng columns fail cleanly`() {
        try {
            CsvImporter.parse("Name,Phone,Address\r\nRahim,01711,Dhaka\r\n")
            fail("a CSV without coordinates must be rejected")
        } catch (e: CsvImporter.CsvParseException) {
            assertTrue(e.message!!.contains("Latitude"))
        }
    }

    @Test
    fun `empty content fails cleanly`() {
        try {
            CsvImporter.parse("   \r\n ")
            fail("empty CSV must be rejected")
        } catch (e: CsvImporter.CsvParseException) {
            // expected
        }
    }

    @Test
    fun `field length caps are enforced at the importer boundary`() {
        val longName = "a".repeat(300)
        val longCode = "b".repeat(300)
        val csv = "Customer Code,Name,Latitude,Longitude\r\n$longCode,$longName,23.467039,91.165739\r\n"

        val row = CsvImporter.parse(csv).entities.single()
        assertEquals(60, row.customerCode.length)
        assertEquals(120, row.name.length)
    }

    @Test
    fun `merge integration - re-importing an updated spreadsheet never duplicates`() {
        // Existing device record (same normalized PPPoE ID, different
        // display form) with a populated local photo.
        val existing = CustomerLocationEntity(
            id = "row-a",
            name = "Rahim",
            latitude = 23.467039,
            longitude = 91.165739,
            accuracyMeters = 8f,
            gpsSource = "fused_gps",
            address = "Mirpur 10",
            notes = "",
            category = "",
            isDraft = false,
            createdAt = 1_000L,
            updatedAt = 1_000L,
            phone = "01711",
            customerCode = "PNCM059",
            floorFlat = "",
            boxInfo = "",
            photoPath = "/data/local/gate.webp",
        )

        // The ISP's updated spreadsheet: same ID (lowercase), updated box +
        // phone, blank name (must NOT wipe the existing name).
        val csv = "PPPoE ID,Name,Phone,Floor,Box,Latitude,Longitude,Notes\r\n" +
            "pncm-059,,01899-777,4C,BOX-77,23.467039,91.165739,updated visit\r\n"
        val parsed = CsvImporter.parse(csv, nowMillis = 9_000L)
        assertEquals(1, parsed.entities.size)

        val plan = CustomerMergePolicy.planMerge(listOf(existing), parsed.entities)

        assertEquals(0, plan.inserted) // never a second row for the same ID
        assertEquals(1, plan.merged)
        assertEquals(0, plan.unchanged)
        val merged = plan.toUpdate.single()
        assertEquals("row-a", merged.id)
        assertEquals("Rahim", merged.name)          // blank incoming never wipes
        assertEquals("01899-777", merged.phone)     // newer record wins conflict
        assertEquals("4C", merged.floorFlat)        // blank existing filled
        assertEquals("BOX-77", merged.boxInfo)      // blank existing filled
        assertEquals("updated visit", merged.notes) // blank existing filled
        assertEquals("/data/local/gate.webp", merged.photoPath) // local photo safe
        assertEquals(23.467039, merged.latitude, 1e-9)          // finalized coords immutable
        assertEquals(9_000L, merged.updatedAt)
    }

    @Test
    fun `formula-looking cells are stored as plain text (export neutralises on write)`() {
        // RFC 4180 doubling for the embedded quotes.
        val csvRow = """PNCM059,"=HYPERLINK(""http://evil"",""x"")",23.467039,91.165739"""
        val csv = "Customer Code,Name,Latitude,Longitude\r\n$csvRow\r\n"

        val row = CsvImporter.parse(csv).entities.single()
        // Stored verbatim (trimmed); the EXPORT path re-neutralises it.
        assertEquals("""=HYPERLINK("http://evil","x")""", row.name)
        val reExported = CsvExporter.buildCsv(listOf(row))
        assertTrue(reExported.contains("'=HYPERLINK"))
    }
}