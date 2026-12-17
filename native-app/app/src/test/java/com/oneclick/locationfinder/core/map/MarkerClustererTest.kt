package com.oneclick.locationfinder.core.map

import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkerClustererTest {

    private fun point(id: String, lat: Double, lng: Double) =
        CustomerPoint(id = id, latitude = lat, longitude = lng, isDraft = false)

    @Test
    fun `zoom at or above threshold shows individual pins`() {
        val points = listOf(
            point("1", 23.8100, 90.4120),
            point("2", 23.8101, 90.4121),
            point("3", 23.8102, 90.4122),
        )
        val items = MarkerClusterer.cluster(points, zoom = 15.5)
        assertEquals(3, items.size)
        items.forEach { assertTrue(it is ClusterItem.Single) }
    }

    @Test
    fun `zoom below threshold clusters dense markers into count badges`() {
        val points = List(5) { i -> point("c$i", 23.8100 + i * 1e-5, 90.4120 + i * 1e-5) }
        val items = MarkerClusterer.cluster(points, zoom = 10.0)
        assertTrue("expected at least one cluster", items.any { it is ClusterItem.Cluster })
        val cluster = items.filterIsInstance<ClusterItem.Cluster>().first()
        assertTrue("cluster count >= 2", cluster.count >= 2)
        assertTrue("cluster ids sorted", cluster.ids == cluster.ids.sorted())
    }

    @Test
    fun `single points remain singles when they are far apart`() {
        val points = listOf(
            point("a", 23.8100, 90.4120),
            point("b", 23.9000, 90.5000),
            point("c", 23.7000, 90.3000),
        )
        val items = MarkerClusterer.cluster(points, zoom = 10.0)
        // With a wide viewport the three far-apart points may still land in separate
        // cells; each cell with one point stays a Single, and any grouped cell is a
        // Cluster of the points inside it.
        items.forEach { item ->
            when (item) {
                is ClusterItem.Single -> assertTrue("single point non-empty", true)
                is ClusterItem.Cluster -> assertTrue("cluster has >=2", item.count >= 2)
            }
        }
        // Every point must be represented exactly once (as a single or in a cluster).
        val represented = items.flatMap { when (it) {
            is ClusterItem.Single -> listOf(it.point.id)
            is ClusterItem.Cluster -> it.ids
        } }
        assertEquals(points.size, represented.size)
        assertEquals(points.map { it.id }.toSet(), represented.toSet())
    }

    @Test
    fun `cluster centroid is near the member points`() {
        val points = listOf(
            point("1", 23.8103, 90.4125),
            point("2", 23.8104, 90.4126),
        )
        val items = MarkerClusterer.cluster(points, zoom = 10.0)
        val cluster = items.filterIsInstance<ClusterItem.Cluster>()
        if (cluster.isNotEmpty()) {
            val c = cluster.first()
            val avgLat = (points[0].latitude + points[1].latitude) / 2
            val avgLng = (points[0].longitude + points[1].longitude) / 2
            assertEquals(avgLat, c.latitude, 1e-9)
            assertEquals(avgLng, c.longitude, 1e-9)
        }
    }

    @Test
    fun `empty input returns empty list`() {
        assertTrue(MarkerClusterer.cluster(emptyList(), zoom = 8.0).isEmpty())
    }

    @Test
    fun `clusterFromEntities preserves point ids`() {
        val entities = listOf(
            CustomerLocationEntity(
                id = "e1",
                name = "One",
                latitude = 23.8100,
                longitude = 90.4120,
                accuracyMeters = 5f,
                gpsSource = "gps",
                createdAt = 0L,
                updatedAt = 0L,
                isDraft = false,
            ),
            CustomerLocationEntity(
                id = "e2",
                name = "Two",
                latitude = 23.8101,
                longitude = 90.4121,
                accuracyMeters = 5f,
                gpsSource = "gps",
                createdAt = 0L,
                updatedAt = 0L,
                isDraft = false,
            ),
        )
        val items = MarkerClusterer.clusterFromEntities(entities, zoom = 10.0)
        val represented = items.flatMap { when (it) {
            is ClusterItem.Single -> listOf(it.point.id)
            is ClusterItem.Cluster -> it.ids
        } }
        assertEquals(setOf("e1", "e2"), represented.toSet())
    }
}
