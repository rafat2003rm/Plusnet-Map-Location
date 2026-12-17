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
    fun `street style uses OSM maxzoom 19 and Esri Street maxzoom 16`() {
        val json = MapProviderConfig.streetStyleJson()
        assertTrue(json.contains(RasterMapConfig.OSM_STREET_TILE_URL))
        assertTrue(json.contains(RasterMapConfig.ESRI_STREET_TILE_URL))
        assertTrue(json.contains("\"minzoom\":0"))
        assertTrue(json.contains("\"maxzoom\":19")) // OSM
        assertTrue(json.contains("\"maxzoom\":16")) // Esri Street
        // OSM should be first layer (primary)
        val osmIndex = json.indexOf("osm-street")
        val esriIndex = json.indexOf("esri-street")
        assertTrue(osmIndex >= 0 && esriIndex >= 0 && osmIndex < esriIndex)
    }

    @Test
    fun `satellite and dark styles declare bounded raster sources`() {
        val satellite = MapProviderConfig.satelliteStyleJson()
        val dark = MapProviderConfig.darkStyleJson()
        // Satellite: imagery maxzoom 18, roads/labels maxzoom 16
        assertTrue(satellite.contains("\"maxzoom\":18")) // esri-imagery
        assertTrue(satellite.contains("\"maxzoom\":16")) // esri-roads, esri-labels
        // Dark: both sources maxzoom 15
        val darkMaxzoom15Count = dark.split("\"maxzoom\":15").size - 1
        assertEquals(2, darkMaxzoom15Count) // esri-dark-base, esri-dark-reference
        assertFalse(satellite.contains("cartocdn", ignoreCase = true))
        assertFalse(dark.contains("cartocdn", ignoreCase = true))
    }

    @Test
    fun `user agent identifies the app for OpenStreetMap requests`() {
        assertTrue(MapProviderConfig.USER_AGENT.contains("PluswebLocation"))
        assertTrue(MapProviderConfig.USER_AGENT.contains("com.oneclick.locationfinder"))
        assertTrue(MapProviderConfig.USER_AGENT.contains("3.3.1"))
    }

    @Test
    fun `raster street style uses OSM only with maxzoom 19`() {
        val json = MapProviderConfig.rasterStreetStyleJson()
        assertTrue(json.contains(RasterMapConfig.OSM_STREET_TILE_URL))
        assertFalse(json.contains(RasterMapConfig.ESRI_STREET_TILE_URL))
        assertTrue(json.contains("\"maxzoom\":19"))
        // Should not contain Esri sources
        assertFalse(json.contains("esri-street"))
        assertFalse(json.contains("esri-imagery"))
        assertFalse(json.contains("esri-roads"))
        assertFalse(json.contains("esri-labels"))
    }

    @Test
    fun `no Esri source exceeds maxzoom limits`() {
        val street = MapProviderConfig.streetStyleJson()
        val satellite = MapProviderConfig.satelliteStyleJson()
        val dark = MapProviderConfig.darkStyleJson()

        // Esri Street maxzoom 16
        assertTrue(street.contains("\"id\":\"esri-street\"") && street.contains("\"maxzoom\":16"))
        // Esri Imagery maxzoom 18
        assertTrue(satellite.contains("\"id\":\"esri-imagery\"") && satellite.contains("\"maxzoom\":18"))
        // Esri Roads/Labels maxzoom 16
        assertTrue(satellite.contains("\"id\":\"esri-roads\"") && satellite.contains("\"maxzoom\":16"))
        assertTrue(satellite.contains("\"id\":\"esri-labels\"") && satellite.contains("\"maxzoom\":16"))
        // Esri Dark maxzoom 15
        assertTrue(dark.contains("\"id\":\"esri-dark-base\"") && dark.contains("\"maxzoom\":15"))
        assertTrue(dark.contains("\"id\":\"esri-dark-reference\"") && dark.contains("\"maxzoom\":15"))
    }
}
