package com.oneclick.locationfinder.core.map

import kotlin.math.abs

/**
 * Pure zoom + clustering policy for the osmdroid map (v3.3.6).
 *
 * Single source of truth for:
 *  - the view zoom ceiling per tile source (native max + 1 level of sharp
 *    over-zoom; the old +2 turned satellite imagery into blurry blocks),
 *  - the cluster/split zoom threshold, and
 *  - the debounced re-cluster rule used by the MapView zoom listener, so
 *    pinching never rebuilds markers on every frame but ALWAYS rebuilds
 *    when clusters must split into (or re-merge into) badges.
 *
 * No Android imports — JVM-unit-testable.
 */
object MapZoomPolicy {

    /** Shallowest zoom the map ever shows (whole-world context). */
    const val MIN_ZOOM = 4.0

    /**
     * Over-zoom levels allowed past the active tile source's native max zoom.
     * osmdroid scales the sharpest available tile beyond the native ceiling;
     * one level stays crisp, two levels turned Esri Satellite into Lego
     * blocks (v3.3.6 fix: 2.0 -> 1.0).
     */
    const val ZOOM_OVERSCAN = 1.0

    /** Hard ceiling so no layer can ever over-zoom past a sensible limit. */
    const val MAX_ZOOM_CEILING = 21.0

    /** Clusters split into individual clickable pins at/above this zoom level. */
    const val CLUSTER_ZOOM_THRESHOLD = 15.5

    /**
     * Minimum zoom change (in zoom levels) that re-runs clustering. Pinch
     * jitter below this never rebuilds markers; crossing
     * [CLUSTER_ZOOM_THRESHOLD] always does, in either direction.
     */
    const val RECLUSTER_STEP = 0.4

    /**
     * View max zoom for a tile source with [nativeMaxZoom]: the native sharp
     * ceiling plus exactly [ZOOM_OVERSCAN] level of over-zoom, clamped to
     * [MIN_ZOOM]..[MAX_ZOOM_CEILING].
     */
    fun viewMaxZoomFor(nativeMaxZoom: Int): Double =
        (nativeMaxZoom + ZOOM_OVERSCAN).coerceIn(MIN_ZOOM, MAX_ZOOM_CEILING)

    /**
     * True when [candidateZoom] is far enough from [lastReportedZoom] that
     * markers must be rebuilt: at least [RECLUSTER_STEP] zoom levels away,
     * or on the other side of [CLUSTER_ZOOM_THRESHOLD] (clusters must split
     * into pins / pins must re-merge into badges immediately).
     */
    fun shouldRecluster(lastReportedZoom: Double, candidateZoom: Double): Boolean {
        if (!lastReportedZoom.isFinite() || !candidateZoom.isFinite()) return false
        if (abs(candidateZoom - lastReportedZoom) >= RECLUSTER_STEP) return true
        return (lastReportedZoom < CLUSTER_ZOOM_THRESHOLD) !=
            (candidateZoom < CLUSTER_ZOOM_THRESHOLD)
    }
}