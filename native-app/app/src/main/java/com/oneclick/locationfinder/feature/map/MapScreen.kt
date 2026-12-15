package com.oneclick.locationfinder.feature.map

import android.graphics.RectF
import android.os.Bundle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.oneclick.locationfinder.app.MainViewModel
import com.oneclick.locationfinder.core.common.Validation
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import com.oneclick.locationfinder.core.map.MapProviderConfig
import com.oneclick.locationfinder.core.permissions.PermissionUtils
import com.oneclick.locationfinder.core.preferences.MapLayerMode
import com.oneclick.locationfinder.ui.components.AppCard
import com.oneclick.locationfinder.ui.components.CustomerCard
import com.oneclick.locationfinder.ui.components.Intents
import com.oneclick.locationfinder.ui.strings.AppStrings
import com.oneclick.locationfinder.ui.strings.MessageKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import java.util.Locale

private const val STYLE_LOAD_TIMEOUT_MS = 15_000L
private const val ITEM_TYPE_CUSTOMER = "customer_card"
private const val ITEM_TYPE_NOTICE = "notice"

// Fallback view (Dhaka) when there is nothing saved and no camera history.
private val DEFAULT_TARGET = LatLng(23.8103, 90.4125)

/**
 * Full-screen native map (MapLibre Native, keyless tiles — no Google
 * dependency). v3.2.4 basemaps: CARTO Voyager **Street**, CARTO Dark Matter
 * in Dark theme, and **Satellite Hybrid** (Esri imagery + CARTO labels),
 * switchable from the floating Layers button and persisted in preferences.
 *
 * Markers come straight from Room flows, so they reappear after restarts
 * and only disappear when a record is explicitly deleted; named pins use
 * native GeoJSON clustering so hundreds of markers stay smooth on low-end
 * phones. If the tile service is unreachable the screen degrades to a clear
 * notice, a retry button and the marker list — saved locations and GPS
 * capture are never affected. MapView lifecycle is strictly scoped to this
 * destination with clean start/resume/pause/stop/low-memory/destroy handling.
 */
@Composable
fun MapScreen(
    strings: AppStrings,
    locale: Locale,
    viewModel: MainViewModel,
    customers: List<CustomerLocationEntity>,
    contentPadding: PaddingValues,
    onMessage: (MessageKey) -> Unit,
    darkMode: Boolean,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val customersState by rememberUpdatedState(customers)
    val hasPermission by viewModel.hasLocationPermission.collectAsStateWithLifecycle()
    val locationOn by viewModel.isLocationEnabled.collectAsStateWithLifecycle()
    val layerMode by viewModel.mapLayerMode.collectAsStateWithLifecycle()

    var mapLibreMap by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleLoaded by remember { mutableStateOf(false) }
    var mapError by remember { mutableStateOf(false) }
    var retryKey by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<CustomerLocationEntity?>(null) }
    var cameraInitialized by remember { mutableStateOf(false) }
    var namedSource by remember { mutableStateOf<GeoJsonSource?>(null) }
    var draftSource by remember { mutableStateOf<GeoJsonSource?>(null) }
    var selectedSource by remember { mutableStateOf<GeoJsonSource?>(null) }
    var myLocationSource by remember { mutableStateOf<GeoJsonSource?>(null) }
    val mapState by rememberUpdatedState(mapLibreMap)
    val namedSourceState by rememberUpdatedState(namedSource)
    val density = LocalDensity.current.density

    // Effective basemap: Satellite always wins; Street follows the resolved
    // app theme (Dark Matter while Dark Mode is active).
    val styleKey = when (layerMode) {
        MapLayerMode.SATELLITE -> "satellite"
        MapLayerMode.STREET -> if (darkMode) "dark" else "street"
    }
    val attributionText = if (layerMode == MapLayerMode.SATELLITE) {
        MapProviderConfig.SATELLITE_ATTRIBUTION_TEXT
    } else {
        MapProviderConfig.STREET_ATTRIBUTION_TEXT
    }

    // Offline map search: filters the Room-backed customer list already held
    // by this screen — no network, no remote geocoding for customer searches.
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var suggestionsVisible by rememberSaveable { mutableStateOf(false) }
    val searchMatches = remember(searchQuery, customers) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            emptyList()
        } else {
            customers.filter { customer ->
                Validation.matchesCustomerQuery(
                    name = customer.name,
                    address = customer.address,
                    notes = customer.notes,
                    category = customer.category,
                    query = q,
                    phone = customer.phone,
                )
            }.take(8)
        }
    }

    fun selectCustomer(customer: CustomerLocationEntity) {
        selected = customer
        suggestionsVisible = false
        val map = mapLibreMap ?: return
        val reducedMotion = try {
            android.provider.Settings.Global.getFloat(
                context.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        } catch (e: Exception) {
            false
        }
        val update = CameraUpdateFactory.newCameraPosition(
            CameraPosition.Builder()
                .target(LatLng(customer.latitude, customer.longitude))
                .zoom(15.5)
                .build(),
        )
        if (reducedMotion) {
            map.moveCamera(update)
        } else {
            map.animateCamera(update, 700)
        }
    }

    val mapView = remember(context) {
        // MapLibre must be initialised before the first MapView exists.
        MapLibre.getInstance(context.applicationContext)
        MapView(context)
    }

    // Full MapView lifecycle forwarding (create/start/resume/pause/stop/
    // destroy/low-memory) strictly scoped to the Map destination.
    DisposableEffect(lifecycleOwner, mapView) {
        mapView.onCreate(Bundle())
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> {
                    mapState?.cameraPosition?.let { pos ->
                        pos.target?.let { target ->
                            viewModel.saveMapCamera(
                                target.latitude,
                                target.longitude,
                                pos.zoom.toFloat(),
                            )
                        }
                    }
                    mapView.onPause()
                }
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
                        target.latitude,
                        target.longitude,
                        pos.zoom.toFloat(),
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

    LaunchedEffect(mapView, retryKey, styleKey) {
        styleLoaded = false
        mapError = false
        mapView.getMapAsync { map ->
            mapLibreMap = map
            map.uiSettings.apply {
                // COMPASS DISABLED (v3.2.4 bug fix): MapLibre's default compass
                // puck renders at the top-right corner — exactly where the
                // floating search bar sits — producing the clipped black circle
                // artifact seen on device in v3.2.3. Recenter is handled by our
                // own My Location FAB instead.
                isCompassEnabled = false
                isRotateGesturesEnabled = true
                isAttributionEnabled = true
                isLogoEnabled = false
            }
            // One click listener for the map's whole lifetime (registered once
            // per getMapAsync, before any style swap): cluster bubbles expand,
            // individual pins select the nearest customer.
            map.addOnMapClickListener { tapped ->
                val screenPoint = map.projection.toScreenLocation(tapped)
                val hitBox = RectF(
                    screenPoint.x - 24f, screenPoint.y - 24f,
                    screenPoint.x + 24f, screenPoint.y + 24f,
                )
                val clusterFeatures = runCatching {
                    map.queryRenderedFeatures(hitBox, LAYER_CLUSTERS)
                }.getOrDefault(emptyList())
                val cluster = clusterFeatures.firstOrNull {
                    it.hasProperty("point_count")
                }
                if (cluster != null) {
                    val zoom = runCatching {
                        namedSourceState?.getClusterExpansionZoom(cluster)?.toDouble()
                    }.getOrNull() ?: (map.cameraPosition.zoom + 2.0)
                    map.animateCamera(
                        CameraUpdateFactory.newCameraPosition(
                            CameraPosition.Builder()
                                .target(tapped)
                                .zoom(zoom.coerceAtLeast(map.cameraPosition.zoom + 0.5))
                                .build(),
                        ),
                        500,
                    )
                    true
                } else {
                    val hit = nearestCustomer(map, tapped, customersState, density)
                    selected = hit
                    hit != null
                }
            }
            val builder = when (styleKey) {
                "satellite" -> Style.Builder().fromJson(MapProviderConfig.satelliteStyleJson())
                "dark" -> Style.Builder().fromUri(MapProviderConfig.DARK_STYLE_URL)
                else -> Style.Builder().fromUri(MapProviderConfig.STREET_STYLE_URL)
            }
            map.setStyle(builder) { style ->
                val sources = installMapStyleLayers(style)
                namedSource = sources.named
                draftSource = sources.drafts
                selectedSource = sources.selected
                myLocationSource = sources.myLocation
                styleLoaded = true
                mapError = false
            }
        }
    }

    // Tile-service watchdog: a style that never finishes (offline, service
    // down) surfaces an honest, recoverable error instead of a grey map.
    LaunchedEffect(retryKey, styleKey, styleLoaded) {
        if (!styleLoaded) {
            delay(STYLE_LOAD_TIMEOUT_MS)
            if (!styleLoaded) mapError = true
        }
    }

    // Markers track Room exactly: every record gets a persistent pin/cluster.
    LaunchedEffect(styleLoaded, customers) {
        val named = namedSource ?: return@LaunchedEffect
        val drafts = draftSource ?: return@LaunchedEffect
        named.setGeoJson(
            FeatureCollection.fromFeatures(
                customers.filter { !it.isDraft && it.name.isNotBlank() }.map(::customerFeature),
            ),
        )
        drafts.setGeoJson(
            FeatureCollection.fromFeatures(
                customers.filter { it.isDraft || it.name.isBlank() }.map(::customerFeature),
            ),
        )
        if (selected != null && customers.none { it.id == selected?.id }) {
            selected = null
        }
    }

    // Selected-marker highlight: a larger pin rendered above all others.
    LaunchedEffect(styleLoaded, selected) {
        val source = selectedSource ?: return@LaunchedEffect
        val current = selected
        if (current == null) {
            source.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
        } else {
            source.setGeoJson(
                FeatureCollection.fromFeatures(listOf(customerFeature(current))),
            )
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
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(saved.first, saved.second))
                        .zoom(saved.third.toDouble())
                        .build(),
                ),
            )
            customersState.isEmpty() -> map.moveCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder().target(DEFAULT_TARGET).zoom(11.0).build(),
                ),
            )
            customersState.size == 1 -> {
                val only = customersState.first()
                map.moveCamera(
                    CameraUpdateFactory.newCameraPosition(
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
                    CameraUpdateFactory.newLatLngBounds(bounds.build(), 90),
                )
            }
        }
        // Best-effort "you are here" dot (no permission request here).
        if (hasPermission) {
            scope.launch {
                val fix = viewModel.locationProvider.lastKnownFix()
                if (fix != null) showMyLocation(fix.latitude, fix.longitude)
            }
        }
    }

    if (mapError && !styleLoaded) {
        val offlineList = remember(searchQuery, customers) {
            val q = searchQuery.trim()
            if (q.isEmpty()) {
                customers
            } else {
                customers.filter { customer ->
                    Validation.matchesCustomerQuery(
                        name = customer.name,
                        address = customer.address,
                        notes = customer.notes,
                        category = customer.category,
                        query = q,
                        phone = customer.phone,
                    )
                }
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = contentPadding.calculateTopPadding() + 12.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp,
            ),
        ) {
            item(key = "map-offline-header", contentType = ITEM_TYPE_NOTICE) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(strings.mapSearchHint, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Filled.Close, contentDescription = strings.clearSearch)
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                )
                Spacer(Modifier.height(12.dp))
                AppCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Place,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = strings.mapUnavailableTitle,
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = strings.mapUnavailableBody,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = { retryKey++ },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(strings.retry)
                    }
                }
                Spacer(Modifier.height(10.dp))
                AttributionNotice(
                    text = attributionText,
                    onClick = { Intents.openUrl(context, MapProviderConfig.ATTRIBUTION_URL) },
                )
                Spacer(Modifier.height(14.dp))
            }
            if (customers.isEmpty()) {
                item(key = "map-offline-empty", contentType = ITEM_TYPE_NOTICE) {
                    Text(
                        text = strings.mapEmptyHint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (searchQuery.isNotBlank() && offlineList.isEmpty()) {
                item(key = "map-offline-no-match", contentType = ITEM_TYPE_NOTICE) {
                    Text(
                        text = strings.mapSearchNoResults,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
            }
            items(
                items = offlineList,
                key = { it.id },
                contentType = { ITEM_TYPE_CUSTOMER },
            ) { customer ->
                CustomerCard(
                    customer = customer,
                    strings = strings,
                    locale = locale,
                    compact = true,
                    onClick = { selected = customer },
                    onNavigate = { Intents.navigate(context, customer) },
                    onCall = { Intents.dial(context, customer.phone) },
                    modifier = Modifier.padding(bottom = 10.dp),
                )
            }
        }
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                top = contentPadding.calculateTopPadding(),
                bottom = contentPadding.calculateBottomPadding(),
            ),
    ) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())

        MapSearchOverlay(
            strings = strings,
            searchQuery = searchQuery,
            onSearchQueryChange = {
                searchQuery = it
                suggestionsVisible = it.isNotBlank()
            },
            suggestionsVisible = suggestionsVisible,
            onDismissSuggestions = {
                searchQuery = ""
                suggestionsVisible = false
            },
            searchMatches = searchMatches,
            hasPermission = hasPermission,
            locationOn = locationOn,
            layerMode = layerMode,
            onLayerModeChange = { viewModel.setMapLayerMode(it) },
            onSelectCustomer = ::selectCustomer,
            // imePadding keeps the suggestions dropdown above the soft keyboard.
            modifier = Modifier.align(Alignment.TopCenter).imePadding(),
        )

        if (!styleLoaded) {
            Card(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 72.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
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

        if (customers.isEmpty() && styleLoaded) {
            Card(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 72.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            ) {
                Text(
                    text = strings.mapEmptyHint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }

        AttributionNotice(
            text = attributionText,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 10.dp, bottom = 10.dp),
            onClick = { Intents.openUrl(context, MapProviderConfig.ATTRIBUTION_URL) },
        )

        // My Location / Recenter: smooth camera fly-to with the live blue
        // accuracy halo rendered by the my-location layers.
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
                            CameraUpdateFactory.newCameraPosition(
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
                .padding(end = 16.dp, bottom = 16.dp),
        ) {
            Icon(Icons.Filled.Place, contentDescription = strings.locateMe)
        }
    }

    selected?.let { customer ->
        CustomerMarkerSheet(
            customer = customer,
            strings = strings,
            locale = locale,
            onClose = { selected = null },
            onNavigate = { Intents.navigate(context, customer) },
            onOpenInMaps = { Intents.openInMaps(context, customer) },
        )
    }
}
