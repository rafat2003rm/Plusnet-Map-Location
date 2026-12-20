package com.oneclick.locationfinder.core.map

import kotlin.math.abs

/**
 * Pure zoom + clustering policy for the osmdroid map (v3.3.6, v3.3.10 crisp
 * no-over-zoom revision).
 *
 * Single source of truth for:
 *  - the view zoom ceiling per tile source — v3.3.10 clamps STRICTLY to the
 *    native sharp zoom (Satellite/Clarity 18.0, OSM Street 19.0, Esri Street
 *    16.0, Dark 15.0). The old +1 over-zoom level still stretched raster
 *    tiles into soft blocks on low-density screens, so satellite over-zoom
 *    is gone entirely: osmdroid keeps the sharpest available tile and the
 *    user stops exactly where the provider's detail ends,
 *  - the crisp default camera zoom for recenter / Show-on-map / Pin-Adjust
 *    ([DEFAULT_DETAIL_ZOOM] = 17.2 — every roof tile renders razor-sharp
 *    immediately, instead of the over-zoomed 18.5),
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

    /** Hard ceiling so no layer can ever over-zoom past a sensible limit. */
    const val MAX_ZOOM_CEILING = 21.0

    /**
     * Crisp default camera zoom for the my-location recenter, the
     * "Show on map" handoff and the PinAdjustMap picker: roof/gate level
     * detail without stretching any raster tile (v3.3.10, was 18.5).
     */
    const val DEFAULT_DETAIL_ZOOM = 17.2

    /** Clusters split into individual clickable pins at/above this zoom level. */
    const val CLUSTER_ZOOM_THRESHOLD = 15.5

    /**
     * v3.3.11 PPPoE micro-labels: individual pins grow a compact PPPoE-ID
     * pill at/above this zoom level, so ISP technicians can visually scan
     * customer IDs directly on the map. Below it the labels would overlap
     * hopelessly and are omitted.
     */
    const val MICRO_LABEL_MIN_ZOOM = 16.5

    /** True when [zoom] shows the PPPoE micro-labels beneath individual pins. */
    fun showsMicroLabels(zoom: Double): Boolean =
        zoom.isFinite() && zoom >= MICRO_LABEL_MIN_ZOOM

    /**
     * True when [lastReportedZoom] and [candidateZoom] sit on opposite sides
     * of [MICRO_LABEL_MIN_ZOOM] — the debounced map listener must commit the
     * zoom change so micro-labels appear/disappear exactly at the threshold,
     * even when the step is smaller than [RECLUSTER_STEP].
     */
    fun crossedMicroLabelThreshold(lastReportedZoom: Double, candidateZoom: Double): Boolean {
        if (!lastReportedZoom.isFinite() || !candidateZoom.isFinite()) return false
        return (lastReportedZoom < MICRO_LABEL_MIN_ZOOM) != (candidateZoom < MICRO_LABEL_MIN_ZOOM)
    }

    /**
     * Minimum zoom change (in zoom levels) that re-runs clustering. Pinch
     * jitter below this never rebuilds markers; crossing
     * [CLUSTER_ZOOM_THRESHOLD] always does, in either direction.
     */
    const val RECLUSTER_STEP = 0.4

    /**
     * View max zoom for a tile source with [nativeMaxZoom]: strictly the
     * native sharp ceiling, clamped to [MIN_ZOOM]..[MAX_ZOOM_CEILING]. No
     * over-zoom level is added — satellite imagery must never be stretched
     * into blurry blocks (v3.3.10).
     */
    fun viewMaxZoomFor(nativeMaxZoom: Int): Double =
        nativeMaxZoom.toDouble().coerceIn(MIN_ZOOM, MAX_ZOOM_CEILING)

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