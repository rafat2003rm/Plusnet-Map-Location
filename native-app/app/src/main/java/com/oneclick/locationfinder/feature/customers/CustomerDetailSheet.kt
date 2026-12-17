package com.oneclick.locationfinder.feature.customers

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.oneclick.locationfinder.core.common.Format
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import com.oneclick.locationfinder.ui.components.AppCard
import com.oneclick.locationfinder.ui.components.Intents
import com.oneclick.locationfinder.ui.strings.AppStrings
import com.oneclick.locationfinder.ui.strings.MessageKey
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Structured Material 3 customer detail sheet (v3.2.3 redesign):
 * - Header with avatar initial, bold name, and optional category / draft pill.
 * - Grouped metadata card with crisp leading icons and clean key-value rows
 *   (humanized GPS source label, non-breaking accuracy unit).
 * - Strictly equal-height secondary action row (Open in Maps + Copy coords).
 * - Prominent Navigate CTA + balanced Edit/Delete bottom action bar with
 *   `navigationBarsPadding()`.
 */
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
    onSavePhoto: (suspend (Uri) -> String?)? = null,
    onPhotoRemoved: (suspend () -> Boolean)? = null,
    onError: (MessageKey) -> Unit = {},
) {
    val isDraft = customer.isDraft || customer.name.isBlank()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var photoPath by remember(customer.photoPath) { mutableStateOf(customer.photoPath) }

            val coords = remember(customer.latitude, customer.longitude) {
        Format.coordinatePair(customer.latitude, customer.longitude)
    }
    val accuracy = remember(customer.accuracyMeters) { Format.accuracyUi(customer.accuracyMeters) }
    val savedAt = remember(customer.createdAt, locale) { Format.dateTime(customer.createdAt, locale) }
    val sourceLabel = remember(customer.gpsSource, strings) { strings.gpsSourceLabel(customer.gpsSource) }
    val primaryLabel = customer.primaryLabel
    val secondaryLabel = customer.secondaryLabel

    // Long-press-to-copy plumbing (v3.2.4): every metadata row copies its clean
    // value to the clipboard with a haptic tick + bilingual confirmation toast.
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val haptics = LocalHapticFeedback.current
    fun copyField(label: String, value: String) {
        if (value.isBlank()) return
        clipboard.setText(AnnotatedString(value))
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        Toast.makeText(context, strings.copiedField(label), Toast.LENGTH_SHORT).show()
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            // ---- Header ----
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(
                            if (isDraft) {
                                MaterialTheme.colorScheme.tertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.primaryContainer
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isDraft) {
                        Icon(
                            imageVector = Icons.Filled.Place,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    } else {
                        Text(
                            text = customer.name.trim().firstOrNull()?.toString() ?: "•",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (isDraft) strings.unnamedLocation else primaryLabel,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (secondaryLabel.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = secondaryLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = strings.detailsTitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (isDraft || customer.category.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isDraft) {
                        StatusPill(
                            text = strings.pendingNames,
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                    if (isDraft && customer.category.isNotBlank()) {
                        Spacer(Modifier.width(8.dp))
                    }
                    if (customer.category.isNotBlank()) {
                        StatusPill(
                            text = customer.category,
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            Text(
                text = strings.longPressCopyHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))

            // ---- Structured metadata card (every row: long-press to copy) ----
            AppCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                val nameValue = if (isDraft) strings.unnamedLocation else customer.name
                MetadataRow(
                    icon = Icons.Filled.Info,
                    label = strings.customerNameLabel,
                    value = nameValue,
                    onLongPress = { copyField(strings.customerNameLabel, nameValue) },
                )
                if (customer.customerCode.isNotBlank()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    MetadataRow(
                        icon = Icons.Filled.Info,
                        label = strings.customerCodeOptional,
                        value = customer.customerCode,
                        onLongPress = { copyField(strings.customerCodeOptional, customer.customerCode) },
                    )
                }
                if (customer.phone.isNotBlank()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    MetadataRow(
                        icon = Icons.Filled.Call,
                        label = strings.phoneLabel,
                        value = customer.phone,
                        mono = true,
                        onTap = { Intents.dial(context, customer.phone, onError) },
                        onLongPress = { copyField(strings.phoneLabel, customer.phone) },
                        trailing = {
                            IconButton(
                                onClick = { Intents.dial(context, customer.phone, onError) },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Call,
                                    contentDescription = strings.callAction,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        },
                    )
                }
                if (customer.customerCode.isNotBlank()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    MetadataRow(
                        icon = Icons.Filled.Info,
                        label = strings.customerCodeOptional,
                        value = customer.customerCode,
                        onLongPress = {
                            copyField(strings.customerCodeOptional, customer.customerCode)
                        },
                    )
                }
                if (customer.floorFlat.isNotBlank()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    MetadataRow(
                        icon = Icons.Filled.LocationOn,
                        label = strings.floorFlatOptional,
                        value = customer.floorFlat,
                        onLongPress = {
                            copyField(strings.floorFlatOptional, customer.floorFlat)
                        },
                    )
                }
                if (customer.boxInfo.isNotBlank()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    MetadataRow(
                        icon = Icons.Filled.Place,
                        label = strings.boxInfoOptional,
                        value = customer.boxInfo,
                        onLongPress = {
                            copyField(strings.boxInfoOptional, customer.boxInfo)
                        },
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                MetadataRow(
                    icon = Icons.Filled.LocationOn,
                    label = strings.coordsLabel,
                    value = coords,
                    mono = true,
                    onLongPress = { copyField(strings.coordsLabel, coords) },
                )
                if (accuracy.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    MetadataRow(
                        icon = Icons.Filled.Place,
                        label = strings.accuracyLabel,
                        value = accuracy,
                        onLongPress = { copyField(strings.accuracyLabel, accuracy) },
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                MetadataRow(
                    icon = Icons.Filled.DateRange,
                    label = strings.savedOnLabel,
                    value = savedAt,
                    onLongPress = { copyField(strings.savedOnLabel, savedAt) },
                )
                if (customer.gpsSource.isNotBlank()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    MetadataRow(
                        icon = Icons.Filled.Info,
                        label = strings.sourceLabel,
                        value = sourceLabel,
                        onLongPress = { copyField(strings.sourceLabel, sourceLabel) },
                    )
                }
                if (customer.address.isNotBlank()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    MetadataRow(
                        icon = Icons.Filled.LocationOn,
                        label = strings.addressLabel,
                        value = customer.address,
                        onLongPress = { copyField(strings.addressLabel, customer.address) },
                    )
                }
                if (customer.notes.isNotBlank()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    MetadataRow(
                        icon = Icons.Filled.Edit,
                        label = strings.notesLabel,
                        value = customer.notes,
                        onLongPress = { copyField(strings.notesLabel, customer.notes) },
                    )
                }
            }

            if (onSavePhoto != null || onPhotoRemoved != null) {
                Spacer(Modifier.height(12.dp))
                CustomerPhotoEditor(
                    strings = strings,
                    photoPath = photoPath,
                    onPhotoPicked = { uri ->
                        scope.launch {
                            onSavePhoto?.invoke(uri)?.let { savedPath -> photoPath = savedPath }
                        }
                    },
                    onRemovePhoto = {
                        scope.launch {
                            if (onPhotoRemoved?.invoke() == true) photoPath = ""
                        }
                    },
                )
            }

            Spacer(Modifier.height(16.dp))

            // ---- Primary & optional actions ----
            if (isDraft && onAddName != null) {
                Button(
                    onClick = onAddName,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(strings.addCustomerName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(10.dp))
            }

            Button(
                onClick = onNavigate,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(strings.navigate, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }

            Spacer(Modifier.height(10.dp))

            // Strictly equal-height secondary action buttons.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
            ) {
                OutlinedButton(
                    onClick = onOpenInMaps,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Filled.Place, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = strings.openInMapsShort,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(10.dp))
                OutlinedButton(
                    onClick = onCopyCoordinates,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(
                        text = strings.copyCoordsShort,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (customer.address.isBlank() && onGetAddress != null) {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onGetAddress,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(
                        text = strings.getAddress,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(4.dp))

            // ---- Balanced bottom action bar ----
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
            ) {
                TextButton(
                    onClick = onEdit,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.edit, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
                TextButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .heightIn(min = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = strings.delete,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun StatusPill(
    text: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
) {
    Surface(
        shape = RoundedCornerShape(percent = 50),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MetadataRow(
    icon: ImageVector,
    label: String,
    value: String,
    mono: Boolean = false,
    onTap: () -> Unit = {},
    onLongPress: () -> Unit = {},
    trailing: (@Composable () -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = androidx.compose.foundation.LocalIndication.current,
                onClick = onTap,
                onLongClick = onLongPress,
            )
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(18.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.bodyLarge,
                fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        trailing?.invoke()
    }
}
