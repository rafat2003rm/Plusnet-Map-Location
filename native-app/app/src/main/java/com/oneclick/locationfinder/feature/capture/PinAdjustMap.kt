package com.oneclick.locationfinder.feature.capture

import android.os.Bundle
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
import com.oneclick.locationfinder.core.map.MapProviderConfig
import com.oneclick.locationfinder.core.preferences.MapLayerMode
import com.oneclick.locationfinder.ui.strings.AppStrings
import kotlinx.coroutines.delay
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

private const val PIN_STYLE_TIMEOUT_MS = 15_000L
private const val PIN_ZOOM = 17.0

/**
 * Satellite Pin-Adjust picker (v3.2.5): full-screen MapLibre map centered on
 * the captured GNSS coordinate with a fixed center crosshair. The technician
 * pans/zooms until the crosshair sits on the exact roof/gate, then confirms —
 * the draft's coordinates move to the camera center (see
 * `CustomerRepository.adjustDraftPin`, draft-only; finalized records are
 * immutable). Defaults to the user's preferred layer with a quick Street /
 * Satellite toggle. Offline: after the load watchdog the picker shows a
 * clear notice and confirm stays disabled, leaving the GNSS coordinate
 * untouched. MapView lifecycle is strictly scope-bound like the Map tab.
 */
@Composable
fun PinAdjustMap(
    strings: AppStrings,
    initialLatitude: Double,
    initialLongitude: Double,
    preferredLayer: MapLayerMode,
    darkMode: Boolean,
    onCancel: () -> Unit,
    onConfirm: (latitude: Double, longitude: Double) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var layerMode by remember(preferredLayer) { mutableStateOf(preferredLayer) }
    var mapRef by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleLoaded by remember { mutableStateOf(false) }
    var loadFailed by remember { mutableStateOf(false) }
    val mapState by rememberUpdatedState(mapRef)

    val mapView = remember(context) {
        MapLibre.getInstance(context.applicationContext)
        MapView(context)
    }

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
            mapView.onLowMemory()
            mapView.onDestroy()
        }
    }

    LaunchedEffect(mapView, layerMode, darkMode) {
        styleLoaded = false
        loadFailed = false
        mapView.getMapAsync { map ->
            mapRef = map
            map.uiSettings.apply {
                isCompassEnabled = false
                isRotateGesturesEnabled = true
                isAttributionEnabled = true
                isLogoEnabled = false
            }
            val builder = when (layerMode) {
                MapLayerMode.SATELLITE -> Style.Builder().fromJson(MapProviderConfig.satelliteStyleJson())
                MapLayerMode.STREET -> Style.Builder().fromUri(
                    if (darkMode) MapProviderConfig.DARK_STYLE_URL else MapProviderConfig.STREET_STYLE_URL,
                )
            }
            map.setStyle(builder) { style ->
                styleLoaded = true
                // Only the first style load frames the captured coordinate;
                // layer toggles keep the technician's current framing.
                val currentTarget: LatLng? = map.cameraPosition.target
                if (currentTarget == null ||
                    (currentTarget.latitude == 0.0 && currentTarget.longitude == 0.0)
                ) {
                    map.moveCamera(
                        CameraUpdateFactory.newCameraPosition(
                            CameraPosition.Builder()
                                .target(LatLng(initialLatitude, initialLongitude))
                                .zoom(PIN_ZOOM)
                                .build(),
                        ),
                    )
                }
            }
        }
    }

    LaunchedEffect(layerMode, styleLoaded) {
        if (!styleLoaded) {
            delay(PIN_STYLE_TIMEOUT_MS)
            if (!styleLoaded) loadFailed = true
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())

        // Center crosshair (pure Canvas, allocation-free draw).
        val crosshairColor = MaterialTheme.colorScheme.primary
        val crosshairOnPrimary = MaterialTheme.colorScheme.onPrimary
        Canvas(
            modifier = Modifier
                .align(Alignment.Center)
                .size(56.dp),
        ) {
            val c = Offset(size.width / 2f, size.height / 2f)
            drawCircle(color = crosshairColor, radius = size.minDimension / 2f, center = c)
            drawCircle(color = crosshairOnPrimary, radius = 5.dp.toPx(), center = c)
            val arm = size.minDimension / 2f
            val gap = 9.dp.toPx()
            drawLine(crosshairColor, Offset(c.x - arm, c.y), Offset(c.x - gap, c.y), strokeWidth = 2.5.dp.toPx())
            drawLine(crosshairColor, Offset(c.x + gap, c.y), Offset(c.x + arm, c.y), strokeWidth = 2.5.dp.toPx())
            drawLine(crosshairColor, Offset(c.x, c.y - arm), Offset(c.x, c.y - gap), strokeWidth = 2.5.dp.toPx())
            drawLine(crosshairColor, Offset(c.x, c.y + gap), Offset(c.x, c.y + arm), strokeWidth = 2.5.dp.toPx())
        }

        // Top: title + layer quick-toggle.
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
                    Row {
                        FilterChip(
                            selected = layerMode == MapLayerMode.STREET,
                            onClick = { layerMode = MapLayerMode.STREET },
                            label = { Text(strings.layerStreet, maxLines = 1) },
                        )
                        Spacer(Modifier.width(8.dp))
                        FilterChip(
                            selected = layerMode == MapLayerMode.SATELLITE,
                            onClick = { layerMode = MapLayerMode.SATELLITE },
                            label = { Text(strings.layerSatellite, maxLines = 1) },
                        )
                    }
                }
            }
        }

        if (!styleLoaded && !loadFailed) {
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

        // Bottom: offline notice (if any) + Cancel / Confirm.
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
            Row(modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(strings.cancel, maxLines = 1, softWrap = false)
                }
                Spacer(Modifier.width(10.dp))
                Button(
                    onClick = {
                        val target = mapState?.cameraPosition?.target ?: return@Button
                        onConfirm(target.latitude, target.longitude)
                    },
                    enabled = styleLoaded && !loadFailed,
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp),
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
