package com.oneclick.locationfinder.feature.capture

import android.content.ComponentCallbacks2
import android.os.Bundle
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.maps.model.CameraPosition as GoogleCameraPosition
import com.google.android.gms.maps.model.LatLng as GoogleLatLng
import com.google.maps.android.compose.CameraPositionState
import com.google.maps.android.compose.ComposeMapColorScheme
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapType
import com.google.maps.android.compose.MapUiSettings
import com.oneclick.locationfinder.BuildConfig
import com.oneclick.locationfinder.core.map.MapEngineType
import com.oneclick.locationfinder.core.map.MapNetwork
import com.oneclick.locationfinder.core.map.MapProviderConfig
import com.oneclick.locationfinder.core.preferences.MapLayerMode
import com.oneclick.locationfinder.feature.map.AttributionNotice
import com.oneclick.locationfinder.feature.map.MapCoordinate
import com.oneclick.locationfinder.ui.components.Intents
import com.oneclick.locationfinder.ui.strings.AppStrings
import com.oneclick.locationfinder.ui.strings.MessageKey
import kotlinx.coroutines.delay
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

private const val PIN_STYLE_TIMEOUT_MS = 15_000L
private const val PIN_ZOOM = 17f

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
    val engineType = remember {
        MapProviderConfig.engineForApiKey(BuildConfig.GOOGLE_MAPS_API_KEY)
    }
    var layerMode by remember(preferredLayer) { mutableStateOf(preferredLayer) }
    var ready by remember { mutableStateOf(false) }
    var loadFailed by remember { mutableStateOf(false) }
    var mapLibreCoordinate by remember {
        mutableStateOf(MapCoordinate(initialLatitude, initialLongitude))
    }
    val googleCameraState = remember {
        CameraPositionState(
            GoogleCameraPosition.fromLatLngZoom(
                GoogleLatLng(initialLatitude, initialLongitude),
                PIN_ZOOM,
            ),
        )
    }
    val currentCoordinate = if (engineType == MapEngineType.GOOGLE) {
        val target = googleCameraState.position.target
        MapCoordinate(target.latitude, target.longitude)
    } else {
        mapLibreCoordinate
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (!loadFailed) {
            if (engineType == MapEngineType.GOOGLE) {
                GooglePinAdjustCanvas(
                    cameraState = googleCameraState,
                    layerMode = layerMode,
                    onReady = { ready = true },
                    onError = { loadFailed = true },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                MapLibrePinAdjustCanvas(
                    initialLatitude = initialLatitude,
                    initialLongitude = initialLongitude,
                    layerMode = layerMode,
                    onCoordinateChanged = { mapLibreCoordinate = it },
                    onReady = { ready = true },
                    onError = { loadFailed = true },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        val crosshairColor = MaterialTheme.colorScheme.primary
        val crosshairOnPrimary = MaterialTheme.colorScheme.onPrimary
        if (!loadFailed) {
            Canvas(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(56.dp),
            ) {
            val center = Offset(size.width / 2f, size.height / 2f)
            drawCircle(color = crosshairColor, radius = size.minDimension / 2f, center = center)
            drawCircle(color = crosshairOnPrimary, radius = 5.dp.toPx(), center = center)
            val arm = size.minDimension / 2f
            val gap = 9.dp.toPx()
            drawLine(
                crosshairColor,
                Offset(center.x - arm, center.y),
                Offset(center.x - gap, center.y),
                strokeWidth = 2.5.dp.toPx(),
            )
            drawLine(
                crosshairColor,
                Offset(center.x + gap, center.y),
                Offset(center.x + arm, center.y),
                strokeWidth = 2.5.dp.toPx(),
            )
            drawLine(
                crosshairColor,
                Offset(center.x, center.y - arm),
                Offset(center.x, center.y - gap),
                strokeWidth = 2.5.dp.toPx(),
            )
            drawLine(
                crosshairColor,
                Offset(center.x, center.y + gap),
                Offset(center.x, center.y + arm),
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
            if (engineType == MapEngineType.MAPLIBRE) {
                Spacer(Modifier.height(8.dp))
                AttributionNotice(
                    text = MapProviderConfig.ATTRIBUTION_TEXT,
                    onClick = {
                        Intents.openUrl(context, MapProviderConfig.ATTRIBUTION_URL, onError)
                    },
                    modifier = Modifier.align(Alignment.Start),
                )
            }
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
                        onError,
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
                        onConfirm(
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
private fun GooglePinAdjustCanvas(
    cameraState: CameraPositionState,
    layerMode: MapLayerMode,
    onReady: () -> Unit,
    onError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val googlePlayServicesAvailable = remember(context) {
        isGooglePlayServicesAvailable(context)
    }
    var loaded by remember { mutableStateOf(false) }

    if (!googlePlayServicesAvailable) {
        LaunchedEffect(Unit) { onError() }
        return
    }

    LaunchedEffect(Unit) {
        if (loaded) return@LaunchedEffect
        delay(PIN_STYLE_TIMEOUT_MS)
        if (!loaded) onError()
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
            loaded = true
            onReady()
        },
    )
}

@Suppress("DEPRECATION")
@Composable
private fun MapLibrePinAdjustCanvas(
    initialLatitude: Double,
    initialLongitude: Double,
    layerMode: MapLayerMode,
    onCoordinateChanged: (MapCoordinate) -> Unit,
    onReady: () -> Unit,
    onError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val onCoordinateChangedState by rememberUpdatedState(onCoordinateChanged)
    var mapRef by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleLoaded by remember { mutableStateOf(false) }
    var cameraInitialized by remember { mutableStateOf(false) }
    var disposed by remember { mutableStateOf(false) }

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
                Lifecycle.Event.ON_PAUSE -> if (resumed) {
                    resumed = false
                    mapView.onPause()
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
        if (map == null) {
            onDispose {}
        } else {
            val listener = MapLibreMap.OnCameraIdleListener {
                map.cameraPosition.target?.let { target ->
                    onCoordinateChangedState(MapCoordinate(target.latitude, target.longitude))
                }
            }
            map.addOnCameraIdleListener(listener)
            onDispose { map.removeOnCameraIdleListener(listener) }
        }
    }

    LaunchedEffect(mapView) {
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

    LaunchedEffect(mapRef, layerMode) {
        if (disposed) return@LaunchedEffect
        val map = mapRef ?: return@LaunchedEffect
        styleLoaded = false
        val builder = when (layerMode) {
            MapLayerMode.STREET -> Style.Builder().fromJson(MapProviderConfig.streetStyleJson())
            MapLayerMode.SATELLITE -> Style.Builder().fromJson(MapProviderConfig.satelliteStyleJson())
            MapLayerMode.RASTER_STREET -> Style.Builder().fromJson(MapProviderConfig.rasterStreetStyleJson())
            MapLayerMode.DARK -> Style.Builder().fromJson(MapProviderConfig.darkStyleJson())
        }
        map.setStyle(builder) {
            if (!disposed) {
                MapNetwork.resetNetworkMonitor()
                styleLoaded = true
                onReady()
            }
        }
    }

    LaunchedEffect(mapRef, layerMode, styleLoaded) {
        if (disposed || mapRef == null || styleLoaded) return@LaunchedEffect
        delay(PIN_STYLE_TIMEOUT_MS)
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

    LaunchedEffect(mapRef, styleLoaded) {
        if (disposed) return@LaunchedEffect
        val map = mapRef ?: return@LaunchedEffect
        if (!styleLoaded || cameraInitialized) return@LaunchedEffect
        cameraInitialized = true
        map.moveCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder()
                    .target(LatLng(initialLatitude, initialLongitude))
                    .zoom(PIN_ZOOM.toDouble())
                    .build(),
            ),
        )
        onCoordinateChangedState(MapCoordinate(initialLatitude, initialLongitude))
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}

private fun isGooglePlayServicesAvailable(context: android.content.Context): Boolean = runCatching {
    GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
}.getOrDefault(false)
