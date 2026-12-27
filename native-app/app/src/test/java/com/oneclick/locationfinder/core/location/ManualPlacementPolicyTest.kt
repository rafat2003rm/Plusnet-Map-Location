package com.oneclick.locationfinder.core.location

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.3.13: the single "placed by a human" rule shared by draft refinement,
 * the roof-snap highlight and the pin-adjust guards. A pasted link/coords
 * draft or a CSV-imported coordinate must NEVER be silently overwritten by
 * GPS refinement.
 */
class ManualPlacementPolicyTest {

    @Test
    fun `every manually placed source is recognised`() {
        assertTrue(ManualPlacementPolicy.isManualSource(LiveCapturePolicy.SOURCE_MANUAL_PIN))
        assertTrue(ManualPlacementPolicy.isManualSource("pin_adjusted"))
        assertTrue(ManualPlacementPolicy.isManualSource(ManualPlacementPolicy.SOURCE_PASTED_LINK))
        assertTrue(ManualPlacementPolicy.isManualSource(ManualPlacementPolicy.SOURCE_PASTED_COORDS))
        assertTrue(ManualPlacementPolicy.isManualSource(ManualPlacementPolicy.SOURCE_CSV_IMPORT))
    }

    @Test
    fun `gps and backup sources are not manual`() {
        assertFalse(ManualPlacementPolicy.isManualSource("fused_gps"))
        assertFalse(ManualPlacementPolicy.isManualSource("gps"))
        assertFalse(ManualPlacementPolicy.isManualSource("gps_averaged"))
        assertFalse(ManualPlacementPolicy.isManualSource("network"))
        assertFalse(ManualPlacementPolicy.isManualSource("backup"))
        assertFalse(ManualPlacementPolicy.isManualSource(""))
        assertFalse(ManualPlacementPolicy.isManualSource(null))
    }

    @Test
    fun `matching is trimmed and case-insensitive`() {
        assertTrue(ManualPlacementPolicy.isManualSource("  PASTED_LINK "))
        assertTrue(ManualPlacementPolicy.isManualSource("Pin_Adjusted"))
        assertTrue(ManualPlacementPolicy.isManualSource("\tcsv_import\n"))
    }

    @Test
    fun `source constants match the persisted gpsSource strings`() {
        // These exact strings are what MainViewModel.savePastedLocation and
        // CsvImporter persist — a rename here would silently re-enable GPS
        // refinement over manually placed drafts.
        assertTrue(ManualPlacementPolicy.SOURCE_PASTED_LINK == "pasted_link")
        assertTrue(ManualPlacementPolicy.SOURCE_PASTED_COORDS == "pasted_coords")
        assertTrue(ManualPlacementPolicy.SOURCE_CSV_IMPORT == "csv_import")
    }
}