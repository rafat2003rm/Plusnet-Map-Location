package com.oneclick.locationfinder.feature.map

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.RectF
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.maps.CameraUpdateFactory as GoogleCameraUpdateFactory
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition as GoogleCameraPosition
import com.google.android.gms.maps.model.LatLng as GoogleLatLng
import com.google.android.gms.maps.model.LatLngBounds as GoogleLatLngBounds
import com.google.android.gms.maps.Projection
import com.google.maps.android.compose.CameraPositionState
import com.google.maps.android.compose.ComposeMapColorScheme
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapType
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import com.oneclick.locationfinder.core.map.MapNetwork
import com.oneclick.locationfinder.core.map.MapProviderConfig
import com.oneclick.locationfinder.core.preferences.MapLayerMode
import kotlinx.coroutines.delay
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import kotlin.math.hypot

internal data class MapCoordinate(
    val latitude: Double,
    val longitude: Double,
)

internal sealed interface MapCameraTarget {
    data class Position(
        val coordinate: MapCoordinate,
        val zoom: Float,
    ) : MapCameraTarget

    data class Bounds(
        val coordinates: List<MapCoordinate>,
    ) : MapCameraTarget
}

internal data class MapCameraCommand(
    val target: MapCameraTarget,
    val animate: Boolean = true,
)

internal val DefaultMapCoordinate = MapCoordinate(23.8103, 90.4125)

private const val MAP_LOAD_TIMEOUT_MS = 15_000L
private const val MAP_CAMERA_DURATION_MS = 700

@Suppress("DEPRECATION")
@Composable
internal fun MapLibreMapCanvas(
    customers: List<CustomerLocationEntity>,
    selected: CustomerLocationEntity?,
    layerMode: MapLayerMode,
    cameraCommand: MapCameraCommand?,
    myLocation: MapCoordinate?,
    retryKey: Int,
    onCustomerSelected: (CustomerLocationEntity?) -> Unit,
    onReady: () -> Unit,
    onError: () -> Unit,
    onSaveCamera: (latitude: Double, longitude: Double, zoom: Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current.density
    val customersState by rememberUpdatedState(customers)
    val onSaveCameraState by rememberUpdatedState(onSaveCamera)

    var mapRef by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleLoaded by remember { mutableStateOf(false) }
    var styleGeneration by remember { mutableIntStateOf(0) }
    var disposed by remember { mutableStateOf(false) }
    var namedSource by remember { mutableStateOf<GeoJsonSource?>(null) }
    var draftSource by remember { mutableStateOf<GeoJsonSource?>(null) }
    var selectedSource by remember { mutableStateOf<GeoJsonSource?>(null) }
    var myLocationSource by remember { mutableStateOf<GeoJsonSource?>(null) }
    var appliedCameraCommand by remember { mutableStateOf<MapCameraCommand?>(null) }
    val mapState by rememberUpdatedState(mapRef)

    val mapOptions = remember(context) {
        MapLibreMapOptions().textureMode(true)
    }
    val mapView = remember(context, mapOptions) {
        MapNetwork.initialize(context)
        MapView(context, mapOptions)
    }

    DisposableEffect(lifecycleOwner, mapView) {
        mapView.onCreate(Bundle())
        var started = false
        var resumed = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> if (!started) {
                    started = true
                    mapView.onStart()
                }
                Lifecycle.Event.ON_RESUME -> if (!resumed) {
                    resumed = true
                    mapView.onResume()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    if (resumed) {
                        resumed = false
                        mapView.onPause()
                    }
                    mapState?.cameraPosition?.target?.let { target ->
                        onSaveCameraState(
                            target.latitude,
                            target.longitude,
                            mapState?.cameraPosition?.zoom?.toFloat() ?: 0f,
                        )
                    }
                }
                Lifecycle.Event.ON_STOP -> if (started) {
                    started = false
                    mapView.onStop()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            disposed = true
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapState?.cameraPosition?.target?.let { target ->
                onSaveCameraState(
                    target.latitude,
                    target.longitude,
                    mapState?.cameraPosition?.zoom?.toFloat() ?: 0f,
                )
            }
            if (resumed) {
                resumed = false
                mapView.onPause()
            }
            if (started) {
                started = false
                mapView.onStop()
            }
            mapView.onDestroy()
        }
    }

    DisposableEffect(context, mapView) {
        val callbacks = object : ComponentCallbacks2 {
            override fun onConfigurationChanged(newConfig: android.content.res.Configuration) = Unit

            override fun onLowMemory() {
                mapView.onLowMemory()
            }

            override fun onTrimMemory(level: Int) {
                if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
                    mapView.onLowMemory()
                }
            }
        }
        val appContext = context.applicationContext
        appContext.registerComponentCallbacks(callbacks)
        onDispose { appContext.unregisterComponentCallbacks(callbacks) }
    }

    DisposableEffect(mapRef) {
        val map = mapRef
        if (map == null || disposed) {
            onDispose {}
        } else {
            val listener = MapLibreMap.OnMapClickListener { tapped ->
                if (disposed) return@OnMapClickListener false
                val screenPoint = map.projection.toScreenLocation(tapped)
                val hitBox = RectF(
                    screenPoint.x - 24f,
                    screenPoint.y - 24f,
                    screenPoint.x + 24f,
                    screenPoint.y + 24f,
                )
                val clusterFeatures = runCatching {
                    map.queryRenderedFeatures(hitBox, LAYER_CLUSTERS)
                }.getOrDefault(emptyList())
                val cluster = clusterFeatures.firstOrNull { it.hasProperty("point_count") }
                if (cluster != null) {
                    val zoom = map.cameraPosition.zoom + 2.0
                    map.animateCamera(
                        CameraUpdateFactory.newCameraPosition(
                            CameraPosition.Builder()
                                .target(tapped)
                                .zoom(zoom.coerceAtLeast(map.cameraPosition.zoom + 0.5))
                                .build(),
                        ),
                        MAP_CAMERA_DURATION_MS.toInt(),
                    )
                    true
                } else {
                    val hit = nearestCustomer(map, tapped, customersState, density)
                    onCustomerSelected(hit)
                    hit != null
                }
            }
            map.addOnMapClickListener(listener)
            onDispose { map.removeOnMapClickListener(listener) }
        }
    }

    LaunchedEffect(mapView, retryKey) {
        mapView.getMapAsync { map ->
            if (disposed) return@getMapAsync
            mapRef = map
            map.uiSettings.apply {
                isCompassEnabled = false
                isRotateGesturesEnabled = true
                isAttributionEnabled = false
                isLogoEnabled = false
            }
        }
    }

    LaunchedEffect(mapRef, layerMode, retryKey) {
        if (disposed) return@LaunchedEffect
        val map = mapRef ?: return@LaunchedEffect
        styleLoaded = false
        val generation = styleGeneration + 1
        styleGeneration = generation
        namedSource = null
        draftSource = null
        selectedSource = null
        myLocationSource = null
        val builder = when (layerMode) {
            MapLayerMode.STREET -> Style.Builder().fromJson(MapProviderConfig.streetStyleJson())
            MapLayerMode.SATELLITE -> Style.Builder().fromJson(MapProviderConfig.satelliteStyleJson())
            MapLayerMode.RASTER_STREET -> Style.Builder().fromJson(MapProviderConfig.rasterStreetStyleJson())
            MapLayerMode.DARK -> Style.Builder().fromJson(MapProviderConfig.darkStyleJson())
        }
        map.setStyle(builder) { style ->
            if (!disposed && generation == styleGeneration) {
                MapNetwork.resetNetworkMonitor()
                val sources = installMapStyleLayers(style)
                namedSource = sources.named
                draftSource = sources.drafts
                selectedSource = sources.selected
                myLocationSource = sources.myLocation
                styleLoaded = true
                onReady()
            }
        }
    }

    LaunchedEffect(mapRef, layerMode, retryKey, styleLoaded) {
        if (disposed || mapRef == null || styleLoaded) return@LaunchedEffect
        delay(MAP_LOAD_TIMEOUT_MS)
        if (!styleLoaded) onError()
    }

    LaunchedEffect(mapRef, styleLoaded) {
        if (!styleLoaded) return@LaunchedEffect
        while (!disposed) {
            delay(2_000L)
            if (MapNetwork.hasPersistentTileFailure()) {
                onError()
                break
            }
        }
    }

    LaunchedEffect(styleLoaded, customers) {
        if (!styleLoaded) return@LaunchedEffect
        val named = namedSource ?: return@LaunchedEffect
        val drafts = draftSource ?: return@LaunchedEffect
        named.setGeoJson(
            FeatureCollection.fromFeatures(
                customers.filter { !it.isPending }.map(::customerFeature),
            ),
        )
        drafts.setGeoJson(
            FeatureCollection.fromFeatures(
                customers.filter { it.isPending }.map(::customerFeature),
            ),
        )
    }

    LaunchedEffect(styleLoaded, selected) {
        val source = selectedSource ?: return@LaunchedEffect
        val current = selected
        source.setGeoJson(
            if (current == null) {
                FeatureCollection.fromFeatures(emptyList())
            } else {
                FeatureCollection.fromFeatures(listOf(customerFeature(current)))
            },
        )
    }

    LaunchedEffect(styleLoaded, myLocation) {
        val source = myLocationSource ?: return@LaunchedEffect
        val location = myLocation
        source.setGeoJson(
            if (location == null) {
                FeatureCollection.fromFeatures(emptyList())
            } else {
                FeatureCollection.fromFeatures(
                    listOf(
                        Feature.fromGeometry(
                            Point.fromLngLat(location.longitude, location.latitude),
                        ),
                    ),
                )
            },
        )
    }

    LaunchedEffect(cameraCommand, mapRef, styleLoaded) {
        if (disposed) return@LaunchedEffect
        val command = cameraCommand ?: return@LaunchedEffect
        if (command == appliedCameraCommand) return@LaunchedEffect
        val map = mapRef ?: return@LaunchedEffect
        if (!styleLoaded) return@LaunchedEffect
        when (val target = command.target) {
            is MapCameraTarget.Position -> {
                val update = CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(target.coordinate.latitude, target.coordinate.longitude))
                        .zoom(target.zoom.toDouble())
                        .build(),
                )
                if (command.animate && !reducedMotionEnabled(context)) {
                    map.animateCamera(update, MAP_CAMERA_DURATION_MS.toInt())
                } else {
                    map.moveCamera(update)
                }
            }
            is MapCameraTarget.Bounds -> {
                if (target.coordinates.isEmpty()) return@LaunchedEffect
                val bounds = LatLngBounds.Builder().apply {
                    target.coordinates.forEach { coordinate ->
                        include(LatLng(coordinate.latitude, coordinate.longitude))
                    }
                }.build()
                val update = CameraUpdateFactory.newLatLngBounds(bounds, 90)
                if (command.animate && !reducedMotionEnabled(context)) {
                    map.animateCamera(update, MAP_CAMERA_DURATION_MS.toInt())
                } else {
                    map.moveCamera(update)
                }
            }
        }
        appliedCameraCommand = command
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}

@Composable
internal fun GoogleMapCanvas(
    customers: List<CustomerLocationEntity>,
    selected: CustomerLocationEntity?,
    layerMode: MapLayerMode,
    cameraCommand: MapCameraCommand?,
    myLocation: MapCoordinate?,
    retryKey: Int,
    onCustomerSelected: (CustomerLocationEntity?) -> Unit,
    onReady: () -> Unit,
    onError: () -> Unit,
    onSaveCamera: (latitude: Double, longitude: Double, zoom: Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current.density
    val onSaveCameraState by rememberUpdatedState(onSaveCamera)
    val cameraState = remember {
        CameraPositionState(
            GoogleCameraPosition.fromLatLngZoom(
                GoogleLatLng(DefaultMapCoordinate.latitude, DefaultMapCoordinate.longitude),
                11f,
            ),
        )
    }
    var ready by remember { mutableStateOf(false) }
    val googlePlayServicesAvailable = remember(context) {
        isGooglePlayServicesAvailable(context)
    }

    if (!googlePlayServicesAvailable) {
        LaunchedEffect(retryKey) { onError() }
        return
    }

    DisposableEffect(lifecycleOwner, cameraState) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                val target = cameraState.position.target
                onSaveCameraState(
                    target.latitude,
                    target.longitude,
                    cameraState.position.zoom,
                )
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            val target = cameraState.position.target
            onSaveCameraState(
                target.latitude,
                target.longitude,
                cameraState.position.zoom,
            )
        }
    }

    LaunchedEffect(cameraCommand) {
        val command = cameraCommand ?: return@LaunchedEffect
        val update = when (val target = command.target) {
            is MapCameraTarget.Position -> GoogleCameraUpdateFactory.newLatLngZoom(
                GoogleLatLng(target.coordinate.latitude, target.coordinate.longitude),
                target.zoom,
            )
            is MapCameraTarget.Bounds -> {
                if (target.coordinates.isEmpty()) return@LaunchedEffect
                val bounds = GoogleLatLngBounds.builder().apply {
                    target.coordinates.forEach { coordinate ->
                        include(GoogleLatLng(coordinate.latitude, coordinate.longitude))
                    }
                }.build()
                GoogleCameraUpdateFactory.newLatLngBounds(bounds, 120)
            }
        }
        if (command.animate && !reducedMotionEnabled(context)) {
            cameraState.animate(update, MAP_CAMERA_DURATION_MS.toInt())
        } else {
            cameraState.move(update)
        }
    }

    LaunchedEffect(retryKey) {
        if (ready) return@LaunchedEffect
        delay(MAP_LOAD_TIMEOUT_MS)
        if (!ready) onError()
    }

    val mapType = when (layerMode) {
        MapLayerMode.STREET, MapLayerMode.DARK, MapLayerMode.RASTER_STREET -> MapType.NORMAL
        MapLayerMode.SATELLITE -> MapType.HYBRID
    }
    val mapProperties = remember(layerMode) {
        MapProperties(
            isBuildingEnabled = true,
            mapType = mapType,
        )
    }
    val mapUiSettings = remember {
        MapUiSettings(
            compassEnabled = false,
            mapToolbarEnabled = false,
            myLocationButtonEnabled = false,
            zoomControlsEnabled = false,
        )
    }

    GoogleMap(
        modifier = modifier,
        cameraPositionState = cameraState,
        properties = mapProperties,
        uiSettings = mapUiSettings,
        mapColorScheme = if (layerMode == MapLayerMode.DARK) {
            ComposeMapColorScheme.DARK
        } else {
            null
        },
        onMapLoaded = {
            ready = true
            onReady()
        },
        onMapClick = { tapped ->
            val hit = nearestGoogleCustomer(
                projection = cameraState.projection,
                tapped = tapped,
                customers = customers,
                density = density,
            )
            onCustomerSelected(hit)
        },
    ) {
        customers.forEach { customer ->
            key(customer.id) {
                GoogleCustomerMarker(
                    customer = customer,
                    selected = selected?.id == customer.id,
                    onClick = { onCustomerSelected(customer) },
                )
            }
        }
        myLocation?.let { location ->
            GoogleLocationMarker(location)
        }
    }
}

@Composable
private fun GoogleCustomerMarker(
    customer: CustomerLocationEntity,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val markerState = remember(customer.id) {
        MarkerState(GoogleLatLng(customer.latitude, customer.longitude))
    }
    LaunchedEffect(customer.latitude, customer.longitude) {
        markerState.position = GoogleLatLng(customer.latitude, customer.longitude)
    }
    val icon = remember(customer.isDraft, selected) {
        val hue = when {
            selected -> BitmapDescriptorFactory.HUE_AZURE
            customer.isDraft -> BitmapDescriptorFactory.HUE_ORANGE
            else -> BitmapDescriptorFactory.HUE_GREEN
        }
        BitmapDescriptorFactory.defaultMarker(hue)
    }
    Marker(
        state = markerState,
        icon = icon,
        title = customer.primaryLabel.ifBlank { null },
        snippet = customer.address.ifBlank { null },
        contentDescription = customer.primaryLabel.ifBlank { null },
        zIndex = if (selected) 2f else 1f,
        onClick = {
            onClick()
            true
        },
    )
}

@Composable
private fun GoogleLocationMarker(location: MapCoordinate) {
    val markerState = remember(location.latitude, location.longitude) {
        MarkerState(GoogleLatLng(location.latitude, location.longitude))
    }
    val icon = remember {
        BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE)
    }
    Marker(
        state = markerState,
        icon = icon,
        title = null,
        snippet = null,
        contentDescription = null,
        zIndex = 3f,
    )
}

private fun nearestGoogleCustomer(
    projection: Projection?,
    tapped: GoogleLatLng,
    customers: List<CustomerLocationEntity>,
    density: Float,
): CustomerLocationEntity? {
    if (projection == null) return null
    val tappedPoint = projection.toScreenLocation(tapped)
    var best: CustomerLocationEntity? = null
    var bestDistance = Double.MAX_VALUE
    customers.forEach { customer ->
        val point = projection.toScreenLocation(
            GoogleLatLng(customer.latitude, customer.longitude),
        )
        val distance = hypot(
            (point.x - tappedPoint.x).toDouble(),
            (point.y - tappedPoint.y).toDouble(),
        )
        if (distance < bestDistance) {
            bestDistance = distance
            best = customer
        }
    }
    val thresholdPx = 56.0 * density.coerceAtLeast(1f)
    return if (bestDistance <= thresholdPx) best else null
}

private fun isGooglePlayServicesAvailable(context: Context): Boolean = runCatching {
    GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
}.getOrDefault(false)

private fun reducedMotionEnabled(context: Context): Boolean = try {
    android.provider.Settings.Global.getFloat(
        context.contentResolver,
        android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    ) == 0f
} catch (_: Exception) {
    false
}
