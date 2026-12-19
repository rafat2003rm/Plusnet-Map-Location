package com.oneclick.locationfinder.core.map

import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * One output of the viewport/zoom grid clusterer.
 */
sealed class ClusterItem {
    data class Single(val point: CustomerPoint) : ClusterItem()
    data class Cluster(
        val latitude: Double,
        val longitude: Double,
        val count: Int,
        val ids: List<String>,
    ) : ClusterItem()
}

/**
 * One input point for clustering.
 */
data class CustomerPoint(
    val id: String,
    val latitude: Double,
    val longitude: Double,
    val isDraft: Boolean,
)

/**
 * Pure viewport/zoom grid clusterer. Groups dense markers into emerald
 * count-badge clusters at low zoom (zoom < 15.5) and renders individual
 * clickable pins at zoom >= 15.5. No Android imports — JVM-unit-testable.
 */
object MarkerClusterer {

    /**
     * Clusters split into individual pins at/above this zoom. v3.3.6: the
     * single source of truth lives in [MapZoomPolicy] so the MapView zoom
     * listener and the clusterer can never disagree.
     */
    private const val CLUSTER_ZOOM_THRESHOLD = MapZoomPolicy.CLUSTER_ZOOM_THRESHOLD

    /**
     * Cluster [points] for the given [zoom] and viewport dimensions.
     * Returns individual pins above the threshold, count-badge clusters below.
     */
    fun cluster(
        points: List<CustomerPoint>,
        zoom: Double,
    ): List<ClusterItem> {
        if (zoom >= CLUSTER_ZOOM_THRESHOLD || points.isEmpty()) {
            return points.map { ClusterItem.Single(it) }
        }
        return gridCluster(points, zoom)
    }

    /** Convenience for [CustomerLocationEntity] (Room) inputs. */
    fun clusterFromEntities(
        customers: List<CustomerLocationEntity>,
        zoom: Double,
    ): List<ClusterItem> = cluster(customersToPoints(customers), zoom)

    private fun gridCluster(
        points: List<CustomerPoint>,
        zoom: Double,
    ): List<ClusterItem> {
        // Cell size in degrees shrinks as zoom increases (coarser cells low down).
        val degreesPerPixel = 360.0 / (256.0 * java.lang.Math.pow(2.0, zoom))
        val targetCellPx = 100.0 // ~100 px grid cells at the reference zoom
        val cellSizeDeg = degreesPerPixel * targetCellPx
        val latOrigin = -90.0
        val lngOrigin = -180.0

        val cells = mutableMapOf<String, MutableList<CustomerPoint>>()
        for (point in points) {
            val cellX = floor((point.longitude - lngOrigin) / cellSizeDeg).toLong()
            val cellY = floor((point.latitude - latOrigin) / cellSizeDeg).toLong()
            val key = "$cellX:$cellY"
            cells.getOrPut(key) { mutableListOf() } += point
        }

        return cells.flatMap { (_, members) ->
            if (members.size >= 2) {
                val avgLat = members.sumOf { it.latitude } / members.size
                val avgLng = members.sumOf { it.longitude } / members.size
                listOf(
                    ClusterItem.Cluster(
                        latitude = avgLat,
                        longitude = avgLng,
                        count = members.size,
                        ids = members.map { it.id }.sorted(),
                    ),
                )
            } else {
                listOf(ClusterItem.Single(members.first()))
            }
        }
    }

    fun customersToPoints(customers: List<CustomerLocationEntity>): List<CustomerPoint> =
        customers.map { CustomerPoint(it.id, it.latitude, it.longitude, it.isDraft) }
}
