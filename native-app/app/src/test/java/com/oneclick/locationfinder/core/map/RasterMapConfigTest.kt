package com.oneclick.locationfinder.core.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RasterMapConfigTest {

    @Test
    fun `street uses OpenStreetMap over an Esri fallback`() {
        val json = RasterMapConfig.streetStyleJson()
        assertTrue(json.contains(RasterMapConfig.ESRI_STREET_TILE_URL))
        assertTrue(json.contains(RasterMapConfig.OSM_STREET_TILE_URL))
        assertTrue(json.contains("osm-street"))
        assertTrue(json.contains("esri-street"))
        val layers = layersJson(json)
        assertTrue(layers.indexOf("osm-street") < layers.indexOf("esri-street"))
        assertTrue(json.contains("tileSize\":256"))
        assertTrue(json.contains(RasterMapConfig.GLYPHS_URL))
        assertFalse(json.contains("cartocdn", ignoreCase = true))
    }

    @Test
    fun `satellite uses Esri imagery roads and labels`() {
        val json = RasterMapConfig.satelliteStyleJson()
        assertTrue(json.contains(RasterMapConfig.SATELLITE_TILE_URL))
        assertTrue(json.contains(RasterMapConfig.SATELLITE_ROADS_TILE_URL))
        assertTrue(json.contains(RasterMapConfig.SATELLITE_LABELS_TILE_URL))
        assertTrue(json.contains("esri-imagery"))
        assertTrue(json.contains("esri-roads"))
        assertTrue(json.contains("esri-labels"))
        val layers = layersJson(json)
        assertTrue(layers.indexOf("esri-imagery") < layers.indexOf("esri-roads"))
        assertTrue(layers.indexOf("esri-roads") < layers.indexOf("esri-labels"))
        assertTrue(json.contains("Esri"))
        assertFalse(json.contains("cartocdn", ignoreCase = true))
    }

    @Test
    fun `dark street uses Esri base and reference rasters`() {
        val json = RasterMapConfig.darkStyleJson()
        assertTrue(json.contains(RasterMapConfig.DARK_BASE_TILE_URL))
        assertTrue(json.contains(RasterMapConfig.DARK_REFERENCE_TILE_URL))
        assertTrue(json.contains("esri-dark-base"))
        assertTrue(json.contains("esri-dark-reference"))
        val layers = layersJson(json)
        assertTrue(layers.indexOf("esri-dark-base") < layers.indexOf("esri-dark-reference"))
        assertFalse(json.contains("cartocdn", ignoreCase = true))
    }

    @Test
    fun `every raster source declares exact overzoom limits`() {
        val sourceGroups = listOf(
            RasterMapConfig.streetSources(),
            RasterMapConfig.satelliteSources(),
            RasterMapConfig.darkSources(),
            RasterMapConfig.osmStreetSources(),
        )
        sourceGroups.forEach { sources ->
            sources.forEach { source ->
                assertEquals(0, source.minZoom)
                assertTrue(source.maxZoom in 15..19)
            }
        }
        assertEquals(19, RasterMapConfig.streetSources().first { it.id == "osm-street" }.maxZoom)
        assertEquals(16, RasterMapConfig.streetSources().first { it.id == "esri-street" }.maxZoom)
        assertEquals(18, RasterMapConfig.satelliteSources().first { it.id == "esri-imagery" }.maxZoom)
        assertEquals(16, RasterMapConfig.satelliteSources().first { it.id == "esri-roads" }.maxZoom)
        assertEquals(16, RasterMapConfig.satelliteSources().first { it.id == "esri-labels" }.maxZoom)
        assertTrue(RasterMapConfig.darkSources().all { it.maxZoom == 15 })
        assertTrue(RasterMapConfig.streetStyleJson().contains("\"maxzoom\":16"))
        assertTrue(RasterMapConfig.streetStyleJson().contains("\"maxzoom\":19"))
        assertTrue(RasterMapConfig.satelliteStyleJson().contains("\"maxzoom\":18"))
        assertTrue(RasterMapConfig.satelliteStyleJson().contains("\"maxzoom\":16"))
        assertTrue(RasterMapConfig.darkStyleJson().contains("\"maxzoom\":15"))
    }

    @Test
    fun `raster configs are distinct and expose stable attribution`() {
        assertNotEquals(
            RasterMapConfig.streetStyleJson(),
            RasterMapConfig.satelliteStyleJson(),
        )
        assertEquals(
            "© Esri · © OpenStreetMap contributors",
            RasterMapConfig.ATTRIBUTION_TEXT,
        )
        assertEquals(256, RasterMapConfig.TILE_SIZE)
    }

    @Test
    fun `MapProviderConfig exposes the same raster configs`() {
        assertEquals(
            RasterMapConfig.streetStyleJson(),
            MapProviderConfig.streetStyleJson(),
        )
        assertEquals(
            RasterMapConfig.satelliteStyleJson(),
            MapProviderConfig.satelliteStyleJson(),
        )
        assertEquals(
            RasterMapConfig.darkStyleJson(),
            MapProviderConfig.darkStyleJson(),
        )
        assertEquals(
            RasterMapConfig.rasterStreetStyleJson(),
            MapProviderConfig.rasterStreetStyleJson(),
        )
    }

    private fun layersJson(json: String): String = json
        .substringAfter("\"layers\":[")
        .substringBefore("]")
}
