package com.oneclick.locationfinder.core.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapProviderConfigTest {

    @Test
    fun `engine selection uses Google only for a nonblank key`() {
        assertEquals(MapEngineType.MAPLIBRE, MapProviderConfig.engineForApiKey(""))
        assertEquals(MapEngineType.MAPLIBRE, MapProviderConfig.engineForApiKey("   "))
        assertEquals(MapEngineType.GOOGLE, MapProviderConfig.engineForApiKey("key"))
    }

    @Test
    fun `attribution is exact and the copyright link remains valid`() {
        assertEquals(
            "© Esri · © OpenStreetMap contributors",
            MapProviderConfig.ATTRIBUTION_TEXT,
        )
        assertEquals(
            MapProviderConfig.ATTRIBUTION_TEXT,
            MapProviderConfig.STREET_ATTRIBUTION_TEXT,
        )
        assertEquals(
            MapProviderConfig.ATTRIBUTION_TEXT,
            MapProviderConfig.SATELLITE_ATTRIBUTION_TEXT,
        )
        assertEquals(
            MapProviderConfig.ATTRIBUTION_TEXT,
            MapProviderConfig.DARK_ATTRIBUTION_TEXT,
        )
        assertEquals(
            "https://www.openstreetmap.org/copyright",
            MapProviderConfig.ATTRIBUTION_URL,
        )
        assertTrue(MapProviderConfig.GOOGLE_ATTRIBUTION_TEXT.contains("Google"))
    }

    @Test
    fun `provider constants never embed a Google API key or CARTO URL`() {
        val all = listOf(
            MapProviderConfig.ATTRIBUTION_URL,
            MapProviderConfig.GOOGLE_ATTRIBUTION_URL,
            MapProviderConfig.NOMINATIM_REVERSE_URL,
            MapProviderConfig.USER_AGENT,
            MapProviderConfig.streetStyleJson(),
            MapProviderConfig.satelliteStyleJson(),
            MapProviderConfig.darkStyleJson(),
        ).joinToString(" ")
        assertFalse(all.contains("googleapis", ignoreCase = true))
        assertFalse(all.contains("apiKey", ignoreCase = true))
        assertFalse(all.contains("AIza", ignoreCase = true))
        assertFalse(all.contains("cartocdn", ignoreCase = true))
        assertFalse(all.contains("carto.com", ignoreCase = true))
    }

    @Test
    fun `street style uses bounded Esri and OpenStreetMap rasters`() {
        val json = MapProviderConfig.streetStyleJson()
        assertTrue(json.contains(RasterMapConfig.ESRI_STREET_TILE_URL))
        assertTrue(json.contains(RasterMapConfig.OSM_STREET_TILE_URL))
        assertTrue(json.contains("\"minzoom\":0"))
        assertTrue(json.contains("\"maxzoom\":18"))
        assertTrue(json.contains("\"maxzoom\":19"))
    }

    @Test
    fun `satellite and dark styles declare bounded raster sources`() {
        val satellite = MapProviderConfig.satelliteStyleJson()
        val dark = MapProviderConfig.darkStyleJson()
        assertTrue(satellite.contains("\"maxzoom\":18"))
        assertTrue(dark.contains("\"maxzoom\":16"))
        assertFalse(satellite.contains("cartocdn", ignoreCase = true))
        assertFalse(dark.contains("cartocdn", ignoreCase = true))
    }

    @Test
    fun `user agent identifies the app for OpenStreetMap requests`() {
        assertTrue(MapProviderConfig.USER_AGENT.contains("PluswebLocation"))
        assertTrue(MapProviderConfig.USER_AGENT.contains("com.oneclick.locationfinder"))
        assertTrue(MapProviderConfig.USER_AGENT.contains("3.3.0"))
    }
}
