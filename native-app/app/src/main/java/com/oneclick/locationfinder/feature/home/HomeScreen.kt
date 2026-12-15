package com.oneclick.locationfinder.feature.home

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.oneclick.locationfinder.R
import com.oneclick.locationfinder.app.CaptureUiState
import com.oneclick.locationfinder.app.MainViewModel
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import com.oneclick.locationfinder.core.permissions.PermissionUtils
import com.oneclick.locationfinder.feature.customers.CustomerCard
import com.oneclick.locationfinder.feature.customers.CustomerDetailSheet
import com.oneclick.locationfinder.ui.components.Intents
import com.oneclick.locationfinder.ui.components.SectionTitle
import com.oneclick.locationfinder.ui.components.StatCard
import com.oneclick.locationfinder.ui.strings.AppStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Home: branding, the one prominent CAPTURE LOCATION action, counters,
 * GPS status, pending drafts and recent customers. Permission and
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
) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var showPermissionDialog by remember { mutableStateOf(false) }
    var showCoarseDialog by remember { mutableStateOf(false) }
    var showGpsOffDialog by remember { mutableStateOf(false) }
    var selectedCustomer by remember { mutableStateOf<CustomerLocationEntity?>(null) }
    var customerToDelete by remember { mutableStateOf<CustomerLocationEntity?>(null) }
    var editingCustomer by remember { mutableStateOf<CustomerLocationEntity?>(null) }

    // Home customer search (v3.2.1): queries the local Room database via
    // searchFlow (partial, case-insensitive LIKE on name/notes/category/
    // address/coordinates). Fully offline — no network is ever used here.
    var homeQuery by rememberSaveable { mutableStateOf("") }
    val trimmedQuery = homeQuery.trim()
    val isSearching = trimmedQuery.isNotEmpty()
    val searchResults by remember(trimmedQuery) {
        viewModel.searchFlow(trimmedQuery, newestFirst = true, fromMillis = 0L, toMillis = Long.MAX_VALUE)
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    fun startIfLocationOn() {
        if (!PermissionUtils.isLocationEnabled(context)) {
            showGpsOffDialog = true
        } else {
            viewModel.startCapture()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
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

    val isLocating = captureState is CaptureUiState.Locating
    val hasPermission = PermissionUtils.hasAnyLocation(context)
    val locationOn = PermissionUtils.isLocationEnabled(context)
    val recent = customers.filter { it.isNamed }.take(5)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
        ),
    ) {
        item {
            // Brand header — the Plusnet "p" mark.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(R.drawable.brand_logo),
                    contentDescription = null,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(16.dp)),
                )
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(strings.appName, style = MaterialTheme.typography.titleLarge)
                    Text(
                        strings.appTagline,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(18.dp))

            // Customer search — immediately visible, works fully offline.
            OutlinedTextField(
                value = homeQuery,
                onValueChange = { homeQuery = it },
                placeholder = { Text(strings.homeSearchHint) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (homeQuery.isNotEmpty()) {
                        IconButton(onClick = { homeQuery = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = strings.clearSearch)
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))

            // GPS status pill
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    when {
                        isLocating -> CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                        )
                        !hasPermission -> Icon(
                            Icons.Filled.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(20.dp),
                        )
                        !locationOn -> Icon(
                            Icons.Filled.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(20.dp),
                        )
                        else -> Icon(
                            Icons.Filled.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = when {
                            isLocating -> strings.gpsSearching
                            !hasPermission -> strings.noPermissionShort
                            !locationOn -> strings.gpsOffShort
                            else -> strings.gpsReady
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))

            // THE one-tap action — immediately reachable, thumb-sized.
            Button(
                onClick = ::onCaptureTapped,
                enabled = !isLocating,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 68.dp),
                shape = RoundedCornerShape(20.dp),
            ) {
                if (isLocating) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 3.dp,
                    )
                } else {
                    Icon(
                        Icons.Filled.Place,
                        contentDescription = null,
                        modifier = Modifier.size(28.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = if (isLocating) strings.capturingLocation else strings.captureLocation,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Spacer(Modifier.height(18.dp))

            // Counters
            Row(Modifier.fillMaxWidth()) {
                StatCard(
                    value = totalCount.toString(),
                    label = strings.totalSaved,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(10.dp))
                StatCard(
                    value = todayCount.toString(),
                    label = strings.todaysCaptures,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(10.dp))
                StatCard(
                    value = drafts.size.toString(),
                    label = strings.pendingNames,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(8.dp))
        }

        if (isSearching) {
            item { SectionTitle(strings.recentCustomers) }
            if (searchResults.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(18.dp)) {
                            Text(strings.noResults, style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                strings.searchEmptyHint,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(searchResults, key = { "search-${it.id}" }) { customer ->
                    CustomerCard(
                        customer = customer,
                        strings = strings,
                        locale = locale,
                        onClick = { selectedCustomer = customer },
                        onNavigate = { Intents.navigate(context, customer) },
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
            item { SectionTitle(strings.pendingDraftsTitle) }
            items(drafts, key = { "draft-${it.id}" }) { draft ->
                CustomerCard(
                    customer = draft,
                    strings = strings,
                    locale = locale,
                    onClick = { selectedCustomer = draft },
                    onNavigate = { Intents.navigate(context, draft) },
                    onAddName = { viewModel.openDraftForNaming(draft.id) },
                    modifier = Modifier.padding(bottom = 10.dp),
                )
            }
        }

        item { SectionTitle(strings.recentCustomers) }
        if (customers.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(18.dp)) {
                        Text(strings.noCustomersYet, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            strings.noCustomersYetHint,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else if (recent.isEmpty() && drafts.isNotEmpty()) {
            // Only drafts so far — nothing named to show yet.
            item {
                Text(
                    strings.noCustomersYet,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
        } else {
            items(recent, key = { it.id }) { customer ->
                CustomerCard(
                    customer = customer,
                    strings = strings,
                    locale = locale,
                    onClick = { selectedCustomer = customer },
                    onNavigate = { Intents.navigate(context, customer) },
                    modifier = Modifier.padding(bottom = 10.dp),
                )
            }
        }
        } // end non-searching branch
    }

    selectedCustomer?.let { customer ->
        CustomerDetailSheet(
            customer = customer,
            strings = strings,
            locale = locale,
            onDismiss = { selectedCustomer = null },
            onNavigate = { Intents.navigate(context, customer) },
            onOpenInMaps = { Intents.openInMaps(context, customer) },
            onCopyCoordinates = {
                Intents.copyCoordinates(context, customer)
                Toast.makeText(
                    context,
                    strings.message(com.oneclick.locationfinder.ui.strings.MessageKey.COPIED),
                    Toast.LENGTH_SHORT,
                ).show()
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
        )
    }

    editingCustomer?.let { customer ->
        com.oneclick.locationfinder.feature.customers.CustomerFormSheet(
            strings = strings,
            heading = strings.edit,
            subline = com.oneclick.locationfinder.core.common.Format.coordinatePair(
                customer.latitude, customer.longitude,
            ),
            initialName = customer.name,
            initialNotes = customer.notes,
            initialCategory = customer.category,
            initialAddress = customer.address,
            onDismiss = { editingCustomer = null },
            checkDuplicate = { name ->
                viewModel.findDuplicate(name, customer.latitude, customer.longitude, customer.id) != null
            },
            onConfirm = { name, notes, category, address ->
                viewModel.updateCustomer(customer.id, name, notes, category, address) == null
            },
        )
    }

    customerToDelete?.let { customer ->
        AlertDialog(
            onDismissRequest = { customerToDelete = null },
            title = { Text(strings.deleteTitle) },
            text = {
                Text(
                    (if (customer.name.isBlank()) strings.unnamedLocation else customer.name) +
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
