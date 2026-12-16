package com.oneclick.locationfinder.core.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapProviderConfigTest {

    @Test
    fun `street is the official OpenFreeMap liberty style over https`() {
        assertEquals(
            "https://tiles.openfreemap.org/styles/liberty",
            MapProviderConfig.STYLE_URL,
        )
        assertEquals(MapProviderConfig.STYLE_URL, MapProviderConfig.STREET_STYLE_URL)
        assertTrue(MapProviderConfig.STREET_STYLE_URL.startsWith("https://"))
    }

    @Test
    fun `engine selection uses Google only for a nonblank key`() {
        assertEquals(MapEngineType.MAPLIBRE, MapProviderConfig.engineForApiKey(""))
        assertEquals(MapEngineType.MAPLIBRE, MapProviderConfig.engineForApiKey("   "))
        assertEquals(MapEngineType.GOOGLE, MapProviderConfig.engineForApiKey("key"))
    }

    @Test
    fun `attribution text and copyright link match the active providers`() {
        assertEquals("© OpenStreetMap contributors", MapProviderConfig.ATTRIBUTION_TEXT)
        assertEquals(
            "https://www.openstreetmap.org/copyright",
            MapProviderConfig.ATTRIBUTION_URL,
        )
        assertTrue(MapProviderConfig.STREET_ATTRIBUTION_TEXT.contains("OpenFreeMap"))
        assertTrue(MapProviderConfig.STREET_ATTRIBUTION_TEXT.contains("OpenStreetMap"))
        assertTrue(MapProviderConfig.DARK_ATTRIBUTION_TEXT.contains("CARTO"))
        assertTrue(MapProviderConfig.GOOGLE_ATTRIBUTION_TEXT.contains("Google"))
    }

    @Test
    fun `provider constants never embed a Google API key`() {
        val all = listOf(
            MapProviderConfig.STYLE_URL,
            MapProviderConfig.STREET_STYLE_URL,
            MapProviderConfig.DARK_STYLE_URL,
            MapProviderConfig.ATTRIBUTION_URL,
            MapProviderConfig.GOOGLE_ATTRIBUTION_URL,
            MapProviderConfig.NOMINATIM_REVERSE_URL,
            MapProviderConfig.USER_AGENT,
        ).joinToString(" ")
        assertFalse(all.contains("googleapis", ignoreCase = true))
        assertFalse(all.contains("apiKey", ignoreCase = true))
        assertFalse(all.contains("AIza", ignoreCase = true))
    }

    @Test
    fun `dark street remains the explicit CARTO dark matter style`() {
        assertEquals(
            "https://basemaps.cartocdn.com/gl/dark-matter-gl-style/style.json",
            MapProviderConfig.DARK_STYLE_URL,
        )
        assertTrue(MapProviderConfig.DARK_STYLE_URL.startsWith("https://"))
    }

    @Test
    fun `satellite hybrid style layers Esri imagery under CARTO labels`() {
        assertEquals(
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}",
            MapProviderConfig.SATELLITE_TILE_URL,
        )
        val json = MapProviderConfig.satelliteStyleJson()
        assertTrue(json.contains(MapProviderConfig.SATELLITE_TILE_URL))
        assertTrue(json.contains(MapProviderConfig.SATELLITE_LABELS_TILE_URL))
        assertTrue(json.contains("\"type\":\"raster\""))
        assertTrue(json.contains("esri-imagery"))
        assertTrue(json.contains("labels-overlay"))
        assertTrue(json.indexOf("esri-imagery") < json.indexOf("labels-overlay"))
        assertTrue(MapProviderConfig.SATELLITE_ATTRIBUTION_TEXT.contains("Esri"))
        assertTrue(MapProviderConfig.SATELLITE_ATTRIBUTION_TEXT.contains("CARTO"))
        assertFalse(json.contains("google", ignoreCase = true))
    }

    @Test
    fun `user agent identifies the app for provider requests`() {
        assertTrue(MapProviderConfig.USER_AGENT.contains("PluswebLocation"))
        assertTrue(MapProviderConfig.USER_AGENT.contains("com.oneclick.locationfinder"))
    }
}
