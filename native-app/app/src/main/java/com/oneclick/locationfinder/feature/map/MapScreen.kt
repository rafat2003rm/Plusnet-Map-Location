package com.oneclick.locationfinder.feature.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.os.Bundle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import com.oneclick.locationfinder.app.MainViewModel
import com.oneclick.locationfinder.core.common.Format
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import com.oneclick.locationfinder.core.map.MapProviderConfig
import com.oneclick.locationfinder.core.permissions.PermissionUtils
import com.oneclick.locationfinder.feature.customers.CustomerCard
import com.oneclick.locationfinder.ui.components.Intents
import com.oneclick.locationfinder.ui.strings.AppStrings
import com.oneclick.locationfinder.ui.strings.MessageKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import java.util.Locale
import kotlin.math.hypot

private const val SOURCE_NAMED = "customers-named"
private const val SOURCE_DRAFTS = "customers-drafts"
private const val SOURCE_MY_LOCATION = "my-location"
private const val LAYER_NAMED = "customers-named-layer"
private const val LAYER_DRAFTS = "customers-drafts-layer"
private const val LAYER_MY_LOCATION = "my-location-layer"
private const val ICON_NAMED = "pin-named"
private const val ICON_DRAFT = "pin-draft"

private const val STYLE_LOAD_TIMEOUT_MS = 15_000L

// Fallback view (Dhaka) when there is nothing saved and no camera history.
private val DEFAULT_TARGET = LatLng(23.8103, 90.4125)

/**
 * Full-screen native OpenStreetMap view (MapLibre Native + OpenFreeMap
 * "Liberty" vector tiles — no API key, no Google dependency).
 *
 * Markers come straight from Room flows, so they reappear after restarts
 * and only disappear when a record is explicitly deleted. If the tile
 * service is unreachable the screen degrades to a clear notice, a retry
 * button and the marker list — saved locations and GPS capture are never
 * affected. The © OpenStreetMap contributors notice stays visible at all
 * times (the Liberty style carries no attribution field of its own).
 */
@Composable
fun MapScreen(
    strings: AppStrings,
    locale: Locale,
    viewModel: MainViewModel,
    customers: List<CustomerLocationEntity>,
    contentPadding: PaddingValues,
    onMessage: (MessageKey) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val customersState by rememberUpdatedState(customers)

    var mapLibreMap by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleLoaded by remember { mutableStateOf(false) }
    var mapError by remember { mutableStateOf(false) }
    var retryKey by remember { mutableStateOf(0) }
    var selected by remember { mutableStateOf<CustomerLocationEntity?>(null) }
    var cameraInitialized by remember { mutableStateOf(false) }
    var namedSource by remember { mutableStateOf<GeoJsonSource?>(null) }
    var draftSource by remember { mutableStateOf<GeoJsonSource?>(null) }
    var myLocationSource by remember { mutableStateOf<GeoJsonSource?>(null) }
    val mapState by rememberUpdatedState(mapLibreMap)

    val mapView = remember(context) {
        // MapLibre must be initialised before the first MapView exists.
        MapLibre.getInstance(context.applicationContext)
        MapView(context)
    }

    // Full MapView lifecycle forwarding (create/start/resume/pause/stop/
    // destroy/low-memory) so rendering, tile fetching and GPU resources
    // follow the host exactly once per composition.
    DisposableEffect(lifecycleOwner, mapView) {
        mapView.onCreate(Bundle())
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapState?.cameraPosition?.let { pos ->
                pos.target?.let { target ->
                    viewModel.saveMapCamera(
                        target.latitude, target.longitude, pos.zoom.toFloat(),
                    )
                }
            }
            mapView.onLowMemory()
            mapView.onDestroy()
        }
    }

    fun showMyLocation(fixLat: Double, fixLng: Double) {
        val source = myLocationSource ?: return
        source.setGeoJson(
            FeatureCollection.fromFeatures(
                listOf(Feature.fromGeometry(Point.fromLngLat(fixLng, fixLat))),
            ),
        )
    }

    LaunchedEffect(mapView, retryKey) {
        styleLoaded = false
        mapError = false
        mapView.getMapAsync { map ->
            mapLibreMap = map
            map.uiSettings.apply {
                isCompassEnabled = true
                isRotateGesturesEnabled = true
                isAttributionEnabled = true
                isLogoEnabled = false
            }
            map.setStyle(Style.Builder().fromUri(MapProviderConfig.STYLE_URL)) { style ->
                style.addImage(ICON_NAMED, createPinBitmap(AndroidColor.rgb(0, 148, 68)))
                style.addImage(ICON_DRAFT, createPinBitmap(AndroidColor.rgb(230, 150, 10)))
                val named = GeoJsonSource(SOURCE_NAMED)
                val drafts = GeoJsonSource(SOURCE_DRAFTS)
                val mine = GeoJsonSource(SOURCE_MY_LOCATION)
                style.addSource(named)
                style.addSource(drafts)
                style.addSource(mine)
                style.addLayer(
                    SymbolLayer(LAYER_NAMED, SOURCE_NAMED).withProperties(
                        PropertyFactory.iconImage(ICON_NAMED),
                        PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                        PropertyFactory.iconAllowOverlap(true),
                        PropertyFactory.iconIgnorePlacement(true),
                        PropertyFactory.iconSize(0.55f),
                    ),
                )
                style.addLayer(
                    SymbolLayer(LAYER_DRAFTS, SOURCE_DRAFTS).withProperties(
                        PropertyFactory.iconImage(ICON_DRAFT),
                        PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                        PropertyFactory.iconAllowOverlap(true),
                        PropertyFactory.iconIgnorePlacement(true),
                        PropertyFactory.iconSize(0.55f),
                    ),
                )
                style.addLayer(
                    CircleLayer(LAYER_MY_LOCATION, SOURCE_MY_LOCATION).withProperties(
                        PropertyFactory.circleRadius(22f),
                        PropertyFactory.circleColor(AndroidColor.argb(55, 33, 110, 240)),
                        PropertyFactory.circleStrokeWidth(0f),
                    ),
                )
                style.addLayer(
                    CircleLayer("$LAYER_MY_LOCATION-dot", SOURCE_MY_LOCATION).withProperties(
                        PropertyFactory.circleRadius(8f),
                        PropertyFactory.circleColor(AndroidColor.rgb(33, 110, 240)),
                        PropertyFactory.circleStrokeColor(AndroidColor.WHITE),
                        PropertyFactory.circleStrokeWidth(2.5f),
                    ),
                )
                namedSource = named
                draftSource = drafts
                myLocationSource = mine
                styleLoaded = true
                mapError = false

                map.addOnMapClickListener { tapped ->
                    val hit = nearestCustomer(map, tapped, customersState)
                    selected = hit
                    hit != null
                }
            }
        }
    }

    // Tile-service watchdog: a style that never finishes (offline, service
    // down) surfaces an honest, recoverable error instead of a grey map.
    LaunchedEffect(retryKey, styleLoaded) {
        if (!styleLoaded) {
            delay(STYLE_LOAD_TIMEOUT_MS)
            if (!styleLoaded) mapError = true
        }
    }

    // Markers track Room exactly: every record gets a persistent pin.
    LaunchedEffect(styleLoaded, customers) {
        val named = namedSource ?: return@LaunchedEffect
        val drafts = draftSource ?: return@LaunchedEffect
        fun featureOf(c: CustomerLocationEntity): Feature =
            Feature.fromGeometry(Point.fromLngLat(c.longitude, c.latitude)).apply {
                addStringProperty("id", c.id)
            }
        named.setGeoJson(
            FeatureCollection.fromFeatures(
                customers.filter { !it.isDraft && it.name.isNotBlank() }.map(::featureOf),
            ),
        )
        drafts.setGeoJson(
            FeatureCollection.fromFeatures(
                customers.filter { it.isDraft || it.name.isBlank() }.map(::featureOf),
            ),
        )
        if (selected != null && customers.none { it.id == selected?.id }) {
            selected = null
        }
    }

    // Initial camera: restored position wins, then fit all markers,
    // then the Dhaka fallback. Runs once per style load.
    LaunchedEffect(styleLoaded, retryKey) {
        val map = mapLibreMap ?: return@LaunchedEffect
        if (!styleLoaded || cameraInitialized) return@LaunchedEffect
        cameraInitialized = true
        val saved = viewModel.savedMapCamera()
        when {
            saved != null -> map.moveCamera(
                org.maplibre.android.camera.CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(saved.first, saved.second))
                        .zoom(saved.third.toDouble())
                        .build(),
                ),
            )
            customersState.isEmpty() -> map.moveCamera(
                org.maplibre.android.camera.CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder().target(DEFAULT_TARGET).zoom(11.0).build(),
                ),
            )
            customersState.size == 1 -> {
                val only = customersState.first()
                map.moveCamera(
                    org.maplibre.android.camera.CameraUpdateFactory.newCameraPosition(
                        CameraPosition.Builder()
                            .target(LatLng(only.latitude, only.longitude))
                            .zoom(15.0)
                            .build(),
                    ),
                )
            }
            else -> {
                val bounds = LatLngBounds.Builder()
                customersState.forEach { bounds.include(LatLng(it.latitude, it.longitude)) }
                map.moveCamera(
                    org.maplibre.android.camera.CameraUpdateFactory.newLatLngBounds(
                        bounds.build(), 90,
                    ),
                )
            }
        }
        // Best-effort "you are here" dot (no permission request here).
        if (PermissionUtils.hasAnyLocation(context)) {
            scope.launch {
                val fix = viewModel.locationProvider.lastKnownFix()
                if (fix != null) showMyLocation(fix.latitude, fix.longitude)
            }
        }
    }

    if (mapError && !styleLoaded) {
        // Offline/service-down fallback: notice + retry + the full list.
        // Every saved location stays accessible and navigable.
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = 12.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp,
            ),
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.Place,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                strings.mapUnavailableTitle,
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            strings.mapUnavailableBody,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = { retryKey++ }) {
                            Icon(Icons.Filled.Refresh, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(strings.retry)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                AttributionNotice(
                    onClick = { Intents.openUrl(context, MapProviderConfig.ATTRIBUTION_URL) },
                )
                Spacer(Modifier.height(14.dp))
            }
            if (customers.isEmpty()) {
                item {
                    Text(
                        strings.mapEmptyHint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(customers, key = { it.id }) { customer ->
                CustomerCard(
                    customer = customer,
                    strings = strings,
                    locale = locale,
                    onClick = { selected = customer },
                    onNavigate = { Intents.navigate(context, customer) },
                    modifier = Modifier.padding(bottom = 10.dp),
                )
            }
        }
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(bottom = contentPadding.calculateBottomPadding()),
    ) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())

        if (!styleLoaded) {
            Card(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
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

        if (customers.isEmpty() && styleLoaded) {
            Card(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 16.dp, start = 16.dp, end = 16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            ) {
                Text(
                    strings.mapEmptyHint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }

        AttributionNotice(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 10.dp, bottom = if (selected != null) 196.dp else 10.dp),
            onClick = { Intents.openUrl(context, MapProviderConfig.ATTRIBUTION_URL) },
        )

        FloatingActionButton(
            onClick = {
                scope.launch {
                    if (!PermissionUtils.hasAnyLocation(context)) {
                        onMessage(MessageKey.ERROR_GENERIC)
                        return@launch
                    }
                    val fix = withContext(Dispatchers.IO) {
                        viewModel.locationProvider.lastKnownFix()
                            ?: viewModel.locationProvider.currentFix(timeoutMs = 8_000L)
                    } ?: viewModel.locationProvider.lastKnownFix()
                    if (fix != null) {
                        showMyLocation(fix.latitude, fix.longitude)
                        mapLibreMap?.animateCamera(
                            org.maplibre.android.camera.CameraUpdateFactory.newCameraPosition(
                                CameraPosition.Builder()
                                    .target(LatLng(fix.latitude, fix.longitude))
                                    .zoom(16.0)
                                    .build(),
                            ),
                            700,
                        )
                    } else {
                        onMessage(MessageKey.ERROR_GENERIC)
                    }
                }
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = if (selected != null) 196.dp else 16.dp),
        ) {
            Icon(Icons.Filled.Place, contentDescription = strings.locateMe)
        }

        selected?.let { customer ->
            CustomerMarkerCard(
                customer = customer,
                strings = strings,
                locale = locale,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                onClose = { selected = null },
                onNavigate = { Intents.navigate(context, customer) },
                onOpenInMaps = { Intents.openInMaps(context, customer) },
            )
        }
    }
}

/** Always-visible OSM attribution (Liberty style has no attribution field). */
@Composable
private fun AttributionNotice(
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Card(
        modifier = modifier.clickable { onClick() },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Text(
            text = MapProviderConfig.ATTRIBUTION_TEXT,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun CustomerMarkerCard(
    customer: CustomerLocationEntity,
    strings: AppStrings,
    locale: Locale,
    modifier: Modifier,
    onClose: () -> Unit,
    onNavigate: () -> Unit,
    onOpenInMaps: () -> Unit,
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (customer.name.isBlank()) strings.unnamedLocation else customer.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        Format.coordinatePair(customer.latitude, customer.longitude),
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val accuracy = Format.accuracy(customer.accuracyMeters)
                    if (accuracy.isNotEmpty()) {
                        Text(
                            "${strings.accuracyLabel}: $accuracy",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        Format.dateTime(customer.createdAt, locale),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (customer.address.isNotBlank()) {
                        Text(
                            customer.address,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (customer.notes.isNotBlank()) {
                        Text(
                            customer.notes,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Filled.Close, contentDescription = strings.cancel)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onNavigate, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Send, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(strings.navigate)
                }
                OutlinedButton(onClick = onOpenInMaps, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Place, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(strings.openInMaps)
                }
            }
        }
    }
}

/** Nearest saved marker within touch distance of a map tap, or null. */
private fun nearestCustomer(
    map: MapLibreMap,
    tapped: LatLng,
    customers: List<CustomerLocationEntity>,
): CustomerLocationEntity? {
    val projection = map.projection
    val tappedPoint = projection.toScreenLocation(tapped)
    var best: CustomerLocationEntity? = null
    var bestDistance = Double.MAX_VALUE
    for (customer in customers) {
        val point = projection.toScreenLocation(LatLng(customer.latitude, customer.longitude))
        val distance = hypot(
            (point.x - tappedPoint.x).toDouble(),
            (point.y - tappedPoint.y).toDouble(),
        )
        if (distance < bestDistance) {
            bestDistance = distance
            best = customer
        }
    }
    // ~56 dp worth of pixels: generous for fingers, tight enough to
    // avoid surprising selections between neighbouring pins.
    return if (bestDistance <= 160.0) best else null
}

/** Flat teardrop location pin with a white centre dot, drawn at 2x. */
private fun createPinBitmap(color: Int): Bitmap {
    val width = 144
    val height = 208
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    val path = android.graphics.Path().apply {
        // Pin head: circle centred at (72, 72) r=62; point at bottom (72, 200).
        moveTo(72f, 202f)
        cubicTo(48f, 158f, 10f, 122f, 10f, 72f)
        cubicTo(10f, 38f, 38f, 10f, 72f, 10f)
        cubicTo(106f, 10f, 134f, 38f, 134f, 72f)
        cubicTo(134f, 122f, 96f, 158f, 72f, 202f)
        close()
    }
    canvas.drawPath(path, paint)
    val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = AndroidColor.WHITE
    }
    canvas.drawCircle(72f, 72f, 26f, dot)
    return bitmap
}
