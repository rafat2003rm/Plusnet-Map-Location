package com.oneclick.locationfinder.core.location

import java.util.Locale

/**
 * v3.3.13: one pure rule for "this coordinate was placed by a human, not by
 * the GPS engine" — the single source of truth shared by the draft
 * refinement loop, the roof-snap highlight and the pin-adjust guards.
 *
 * A manually placed draft must NEVER be silently overwritten by live GPS
 * refinement or nagged to roof-snap its own placement:
 *
 * - [LiveCapturePolicy.SOURCE_MANUAL_PIN] (`manual_pin`) — v3.3.9 dragged pin;
 * - `pin_adjusted` — v3.2.5 Satellite Pin-Adjust confirmation;
 * - [SOURCE_PASTED_LINK] — v3.3.13 coordinate from a Google Maps link;
 * - [SOURCE_PASTED_COORDS] — v3.3.13 pasted raw `lat, lng` text;
 * - `csv_import` — v3.3.13 coordinate from an ISP spreadsheet row (the
 *   spreadsheet is authoritative until the technician adjusts the pin).
 *
 * Comparison is trimmed + case-insensitive so a stored source string can
 * never dodge the guard by casing.
 */
object ManualPlacementPolicy {

    /** v3.3.13: coordinate came from a (resolved) Google Maps link. */
    const val SOURCE_PASTED_LINK = "pasted_link"

    /** v3.3.13: coordinate was pasted as raw `lat, lng` text. */
    const val SOURCE_PASTED_COORDS = "pasted_coords"

    /** v3.3.13: coordinate came from a bulk CSV (Excel) import row. */
    const val SOURCE_CSV_IMPORT = "csv_import"

    /** v3.2.5 Satellite Pin-Adjust confirmation source. */
    const val SOURCE_PIN_ADJUSTED = "pin_adjusted"

    private val MANUAL_SOURCES: Set<String> = setOf(
        LiveCapturePolicy.SOURCE_MANUAL_PIN,
        SOURCE_PIN_ADJUSTED,
        SOURCE_PASTED_LINK,
        SOURCE_PASTED_COORDS,
        SOURCE_CSV_IMPORT,
    )

    fun isManualSource(gpsSource: String?): Boolean {
        val normalized = gpsSource?.trim()?.lowercase(Locale.US) ?: return false
        return normalized in MANUAL_SOURCES
    }
}