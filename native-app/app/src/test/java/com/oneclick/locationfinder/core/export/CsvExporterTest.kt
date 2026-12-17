package com.oneclick.locationfinder.core.export

import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvExporterTest {

    private fun record(
        name: String = "Rahim Traders",
        lat: Double = 23.810332,
        lng: Double = 90.412518,
        accuracy: Float? = 12f,
        address: String = "Dhaka",
        notes: String = "Call first",
        createdAt: Long = 1_700_000_000_000L,
        phone: String = "",
        customerCode: String = "",
        floorFlat: String = "",
        boxInfo: String = "",
    ) = CustomerLocationEntity(
        id = "id-1",
        name = name,
        latitude = lat,
        longitude = lng,
        accuracyMeters = accuracy,
        gpsSource = "fused_gps",
        address = address,
        notes = notes,
        category = "",
        isDraft = false,
        createdAt = createdAt,
        updatedAt = createdAt,
        phone = phone,
        customerCode = customerCode,
        floorFlat = floorFlat,
        boxInfo = boxInfo,
    )

    @Test
    fun `headers match the product spec order`() {
        assertEquals(
            listOf(
                "SL",
                "Customer / PPPoE ID",
                "Customer Name",
                "Phone Number",
                "Floor / Flat",
                "TJ Box / Splitter",
                "Latitude",
                "Longitude",
                "GPS Accuracy",
                "Address",
                "Notes",
                "Date",
                "Time",
            ),
            CsvExporter.HEADERS,
        )
    }

    @Test
    fun `phone column is exported and formula-neutralised`() {
        val csv = CsvExporter.buildCsv(listOf(record(phone = "+88017123456")))
        // A leading '+' would open a spreadsheet formula: must be escaped.
        assertTrue(csv.contains("'+88017123456"))
        val plain = CsvExporter.buildCsv(listOf(record(phone = "01712-345678")))
        assertTrue(plain.contains("Rahim Traders,,01712-345678,,,"))
        // No phone -> empty field, column count unchanged.
        val empty = CsvExporter.buildCsv(listOf(record()))
        assertTrue(empty.contains("Rahim Traders,,,,,23.810332"))
    }

    @Test
    fun `isp identity columns are exported`() {
        val csv = CsvExporter.buildCsv(
            listOf(
                record(
                    customerCode = "rafat_net",
                    floorFlat = "2nd Floor",
                    boxInfo = "TJ-14, Port 3",
                ),
            ),
        )
        assertTrue(csv.contains("rafat_net,Rahim Traders,,2nd Floor,\"TJ-14, Port 3\""))
    }

    @Test
    fun `csv has BOM, CRLF and fixed 6-decimal coordinates`() {
        val csv = CsvExporter.buildCsv(listOf(record()))
        assertTrue(csv.startsWith("\uFEFF"))
        assertTrue(csv.contains("\r\n"))
        assertTrue(csv.contains("23.810332,90.412518"))
        // Empty accuracy renders as an empty field, never "null".
        val noAcc = CsvExporter.buildCsv(listOf(record(accuracy = null)))
        assertTrue(noAcc.contains("23.810332,90.412518,,"))
    }

    @Test
    fun `quoting doubles quotes and wraps commas and newlines`() {
        val csv = CsvExporter.buildCsv(
            listOf(record(name = "A, \"B\"", notes = "line1\nline2")),
        )
        assertTrue(csv.contains("\"A, \"\"B\"\"\""))
        assertTrue(csv.contains("\"line1\nline2\""))
    }

    @Test
    fun `formula injection is neutralised in text but not in numbers`() {
        assertEquals("'=SUM(A1:A2)", CsvExporter.neutralizeFormula("=SUM(A1:A2)"))
        assertEquals("'+2+2", CsvExporter.neutralizeFormula("+2+2"))
        assertEquals("'-2+2", CsvExporter.neutralizeFormula("-2+2"))
        assertEquals("'@evil", CsvExporter.neutralizeFormula("@evil"))
        assertEquals("' =formula", CsvExporter.neutralizeFormula(" =formula"))
        assertEquals("Normal text", CsvExporter.neutralizeFormula("Normal text"))
        // Negative coordinates keep their minus sign (numeric field path).
        val csv = CsvExporter.buildCsv(listOf(record(lat = -33.8568, lng = -151.2153)))
        assertTrue(csv.contains("-33.856800,-151.215300"))
    }

    @Test
    fun `bangla text survives untouched`() {
        val csv = CsvExporter.buildCsv(listOf(record(name = "রহিম ট্রেডার্স", notes = "সকালে ফোন করবেন")))
        assertTrue(csv.contains("রহিম ট্রেডার্স"))
        assertTrue(csv.contains("সকালে ফোন করবেন"))
    }

    @Test
    fun `empty list yields a header-only file`() {
        val csv = CsvExporter.buildCsv(emptyList())
        assertEquals("\uFEFF" + CsvExporter.HEADERS.joinToString(",") + "\r\n", csv)
    }

    @Test
    fun `csv bytes start with the UTF-8 BOM`() {
        val bytes = CsvExporter.buildCsvBytes(listOf(record()))
        assertEquals(0xEF.toByte(), bytes[0])
        assertEquals(0xBB.toByte(), bytes[1])
        assertEquals(0xBF.toByte(), bytes[2])
    }
}
