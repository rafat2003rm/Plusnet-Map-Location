package com.oneclick.locationfinder.feature.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import com.oneclick.locationfinder.core.map.MarkerClusterer
import com.oneclick.locationfinder.core.map.OsmdroidTileSources
import com.oneclick.locationfinder.core.map.tileSourceFor
import com.oneclick.locationfinder.core.map.ClusterItem
import com.oneclick.locationfinder.core.preferences.MapLayerMode
import com.oneclick.locationfinder.feature.map.MapCameraCommand
import com.oneclick.locationfinder.feature.map.MapCameraTarget
import com.oneclick.locationfinder.feature.map.MapCoordinate
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.collections.average
import kotlin.math.min
import org.osmdroid.api.IMapController
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.Projection
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay

private const val MAP_CAMERA_DURATION_MS = 700
private const val MAP_MIN_ZOOM = 4.0
/** Deepest zoom with complete raster coverage across all tile sources. */
private const val NATIVE_TILE_MAX_ZOOM = 18.0
/** Over-zoom levels allowed past the active source's native max zoom. */
private const val MAP_VIEW_ZOOM_OVERSCAN = 2.0
private const val PIN_SIZE_DP = 40f
private const val SELECTED_PIN_SIZE_DP = 46f
private const val TAP_THRESHOLD_DP = 56f
private val EMERALD = 0xFF009444.toInt()
private val DARK_EMERALD = 0xFF006B3D.toInt()

internal val DefaultMapCoordinate = MapCoordinate(23.8103, 90.4125)

/** Plain lat/lng pair used by the camera and location plumbing. */
internal data class MapCoordinate(val latitude: Double, val longitude: Double)

internal sealed interface MapCameraTarget {
    data class Position(val coordinate: MapCoordinate, val zoom: Float) : MapCameraTarget
    data class Bounds(val coordinates: List<MapCoordinate>) : MapCameraTarget
}

internal data class MapCameraCommand(
    val target: MapCameraTarget,
    val animate: Boolean = false,
    val requestId: Long = System.nanoTime(),
)

/**
 * Applies the tile source for [layerMode] and clamps the view zoom range
 * so pinching past the source's native max zoom scales the closest
 * available tiles (osmdroid over-zoom) instead of blanking out.
 *
 * Only ever invoked on construction and on layer-mode changes — never
 * from AndroidView.update, so unrelated recompositions can never rebuild
 * the TilesOverlay mid-gesture.
 */
private fun MapView.applyTileSourceForMode(layerMode: MapLayerMode) {
    val spec = OsmdroidTileSources.baseSourceForMode(layerMode)
    setTileSource(tileSourceFor(spec))
    val activeMaxZoom = spec.maxZoom.toDouble().coerceAtMost(NATIVE_TILE_MAX_ZOOM)
    setMinZoomLevel(MAP_MIN_ZOOM)
    setMaxZoomLevel((activeMaxZoom + MAP_VIEW_ZOOM_OVERSCAN).coerceIn(MAP_MIN_ZOOM, 21.0))
    // Crisp zoom: never paint osmdroid's dark loading backdrop/line while
    // over-zoomed tiles scale in.
    val tilesOverlay = overlayManager.tilesOverlay
    if (tilesOverlay != null) {
        tilesOverlay.loadingBackgroundColor = Color.TRANSPARENT
        tilesOverlay.loadingLineColor = Color.TRANSPARENT
    }
}

/**
 * Emerald teardrop pin drawable builder (ports the MapLibre pin art to osmdroid).
 */
private fun createPinBitmap(pinColor: Int, selected: Boolean, density: Float): Bitmap {
    val size = if (selected) (SELECTED_PIN_SIZE_DP * density).toInt() else (PIN_SIZE_DP * density).toInt()
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val cx = size / 2f
    val cy = size / 2f
    val r = size * 0.28f
    val path = Path().apply {
        moveTo(cx, cy + r * 1.75f)
        cubicTo(cx - r * 1.2f, cy + r * 0.35f, cx - r * 1.55f, cy - r * 0.6f, cx - r * 1.55f, cy - r * 1.45f)
        cubicTo(cx - r * 1.55f, cy - r * 2.5f, cx - r * 0.5f, cy - r * 2.5f, cx, cy - r * 1.1f)
        cubicTo(cx + r * 0.5f, cy - r * 2.5f, cx + r * 1.55f, cy - r * 2.5f, cx + r * 1.55f, cy - r * 1.45f)
        cubicTo(cx + r * 1.55f, cy - r * 0.6f, cx + r * 1.2f, cy + r * 0.35f, cx, cy + r * 1.75f)
        close()
    }
    val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
    shadow.color = Color.argb(90, 0, 0, 0)
    canvas.save()
    canvas.translate(2f, 4f)
    canvas.drawPath(path, shadow)
    canvas.restore()
    val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = size * 0.06f
        color = Color.WHITE
    }
    canvas.drawPath(path, border)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pinColor }
    canvas.drawPath(path, fill)
    val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    canvas.drawCircle(cx, cy - r * 0.35f, r * 0.42f, dot)
    return bitmap
}

private fun bitmapToDrawable(context: Context, bitmap: Bitmap): BitmapDrawable =
    BitmapDrawable(context.resources, bitmap)

/** Draws the live user blue dot + accuracy halo as a non-blocking overlay. */
private class LocationOverlay : Overlay() {
    private var location: MapCoordinate? = null
    private var accuracyMeters: Float? = null

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(255, 33, 110, 240) }
    private val whiteDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(60, 33, 110, 240) }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = 3f
    }

    fun update(location: MapCoordinate?, accuracyMeters: Float?) {
        this.location = location
        this.accuracyMeters = accuracyMeters
    }

    override fun draw(c: Canvas, mapView: MapView, shadow: Boolean) {
        val loc = location
        if (shadow || loc == null) return
        val projection: Projection = mapView.projection
        val point = android.graphics.Point()
        projection.toPixels(GeoPoint(loc.latitude, loc.longitude), point)
        val mapScale = mapView.mapScale
        val acc = accuracyMeters
        val haloRadius = if (acc != null && mapScale > 0) {
            (acc / mapScale).coerceAtLeast(18f).coerceAtMost(200f)
        } else {
            22f
        }
        c.drawCircle(point.x.toFloat(), point.y.toFloat(), haloRadius, haloPaint)
        c.drawCircle(point.x.toFloat(), point.y.toFloat(), haloRadius, strokePaint)
        c.drawCircle(point.x.toFloat(), point.y.toFloat(), 8f, dotPaint)
        c.drawCircle(point.x.toFloat(), point.y.toFloat(), 4f, whiteDot)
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
    onReady: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val lifecycleOwner = LocalLifecycleOwner.current
    val onSaveCameraState by rememberUpdatedState(onSaveCamera)
    val onCustomerSelectedState by rememberUpdatedState(onCustomerSelected)
    val onReadyState by rememberUpdatedState(onReady)
    val selectedId = selected?.id

    var mapView by remember { mutableStateOf<MapView?>(null) }
    var controller by remember { mutableStateOf<IMapController?>(null) }
    var styleReady by remember { mutableStateOf(false) }
    var appliedCameraCommand by remember { mutableStateOf<MapCameraCommand?>(null) }
    val customersState by rememberUpdatedState(customers)

    // Customer markers persist across recompositions and layer switches.
    val customerMarkers: MutableList<Marker> = remember { mutableListOf() }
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

    DisposableEffect(lifecycleOwner, mapViewRef) {
        mapView = mapViewRef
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
                    val center = mapViewRef.projection.fromPixels(mapViewRef.width / 2, mapViewRef.height / 2)
                    onSaveCameraState(center.latitude, center.longitude, mapViewRef.zoomLevel.toFloat())
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (resumed) {
                resumed = false
                mapViewRef.onPause()
            }
            // Remove location overlays from the overlay manager before the view is discarded.
            for (overlay in myLocationOverlays) {
                try { mapViewRef.overlayManager.remove(overlay) } catch (_: Exception) {}
            }
            myLocationOverlays.clear()
            mapView = null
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

    // Blue dot overlay (added once, updated on location changes — never rebuilds markers).
    LaunchedEffect(mapViewRef, myLocation) {
        val mv = mapViewRef
        if (myLocationOverlays.isEmpty()) {
            val overlay = LocationOverlay()
            mv.overlayManager.add(overlay)
            myLocationOverlays.add(overlay)
        }
        myLocationOverlays.first().update(myLocation, null)
        mv.invalidate()
    }

    // Markers + clustering: rebuild only when customers or zoom change.
    LaunchedEffect(mapViewRef, customersState, controller) {
        val mv = mapViewRef
        val ctrl = controller ?: return@LaunchedEffect
        // Remove existing customer markers only (location overlay untouched).
        for (m in customerMarkers) {
            mv.overlayManager.remove(m)
        }
        customerMarkers.clear()

        val zoom = mv.zoomLevel.toDouble()
        val items = MarkerClusterer.clusterFromEntities(customersState, zoom)

        for (item in items) {
            when (item) {
                is ClusterItem.Single -> {
                    val customer = customersState.firstOrNull { c -> c.id == item.point.id } ?: continue
                    val marker = Marker(mv).apply {
                        setPosition(GeoPoint(customer.latitude, customer.longitude))
                        setIcon(bitmapToDrawable(
                            context,
                            createPinBitmap(
                                EMERALD,
                                selectedId == customer.id,
                                density,
                            ),
                        ))
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                        title = customer.primaryLabel.ifBlank { null }
                        snippet = customer.address.ifBlank { null }
                    }
                    marker.setOnMarkerClickListener { _, _ ->
                        onCustomerSelectedState(
                            customersState.firstOrNull { c -> c.id == item.point.id },
                        )
                        true
                    }
                    mv.overlayManager.add(marker)
                    customerMarkers.add(marker)
                }
                is ClusterItem.Cluster -> {
                    val marker = Marker(mv).apply {
                        setPosition(GeoPoint(item.latitude, item.longitude))
                        setIcon(bitmapToDrawable(context, createPinBitmap(DARK_EMERALD, true, density)))
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                        title = "${item.count} customers"
                    }
                    marker.setOnMarkerClickListener { _, _ ->
                        ctrl.animateTo(GeoPoint(item.latitude, item.longitude), null, MAP_CAMERA_DURATION_MS.toLong())
                        ctrl.setZoom(min(zoom + 2.0, 21.0))
                        true
                    }
                    mv.overlayManager.add(marker)
                    customerMarkers.add(marker)
                }
            }
        }
        mv.invalidate()
    }

    // Camera commands
    LaunchedEffect(cameraCommand, controller, styleReady) {
        val ctrl = controller ?: return@LaunchedEffect
        if (!styleReady) return@LaunchedEffect
        val command = cameraCommand ?: return@LaunchedEffect
        if (command == appliedCameraCommand) return@LaunchedEffect
        when (val target = command.target) {
            is MapCameraTarget.Position -> {
                val targetPoint = GeoPoint(target.coordinate.latitude, target.coordinate.longitude)
                if (command.animate) {
                    ctrl.animateTo(targetPoint, null, MAP_CAMERA_DURATION_MS.toLong())
                } else {
                    ctrl.setCenter(targetPoint)
                }
                ctrl.setZoom(target.zoom.toDouble().coerceIn(4.0, 21.0))
            }
            is MapCameraTarget.Bounds -> {
                if (target.coordinates.isEmpty()) return@LaunchedEffect
                val centerLat = target.coordinates.map { it.latitude }.average()
                val centerLng = target.coordinates.map { it.longitude }.average()
                ctrl.setCenter(GeoPoint(centerLat, centerLng))
                ctrl.setZoom(11.0)
            }
        }
        appliedCameraCommand = command
    }

    // No `update` block on purpose: unrelated recompositions must never touch
    // the tile provider. Tile-source changes go through the layerMode-keyed
    // LaunchedEffect above instead.
    AndroidView(factory = { mapViewRef }, modifier = modifier)
}
