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
    fun `user agent identifies the app for provider requests`() {
        assertTrue(MapProviderConfig.USER_AGENT.contains("PlusnetMapLocation"))
        assertTrue(MapProviderConfig.USER_AGENT.contains("com.oneclick.locationfinder"))
    }
}
