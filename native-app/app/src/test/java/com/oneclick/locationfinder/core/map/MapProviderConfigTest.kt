package com.oneclick.locationfinder.core.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MapProviderConfigTest {

    @Test
    fun `style is the official OpenFreeMap liberty style over https`() {
        assertEquals(
            "https://tiles.openfreemap.org/styles/liberty",
            MapProviderConfig.STYLE_URL,
        )
        assertTrue(MapProviderConfig.STYLE_URL.startsWith("https://"))
    }

    @Test
    fun `attribution text and copyright link are the OSM notices`() {
        assertEquals("© OpenStreetMap contributors", MapProviderConfig.ATTRIBUTION_TEXT)
        assertEquals(
            "https://www.openstreetmap.org/copyright",
            MapProviderConfig.ATTRIBUTION_URL,
        )
    }

    @Test
    fun `no google maps endpoint or api key is configured`() {
        val all = listOf(
            MapProviderConfig.STYLE_URL,
            MapProviderConfig.ATTRIBUTION_URL,
            MapProviderConfig.NOMINATIM_REVERSE_URL,
            MapProviderConfig.USER_AGENT,
        ).joinToString(" ")
        assertTrue(all.contains("openfreemap.org") || all.contains("openstreetmap.org"))
        assertTrue(!all.contains("googleapis", ignoreCase = true))
        assertTrue(!all.contains("apiKey", ignoreCase = true))
        assertTrue(!all.contains("AIza", ignoreCase = true))
    }

    @Test
    fun `street and dark styles are keyless CARTO vector styles over https`() {
        assertEquals(
            "https://basemaps.cartocdn.com/gl/voyager-gl-style/style.json",
            MapProviderConfig.STREET_STYLE_URL,
        )
        assertEquals(
            "https://basemaps.cartocdn.com/gl/dark-matter-gl-style/style.json",
            MapProviderConfig.DARK_STYLE_URL,
        )
        assertEquals("© OpenStreetMap contributors © CARTO", MapProviderConfig.STREET_ATTRIBUTION_TEXT)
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
        // Imagery must be BELOW the labels overlay in layer order.
        assertTrue(json.indexOf("esri-imagery") < json.indexOf("labels-overlay"))
        assertTrue(MapProviderConfig.SATELLITE_ATTRIBUTION_TEXT.contains("Esri"))
        assertTrue(!json.contains("google", ignoreCase = true))
    }

    @Test
    fun `user agent identifies the app for provider requests`() {
        assertTrue(MapProviderConfig.USER_AGENT.contains("PluswebLocation"))
        assertTrue(MapProviderConfig.USER_AGENT.contains("com.oneclick.locationfinder"))
    }
}
