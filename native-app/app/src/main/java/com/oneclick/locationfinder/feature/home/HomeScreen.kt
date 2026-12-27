package com.oneclick.locationfinder.feature.home

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.oneclick.locationfinder.app.CaptureUiState
import com.oneclick.locationfinder.app.MainViewModel
import com.oneclick.locationfinder.core.common.Format
import com.oneclick.locationfinder.core.common.GeoDistance
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import com.oneclick.locationfinder.core.permissions.PermissionUtils
import com.oneclick.locationfinder.feature.customers.CustomerDetailSheet
import com.oneclick.locationfinder.feature.customers.CustomerFormSheet
import com.oneclick.locationfinder.ui.components.AppCard
import com.oneclick.locationfinder.ui.components.CustomerCard
import com.oneclick.locationfinder.ui.components.Intents
import com.oneclick.locationfinder.ui.components.SectionTitle
import com.oneclick.locationfinder.ui.strings.AppStrings
import com.oneclick.locationfinder.ui.strings.MessageKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private const val ITEM_TYPE_CARD = "customer_card"
private const val ITEM_TYPE_SECTION = "section"
private const val ITEM_TYPE_STATE = "state_card"

/**
 * Home: compact capture hero (no duplicate brand header), offline customer
 * search, counters, pending drafts and recent customers. Permission and
 * location-services gates live here, right before capture starts.
 */
@Composable
fun HomeScreen(
    strings: AppStrings,
    locale: Locale,
    viewModel: MainViewModel,
    customers: List<CustomerLocationEntity>,
    drafts: List<CustomerLocationEntity>,
    totalCount: Int,
    todayCount: Int,
    captureState: CaptureUiState,
    contentPadding: PaddingValues,
    onShowOnMap: (CustomerLocationEntity) -> Unit = {},
    onAddByLink: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showPermissionDialog by remember { mutableStateOf(false) }
    var showCoarseDialog by remember { mutableStateOf(false) }
    var showGpsOffDialog by remember { mutableStateOf(false) }
    var selectedCustomer by remember { mutableStateOf<CustomerLocationEntity?>(null) }
    var customerToDelete by remember { mutableStateOf<CustomerLocationEntity?>(null) }
    var editingCustomer by remember { mutableStateOf<CustomerLocationEntity?>(null) }

    val hasPermission by viewModel.hasLocationPermission.collectAsStateWithLifecycle()
    val locationOn by viewModel.isLocationEnabled.collectAsStateWithLifecycle()
    val currentFix by viewModel.currentFix.collectAsStateWithLifecycle()
    // v3.3.10 foreground hot-lock status for the honest Home GPS pill:
    // "Warming GPS… ±14.2 m (4 sats)" → "✓ Pinpoint Ready · ±4.6 m (11 sats)".
    val pinpoint by viewModel.pinpoint.collectAsStateWithLifecycle()
    val hotLockRunning by viewModel.hotLockRunning.collectAsStateWithLifecycle()

    // Home customer search: queries the local Room database via searchFlow
    // (partial, case-insensitive LIKE on name/notes/category/address/coords).
    var homeQuery by rememberSaveable { mutableStateOf("") }
    val trimmedQuery = homeQuery.trim()
    val isSearching = trimmedQuery.isNotEmpty()
    val searchResults by remember(trimmedQuery) {
        viewModel.searchFlow(trimmedQuery, newestFirst = true, fromMillis = 0L, toMillis = Long.MAX_VALUE)
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    val recent = remember(customers) { customers.filter { !it.isPending }.take(5) }

    fun startIfLocationOn() {
        viewModel.refreshLocationStatus()
        if (!PermissionUtils.isLocationEnabled(context)) {
            showGpsOffDialog = true
        } else {
            viewModel.startCapture()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        viewModel.refreshLocationStatus()
        val fine = grants[android.Manifest.permission.ACCESS_FINE_LOCATION] == true
        val coarse = grants[android.Manifest.permission.ACCESS_COARSE_LOCATION] == true
        when {
            fine -> startIfLocationOn()
            coarse -> showCoarseDialog = true
            else -> showPermissionDialog = true
        }
    }

    fun onCaptureTapped() {
        if (PermissionUtils.hasAnyLocation(context)) {
            startIfLocationOn()
        } else {
            permissionLauncher.launch(PermissionUtils.capturePermissions)
        }
    }

    val isLocating = captureState is CaptureUiState.Locking

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
        ),
    ) {
        item(key = "home-search", contentType = "search_bar") {
            OutlinedTextField(
                value = homeQuery,
                onValueChange = { homeQuery = it },
                placeholder = { Text(strings.homeSearchHint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (homeQuery.isNotEmpty()) {
                        IconButton(onClick = { homeQuery = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = strings.clearSearch)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            )
            Spacer(Modifier.height(16.dp))
        }

        item(key = "home-hero", contentType = "hero") {
            HomeCaptureHero(
                strings = strings,
                isLocating = isLocating,
                hasPermission = hasPermission,
                locationOn = locationOn,
                hotLockRunning = hotLockRunning,
                pinpointAccuracyMeters = pinpoint?.accuracyMeters,
                pinpointSatellitesUsed = pinpoint?.satellitesUsed,
                pinpointReady = pinpoint?.ready == true,
                totalCount = totalCount,
                todayCount = todayCount,
                pendingCount = drafts.size,
                onCaptureClick = ::onCaptureTapped,
                onAddByLinkClick = onAddByLink,
            )
            Spacer(Modifier.height(16.dp))
        }

        item(key = "home-activity", contentType = "activity_chart") {
            WeeklyActivityChart(
                strings = strings,
                locale = locale,
                customers = customers,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
        }

        if (isSearching) {
            item(key = "search-header", contentType = ITEM_TYPE_SECTION) {
                SectionTitle(strings.recentCustomers)
            }
            if (searchResults.isEmpty()) {
                item(key = "search-empty", contentType = ITEM_TYPE_STATE) {
                    AppCard {
                        Text(strings.noResults, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            strings.searchEmptyHint,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                items(
                    items = searchResults,
                    key = { "search-${it.id}" },
                    contentType = { ITEM_TYPE_CARD },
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
                        onClick = { selectedCustomer = customer },
                        onNavigate = { Intents.navigate(context, customer, viewModel::notifyMessage) },
                        onCall = { Intents.dial(context, customer.phone, viewModel::notifyMessage) },
                        onShowOnMap = onShowOnMap,
                        onAddName = if (customer.isDraft) {
                            { viewModel.openDraftForNaming(customer.id) }
                        } else {
                            null
                        },
                        modifier = Modifier.padding(bottom = 10.dp),
                    )
                }
            }
        } else {
            if (drafts.isNotEmpty()) {
                item(key = "drafts-header", contentType = ITEM_TYPE_SECTION) {
                    SectionTitle(strings.pendingDraftsTitle)
                }
                items(
                    items = drafts,
                    key = { "draft-${it.id}" },
                    contentType = { ITEM_TYPE_CARD },
                ) { draft ->
                    CustomerCard(
                        customer = draft,
                        strings = strings,
                        locale = locale,
                        compact = true,
                        distanceMeters = currentFix?.let { anchor ->
                            GeoDistance.distanceMeters(
                                anchor.latitude,
                                anchor.longitude,
                                draft.latitude,
                                draft.longitude,
                            )
                        },
                        onClick = { selectedCustomer = draft },
                        onNavigate = { Intents.navigate(context, draft, viewModel::notifyMessage) },
                        onCall = { Intents.dial(context, draft.phone, viewModel::notifyMessage) },
                        onShowOnMap = onShowOnMap,
                        onAddName = { viewModel.openDraftForNaming(draft.id) },
                        modifier = Modifier.padding(bottom = 10.dp),
                    )
                }
            }

            item(key = "recent-header", contentType = ITEM_TYPE_SECTION) {
                SectionTitle(strings.recentCustomers)
            }
            if (customers.isEmpty()) {
                item(key = "recent-empty", contentType = ITEM_TYPE_STATE) {
                    AppCard {
                        Text(strings.noCustomersYet, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            strings.noCustomersYetHint,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else if (recent.isEmpty() && drafts.isNotEmpty()) {
                item(key = "recent-only-drafts", contentType = ITEM_TYPE_STATE) {
                    Text(
                        strings.noCustomersYet,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
            } else {
                items(
                    items = recent,
                    key = { it.id },
                    contentType = { ITEM_TYPE_CARD },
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
                        onClick = { selectedCustomer = customer },
                        onNavigate = { Intents.navigate(context, customer, viewModel::notifyMessage) },
                        onCall = { Intents.dial(context, customer.phone, viewModel::notifyMessage) },
                        onShowOnMap = onShowOnMap,
                        modifier = Modifier.padding(bottom = 10.dp),
                    )
                }
            }
        }
    }

    selectedCustomer?.let { customer ->
        CustomerDetailSheet(
            customer = customer,
            strings = strings,
            locale = locale,
            onDismiss = { selectedCustomer = null },
            onNavigate = { Intents.navigate(context, customer, viewModel::notifyMessage) },
            onOpenInMaps = { Intents.openInMaps(context, customer, viewModel::notifyMessage) },
            onCopyCoordinates = {
                if (Intents.copyCoordinates(context, customer, viewModel::notifyMessage)) {
                    Toast.makeText(context, strings.message(MessageKey.COPIED), Toast.LENGTH_SHORT).show()
                }
            },
            onEdit = {
                editingCustomer = customer
                selectedCustomer = null
            },
            onDelete = { customerToDelete = customer },
            onAddName = if (customer.isDraft) {
                {
                    selectedCustomer = null
                    viewModel.openDraftForNaming(customer.id)
                }
            } else {
                null
            },
            onGetAddress = {
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { viewModel.fetchAddress(customer) }
                    if (ok) {
                        selectedCustomer = viewModel.repository.getById(customer.id) ?: customer
                    } else {
                        Toast.makeText(context, strings.addressLookupFailed, Toast.LENGTH_LONG).show()
                    }
                }
            },
            onSavePhoto = { uri -> viewModel.saveCustomerPhoto(customer.id, uri) },
            onPhotoRemoved = { viewModel.removeCustomerPhoto(customer.id) },
            onError = viewModel::notifyMessage,
        )
    }

    editingCustomer?.let { customer ->
        CustomerFormSheet(
            strings = strings,
            heading = strings.edit,
            subline = Format.coordinatePair(customer.latitude, customer.longitude),
            initialName = customer.name,
            initialNotes = customer.notes,
            initialCategory = customer.category,
            initialAddress = customer.address,
            initialPhone = customer.phone,
            initialCustomerCode = customer.customerCode,
            initialFloorFlat = customer.floorFlat,
            initialBoxInfo = customer.boxInfo,
            initialPhotoPath = customer.photoPath,
            onSavePhoto = { uri -> viewModel.stageCustomerPhoto(uri) },
            onDiscardPhoto = viewModel::discardStagedCustomerPhoto,
            onDismiss = { editingCustomer = null },
            checkDuplicate = { name, customerCode ->
                viewModel.findDuplicate(name, customer.latitude, customer.longitude, customerCode, customer.id) != null
            },
            onConfirm = {
                    name, notes, category, address, phone, customerCode, floorFlat, boxInfo, photoPath ->
                viewModel.updateCustomer(
                    id = customer.id,
                    name = name,
                    notes = notes,
                    category = category,
                    address = address,
                    phone = phone,
                    customerCode = customerCode,
                    floorFlat = floorFlat,
                    boxInfo = boxInfo,
                    photoPath = photoPath,
                ) == null
            },
        )
    }

    customerToDelete?.let { customer ->
        AlertDialog(
            onDismissRequest = { customerToDelete = null },
            title = { Text(strings.deleteTitle) },
            text = {
                Text(
                    customer.primaryLabel.ifBlank { strings.unnamedLocation } +
                        "\n" + strings.deleteMessage,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteCustomer(customer.id)
                        customerToDelete = null
                        selectedCustomer = null
                    },
                ) { Text(strings.delete) }
            },
            dismissButton = {
                OutlinedButton(onClick = { customerToDelete = null }) {
                    Text(strings.cancel)
                }
            },
        )
    }

    if (showPermissionDialog) {
        AlertDialog(
            onDismissRequest = { showPermissionDialog = false },
            title = { Text(strings.permissionTitle) },
            text = { Text(strings.permissionMessage) },
            confirmButton = {
                Button(onClick = {
                    showPermissionDialog = false
                    Intents.openAppSettings(context)
                }) { Text(strings.openSettings) }
            },
            dismissButton = {
                OutlinedButton(onClick = { showPermissionDialog = false }) {
                    Text(strings.cancel)
                }
            },
        )
    }

    if (showCoarseDialog) {
        AlertDialog(
            onDismissRequest = { showCoarseDialog = false },
            title = { Text(strings.permissionCoarseTitle) },
            text = { Text(strings.permissionCoarseMessage) },
            confirmButton = {
                Button(onClick = {
                    showCoarseDialog = false
                    startIfLocationOn()
                }) { Text(strings.saveAnyway) }
            },
            dismissButton = {
                OutlinedButton(onClick = { showCoarseDialog = false }) {
                    Text(strings.cancel)
                }
            },
        )
    }

    if (showGpsOffDialog) {
        AlertDialog(
            onDismissRequest = { showGpsOffDialog = false },
            title = { Text(strings.gpsOffTitle) },
            text = { Text(strings.gpsOffMessage) },
            confirmButton = {
                Button(onClick = {
                    showGpsOffDialog = false
                    Intents.openLocationSettings(context)
                }) { Text(strings.openLocationSettings) }
            },
            dismissButton = {
                OutlinedButton(onClick = { showGpsOffDialog = false }) {
                    Text(strings.cancel)
                }
            },
        )
    }
}
