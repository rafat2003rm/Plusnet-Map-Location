package com.oneclick.locationfinder.core.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RasterMapConfigTest {

    @Test
    fun `satellite style uses Esri imagery under CARTO labels with raster layers`() {
        val json = RasterMapConfig.satelliteStyleJson()
        assertTrue(json.contains(RasterMapConfig.SATELLITE_TILE_URL))
        assertTrue(json.contains(RasterMapConfig.SATELLITE_LABELS_TILE_URL))
        assertTrue(json.contains("\"type\":\"raster\""))
        assertTrue(json.contains("esri-imagery"))
        assertTrue(json.contains("labels-overlay"))
        assertTrue(json.indexOf("esri-imagery") < json.indexOf("labels-overlay"))
        assertTrue(json.contains("tileSize\":256"))
        assertTrue(json.contains("Esri, Maxar"))
        assertFalse(json.contains("googleapis", ignoreCase = true))
        assertFalse(json.contains("AIza", ignoreCase = true))
    }

    @Test
    fun `raster street style uses CARTO Positron under label-only tiles`() {
        val json = RasterMapConfig.rasterStreetStyleJson()
        assertTrue(json.contains(RasterMapConfig.RASTER_STREET_TILE_URL))
        assertTrue(json.contains(RasterMapConfig.RASTER_STREET_LABELS_TILE_URL))
        assertTrue(json.contains("positron-base"))
        assertTrue(json.contains("labels-overlay"))
        assertTrue(json.indexOf("positron-base") < json.indexOf("labels-overlay"))
        assertTrue(json.contains("\"type\":\"raster\""))
        assertTrue(json.contains("tileSize\":256"))
        assertTrue(json.contains(RasterMapConfig.RASTER_STREET_ATTRIBUTION_TEXT))
        assertFalse(json.contains("googleapis", ignoreCase = true))
        assertFalse(json.contains("AIza", ignoreCase = true))
    }

    @Test
    fun `raster configs are distinct and expose stable attribution`() {
        assertNotEquals(
            RasterMapConfig.satelliteStyleJson(),
            RasterMapConfig.rasterStreetStyleJson(),
        )
        assertEquals(
            "© OpenStreetMap contributors © CARTO",
            RasterMapConfig.RASTER_STREET_ATTRIBUTION_TEXT,
        )
        assertEquals(
            "© Esri · © OpenStreetMap contributors © CARTO",
            RasterMapConfig.SATELLITE_ATTRIBUTION_TEXT,
        )
        assertEquals(256, RasterMapConfig.TILE_SIZE)
    }

    @Test
    fun `MapProviderConfig exposes the same raster configs`() {
        assertEquals(
            RasterMapConfig.satelliteStyleJson(),
            MapProviderConfig.satelliteStyleJson(),
        )
        assertEquals(
            RasterMapConfig.rasterStreetStyleJson(),
            MapProviderConfig.rasterStreetStyleJson(),
        )
        assertEquals(
            RasterMapConfig.RASTER_STREET_ATTRIBUTION_TEXT,
            MapProviderConfig.RASTER_STREET_ATTRIBUTION_TEXT,
        )
    }
}