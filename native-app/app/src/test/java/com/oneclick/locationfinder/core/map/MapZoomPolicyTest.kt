package com.oneclick.locationfinder.core.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.3.6 pure zoom/cluster policy: per-source sharp over-zoom ceilings and
 * the debounced re-cluster rule behind the osmdroid zoom listener.
 */
class MapZoomPolicyTest {

    // ---- View zoom ceilings (pin/zoom ceiling assertions) ----

    @Test
    fun `view max zoom is the native max plus exactly one over-zoom level`() {
        // OSM Street (native 19) -> 20.0
        assertEquals(20.0, MapZoomPolicy.viewMaxZoomFor(19), 0.0)
        // Esri World Imagery (native 18) -> 19.0
        assertEquals(19.0, MapZoomPolicy.viewMaxZoomFor(18), 0.0)
        // Esri Street / Boundaries+Places (native 16) -> 17.0
        assertEquals(17.0, MapZoomPolicy.viewMaxZoomFor(16), 0.0)
        // Esri Dark Gray Base (native 15) -> 16.0
        assertEquals(16.0, MapZoomPolicy.viewMaxZoomFor(15), 0.0)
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
    fun `the v3_3_5 two-level overscan regression cannot come back`() {
        // The old code used +2.0 (e.g. satellite 18 -> 20, blurry Lego
        // blocks). Every real source must now stop at native + 1.
        listOf(
            OsmdroidTileSources.OSM_STREET,
            OsmdroidTileSources.ESRI_STREET,
            OsmdroidTileSources.ESRI_IMAGERY,
            OsmdroidTileSources.ESRI_BOUNDARIES_PLACES,
            OsmdroidTileSources.ESRI_DARK_GRAY_BASE,
        ).forEach { spec ->
            assertEquals(
                "source ${spec.name} must clamp to native+1",
                spec.maxZoom + MapZoomPolicy.ZOOM_OVERSCAN,
                MapZoomPolicy.viewMaxZoomFor(spec.maxZoom),
                0.0,
            )
            assertTrue(
                "source ${spec.name} overscan must stay at 1 level",
                MapZoomPolicy.viewMaxZoomFor(spec.maxZoom) - spec.maxZoom <= 1.0 + 1e-9,
            )
        }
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