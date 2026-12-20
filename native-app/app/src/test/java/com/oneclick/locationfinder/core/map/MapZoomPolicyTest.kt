package com.oneclick.locationfinder.core.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.3.10 pure zoom/cluster policy: STRICT native sharp zoom ceilings (no
 * over-zoom stretching on satellite) and the debounced re-cluster rule
 * behind the osmdroid zoom listener.
 */
class MapZoomPolicyTest {

    // ---- View zoom ceilings (pin/zoom ceiling assertions) ----

    @Test
    fun `view max zoom clamps strictly to the native sharp zoom`() {
        // v3.3.10: NO over-zoom level is added anymore.
        // OSM Street (native 19) -> 19.0
        assertEquals(19.0, MapZoomPolicy.viewMaxZoomFor(19), 0.0)
        // Esri World Imagery / Clarity (native 18) -> 18.0
        assertEquals(18.0, MapZoomPolicy.viewMaxZoomFor(18), 0.0)
        // Esri Street / Boundaries+Places (native 16) -> 16.0
        assertEquals(16.0, MapZoomPolicy.viewMaxZoomFor(16), 0.0)
        // Esri Dark Gray Base (native 15) -> 15.0
        assertEquals(15.0, MapZoomPolicy.viewMaxZoomFor(15), 0.0)
    }

    @Test
    fun `view max zoom never exceeds the hard ceiling`() {
        assertEquals(MapZoomPolicy.MAX_ZOOM_CEILING, MapZoomPolicy.viewMaxZoomFor(25), 0.0)
        assertEquals(MapZoomPolicy.MAX_ZOOM_CEILING, MapZoomPolicy.viewMaxZoomFor(99), 0.0)
    }

    @Test
    fun `view max zoom never drops below the minimum zoom`() {
        assertEquals(MapZoomPolicy.MIN_ZOOM, MapZoomPolicy.viewMaxZoomFor(0), 0.0)
        assertEquals(MapZoomPolicy.MIN_ZOOM, MapZoomPolicy.viewMaxZoomFor(2), 0.0)
    }

    @Test
    fun `the blurry satellite over-zoom regressions cannot come back`() {
        // v3.3.5 used +2.0 (satellite 18 -> 20: blurry Lego blocks) and
        // v3.3.6 used +1.0 (18 -> 19: still soft on low-density screens).
        // v3.3.10 clamps EVERY real source strictly at its native max.
        listOf(
            OsmdroidTileSources.OSM_STREET,
            OsmdroidTileSources.ESRI_STREET,
            OsmdroidTileSources.ESRI_IMAGERY,
            OsmdroidTileSources.ESRI_IMAGERY_CLARITY,
            OsmdroidTileSources.ESRI_BOUNDARIES_PLACES,
            OsmdroidTileSources.ESRI_DARK_GRAY_BASE,
        ).forEach { spec ->
            assertEquals(
                "source ${spec.name} must clamp to its native max zoom",
                spec.maxZoom.toDouble(),
                MapZoomPolicy.viewMaxZoomFor(spec.maxZoom),
                0.0,
            )
            assertTrue(
                "source ${spec.name} must not over-zoom at all",
                MapZoomPolicy.viewMaxZoomFor(spec.maxZoom) <= spec.maxZoom + 1e-9,
            )
        }
        // The exact ceilings the directive pins: Satellite 18, Esri Street
        // 16, Dark 15, OSM Street 19.
        assertEquals(18.0, MapZoomPolicy.viewMaxZoomFor(OsmdroidTileSources.ESRI_IMAGERY_CLARITY.maxZoom), 0.0)
        assertEquals(16.0, MapZoomPolicy.viewMaxZoomFor(OsmdroidTileSources.ESRI_STREET.maxZoom), 0.0)
        assertEquals(15.0, MapZoomPolicy.viewMaxZoomFor(OsmdroidTileSources.ESRI_DARK_GRAY_BASE.maxZoom), 0.0)
        assertEquals(19.0, MapZoomPolicy.viewMaxZoomFor(OsmdroidTileSources.OSM_STREET.maxZoom), 0.0)
    }

    @Test
    fun `crisp default detail zoom is seventeen point two`() {
        // v3.3.10: recenter / Show-on-map / Pin-Adjust open at 17.2 — roof
        // level detail with every tile still natively sharp (was 18.5).
        assertEquals(17.2, MapZoomPolicy.DEFAULT_DETAIL_ZOOM, 0.0)
        assertTrue(
            "default detail zoom must stay under the satellite native ceiling",
            MapZoomPolicy.DEFAULT_DETAIL_ZOOM <=
                OsmdroidTileSources.ESRI_IMAGERY_CLARITY.maxZoom.toDouble(),
        )
    }

    // ---- Debounced re-cluster rule ----

    @Test
    fun `zoom change of at least 0_4 levels re-clusters`() {
        assertTrue(MapZoomPolicy.shouldRecluster(10.0, 10.4))
        assertTrue(MapZoomPolicy.shouldRecluster(10.0, 9.6))
        assertTrue(MapZoomPolicy.shouldRecluster(10.0, 12.0))
    }

    @Test
    fun `pinch jitter below 0_4 levels does not re-cluster`() {
        assertFalse(MapZoomPolicy.shouldRecluster(10.0, 10.1))
        assertFalse(MapZoomPolicy.shouldRecluster(10.0, 9.75))
        assertFalse(MapZoomPolicy.shouldRecluster(10.0, 10.0))
        assertFalse(MapZoomPolicy.shouldRecluster(12.3, 12.35))
    }

    @Test
    fun `crossing the cluster threshold re-clusters in either direction even below 0_4`() {
        // Just below the split threshold -> just above it.
        assertTrue(MapZoomPolicy.shouldRecluster(15.4, 15.6))
        // The other direction: pins must re-merge into badges.
        assertTrue(MapZoomPolicy.shouldRecluster(15.6, 15.4))
        // Exact boundary: 15.5 itself belongs to the singles side.
        assertTrue(15.5 >= MapZoomPolicy.CLUSTER_ZOOM_THRESHOLD)
        assertTrue(MapZoomPolicy.shouldRecluster(15.5, 15.49))
        assertTrue(MapZoomPolicy.shouldRecluster(15.49, 15.5))
    }

    @Test
    fun `non-finite zoom never re-clusters`() {
        assertFalse(MapZoomPolicy.shouldRecluster(Double.NaN, 12.0))
        assertFalse(MapZoomPolicy.shouldRecluster(12.0, Double.NaN))
        assertFalse(MapZoomPolicy.shouldRecluster(Double.POSITIVE_INFINITY, 12.0))
        assertFalse(MapZoomPolicy.shouldRecluster(12.0, Double.NEGATIVE_INFINITY))
    }

    // ---- PPPoE micro-label threshold (v3.3.11) ----

    @Test
    fun `micro labels show only at or above sixteen point five zoom`() {
        assertEquals(16.5, MapZoomPolicy.MICRO_LABEL_MIN_ZOOM, 0.0)
        assertFalse(MapZoomPolicy.showsMicroLabels(16.49))
        assertFalse(MapZoomPolicy.showsMicroLabels(15.5))
        assertTrue(MapZoomPolicy.showsMicroLabels(16.5))
        assertTrue(MapZoomPolicy.showsMicroLabels(18.0))
        assertFalse(MapZoomPolicy.showsMicroLabels(Double.NaN))
    }

    @Test
    fun `crossing the micro label threshold commits the zoom change`() {
        assertTrue(MapZoomPolicy.crossedMicroLabelThreshold(16.4, 16.6))
        assertTrue(MapZoomPolicy.crossedMicroLabelThreshold(16.6, 16.4))
        assertTrue(MapZoomPolicy.crossedMicroLabelThreshold(16.5, 16.49))
        assertFalse(MapZoomPolicy.crossedMicroLabelThreshold(17.0, 17.2))
        assertFalse(MapZoomPolicy.crossedMicroLabelThreshold(16.0, 16.4))
        assertFalse(MapZoomPolicy.crossedMicroLabelThreshold(Double.NaN, 17.0))
    }

    @Test
    fun `clusterer threshold stays in sync with the policy`() {
        // MarkerClusterer must split/merge at exactly the policy threshold,
        // otherwise the zoom listener and the clusterer would disagree.
        val dense = List(4) { i ->
            CustomerPoint("c$i", 23.81 + i * 1e-5, 90.41 + i * 1e-5, isDraft = false)
        }
        val atThreshold = MarkerClusterer.cluster(dense, MapZoomPolicy.CLUSTER_ZOOM_THRESHOLD)
        assertTrue("threshold zoom must render individual pins", atThreshold.all { it is ClusterItem.Single })
        val below = MarkerClusterer.cluster(dense, MapZoomPolicy.CLUSTER_ZOOM_THRESHOLD - 0.01)
        assertTrue("below threshold dense points must cluster", below.any { it is ClusterItem.Cluster })
    }
}