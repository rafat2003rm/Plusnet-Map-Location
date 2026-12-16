package com.oneclick.locationfinder.feature.capture

import androidx.compose.runtime.Composable
import com.oneclick.locationfinder.core.common.Format
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import com.oneclick.locationfinder.feature.customers.CustomerFormSheet
import com.oneclick.locationfinder.ui.strings.AppStrings
import java.util.Locale

/**
 * The post-capture naming sheet. It only ever opens AFTER the GPS fix has
 * been persisted as a durable draft (see MainViewModel.persistDraft), so
 * dismissing it never loses coordinates — the draft reappears under
 * "Add Customer Name" until named.
 */
@Composable
fun CaptureNameSheet(
    draft: CustomerLocationEntity,
    strings: AppStrings,
    locale: Locale,
    onDismiss: () -> Unit,
    onAdjustPin: (() -> Unit)? = null,
    highlightAdjustPin: Boolean = false,
    checkDuplicate: suspend (name: String) -> Boolean,
    onSave: suspend (name: String, notes: String, category: String, phone: String) -> Boolean,
) {
    val accuracyText = Format.accuracyUi(draft.accuracyMeters)
    val subline = buildList {
        add(Format.coordinatePair(draft.latitude, draft.longitude))
        if (accuracyText.isNotEmpty()) add("${strings.accuracyLabel}\u00A0$accuracyText")
        add(Format.dateTime(draft.createdAt, locale))
    }.joinToString(" · ")

    CustomerFormSheet(
        strings = strings,
        heading = strings.addCustomerName,
        subline = subline,
        initialName = draft.name,
        initialNotes = draft.notes,
        initialCategory = draft.category,
        initialAddress = null,
        initialPhone = draft.phone,
        onAdjustPin = onAdjustPin,
        highlightAdjustPin = highlightAdjustPin,
        onDismiss = onDismiss,
        checkDuplicate = checkDuplicate,
        onConfirm = { name, notes, category, _, phone -> onSave(name, notes, category, phone) },
    )
}
