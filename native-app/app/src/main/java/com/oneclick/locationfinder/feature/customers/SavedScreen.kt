package com.oneclick.locationfinder.feature.customers

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.oneclick.locationfinder.app.MainViewModel
import com.oneclick.locationfinder.core.common.Format
import com.oneclick.locationfinder.core.common.GeoDistance
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import com.oneclick.locationfinder.ui.components.AppCard
import com.oneclick.locationfinder.ui.components.CustomerCard
import com.oneclick.locationfinder.ui.components.Intents
import com.oneclick.locationfinder.ui.strings.AppStrings
import com.oneclick.locationfinder.ui.strings.MessageKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private enum class DateFilter { ALL, TODAY, WEEK }

private enum class SavedSort { NEWEST, OLDEST, NEAREST }

private const val ITEM_TYPE_CUSTOMER = "customer"

/**
 * Saved customers: Room-backed search (name/notes/category/address/
 * coordinates), visually separated Sort (Newest / Oldest segmented pill)
 * and Date Filter chips (All / Today / 7 days), and full-action
 * [CustomerCard] rows.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedScreen(
    strings: AppStrings,
    locale: Locale,
    viewModel: MainViewModel,
    contentPadding: PaddingValues,
    onShowOnMap: (CustomerLocationEntity) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Saveable so rotation / process recreation keeps the user's search
    // and filters instead of silently resetting (v3.2.1 audit fix).
    var query by rememberSaveable { mutableStateOf("") }
    var sortOrdinal by rememberSaveable { mutableStateOf(SavedSort.NEWEST.ordinal) }
    val sort = SavedSort.values()[sortOrdinal.coerceIn(SavedSort.values().indices)]
    var dateFilterOrdinal by rememberSaveable { mutableStateOf(DateFilter.ALL.ordinal) }
    val dateFilter = DateFilter.values()[dateFilterOrdinal.coerceIn(DateFilter.values().indices)]
    var selectedCustomer by remember { mutableStateOf<CustomerLocationEntity?>(null) }
    var editingCustomer by remember { mutableStateOf<CustomerLocationEntity?>(null) }
    var customerToDelete by remember { mutableStateOf<CustomerLocationEntity?>(null) }

    val (fromMillis, toMillis) = remember(dateFilter) {
        val now = System.currentTimeMillis()
        when (dateFilter) {
            DateFilter.ALL -> 0L to Long.MAX_VALUE
            DateFilter.TODAY -> Format.startOfDay(now) to Format.endOfDay(now)
            DateFilter.WEEK -> Format.startOfDay(now - 6 * 86_400_000L) to Format.endOfDay(now)
        }
    }

    val currentFix by viewModel.currentFix.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.refreshCurrentFix() }
    val queriedCustomers by remember(query, sort, fromMillis, toMillis) {
        viewModel.searchFlow(query, newestFirst = sort != SavedSort.OLDEST, fromMillis, toMillis)
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val customers = remember(queriedCustomers, sort, currentFix) {
        val anchor = currentFix
        if (sort == SavedSort.NEAREST && anchor != null) {
            queriedCustomers.sortedWith(
                compareBy<CustomerLocationEntity> {
                    GeoDistance.distanceMeters(
                        anchor.latitude,
                        anchor.longitude,
                        it.latitude,
                        it.longitude,
                    )
                }.thenBy { it.createdAt }.thenBy { it.id },
            )
        } else {
            queriedCustomers
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                start = 16.dp,
                end = 16.dp,
                top = contentPadding.calculateTopPadding() + 12.dp,
                bottom = contentPadding.calculateBottomPadding(),
            ),
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(strings.searchHint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Filled.Close, contentDescription = strings.clearSearch)
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        )
        Spacer(Modifier.height(12.dp))

        // Visually separate Sort control (compact segmented pair) from Date
        // Filter chips so users immediately distinguish ordering vs filtering.
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            val sortOptions = listOf(
                SavedSort.NEWEST to strings.sortNewest,
                SavedSort.OLDEST to strings.sortOldest,
                SavedSort.NEAREST to strings.sortNearest,
            )
            sortOptions.forEachIndexed { index, (option, label) ->
                SegmentedButton(
                    selected = sort == option,
                    onClick = {
                        if (option == SavedSort.NEAREST && currentFix == null) {
                            viewModel.refreshCurrentFix()
                            Toast.makeText(
                                context,
                                strings.nearestUnavailable,
                                Toast.LENGTH_LONG,
                            ).show()
                        } else {
                            sortOrdinal = option.ordinal
                        }
                    },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = sortOptions.size),
                    label = {
                        Text(
                            text = label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        ) {
            FilterChip(
                selected = dateFilter == DateFilter.ALL,
                onClick = { dateFilterOrdinal = DateFilter.ALL.ordinal },
                label = { Text(strings.filterAll, maxLines = 1) },
            )
            Spacer(Modifier.width(8.dp))
            FilterChip(
                selected = dateFilter == DateFilter.TODAY,
                onClick = { dateFilterOrdinal = DateFilter.TODAY.ordinal },
                label = { Text(strings.filterToday, maxLines = 1) },
            )
            Spacer(Modifier.width(8.dp))
            FilterChip(
                selected = dateFilter == DateFilter.WEEK,
                onClick = { dateFilterOrdinal = DateFilter.WEEK.ordinal },
                label = { Text(strings.filterWeek, maxLines = 1) },
            )
        }
        Spacer(Modifier.height(12.dp))

        if (customers.isEmpty()) {
            AppCard {
                Text(
                    text = if (query.isBlank()) strings.noCustomersYet else strings.noResults,
                    style = MaterialTheme.typography.titleMedium,
                )
                if (query.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = strings.searchEmptyHint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                items(
                    items = customers,
                    key = { it.id },
                    contentType = { ITEM_TYPE_CUSTOMER },
                ) { customer ->
                    CustomerCard(
                        customer = customer,
                        strings = strings,
                        locale = locale,
                        compact = false,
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
                        onEdit = { editingCustomer = customer },
                        onDelete = { customerToDelete = customer },
                        onAddName = if (customer.isDraft) {
                            { viewModel.openDraftForNaming(customer.id) }
                        } else {
                            null
                        },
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
                Button(onClick = {
                    viewModel.deleteCustomer(customer.id)
                    customerToDelete = null
                    selectedCustomer = null
                }) { Text(strings.delete) }
            },
            dismissButton = {
                OutlinedButton(onClick = { customerToDelete = null }) {
                    Text(strings.cancel)
                }
            },
        )
    }
}
