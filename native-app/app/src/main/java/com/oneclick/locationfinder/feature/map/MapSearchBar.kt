package com.oneclick.locationfinder.feature.map

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.painterResource
import com.oneclick.locationfinder.R
import com.oneclick.locationfinder.core.common.Format
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import com.oneclick.locationfinder.core.preferences.MapLayerMode
import com.oneclick.locationfinder.ui.strings.AppStrings

private const val ITEM_TYPE_SUGGESTION = "map_suggestion"

/**
 * Floating offline customer search bar, hoisted GPS status pill, map-layer
 * switcher and suggestions dropdown rendered over the map canvas.
 *
 * v3.2.4 layout (fixes the real-device dropdown/clipping bugs): the
 * suggestions card sits **directly below the search field** (before the GPS
 * pill), is elevated above the map, and the whole overlay is ime-padded by
 * the caller so suggestions stay visible above the keyboard. The MapLibre
 * compass puck is disabled in MapScreen, removing the black circle that
 * used to peek out behind this bar's top-right corner.
 *
 * v3.3.6: the GPS status pill is now a real button — "GPS ready — tap to
 * capture" finally captures. Tapping it runs the same permission +
 * location gates as the Home capture CTA ([onPillClick]).
 */
@Composable
internal fun MapSearchOverlay(
    strings: AppStrings,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    suggestionsVisible: Boolean,
    onDismissSuggestions: () -> Unit,
    searchMatches: List<CustomerLocationEntity>,
    hasPermission: Boolean,
    locationOn: Boolean,
    layerMode: MapLayerMode,
    onLayerModeChange: (MapLayerMode) -> Unit,
    onSelectCustomer: (CustomerLocationEntity) -> Unit,
    modifier: Modifier = Modifier,
    hasLocationFix: Boolean = false,
    onPillClick: () -> Unit = {},
) {
    var layersOpen by remember { mutableStateOf(false) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Card(
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.weight(1f),
            ) {
                TextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = {
                        Text(
                            text = strings.mapSearchHint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = onDismissSuggestions) {
                                Icon(Icons.Filled.Close, contentDescription = strings.clearSearch)
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(28.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        disabledContainerColor = MaterialTheme.colorScheme.surface,
                        errorContainerColor = MaterialTheme.colorScheme.surface,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        disabledIndicatorColor = Color.Transparent,
                        errorIndicatorColor = Color.Transparent,
                    ),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            // Floating Map Layers button (Street / Satellite Hybrid).
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (layersOpen) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .size(56.dp)
                    .clickable { layersOpen = !layersOpen },
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_layers),
                        contentDescription = strings.mapLayersTitle,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }

        if (layersOpen) {
            Spacer(Modifier.height(8.dp))
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(vertical = 6.dp)) {
                    LayerOptionRow(
                        title = strings.layerStreet,
                        description = strings.layerStreetDesc,
                        selected = layerMode == MapLayerMode.STREET,
                        onClick = {
                            onLayerModeChange(MapLayerMode.STREET)
                            layersOpen = false
                        },
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    LayerOptionRow(
                        title = strings.layerRasterStreet,
                        description = strings.layerRasterStreetDesc,
                        selected = layerMode == MapLayerMode.RASTER_STREET,
                        onClick = {
                            onLayerModeChange(MapLayerMode.RASTER_STREET)
                            layersOpen = false
                        },
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    LayerOptionRow(
                        title = strings.layerSatellite,
                        description = strings.layerSatelliteDesc,
                        selected = layerMode == MapLayerMode.SATELLITE,
                        onClick = {
                            onLayerModeChange(MapLayerMode.SATELLITE)
                            layersOpen = false
                        },
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    LayerOptionRow(
                        title = strings.layerDark,
                        description = strings.layerDarkDesc,
                        selected = layerMode == MapLayerMode.DARK,
                        onClick = {
                            onLayerModeChange(MapLayerMode.DARK)
                            layersOpen = false
                        },
                    )
                }
            }
        }

        // Suggestions directly below the search bar, above the keyboard:
        // this placement is the v3.2.4 dropdown fix (previously buried under
        // the GPS pill / keyboard on real devices).
        if (suggestionsVisible && searchQuery.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (searchMatches.isEmpty()) {
                    Text(
                        text = strings.mapSearchNoResults,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp),
                    ) {
                        items(
                            items = searchMatches,
                            key = { it.id },
                            contentType = { ITEM_TYPE_SUGGESTION },
                        ) { customer ->
                            val subtitle = remember(
                                customer.latitude, customer.longitude, customer.address, customer.phone, customer.customerCode,
                            ) {
                                when {
                                    customer.phone.isNotBlank() -> customer.phone
                                    customer.address.isNotBlank() -> customer.address
                                    customer.customerCode.isNotBlank() -> customer.customerCode
                                    else -> Format.coordinatePair(customer.latitude, customer.longitude)
                                }
                            }
                            val primaryLabel = customer.primaryLabel
                            val secondaryLabel = customer.secondaryLabel
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .clickable { onSelectCustomer(customer) }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = primaryLabel.ifBlank { strings.unnamedLocation },
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (!secondaryLabel.isNullOrBlank()) {
                                        Text(
                                            text = secondaryLabel,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    } else {
                                        Text(
                                            text = subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (customer.phone.isNotBlank()) {
                                    Icon(
                                        imageVector = Icons.Filled.Call,
                                        contentDescription = strings.phoneLabel,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        // v3.3.6: the pill is a real capture button now ("GPS ready — tap to
        // capture" finally captures). >=48dp touch target per the UI rules.
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            modifier = Modifier.clickable(onClick = onPillClick),
        ) {
            Row(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (hasPermission && locationOn && hasLocationFix) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = strings.gpsReady,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else if (hasPermission && locationOn) {
                    Icon(
                        imageVector = Icons.Filled.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = strings.gpsSearching,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (!hasPermission) strings.noPermissionShort else strings.gpsOffShort,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun LayerOptionRow(
    title: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}
