package com.oneclick.locationfinder.core.map

import com.oneclick.locationfinder.core.preferences.MapLayerMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM tests for the osmdroid tile-source URL formatter and zoom ceilings.
 * No Android classes are instantiated: only the pure [TileSourceSpec] data
 * and [OsmdroidTileSources.tileUrl] formatter are exercised.
 */
class OsmdroidTileSourcesTest {

    @Test
    fun `osm street uses z x y axis order`() {
        val url = OsmdroidTileSources.tileUrl(OsmdroidTileSources.OSM_STREET, zoom = 12, x = 3456, y = 2345)
        assertEquals(
            "https://tile.openstreetmap.org/12/3456/2345.png",
            url,
        )
    }

    @Test
    fun `esri street uses z y x axis order`() {
        val url = OsmdroidTileSources.tileUrl(OsmdroidTileSources.ESRI_STREET, zoom = 12, x = 3456, y = 2345)
        assertEquals(
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/12/2345/3456",
            url,
        )
    }

    @Test
    fun `esri imagery uses z y x axis order`() {
        val url = OsmdroidTileSources.tileUrl(OsmdroidTileSources.ESRI_IMAGERY, zoom = 10, x = 111, y = 222)
        assertEquals(
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/10/222/111",
            url,
        )
    }

    @Test
    fun `esri world imagery clarity is the documented alternate base with z y x axis order`() {
        val spec = OsmdroidTileSources.ESRI_IMAGERY_CLARITY
        assertEquals(
            "https://clarity.maptiles.arcgis.com/arcgis/rest/services/World_Imagery/MapServer/tile/17/98765/12345",
            OsmdroidTileSources.tileUrl(spec, zoom = 17, x = 12345, y = 98765),
        )
        // Exact official endpoint shape: clarity.maptiles.arcgis.com,
        // World_Imagery MapServer, {z}/{y}/{x}, png, minZoom 0, maxZoom 18.
        assertTrue(spec.urlTemplate.startsWith("https://clarity.maptiles.arcgis.com/arcgis/rest/services/World_Imagery/MapServer/tile/"))
        assertTrue(spec.urlTemplate.endsWith("/{z}/{y}/{x}"))
        assertEquals(0, spec.minZoom)
        assertEquals(18, spec.maxZoom)
        assertEquals("png", spec.imageExtension)
    }

    @Test
    fun `esri world imagery on the fast server cdn is the v3_3_11 satellite base`() {
        val spec = OsmdroidTileSources.ESRI_IMAGERY
        assertEquals(
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/17/98765/12345",
            OsmdroidTileSources.tileUrl(spec, zoom = 17, x = 12345, y = 98765),
        )
        // v3.3.11: the fast global edge CDN serves the default satellite base
        // (real-device testing showed clarity.maptiles.arcgis.com is slower
        // from Bangladesh). Same {z}/{y}/{x} axis, minZoom 0, maxZoom 18.
        assertTrue(spec.urlTemplate.startsWith("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/"))
        assertTrue(spec.urlTemplate.endsWith("/{z}/{y}/{x}"))
        assertEquals(0, spec.minZoom)
        assertEquals(18, spec.maxZoom)
        assertEquals("png", spec.imageExtension)
    }

    @Test
    fun `esri boundaries and places uses z y x axis order`() {
        val url = OsmdroidTileSources.tileUrl(OsmdroidTileSources.ESRI_BOUNDARIES_PLACES, zoom = 8, x = 77, y = 88)
        assertEquals(
            "https://server.arcgisonline.com/ArcGIS/rest/services/Reference/World_Boundaries_and_Places/MapServer/tile/8/88/77",
            url,
        )
    }

    @Test
    fun `esri dark gray base uses z y x axis order`() {
        val url = OsmdroidTileSources.tileUrl(OsmdroidTileSources.ESRI_DARK_GRAY_BASE, zoom = 6, x = 66, y = 55)
        assertEquals(
            "https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Dark_Gray_Base/MapServer/tile/6/55/66",
            url,
        )
    }

    @Test
    fun `max zoom ceilings are correct`() {
        assertEquals(19, OsmdroidTileSources.OSM_STREET.maxZoom)
        assertEquals(16, OsmdroidTileSources.ESRI_STREET.maxZoom)
        assertEquals(18, OsmdroidTileSources.ESRI_IMAGERY.maxZoom)
        assertEquals(18, OsmdroidTileSources.ESRI_IMAGERY_CLARITY.maxZoom)
        assertEquals(16, OsmdroidTileSources.ESRI_BOUNDARIES_PLACES.maxZoom)
        assertEquals(15, OsmdroidTileSources.ESRI_DARK_GRAY_BASE.maxZoom)
    }

    @Test
    fun `min zoom is zero for every source`() {
        listOf(
            OsmdroidTileSources.OSM_STREET,
            OsmdroidTileSources.ESRI_STREET,
            OsmdroidTileSources.ESRI_IMAGERY,
            OsmdroidTileSources.ESRI_IMAGERY_CLARITY,
            OsmdroidTileSources.ESRI_BOUNDARIES_PLACES,
            OsmdroidTileSources.ESRI_DARK_GRAY_BASE,
        ).forEach { assertTrue(it.name, it.minZoom == 0) }
    }

    @Test
    fun `street and raster street modes resolve to the osm base source`() {
        assertEquals(
            OsmdroidTileSources.OSM_STREET,
            OsmdroidTileSources.baseSourceForMode(MapLayerMode.STREET),
        )
        assertEquals(
            OsmdroidTileSources.OSM_STREET,
            OsmdroidTileSources.baseSourceForMode(MapLayerMode.RASTER_STREET),
        )
    }

    @Test
    fun `satellite mode resolves the fast server cdn base with the label overlay`() {
        val sources = OsmdroidTileSources.sourcesForMode(MapLayerMode.SATELLITE)
        assertEquals(2, sources.size)
        // v3.3.11: fast server.arcgisonline.com World Imagery is the base...
        assertEquals(OsmdroidTileSources.ESRI_IMAGERY, sources.first())
        // ...with Boundaries-and-Places (maxZoom 16) as the label overlay.
        assertEquals(OsmdroidTileSources.ESRI_BOUNDARIES_PLACES, sources.last())
        // The sharper Clarity base remains defined as the documented alternate.
        assertEquals(18, OsmdroidTileSources.ESRI_IMAGERY_CLARITY.maxZoom)
        assertTrue(
            OsmdroidTileSources.ESRI_IMAGERY_CLARITY.urlTemplate
                .contains("clarity.maptiles.arcgis.com/arcgis/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"),
        )
    }

    @Test
    fun `dark mode resolves to the dark gray base`() {
        assertEquals(
            OsmdroidTileSources.ESRI_DARK_GRAY_BASE,
            OsmdroidTileSources.baseSourceForMode(MapLayerMode.DARK),
        )
    }

    @Test
    fun `satellite overlay is transparent png`() {
        val overlay = OsmdroidTileSources.ESRI_BOUNDARIES_PLACES
        assertTrue(overlay.imageExtension == "png")
        assertTrue(overlay.urlTemplate.endsWith("/tile/{z}/{y}/{x}"))
    }
}
