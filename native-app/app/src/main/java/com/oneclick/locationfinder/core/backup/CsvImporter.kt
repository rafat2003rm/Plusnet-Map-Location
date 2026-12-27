package com.oneclick.locationfinder.core.backup

import com.oneclick.locationfinder.core.common.Validation
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import com.oneclick.locationfinder.core.location.ManualPlacementPolicy

/**
 * v3.3.13: pure bulk CSV (Excel) customer importer — the read side of the
 * zero-server team sync. No Android imports; JVM-unit-tested. The
 * repository validates coordinates, skips invalid rows with an honest count
 * and merges the survivors through [com.oneclick.locationfinder.core.data.
 * CustomerMergePolicy] in a single Room transaction, so importing an updated
 * ISP spreadsheet NEVER duplicates existing subscribers.
 *
 * Supported columns (case-insensitive headers, whitespace/slash/underscore/
 * hyphen-insensitive — matches our own [com.oneclick.locationfinder.core.
 * export.CsvExporter] output plus common ISP spreadsheets):
 * - PPPoE ID: `PPPoE ID`, `PPPoE`, `Customer Code`, `Customer / PPPoE ID`,
 *   `Customer ID`, `ID`, `Account ID`, `Connection ID`, …
 * - Name: `Name`, `Customer Name`, `Customer`, `Client Name`, …
 * - Phone: `Phone`, `Phone Number`, `Mobile`, `Contact`, …
 * - Coordinates: `Latitude`/`Lat`, `Longitude`/`Lng`/`Lon`/`Long`
 * - `Address`, `Floor`/`Flat`/`Floor / Flat`, `Box`/`TJ Box`/`TJ Box /
 *   Splitter`/`Box / Splitter`/`Splitter`, `Notes`/`Remarks`, `Category`.
 * Unknown columns (SL, Date, Time, GPS Accuracy, …) are ignored. When two
 * headers map to one field (e.g. `ID` and `Customer Code`), the more
 * specific (longer) canonical header wins.
 *
 * RFC 4180 quoting is honoured (quoted fields, doubled `""` escapes,
 * embedded commas/newlines, CRLF or LF, optional UTF-8 BOM). Rows without a
 * valid, in-range, non-(0,0) coordinate pair are skipped and counted —
 * coordinates are never fabricated. Imported rows carry
 * `gpsSource = csv_import` (manually placed: GPS refinement never
 * overwrites a spreadsheet coordinate) and `createdAt/updatedAt = now`
 * (the spreadsheet is the newer data, so it wins merge conflicts).
 */
object CsvImporter {

    /** Clean, user-facing parse failure (not a valid customer CSV). */
    class CsvParseException(message: String) : Exception(message)

    data class CsvImportResult(
        /** Valid rows ready for [CustomerMergePolicy][com.oneclick.locationfinder.core.data.CustomerMergePolicy]. */
        val entities: List<CustomerLocationEntity>,
        /** Rows skipped because coordinates were missing/invalid (honest count). */
        val invalidSkipped: Int,
        /** Total non-empty data rows seen (entities.size + invalidSkipped). */
        val dataRows: Int,
    )

    private enum class CsvField { CODE, NAME, PHONE, LAT, LNG, ADDRESS, FLOOR, BOX, NOTES, CATEGORY }

    private val CODE_ALIASES = setOf(
        "pppoeid", "pppoe", "customercode", "customerid", "id", "accountid",
        "account", "connectionid", "userid", "customerpppoeid", "pppoecustomerid",
        "pppoecode",
    )
    private val NAME_ALIASES = setOf(
        "name", "customername", "customer", "clientname", "client",
    )
    private val PHONE_ALIASES = setOf(
        "phone", "phonenumber", "phoneno", "mobile", "mobileno", "mobilenumber",
        "contact", "contactnumber", "cell", "cellphone",
    )
    private val LAT_ALIASES = setOf("latitude", "lat")
    private val LNG_ALIASES = setOf("longitude", "lng", "lon", "long")
    private val ADDRESS_ALIASES = setOf("address", "addr", "siteaddress", "locationaddress")
    private val FLOOR_ALIASES = setOf(
        "floor", "flat", "floorflat", "floorandflat",
    )
    private val BOX_ALIASES = setOf(
        "box", "tjbox", "boxsplitter", "tjboxsplitter", "boxinfo", "splitter", "tjboxsplit",
    )
    private val NOTES_ALIASES = setOf(
        "notes", "note", "remarks", "comment", "comments", "remark",
    )
    private val CATEGORY_ALIASES = setOf("category", "cat", "servicecategory", "servicetype")

    fun parse(
        content: String,
        nowMillis: Long = System.currentTimeMillis(),
    ): CsvImportResult {
        val cleaned = content.removePrefix("\uFEFF")
        if (cleaned.isBlank()) {
            throw CsvParseException("This CSV file is empty.")
        }
        val rows = tokenize(cleaned)
        if (rows.isEmpty()) {
            throw CsvParseException("This CSV file is empty.")
        }
        val columnByField = mapHeaders(rows.first())
        val latIndex = columnByField[CsvField.LAT]
        val lngIndex = columnByField[CsvField.LNG]
        if (latIndex == null || lngIndex == null) {
            throw CsvParseException(
                "This file has no Latitude/Longitude columns — " +
                    "it does not look like a customer location CSV.",
            )
        }

        val entities = mutableListOf<CustomerLocationEntity>()
        var invalidSkipped = 0
        var dataRows = 0
        for (row in rows.drop(1)) {
            if (row.all { it.isBlank() }) continue // truly empty line — not data
            dataRows++
            val latText = row.getOrNull(latIndex)?.trim()
            val lngText = row.getOrNull(lngIndex)?.trim()
            val lat = latText?.toDoubleOrNull()
            val lng = lngText?.toDoubleOrNull()
            if (lat == null || lng == null || !Validation.isValidCoordinate(lat, lng)) {
                invalidSkipped++
                continue
            }
            val code = text(row, columnByField[CsvField.CODE], Validation.MAX_CUSTOMER_CODE_LENGTH)
            val name = text(row, columnByField[CsvField.NAME], Validation.MAX_NAME_LENGTH)
            val phone = Validation.sanitizePhone(text(row, columnByField[CsvField.PHONE], Validation.MAX_PHONE_LENGTH))
            val address = text(row, columnByField[CsvField.ADDRESS], Validation.MAX_ADDRESS_LENGTH)
            val notes = text(row, columnByField[CsvField.NOTES], Validation.MAX_NOTES_LENGTH)
            val category = text(row, columnByField[CsvField.CATEGORY], Validation.MAX_CATEGORY_LENGTH)
            val floorFlat = text(row, columnByField[CsvField.FLOOR], Validation.MAX_FLOOR_FLAT_LENGTH)
            val boxInfo = text(row, columnByField[CsvField.BOX], Validation.MAX_BOX_INFO_LENGTH)
            entities += CustomerLocationEntity(
                id = Validation.newId(),
                name = name,
                latitude = lat,
                longitude = lng,
                // A spreadsheet never carries a live GPS accuracy radius.
                accuracyMeters = null,
                gpsSource = ManualPlacementPolicy.SOURCE_CSV_IMPORT,
                address = address,
                notes = notes,
                category = category,
                isDraft = code.isBlank() && name.isBlank(),
                createdAt = nowMillis,
                updatedAt = nowMillis,
                phone = phone,
                customerCode = code,
                floorFlat = floorFlat,
                boxInfo = boxInfo,
                photoPath = "",
            )
        }
        return CsvImportResult(
            entities = entities,
            invalidSkipped = invalidSkipped,
            dataRows = dataRows,
        )
    }

    private fun text(row: List<String>, index: Int?, maxLength: Int): String {
        if (index == null) return ""
        return row.getOrNull(index)?.trim()?.take(maxLength) ?: ""
    }

    /** Lowercase, keep only letters/digits — slash/space/underscore-insensitive. */
    private fun canonicalHeader(header: String): String =
        header.lowercase().filter { it.isLetterOrDigit() }

    private fun fieldFor(canonical: String): CsvField? = when {
        canonical in CODE_ALIASES -> CsvField.CODE
        canonical in NAME_ALIASES -> CsvField.NAME
        canonical in PHONE_ALIASES -> CsvField.PHONE
        canonical in LAT_ALIASES -> CsvField.LAT
        canonical in LNG_ALIASES -> CsvField.LNG
        canonical in ADDRESS_ALIASES -> CsvField.ADDRESS
        canonical in FLOOR_ALIASES -> CsvField.FLOOR
        canonical in BOX_ALIASES -> CsvField.BOX
        canonical in NOTES_ALIASES -> CsvField.NOTES
        canonical in CATEGORY_ALIASES -> CsvField.CATEGORY
        else -> null
    }

    /**
     * Maps header columns to fields. When several headers alias the same
     * field, the LONGER canonical form wins (more specific: `Customer Code`
     * beats a bare row-number `ID` column).
     */
    private fun mapHeaders(headers: List<String>): Map<CsvField, Int> {
        val best = mutableMapOf<CsvField, Pair<Int, String>>()
        headers.forEachIndexed { index, header ->
            val canonical = canonicalHeader(header)
            if (canonical.isEmpty()) return@forEachIndexed
            val field = fieldFor(canonical) ?: return@forEachIndexed
            val current = best[field]
            if (current == null || canonical.length > current.second.length) {
                best[field] = index to canonical
            }
        }
        return best.mapValues { it.value.first }
    }

    /**
     * RFC 4180 tokenizer: quoted fields (doubled `""` escapes, embedded
     * commas/newlines), CRLF or LF row endings, BOM stripped by the caller.
     * An unterminated trailing quote is closed leniently at EOF.
     */
    private fun tokenize(content: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val row = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < content.length) {
            val ch = content[i]
            when {
                inQuotes -> {
                    if (ch == '"') {
                        if (i + 1 < content.length && content[i + 1] == '"') {
                            field.append('"')
                            i += 2
                        } else {
                            inQuotes = false
                            i++
                        }
                    } else {
                        field.append(ch)
                        i++
                    }
                }
                ch == '"' -> {
                    inQuotes = true
                    i++
                }
                ch == ',' -> {
                    row += field.toString()
                    field.setLength(0)
                    i++
                }
                ch == '\r' -> {
                    if (i + 1 < content.length && content[i + 1] == '\n') i++
                    row += field.toString()
                    field.setLength(0)
                    rows += row.toList()
                    row.clear()
                    i++
                }
                ch == '\n' -> {
                    row += field.toString()
                    field.setLength(0)
                    rows += row.toList()
                    row.clear()
                    i++
                }
                else -> {
                    field.append(ch)
                    i++
                }
            }
        }
        // Final field/row when the file does not end with a newline.
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row += field.toString()
            rows += row.toList()
        }
        return rows
    }
}