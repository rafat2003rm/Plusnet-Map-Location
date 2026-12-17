package com.oneclick.locationfinder.feature.about

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.oneclick.locationfinder.core.map.OsmdroidTileSources
import com.oneclick.locationfinder.ui.components.AppCard
import com.oneclick.locationfinder.ui.components.Intents
import com.oneclick.locationfinder.ui.strings.AppStrings

private data class LicenseEntry(
    val title: String,
    val license: String,
    val description: String,
    val url: String? = null,
)

private const val ITEM_TYPE_LICENSE = "license"

/**
 * Open Source Licenses: every bundled component and data source with its
 * license and attribution. Map data stays © OpenStreetMap contributors
 * under the ODbL; raster tiles come from Esri and OpenStreetMap.
 */
@Composable
fun LicensesScreen(
    strings: AppStrings,
    contentPadding: PaddingValues,
) {
    val context = LocalContext.current
    val entries = listOf(
        LicenseEntry(
            title = "OpenStreetMap data",
            license = "ODbL 1.0",
            description = OsmdroidTileSources.ATTRIBUTION_TEXT +
                " — map data is available under the Open Database License. " +
                "You are free to copy, distribute and adapt it with attribution.",
            url = OsmdroidTileSources.ATTRIBUTION_URL,
        ),
        LicenseEntry(
            title = "Esri raster basemaps",
            license = "Free public service (no SLA)",
            description = "Street, satellite imagery, transportation, place, " +
                "and dark-gray raster tiles served by ArcGIS Online.",
            url = null,
        ),
        LicenseEntry(
            title = "OpenFreeMap font glyphs",
            license = "Free public service (no SLA)",
            description = "Noto Sans glyph ranges used only to render map cluster counts.",
            url = "https://openfreemap.org",
        ),
        LicenseEntry(
            title = "MapLibre Native for Android",
            license = "BSD 2-Clause",
            description = "org.maplibre.gl:android-sdk — GPU raster map " +
                "renderer used for the embedded Esri/OpenStreetMap view.",
            url = "https://github.com/maplibre/maplibre-native",
        ),
        LicenseEntry(
            title = "Nominatim (OpenStreetMap)",
            license = "GPLv2 service; data © OpenStreetMap contributors",
            description = "Used only for optional, user-triggered address " +
                "lookup (max 1 request/second, coordinates only).",
            url = "https://nominatim.org",
        ),
        LicenseEntry(
            title = "Jetpack Compose & Material 3",
            license = "Apache License 2.0",
            description = "androidx.compose.*, androidx.activity, " +
                "androidx.lifecycle, androidx.navigation.",
            url = "https://developer.android.com/jetpack/androidx",
        ),
        LicenseEntry(
            title = "Room & SQLite",
            license = "Apache License 2.0",
            description = "androidx.room — on-device persistence for every " +
                "customer record and map marker.",
            url = "https://developer.android.com/training/data-storage/room",
        ),
        LicenseEntry(
            title = "Kotlin & coroutines",
            license = "Apache License 2.0",
            description = "org.jetbrains.kotlinx:kotlinx-coroutines-android.",
            url = "https://kotlinlang.org",
        ),
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
        ),
    ) {
        items(
            items = entries,
            key = { it.title },
            contentType = { ITEM_TYPE_LICENSE },
        ) { entry ->
            AppCard(
                modifier = Modifier
                    .padding(bottom = 10.dp)
                    .then(
                        if (entry.url != null) {
                            Modifier.clickable { Intents.openUrl(context, entry.url) }
                        } else {
                            Modifier
                        },
                    ),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    if (entry.url != null) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = entry.license,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = entry.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item(key = "privacy-footer", contentType = "footer") {
            Spacer(Modifier.height(4.dp))
            Text(
                text = strings.privacyNote,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}
