package com.oneclick.locationfinder.core.export

import com.oneclick.locationfinder.core.common.Format
import com.oneclick.locationfinder.core.database.CustomerLocationEntity

/**
 * CSV export — pure Kotlin, unit-tested. Format guarantees (Excel-friendly):
 * - UTF-8 with BOM so Excel opens Bangla/Unicode correctly.
 * - CRLF line endings; RFC 4180 quoting (quotes doubled, fields with comma,
 *   quote or line break wrapped) — multi-line notes round-trip intact.
 * - Formula-injection protection on user text fields (=, +, -, @, tab/CR,
 *   even after leading whitespace → prefixed with `'`). Numeric fields
 *   (serial, coordinates, accuracy, date, time) are never altered, so
 *   negative coordinates keep their minus sign.
 * - Coordinates at fixed 6-decimal precision.
 *
 * Columns (product spec): SL, Customer Name, Phone Number, Latitude,
 * Longitude, GPS Accuracy, Address, Notes, Date, Time. The phone column is
 * free text, so it gets the same formula-injection neutralisation as names
 * (a leading `+` would otherwise open a spreadsheet formula).
 */
object CsvExporter {

    val HEADERS: List<String> = listOf(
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
    )

    fun neutralizeFormula(value: String): String {
        val firstSignificant = value.firstOrNull { it != ' ' && it != '\t' }
        return if (value.startsWith('\t') || value.startsWith('\r') ||
            firstSignificant in listOf('=', '+', '-', '@')
        ) {
            "'$value"
        } else {
            value
        }
    }

    fun escapeField(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\r' || it == '\n' }) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }

    fun sanitizeText(value: String): String = value
        .filter { character ->
            character == '\t' || character == '\n' || character == '\r' ||
                character.code in 0x20..0xD7FF || character.code in 0xE000..0x10FFFF
        }

    fun escapeText(value: String): String = escapeField(neutralizeFormula(sanitizeText(value)))

    fun buildCsv(records: List<CustomerLocationEntity>): String {
        val lines = mutableListOf(HEADERS.joinToString(","))
        records.forEachIndexed { index, record ->
            lines += rowForRecord(record, index + 1).joinToString(",")
        }
        return "\uFEFF" + lines.joinToString("\r\n") + "\r\n"
    }

    fun buildCsvBytes(records: List<CustomerLocationEntity>): ByteArray =
        buildCsv(records).toByteArray(Charsets.UTF_8)

    private fun rowForRecord(record: CustomerLocationEntity, serial: Int): List<String> = listOf(
        serial.toString(),
        escapeText(record.customerCode),
        escapeText(record.name),
        escapeText(record.phone),
        escapeText(record.floorFlat),
        escapeText(record.boxInfo),
        escapeField(Format.coordinate(record.latitude)),
        escapeField(Format.coordinate(record.longitude)),
        escapeField(Format.accuracy(record.accuracyMeters, includeSign = false)),
        escapeText(record.address),
        escapeText(record.notes),
        escapeField(Format.csvDate(record.createdAt)),
        escapeField(Format.csvTime(record.createdAt)),
    )
}
