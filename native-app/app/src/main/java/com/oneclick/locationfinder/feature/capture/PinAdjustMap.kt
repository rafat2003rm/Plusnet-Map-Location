package com.oneclick.locationfinder.feature.capture

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset as ComposeOffset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.oneclick.locationfinder.core.map.MapZoomPolicy
import com.oneclick.locationfinder.core.map.OsmdroidTileSources
import com.oneclick.locationfinder.core.map.tileSourceFor
import com.oneclick.locationfinder.core.preferences.MapLayerMode
import com.oneclick.locationfinder.feature.map.MapCoordinate
import com.oneclick.locationfinder.feature.map.loadingBackgroundColorFor
import com.oneclick.locationfinder.ui.components.Intents
import com.oneclick.locationfinder.ui.strings.AppStrings
import com.oneclick.locationfinder.ui.strings.MessageKey
import kotlinx.coroutines.delay
import org.osmdroid.api.IMapController
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.tileprovider.tilesource.ITileSource

/**
 * v3.3.10: the picker opens with a crisp INSTANT snap (setCenter + zoomTo,
 * never an animated fly-in) at the shared sharp default detail zoom — every
 * roof tile renders razor-sharp immediately instead of the over-zoomed 18.5.
 */
private val PIN_ADJUST_ZOOM = MapZoomPolicy.DEFAULT_DETAIL_ZOOM

/**
 * v3.3.11: in-memory tile capacity for the pin-adjust picker's own tile
 * cache. This MapView is short-lived (created per pin-adjust session and
 * fully detached afterwards), so the shared SQLite disk cache is what keeps
 * its tiles warm — 96 in RAM just prevents pinch-zoom evictions while the
 * picker is open.
 */
private const val MAP_PIN_ADJUST_TILE_CACHE_COUNT = 96

@Suppress("UNUSED_PARAMETER")
@Composable
fun PinAdjustMap(
    strings: AppStrings,
    initialLatitude: Double,
    initialLongitude: Double,
    preferredLayer: MapLayerMode,
    darkMode: Boolean,
    onCancel: () -> Unit,
    onConfirm: (latitude: Double, longitude: Double) -> Unit,
    onError: (MessageKey) -> Unit = {},
) {
    val context = LocalContext.current
    val onConfirmState by rememberUpdatedState(onConfirm)
    val onErrorState by rememberUpdatedState(onError)

    var layerMode by remember(preferredLayer) { mutableStateOf(preferredLayer) }
    var ready by remember { mutableStateOf(false) }
    var loadFailed by remember { mutableStateOf(false) }
    var pinAdjustCoordinate by remember {
        mutableStateOf(MapCoordinate(initialLatitude, initialLongitude))
    }
    val currentCoordinate = pinAdjustCoordinate

    Box(modifier = Modifier.fillMaxSize()) {
        if (!loadFailed) {
            OsmdroidPinAdjustCanvas(
                context = context,
                layerMode = layerMode,
                initialLatitude = initialLatitude,
                initialLongitude = initialLongitude,
                onCoordinateChanged = { pinAdjustCoordinate = it },
                onReady = { ready = true },
                onError = { loadFailed = true },
                modifier = Modifier.fillMaxSize(),
            )
        }

        val crosshairColor = MaterialTheme.colorScheme.primary
        val crosshairOnPrimary = MaterialTheme.colorScheme.onPrimary
        if (!loadFailed) {
            Canvas(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(56.dp),
            ) {
                val center = ComposeOffset(size.width / 2f, size.height / 2f)
                drawCircle(color = crosshairColor, radius = size.minDimension / 2f, center = center)
                drawCircle(color = crosshairOnPrimary, radius = 5.dp.toPx(), center = center)
                val arm = size.minDimension / 2f
                val gap = 9.dp.toPx()
                drawLine(
                    crosshairColor,
                    ComposeOffset(center.x - arm, center.y),
                    ComposeOffset(center.x - gap, center.y),
                    strokeWidth = 2.5.dp.toPx(),
                )
                drawLine(
                    crosshairColor,
                    ComposeOffset(center.x + gap, center.y),
                    ComposeOffset(center.x + arm, center.y),
                    strokeWidth = 2.5.dp.toPx(),
                )
                drawLine(
                    crosshairColor,
                    ComposeOffset(center.x, center.y - arm),
                    ComposeOffset(center.x, center.y - gap),
                    strokeWidth = 2.5.dp.toPx(),
                )
                drawLine(
                    crosshairColor,
                    ComposeOffset(center.x, center.y + gap),
                    ComposeOffset(center.x, center.y + arm),
                    strokeWidth = 2.5.dp.toPx(),
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Place,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = strings.pinAdjustTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = strings.pinAdjustHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        FilterChip(
                            selected = layerMode == MapLayerMode.STREET,
                            onClick = { layerMode = MapLayerMode.STREET },
                            label = { Text(strings.layerStreet, maxLines = 1) },
                        )
                        Spacer(Modifier.width(8.dp))
                        FilterChip(
                            selected = layerMode == MapLayerMode.RASTER_STREET,
                            onClick = { layerMode = MapLayerMode.RASTER_STREET },
                            label = { Text(strings.layerRasterStreet, maxLines = 1) },
                        )
                        Spacer(Modifier.width(8.dp))
                        FilterChip(
                            selected = layerMode == MapLayerMode.SATELLITE,
                            onClick = { layerMode = MapLayerMode.SATELLITE },
                            label = { Text(strings.layerSatellite, maxLines = 1) },
                        )
                        Spacer(Modifier.width(8.dp))
                        FilterChip(
                            selected = layerMode == MapLayerMode.DARK,
                            onClick = { layerMode = MapLayerMode.DARK },
                            label = { Text(strings.layerDark, maxLines = 1) },
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            AttributionNoticePinAdjust(
                text = OsmdroidTileSources.ATTRIBUTION_TEXT,
                onClick = {
                    Intents.openUrl(context, OsmdroidTileSources.ATTRIBUTION_URL, onErrorState)
                },
                modifier = Modifier.align(Alignment.Start),
            )
        }

        if (!ready && !loadFailed) {
            Card(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(top = 84.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(strings.mapLoading, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            if (loadFailed) {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = strings.pinAdjustOffline,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
                Spacer(Modifier.height(10.dp))
            }
            OutlinedButton(
                onClick = {
                    Intents.verifyInGoogleMaps(
                        context,
                        currentCoordinate.latitude,
                        currentCoordinate.longitude,
                        onErrorState,
                    )
                },
                enabled = ready && !loadFailed,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Filled.Place, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = strings.verifyInGoogleMaps,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(strings.cancel, maxLines = 1, softWrap = false)
                }
                Spacer(Modifier.width(10.dp))
                Button(
                    onClick = {
                        onConfirmState(
                            currentCoordinate.latitude,
                            currentCoordinate.longitude,
                        )
                    },
                    enabled = ready && !loadFailed,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(
                        strings.pinAdjustConfirm,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun AttributionNoticePinAdjust(
    modifier: Modifier = Modifier,
    text: String,
    onClick: () -> Unit,
) {
    Card(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
@Suppress("UNUSED_PARAMETER")
private fun OsmdroidPinAdjustCanvas(
    context: Context,
    initialLatitude: Double,
    initialLongitude: Double,
    layerMode: MapLayerMode,
    onCoordinateChanged: (MapCoordinate) -> Unit,
    onReady: () -> Unit,
    onError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val onCoordinateChangedState by rememberUpdatedState(onCoordinateChanged)
    var mapView by remember { mutableStateOf<MapView?>(null) }
    var controller by remember { mutableStateOf<IMapController?>(null) }
    var disposed by remember { mutableStateOf(false) }
    var styleReady by remember { mutableStateOf(false) }
    var cameraInitialized by remember { mutableStateOf(false) }

    val mapViewRef = remember(context) {
        MapView(context).apply {
            val spec = OsmdroidTileSources.baseSourceForMode(layerMode)
            setTileSource(tileSourceFor(spec))
            isTilesScaledToDpi = true
            setTilesScaleFactor(1.0f)
            // v3.3.11: no wrap-around world copies (extra requests + duplicate
            // pins), and room for the visible screen plus its zoom
            // neighbourhood so pinch zoom never paints broken blocks.
            isHorizontalMapRepetitionEnabled = false
            isVerticalMapRepetitionEnabled = false
            setMinZoomLevel(MapZoomPolicy.MIN_ZOOM)
            // v3.3.10: STRICT native sharp zoom per source (Esri Street
            // z16 -> 16, Imagery/Clarity z18 -> 18) — no over-zoom level at
            // all, so satellite tiles are never stretched into blurry blocks.
            setMaxZoomLevel(MapZoomPolicy.viewMaxZoomFor(spec.maxZoom))
            setMultiTouchControls(true)
            tileProvider.tileCache.ensureCapacity(MAP_PIN_ADJUST_TILE_CACHE_COUNT)
            val tilesOverlay = overlayManager.tilesOverlay
            if (tilesOverlay != null) {
                // Clean subtle loading backdrop (never transparent holes /
                // black tearing) and zero gridline artefacts while tiles
                // scale in. Keep the data connection on; caches decide reuse.
                tilesOverlay.setUseDataConnection(true)
                tilesOverlay.loadingBackgroundColor =
                    com.oneclick.locationfinder.feature.map.loadingBackgroundColorFor(layerMode)
                tilesOverlay.loadingLineColor = android.graphics.Color.TRANSPARENT
            }
            // v3.3.5: hide osmdroid's own white -/+ buttons so they never
            // overlap the attribution pill (same fix as the main map).
            zoomController.setVisibility(
                org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER,
            )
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
                    onReady()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    if (resumed) {
                        resumed = false
                        mapViewRef.onPause()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            disposed = true
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (resumed) {
                resumed = false
                runCatching { mapViewRef.onPause() }
            }
            // v3.3.6 leak fix: explicit osmdroid teardown (tile provider,
            // projection, handlers) — a Compose-discarded MapView would
            // otherwise keep tile-loader resources alive after every
            // pin-adjust session. Idempotent; never throws during dispose.
            runCatching { mapViewRef.onDetach() }
            mapView = null
            controller = null
        }
    }

    LaunchedEffect(mapViewRef, layerMode) {
        val spec = OsmdroidTileSources.baseSourceForMode(layerMode)
        mapViewRef.setTileSource(tileSourceFor(spec))
        // Keep the strict native zoom ceiling in sync with the new source.
        mapViewRef.setMaxZoomLevel(MapZoomPolicy.viewMaxZoomFor(spec.maxZoom))
        // The loading backdrop must follow the new layer too (a dark
        // satellite backdrop under a Street layer would flash black).
        val tilesOverlay = mapViewRef.overlayManager.tilesOverlay
        if (tilesOverlay != null) {
            tilesOverlay.loadingBackgroundColor = loadingBackgroundColorFor(layerMode)
            tilesOverlay.loadingLineColor = android.graphics.Color.TRANSPARENT
        }
    }

    LaunchedEffect(mapViewRef, controller, styleReady) {
        val ctrl = controller ?: return@LaunchedEffect
        if (!styleReady || cameraInitialized) return@LaunchedEffect
        cameraInitialized = true
        ctrl.setCenter(GeoPoint(initialLatitude, initialLongitude))
        ctrl.zoomTo(PIN_ADJUST_ZOOM.toDouble())
        onCoordinateChangedState(MapCoordinate(initialLatitude, initialLongitude))
    }

    // Poll the map center so the pin coordinate follows the user's pan.
    LaunchedEffect(mapViewRef, controller, styleReady) {
        val mv = mapViewRef
        if (!styleReady) return@LaunchedEffect
        var lastLat = initialLatitude
        var lastLng = initialLongitude
        while (true) {
            delay(300L)
            if (disposed) return@LaunchedEffect
            // v3.3.7 audit H-3: never sample pre-layout geometry. Before the
            // first layout pass width/height are 0 and fromPixels(0, 0)
            // returns the TOP-LEFT corner, which would overwrite the draft
            // coordinate without the user panning at all. Transient
            // pre-layout/null states are skipped with `continue` — only the
            // permanent disposed state stops the poll.
            if (!mv.isLayoutOccurred || mv.width <= 0 || mv.height <= 0) continue
            // After MapView.onDetach() the projection is null — skip this
            // tick instead of crashing on a stray frame during teardown
            // (the coroutine is cancelled on dispose anyway).
            val projection = mv.projection ?: continue
            val center = projection.fromPixels(mv.width / 2, mv.height / 2)
            if (Math.abs(center.latitude - lastLat) > 0.00005 ||
                Math.abs(center.longitude - lastLng) > 0.00005
            ) {
                lastLat = center.latitude
                lastLng = center.longitude
                onCoordinateChangedState(MapCoordinate(center.latitude, center.longitude))
            }
        }
    }

    AndroidView(factory = { mapViewRef }, modifier = modifier)
}
