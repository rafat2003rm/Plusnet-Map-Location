package com.oneclick.locationfinder.feature.map

import android.os.SystemClock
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.oneclick.locationfinder.BuildConfig
import com.oneclick.locationfinder.app.MainViewModel
import com.oneclick.locationfinder.core.common.GeoDistance
import com.oneclick.locationfinder.core.common.Validation
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import com.oneclick.locationfinder.core.location.BestFixSelector
import com.oneclick.locationfinder.core.location.LocationFix
import com.oneclick.locationfinder.core.map.MapEngineType
import com.oneclick.locationfinder.core.map.MapProviderConfig
import com.oneclick.locationfinder.core.permissions.PermissionUtils
import com.oneclick.locationfinder.core.preferences.MapLayerMode
import com.oneclick.locationfinder.ui.components.AppCard
import com.oneclick.locationfinder.ui.components.CustomerCard
import com.oneclick.locationfinder.ui.components.Intents
import com.oneclick.locationfinder.ui.strings.AppStrings
import com.oneclick.locationfinder.ui.strings.MessageKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private const val ITEM_TYPE_CUSTOMER = "customer_card"
private const val ITEM_TYPE_NOTICE = "notice"

@Suppress("UNUSED_PARAMETER")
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
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val engineType = remember {
        MapProviderConfig.engineForApiKey(BuildConfig.GOOGLE_MAPS_API_KEY)
    }
    val hasPermission by viewModel.hasLocationPermission.collectAsStateWithLifecycle()
    val locationOn by viewModel.isLocationEnabled.collectAsStateWithLifecycle()
    val currentFix by viewModel.currentFix.collectAsStateWithLifecycle()
    val layerMode by viewModel.mapLayerMode.collectAsStateWithLifecycle()

    var engineReady by remember { mutableStateOf(false) }
    var engineError by remember { mutableStateOf(false) }
    var retryKey by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<CustomerLocationEntity?>(null) }
    var cameraCommand by remember { mutableStateOf<MapCameraCommand?>(null) }
    var cameraInitialized by remember { mutableStateOf(false) }
    var myLocation by remember { mutableStateOf<MapCoordinate?>(null) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var suggestionsVisible by rememberSaveable { mutableStateOf(false) }

    val searchMatches = remember(searchQuery, customers) {
        val query = searchQuery.trim()
        if (query.isEmpty()) {
            emptyList()
        } else {
            customers.filter { customer ->
                Validation.matchesCustomerQuery(
                    name = customer.name,
                    address = customer.address,
                    notes = customer.notes,
                    category = customer.category,
                    query = query,
                    phone = customer.phone,
                    customerCode = customer.customerCode,
                    floorFlat = customer.floorFlat,
                    boxInfo = customer.boxInfo,
                )
            }.take(8)
        }
    }

    fun selectCustomer(customer: CustomerLocationEntity) {
        selected = customer
        suggestionsVisible = false
        cameraCommand = MapCameraCommand(
            target = MapCameraTarget.Position(
                coordinate = MapCoordinate(customer.latitude, customer.longitude),
                zoom = 15.5f,
            ),
        )
    }

    LaunchedEffect(engineReady, customers) {
        if (!engineReady || cameraInitialized) return@LaunchedEffect
        cameraInitialized = true
        val saved = viewModel.savedMapCamera()
        val target = when {
            saved != null -> MapCameraTarget.Position(
                coordinate = MapCoordinate(saved.first, saved.second),
                zoom = saved.third,
            )
            customers.isEmpty() -> MapCameraTarget.Position(
                coordinate = DefaultMapCoordinate,
                zoom = 11f,
            )
            customers.size == 1 -> MapCameraTarget.Position(
                coordinate = MapCoordinate(
                    customers.first().latitude,
                    customers.first().longitude,
                ),
                zoom = 15f,
            )
            else -> MapCameraTarget.Bounds(
                customers.map { customer ->
                    MapCoordinate(customer.latitude, customer.longitude)
                },
            )
        }
        cameraCommand = MapCameraCommand(target, animate = false)
    }

    LaunchedEffect(customers, selected) {
        val current = selected ?: return@LaunchedEffect
        if (customers.none { it.id == current.id }) selected = null
    }

    LaunchedEffect(engineReady, hasPermission) {
        if (!engineReady || !hasPermission) return@LaunchedEffect
        val fix = withContext(Dispatchers.IO) {
            viewModel.locationProvider.lastKnownFix()
        } ?: return@LaunchedEffect
        val age = BestFixSelector.ageMillis(fix, SystemClock.elapsedRealtimeNanos())
        if (age <= BestFixSelector.FAST_PATH_MAX_AGE_MS) {
            myLocation = MapCoordinate(fix.latitude, fix.longitude)
        }
    }

    val attributionText = when {
        engineType == MapEngineType.GOOGLE -> MapProviderConfig.GOOGLE_ATTRIBUTION_TEXT
        layerMode == MapLayerMode.SATELLITE -> MapProviderConfig.SATELLITE_ATTRIBUTION_TEXT
        layerMode == MapLayerMode.RASTER_STREET -> MapProviderConfig.RASTER_STREET_ATTRIBUTION_TEXT
        layerMode == MapLayerMode.DARK -> MapProviderConfig.DARK_ATTRIBUTION_TEXT
        else -> MapProviderConfig.STREET_ATTRIBUTION_TEXT
    }
    val attributionUrl = if (engineType == MapEngineType.GOOGLE) {
        MapProviderConfig.GOOGLE_ATTRIBUTION_URL
    } else {
        MapProviderConfig.ATTRIBUTION_URL
    }

    if (engineError) {
        MapOfflineList(
            strings = strings,
            locale = locale,
            customers = customers,
            searchQuery = searchQuery,
            onSearchQueryChange = { searchQuery = it },
            contentPadding = contentPadding,
            attributionText = attributionText,
            currentFix = currentFix,
            onAttributionClick = { Intents.openUrl(context, attributionUrl, onMessage) },
            onRetry = {
                engineError = false
                engineReady = false
                cameraInitialized = false
                cameraCommand = null
                retryKey++
            },
            onSelectCustomer = { selected = it },
            onNavigate = { Intents.navigate(context, it, onMessage) },
            onCall = { Intents.dial(context, it.phone, onMessage) },
        )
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
        when (engineType) {
            MapEngineType.GOOGLE -> GoogleMapCanvas(
                customers = customers,
                selected = selected,
                layerMode = layerMode,
                cameraCommand = cameraCommand,
                myLocation = myLocation,
                retryKey = retryKey,
                onCustomerSelected = { selected = it },
                onReady = { engineReady = true },
                onError = { engineError = true },
                onSaveCamera = viewModel::saveMapCamera,
                modifier = Modifier.fillMaxSize(),
            )
            MapEngineType.MAPLIBRE -> MapLibreMapCanvas(
                customers = customers,
                selected = selected,
                layerMode = layerMode,
                cameraCommand = cameraCommand,
                myLocation = myLocation,
                retryKey = retryKey,
                onCustomerSelected = { selected = it },
                onReady = { engineReady = true },
                onError = { engineError = true },
                onSaveCamera = viewModel::saveMapCamera,
                modifier = Modifier.fillMaxSize(),
            )
        }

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
            onLayerModeChange = viewModel::setMapLayerMode,
            onSelectCustomer = ::selectCustomer,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .imePadding(),
        )

        if (!engineReady) {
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

        if (customers.isEmpty() && engineReady) {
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
            onClick = { Intents.openUrl(context, attributionUrl, onMessage) },
        )

        FloatingActionButton(
            onClick = {
                scope.launch {
                    if (!PermissionUtils.hasAnyLocation(context)) {
                        onMessage(MessageKey.ERROR_GENERIC)
                        return@launch
                    }
                    val fix = withContext(Dispatchers.IO) {
                        viewModel.locationProvider.currentFix(timeoutMs = 8_000L)
                            ?: viewModel.locationProvider.lastKnownFix()?.let { candidate ->
                                val age = BestFixSelector.ageMillis(
                                    candidate,
                                    SystemClock.elapsedRealtimeNanos(),
                                )
                                candidate.takeIf { age <= BestFixSelector.FAST_PATH_MAX_AGE_MS }
                            }
                    }
                    if (fix == null) {
                        onMessage(MessageKey.ERROR_GENERIC)
                        return@launch
                    }
                    val location = MapCoordinate(fix.latitude, fix.longitude)
                    myLocation = location
                    cameraCommand = MapCameraCommand(
                        target = MapCameraTarget.Position(location, zoom = 16f),
                    )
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
            onNavigate = { Intents.navigate(context, customer, onMessage) },
            onOpenInMaps = { Intents.openInMaps(context, customer, onMessage) },
            onVerifyInGoogleMaps = {
                Intents.verifyInGoogleMaps(
                    context,
                    customer.latitude,
                    customer.longitude,
                    onMessage,
                )
            },
            onError = onMessage,
        )
    }
}

@Composable
private fun MapOfflineList(
    strings: AppStrings,
    locale: Locale,
    customers: List<CustomerLocationEntity>,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    contentPadding: PaddingValues,
    attributionText: String,
    currentFix: LocationFix?,
    onAttributionClick: () -> Unit,
    onRetry: () -> Unit,
    onSelectCustomer: (CustomerLocationEntity) -> Unit,
    onNavigate: (CustomerLocationEntity) -> Unit,
    onCall: (CustomerLocationEntity) -> Unit,
) {
    val offlineList = remember(searchQuery, customers) {
        val query = searchQuery.trim()
        if (query.isEmpty()) {
            customers
        } else {
            customers.filter { customer ->
                Validation.matchesCustomerQuery(
                    name = customer.name,
                    address = customer.address,
                    notes = customer.notes,
                    category = customer.category,
                    query = query,
                    phone = customer.phone,
                    customerCode = customer.customerCode,
                    floorFlat = customer.floorFlat,
                    boxInfo = customer.boxInfo,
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
                onValueChange = onSearchQueryChange,
                placeholder = {
                    Text(
                        strings.mapSearchHint,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(Icons.Filled.Close, contentDescription = strings.clearSearch)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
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
                    onClick = onRetry,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(strings.retry)
                }
            }
            Spacer(Modifier.height(10.dp))
            AttributionNotice(
                text = attributionText,
                onClick = onAttributionClick,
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
                distanceMeters = currentFix?.let { anchor ->
                    GeoDistance.distanceMeters(
                        anchor.latitude,
                        anchor.longitude,
                        customer.latitude,
                        customer.longitude,
                    )
                },
                onClick = { onSelectCustomer(customer) },
                onNavigate = { onNavigate(customer) },
                onCall = { onCall(customer) },
                modifier = Modifier.padding(bottom = 10.dp),
            )
        }
    }
}
