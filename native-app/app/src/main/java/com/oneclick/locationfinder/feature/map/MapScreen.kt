package com.oneclick.locationfinder.feature.map

import android.Manifest
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.oneclick.locationfinder.R
import com.oneclick.locationfinder.app.MainViewModel
import com.oneclick.locationfinder.core.common.GeoDistance
import com.oneclick.locationfinder.core.common.Validation
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import com.oneclick.locationfinder.core.location.BestFixSelector
import com.oneclick.locationfinder.core.location.LocationFix
import com.oneclick.locationfinder.core.map.MapZoomPolicy
import com.oneclick.locationfinder.core.map.OsmdroidTileSources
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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hasPermission by viewModel.hasLocationPermission.collectAsStateWithLifecycle()
    val locationOn by viewModel.isLocationEnabled.collectAsStateWithLifecycle()
    val currentFix by viewModel.currentFix.collectAsStateWithLifecycle()
    val layerMode by viewModel.mapLayerMode.collectAsStateWithLifecycle()
    // v3.3.11 live fused heading for the blue-dot compass beam (null while
    // the foreground hot-lock engine is stopped or no sensor exists).
    val headingDegrees by viewModel.headingDegrees.collectAsStateWithLifecycle()

    var engineError by remember { mutableStateOf(false) }
    var styleReady by remember { mutableStateOf(false) }
    var retryKey by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<CustomerLocationEntity?>(null) }
    var cameraCommand by remember { mutableStateOf<MapCameraCommand?>(null) }
    var cameraInitialized by remember { mutableStateOf(false) }
    var myLocation by remember { mutableStateOf<MapCoordinate?>(null) }
    var myLocationAccuracy by remember { mutableStateOf<Float?>(null) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var suggestionsVisible by rememberSaveable { mutableStateOf(false) }

    // v3.3.6: the "GPS ready — tap to capture" pill runs the exact same
    // permission + capture gates as the Home capture CTA. The locating
    // dialog / naming sheet are global AppRoot overlays, so capture works
    // from the Map tab and the draft appears on the map instantly.
    fun startCaptureIfLocationOn() {
        viewModel.refreshLocationStatus()
        if (!PermissionUtils.isLocationEnabled(context)) {
            Toast.makeText(context, strings.gpsOffShort, Toast.LENGTH_LONG).show()
        } else {
            viewModel.startCapture()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        viewModel.refreshLocationStatus()
        val fine = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val coarse = grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        when {
            fine || coarse -> startCaptureIfLocationOn()
            else -> Toast.makeText(context, strings.noPermissionShort, Toast.LENGTH_LONG).show()
        }
    }

    fun requestCaptureFromPill() {
        if (PermissionUtils.hasAnyLocation(context)) {
            startCaptureIfLocationOn()
        } else {
            permissionLauncher.launch(PermissionUtils.capturePermissions)
        }
    }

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

    LaunchedEffect(customers, cameraInitialized) {
        if (cameraInitialized) return@LaunchedEffect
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
        cameraCommand = MapCameraCommand(target)
        cameraInitialized = true
    }

    LaunchedEffect(customers, selected) {
        val current = selected ?: return@LaunchedEffect
        if (customers.none { it.id == current.id }) selected = null
    }

    // Keep the blue dot following the ViewModel's latest fix (FAB taps,
    // resume refreshes) so its halo + v3.3.11 compass beam stay live.
    LaunchedEffect(currentFix) {
        val fix = currentFix ?: return@LaunchedEffect
        myLocation = MapCoordinate(fix.latitude, fix.longitude)
        myLocationAccuracy = fix.accuracyMeters
    }

    // One-shot last-known fix for blue dot on resume (throttled in ViewModel).
    LaunchedEffect(hasPermission) {
        if (!hasPermission) return@LaunchedEffect
        val fix = withContext(Dispatchers.IO) {
            viewModel.locationProvider.lastKnownFix()
        } ?: return@LaunchedEffect
        val age = BestFixSelector.ageMillis(fix, SystemClock.elapsedRealtimeNanos())
        if (age <= BestFixSelector.FAST_PATH_MAX_AGE_MS) {
            myLocation = MapCoordinate(fix.latitude, fix.longitude)
            myLocationAccuracy = fix.accuracyMeters
        }
    }

    // "Show on map" handoff: crisp instant snap onto the customer at the
    // sharp 17.2 default detail zoom (v3.3.10 — no fly-in animation), select
    // once, then consume so the selection does not stick across tab switches.
    val pendingCustomer by viewModel.pendingMapCustomer.collectAsStateWithLifecycle()
    LaunchedEffect(pendingCustomer) {
        val customer = pendingCustomer ?: return@LaunchedEffect
        val toSelect = customers.firstOrNull { c -> c.id == customer.id } ?: customer
        selected = toSelect
        cameraCommand = MapCameraCommand(
            target = MapCameraTarget.Position(
                coordinate = MapCoordinate(toSelect.latitude, toSelect.longitude),
                zoom = MapZoomPolicy.DEFAULT_DETAIL_ZOOM.toFloat(),
            ),
        )
        viewModel.consumePendingMapCustomer()
    }

    val attributionText = OsmdroidTileSources.ATTRIBUTION_TEXT
    val attributionUrl = OsmdroidTileSources.ATTRIBUTION_URL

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
        OsmdroidMapView(
            customers = customers,
            selected = selected,
            layerMode = layerMode,
            cameraCommand = cameraCommand,
            myLocation = myLocation,
            myLocationAccuracyMeters = myLocationAccuracy,
            headingDegrees = headingDegrees,
            onCustomerSelected = { selected = it },
            onSaveCamera = viewModel::saveMapCamera,
            onReady = { styleReady = true; engineError = false },
            modifier = Modifier.fillMaxSize(),
        )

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
            // v3.3.5: the GPS pill only claims "GPS ready" when a real fix
            // exists; otherwise it shows the honest "Searching for GPS…".
            // v3.3.6: tapping the pill captures, exactly like the Home CTA.
            hasLocationFix = currentFix != null || myLocation != null,
            onPillClick = { requestCaptureFromPill() },
            layerMode = layerMode,
            onLayerModeChange = viewModel::setMapLayerMode,
            onSelectCustomer = ::selectCustomer,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .imePadding(),
        )

        if (!styleReady) {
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

        if (customers.isEmpty() && styleReady) {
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
                    // Clear, localized prompts instead of failing silently.
                    if (!PermissionUtils.hasAnyLocation(context)) {
                        Toast.makeText(
                            context,
                            strings.noPermissionShort,
                            Toast.LENGTH_LONG,
                        ).show()
                        return@launch
                    }
                    if (!PermissionUtils.isLocationEnabled(context)) {
                        Toast.makeText(context, strings.gpsOffShort, Toast.LENGTH_LONG).show()
                        return@launch
                    }

                    // A valid current/blue-dot fix wins: crisp instant snap
                    // onto it at the sharp 17.2 default detail zoom (a new
                    // requestId each tap, so the camera command always
                    // re-triggers). v3.3.5: the ViewModel's currentFix is
                    // checked too, not just the local dot state.
                    val existing = currentFix?.let { fix ->
                        MapCoordinate(fix.latitude, fix.longitude)
                    } ?: myLocation
                    if (existing != null) {
                        myLocation = existing
                        myLocationAccuracy = currentFix?.accuracyMeters
                        cameraCommand = MapCameraCommand(
                            target = MapCameraTarget.Position(
                                existing,
                                zoom = MapZoomPolicy.DEFAULT_DETAIL_ZOOM.toFloat(),
                            ),
                        )
                        return@launch
                    }

                    // No fix yet – fetch exactly one, fused-first, so an indoor
                    // tap resolves in well under a second instead of timing out
                    // on the raw GPS provider and reporting a generic error.
                    val fix = withContext(Dispatchers.IO) {
                        viewModel.getCurrentLocation()
                    }
                    if (fix == null) {
                        // Specific, actionable message — never the generic
                        // "Something went wrong" fallback.
                        onMessage(MessageKey.NO_FIX)
                        return@launch
                    }
                    val location = MapCoordinate(fix.latitude, fix.longitude)
                    myLocation = location
                    myLocationAccuracy = fix.accuracyMeters
                    viewModel.publishCurrentFix(fix)
                    cameraCommand = MapCameraCommand(
                        target = MapCameraTarget.Position(
                            location,
                            zoom = MapZoomPolicy.DEFAULT_DETAIL_ZOOM.toFloat(),
                        ),
                    )
                }
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 16.dp),
        ) {
            // v3.3.6: proper GPS target/crosshair icon (core vector drawable,
            // no material-icons-extended) — unmistakably distinct from the
            // Map nav pin.
            Icon(
                painter = painterResource(R.drawable.ic_my_location),
                contentDescription = strings.locateMe,
            )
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
