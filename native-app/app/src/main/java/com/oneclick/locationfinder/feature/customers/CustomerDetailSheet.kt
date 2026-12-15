package com.oneclick.locationfinder.feature.customers

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.oneclick.locationfinder.core.common.Format
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import com.oneclick.locationfinder.ui.strings.AppStrings
import java.util.Locale

/** Read-only customer detail with navigate/copy/edit/delete actions. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomerDetailSheet(
    customer: CustomerLocationEntity,
    strings: AppStrings,
    locale: Locale,
    onDismiss: () -> Unit,
    onNavigate: () -> Unit,
    onOpenInMaps: () -> Unit,
    onCopyCoordinates: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onAddName: (() -> Unit)? = null,
    onGetAddress: (() -> Unit)? = null,
) {
    val isDraft = customer.isDraft || customer.name.isBlank()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Text(
                text = if (isDraft) strings.unnamedLocation else customer.name,
                style = MaterialTheme.typography.titleLarge,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                strings.detailsTitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))

            DetailRow(strings.coordsLabel, Format.coordinatePair(customer.latitude, customer.longitude), mono = true)
            val accuracy = Format.accuracy(customer.accuracyMeters)
            if (accuracy.isNotEmpty()) {
                DetailRow(strings.accuracyLabel, accuracy)
            }
            DetailRow(strings.savedOnLabel, Format.dateTime(customer.createdAt, locale))
            if (customer.gpsSource.isNotBlank()) {
                DetailRow(strings.sourceLabel, customer.gpsSource)
            }
            if (customer.address.isNotBlank()) {
                DetailRow(strings.addressOptional.removeSuffix(" (ঐচ্ছিক)").removeSuffix(" (optional)"), customer.address)
            }
            if (customer.category.isNotBlank()) {
                DetailRow(strings.categoryOptional.removeSuffix(" (ঐচ্ছিক)").removeSuffix(" (optional)"), customer.category)
            }
            if (customer.notes.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(strings.notesOptional, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(2.dp))
                Text(customer.notes, style = MaterialTheme.typography.bodyLarge)
            }

            Spacer(Modifier.height(20.dp))
            if (customer.address.isBlank() && onGetAddress != null) {
                OutlinedButton(onClick = onGetAddress, modifier = Modifier.fillMaxWidth()) {
                    Text(strings.getAddress)
                }
                Spacer(Modifier.height(10.dp))
            }
            if (isDraft && onAddName != null) {
                Button(onClick = onAddName, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Edit, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(strings.addCustomerName)
                }
                Spacer(Modifier.height(10.dp))
            }
            Button(onClick = onNavigate, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Send, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(strings.navigate)
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onOpenInMaps,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.Place, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(strings.openInMaps)
                }
                Spacer(Modifier.width(10.dp))
                OutlinedButton(
                    onClick = onCopyCoordinates,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(strings.copyCoordinates)
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth()) {
                TextButton(onClick = onEdit, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Edit, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(strings.edit)
                }
                TextButton(onClick = onDelete, modifier = Modifier.weight(1f)) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(strings.delete, color = MaterialTheme.colorScheme.error)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String, mono: Boolean = false) {
    Column(Modifier.padding(bottom = 10.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodyLarge,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
        )
    }
}
