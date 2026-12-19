package com.oneclick.locationfinder.feature.map

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import com.oneclick.locationfinder.core.map.ClusterItem
import com.oneclick.locationfinder.core.map.MapZoomPolicy
import com.oneclick.locationfinder.core.map.MarkerClusterer
import com.oneclick.locationfinder.core.map.OsmdroidTileSources
import com.oneclick.locationfinder.core.map.tileSourceFor
import com.oneclick.locationfinder.core.preferences.MapLayerMode
import androidx.compose.ui.viewinterop.AndroidView
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.Projection
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.infowindow.InfoWindow

/** Zoom levels added when a cluster badge is tapped (re-clusters below the split threshold or above it). */
private const val CLUSTER_EXPAND_ZOOM_STEP = 2.0

/** Bounds-fit camera zoom for multi-customer initial framing. */
private const val BOUNDS_FIT_ZOOM = 11.0

internal val DefaultMapCoordinate = MapCoordinate(23.8103, 90.4125)

/** Plain lat/lng pair used by the camera and location plumbing. */
internal data class MapCoordinate(val latitude: Double, val longitude: Double)

internal sealed interface MapCameraTarget {
    data class Position(val coordinate: MapCoordinate, val zoom: Float) : MapCameraTarget
    data class Bounds(val coordinates: List<MapCoordinate>) : MapCameraTarget
}

/**
 * One camera move request. v3.3.10: every camera move is a CRISP INSTANT
 * snap — the multi-frame `animateTo` fly-in (blurry raster blocks flying
 * across the screen on low-end devices) is gone for good; the `animate`
 * flag was removed with it.
 */
internal data class MapCameraCommand(
    val target: MapCameraTarget,
    val requestId: Long = System.nanoTime(),
)

/**
 * Crisp instant camera snap: zoom first (so the new centre is never clamped
 * by the old, lower ceiling), then centre, then one repaint. Zero animation.
 */
private fun applyInstantCameraSnap(
    ctrl: org.osmdroid.api.IMapController,
    mapView: MapView,
    latitude: Double,
    longitude: Double,
    zoom: Double,
) {
    ctrl.setZoom(zoom.coerceIn(mapView.minZoomLevel.toDouble(), mapView.maxZoomLevel.toDouble()))
    ctrl.setCenter(GeoPoint(latitude, longitude))
    mapView.invalidate()
}

/**
 * Applies the tile source for [layerMode] and clamps the view zoom range
 * STRICTLY to the source's native sharp zoom — v3.3.10: Esri Satellite /
 * Clarity z18 -> 18.0, OSM Street z19 -> 19.0, Esri Street z16 -> 16.0,
 * Dark z15 -> 15.0. The old +1 over-zoom level still stretched raster
 * tiles into soft blocks, so satellite over-zoom is gone entirely.
 *
 * Only ever invoked on construction and on layer-mode changes — never
 * from AndroidView.update, so unrelated recompositions can never rebuild
 * the TilesOverlay mid-gesture.
 */
private fun MapView.applyTileSourceForMode(layerMode: MapLayerMode) {
    val spec = OsmdroidTileSources.baseSourceForMode(layerMode)
    setTileSource(tileSourceFor(spec))
    setMinZoomLevel(MapZoomPolicy.MIN_ZOOM)
    setMaxZoomLevel(MapZoomPolicy.viewMaxZoomFor(spec.maxZoom))
    // Crisp zoom: never paint osmdroid's dark loading backdrop/line while
    // over-zoomed tiles scale in.
    val tilesOverlay = overlayManager.tilesOverlay
    if (tilesOverlay != null) {
        tilesOverlay.loadingBackgroundColor = Color.TRANSPARENT
        tilesOverlay.loadingLineColor = Color.TRANSPARENT
    }
}

/**
 * Live user blue dot + accuracy halo as a non-blocking overlay (v3.3.6
 * Google-Maps polish): solid #1A73E8 center, crisp white border, soft
 * translucent #261A73E8 accuracy halo sized with
 * [Projection.metersToPixels] (the deprecated `mapView.mapScale` is gone).
 * Drawn before the customer markers, so pins always stay on top of it.
 */
private class LocationOverlay(private val density: Float) : Overlay() {
    private var location: MapCoordinate? = null
    private var accuracyMeters: Float? = null

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BLUE_DOT }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BLUE_DOT_HALO }

    private val dotRadiusPx = 7f * density
    private val borderPx = 2f * density

    fun update(location: MapCoordinate?, accuracyMeters: Float?) {
        this.location = location
        this.accuracyMeters = accuracyMeters
    }

    override fun draw(c: Canvas, mapView: MapView, shadow: Boolean) {
        val loc = location
        if (shadow || loc == null) return
        // After MapView.onDetach() the projection is null — never crash on a
        // stray frame between teardown and view removal.
        val projection = mapView.projection ?: return
        val point = android.graphics.Point()
        projection.toPixels(GeoPoint(loc.latitude, loc.longitude), point)
        val acc = accuracyMeters
        val haloRadius = if (acc != null && acc.isFinite() && acc > 0f) {
            projection.metersToPixels(acc).coerceAtLeast(18f).coerceAtMost(200f)
        } else {
            22f
        }
        val cx = point.x.toFloat()
        val cy = point.y.toFloat()
        c.drawCircle(cx, cy, haloRadius, haloPaint)
        c.drawCircle(cx, cy, dotRadiusPx + borderPx, borderPaint)
        c.drawCircle(cx, cy, dotRadiusPx, dotPaint)
    }

    private companion object {
        const val BLUE_DOT = 0xFF1A73E8.toInt()
        const val BLUE_DOT_HALO = 0x261A73E8.toInt()
    }
}

@Composable
internal fun OsmdroidMapView(
    customers: List<CustomerLocationEntity>,
    selected: CustomerLocationEntity?,
    layerMode: MapLayerMode,
    cameraCommand: MapCameraCommand?,
    myLocation: MapCoordinate?,
    onCustomerSelected: (CustomerLocationEntity?) -> Unit,
    onSaveCamera: (latitude: Double, longitude: Double, zoom: Float) -> Unit,
    modifier: Modifier = Modifier,
    myLocationAccuracyMeters: Float? = null,
    onReady: () -> Unit = {},
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val lifecycleOwner = LocalLifecycleOwner.current
    val onSaveCameraState by rememberUpdatedState(onSaveCamera)
    val onCustomerSelectedState by rememberUpdatedState(onCustomerSelected)
    val onReadyState by rememberUpdatedState(onReady)
    val selectedId = selected?.id

    var controller by remember { mutableStateOf<org.osmdroid.api.IMapController?>(null) }
    var styleReady by remember { mutableStateOf(false) }
    var appliedCameraCommand by remember { mutableStateOf<MapCameraCommand?>(null) }
    val customersState by rememberUpdatedState(customers)

    // v3.3.6: pin/badge artwork is rasterized once and shared by every
    // marker — panning, zooming and recomposition never allocate bitmaps.
    val pinArt = remember(context) { MapPinArt(context) }

    // Customer markers persist across recompositions and layer switches.
    val customerMarkers: MutableList<Marker> = remember { mutableListOf() }
    // v3.3.7 audit M-1: customer id -> single-pin marker, so a tap can
    // re-icon the old and the new selection IN PLACE (no camera move, no
    // marker rebuild, no flickering overlay).
    val markersByCustomerId: MutableMap<String, Marker> = remember { mutableMapOf() }
    val myLocationOverlays: MutableList<LocationOverlay> = remember { mutableListOf() }

    val mapViewRef = remember(context) {
        MapView(context).apply {
            setUseDataConnection(true)
            isTilesScaledToDpi = true
            setMultiTouchControls(true)
            // v3.3.5: never show osmdroid's own white -/+ buttons — they used
            // to overlap the "© Esri · © OpenStreetMap contributors" pill and
            // the my-location FAB. Pinch + double-tap zoom remain.
            zoomController.setVisibility(
                org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER,
            )
            // Initial tile source + zoom ceiling for the starting layer mode.
            applyTileSourceForMode(layerMode)
        }
    }

    // Debounced zoom level: only committed when it moved at least
    // MapZoomPolicy.RECLUSTER_STEP or crossed the cluster/split threshold,
    // so pinch jitter never rebuilds markers but clusters ALWAYS split and
    // re-merge correctly (v3.3.6 stale-marker fix).
    var currentZoom by remember { mutableStateOf(mapViewRef.zoomLevelDouble) }

    DisposableEffect(mapViewRef) {
        val listener = object : MapListener {
            override fun onScroll(event: ScrollEvent): Boolean = true
            override fun onZoom(event: ZoomEvent): Boolean {
                val candidate = event.zoomLevel
                if (MapZoomPolicy.shouldRecluster(currentZoom, candidate)) {
                    currentZoom = candidate
                }
                return true
            }
        }
        mapViewRef.addMapListener(listener)
        onDispose {
            runCatching { mapViewRef.removeMapListener(listener) }
        }
    }

    DisposableEffect(lifecycleOwner, mapViewRef) {
        controller = mapViewRef.controller
        var resumed = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> if (!resumed) {
                    resumed = true
                    mapViewRef.onResume()
                    styleReady = true
                    onReadyState()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    if (resumed) {
                        resumed = false
                        mapViewRef.onPause()
                    }
                    val projection = mapViewRef.projection
                    if (projection != null) {
                        val center = projection.fromPixels(mapViewRef.width / 2, mapViewRef.height / 2)
                        onSaveCameraState(
                            center.latitude,
                            center.longitude,
                            mapViewRef.zoomLevelDouble.toFloat(),
                        )
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (resumed) {
                resumed = false
                runCatching { mapViewRef.onPause() }
            }
            // Remove location overlays from the overlay manager before the
            // view is discarded.
            for (overlay in myLocationOverlays) {
                runCatching { mapViewRef.overlayManager.remove(overlay) }
            }
            myLocationOverlays.clear()
            customerMarkers.clear()
            markersByCustomerId.clear()
            // v3.3.6 leak fix: osmdroid only auto-releases its tile provider,
            // projection and handlers when the view detaches in destroy mode;
            // a Compose-discarded MapView would otherwise keep tile-loader
            // resources alive after every Map-tab exit. onDetach() is
            // idempotent and null-safe; never let it throw during dispose.
            runCatching { mapViewRef.onDetach() }
            controller = null
        }
    }

    // Tile source reacts to layer mode ONLY (keyed on layerMode); markers are
    // preserved (never wiped on layer switch). setTileSource is never called
    // from recomposition or AndroidView.update, so pinch-zoom cannot rebuild
    // the TilesOverlay mid-gesture.
    LaunchedEffect(mapViewRef, layerMode) {
        mapViewRef.applyTileSourceForMode(layerMode)
    }

    // Blue dot overlay (added once, updated on location changes — never
    // rebuilds markers). Accuracy drives the translucent halo radius.
    LaunchedEffect(mapViewRef, myLocation, myLocationAccuracyMeters) {
        val mv = mapViewRef
        if (myLocationOverlays.isEmpty()) {
            val overlay = LocationOverlay(density)
            mv.overlayManager.add(overlay)
            myLocationOverlays.add(overlay)
        }
        myLocationOverlays.first().update(myLocation, myLocationAccuracyMeters)
        mv.invalidate()
    }

    // Markers + clustering: rebuild when customers or the (debounced) zoom
    // level change. The effect always clusters at the map's real current
    // zoom, so stale cluster badges can never survive a pinch past the
    // split threshold.
    LaunchedEffect(mapViewRef, customersState, controller, currentZoom) {
        val mv = mapViewRef
        val ctrl = controller ?: return@LaunchedEffect
        // Remove existing customer markers only (location overlay untouched).
        for (m in customerMarkers) {
            mv.overlayManager.remove(m)
        }
        customerMarkers.clear()
        markersByCustomerId.clear()

        val zoom = mv.zoomLevelDouble
        val items = MarkerClusterer.clusterFromEntities(customersState, zoom)

        for (item in items) {
            when (item) {
                is ClusterItem.Single -> {
                    val customer = customersState.firstOrNull { c -> c.id == item.point.id } ?: continue
                    val marker = Marker(mv).apply {
                        setPosition(GeoPoint(customer.latitude, customer.longitude))
                        setIcon(
                            when {
                                selectedId == customer.id -> pinArt.selected
                                customer.isDraft -> pinArt.draft
                                else -> pinArt.normal
                            },
                        )
                        // Bottom tip of the teardrop points at the exact
                        // customer coordinate.
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                        // Custom Compose detail sheet replaces osmdroid's
                        // info window — never let a stale popup appear.
                        setInfoWindow(null as InfoWindow?)
                    }
                    marker.setOnMarkerClickListener { _, _ ->
                        onCustomerSelectedState(
                            customersState.firstOrNull { c -> c.id == item.point.id },
                        )
                        true
                    }
                    mv.overlayManager.add(marker)
                    customerMarkers.add(marker)
                    markersByCustomerId[customer.id] = marker
                }
                is ClusterItem.Cluster -> {
                    val marker = Marker(mv).apply {
                        setPosition(GeoPoint(item.latitude, item.longitude))
                        setIcon(pinArt.clusterBadge(item.count))
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                        setInfoWindow(null as InfoWindow?)
                    }
                    marker.setOnMarkerClickListener { _, _ ->
                        // v3.3.10: crisp instant snap onto the cluster — the
                        // old animateTo fly-in flew blurry raster blocks
                        // across the screen on low-end devices.
                        val targetZoom = mv.zoomLevelDouble + CLUSTER_EXPAND_ZOOM_STEP
                        applyInstantCameraSnap(
                            ctrl = ctrl,
                            mapView = mv,
                            latitude = item.latitude,
                            longitude = item.longitude,
                            zoom = targetZoom,
                        )
                        true
                    }
                    mv.overlayManager.add(marker)
                    customerMarkers.add(marker)
                }
            }
        }
        mv.invalidate()
    }

    // v3.3.7 audit M-1: tapping a customer pin immediately switches THAT pin
    // to the selected artwork and restores the previously selected pin to
    // normal/draft — in place, without requiring a camera move, zoom change
    // or marker rebuild (the old build keyed the icons on a snapshot of
    // selectedId that only refreshed on the next customers/zoom change).
    LaunchedEffect(selectedId) {
        for ((id, marker) in markersByCustomerId) {
            val customer = customersState.firstOrNull { c -> c.id == id } ?: continue
            marker.setIcon(
                when {
                    selectedId == id -> pinArt.selected
                    customer.isDraft -> pinArt.draft
                    else -> pinArt.normal
                },
            )
        }
        mapViewRef.invalidate()
    }

    // Camera commands
    LaunchedEffect(cameraCommand, controller, styleReady) {
        val ctrl = controller ?: return@LaunchedEffect
        if (!styleReady) return@LaunchedEffect
        val command = cameraCommand ?: return@LaunchedEffect
        if (command == appliedCameraCommand) return@LaunchedEffect
        when (val target = command.target) {
            // v3.3.10: every camera command is a crisp instant snap
            // (setZoom -> setCenter -> invalidate). No animateTo, no flying
            // raster blocks, no blurry multi-frame transitions.
            is MapCameraTarget.Position -> {
                applyInstantCameraSnap(
                    ctrl = ctrl,
                    mapView = mapViewRef,
                    latitude = target.coordinate.latitude,
                    longitude = target.coordinate.longitude,
                    zoom = target.zoom.toDouble().coerceIn(
                        MapZoomPolicy.MIN_ZOOM,
                        MapZoomPolicy.MAX_ZOOM_CEILING,
                    ),
                )
            }
            is MapCameraTarget.Bounds -> {
                if (target.coordinates.isEmpty()) return@LaunchedEffect
                val centerLat = target.coordinates.map { it.latitude }.average()
                val centerLng = target.coordinates.map { it.longitude }.average()
                applyInstantCameraSnap(
                    ctrl = ctrl,
                    mapView = mapViewRef,
                    latitude = centerLat,
                    longitude = centerLng,
                    zoom = BOUNDS_FIT_ZOOM,
                )
            }
        }
        appliedCameraCommand = command
        // Keep the clustering state in sync with the camera-driven zoom so
        // markers always match the level the map actually landed on.
        currentZoom = mapViewRef.zoomLevelDouble
    }

    // No `update` block on purpose: unrelated recompositions must never touch
    // the tile provider. Tile-source changes go through the layerMode-keyed
    // LaunchedEffect above instead.
    AndroidView(factory = { mapViewRef }, modifier = modifier)
}