package com.oneclick.locationfinder.feature.customers

import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import com.oneclick.locationfinder.app.DraftRefinementUi
import com.oneclick.locationfinder.core.common.Format
import com.oneclick.locationfinder.core.common.Validation
import com.oneclick.locationfinder.core.location.AccuracyTier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.oneclick.locationfinder.ui.strings.AppStrings
import kotlinx.coroutines.launch

/**
 * Native bottom-sheet form for naming/editing a customer. Used by the
 * capture flow (coordinates already persisted as a draft before this opens)
 * and by Saved-screen editing. [showAddress] distinguishes the two.
 *
 * [onConfirm] returns true when saved (sheet then dismisses); false keeps
 * the sheet open with a generic error. [checkDuplicate] powers the
 * same-coordinates+name confirmation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomerFormSheet(
    strings: AppStrings,
    heading: String,
    subline: String,
    initialName: String,
    initialNotes: String,
    initialCategory: String,
    initialAddress: String?,
    initialPhone: String = "",
    initialCustomerCode: String = "",
    initialFloorFlat: String = "",
    initialBoxInfo: String = "",
    initialPhotoPath: String = "",
    onSavePhoto: (suspend (Uri) -> String?)? = null,
    onDiscardPhoto: (String) -> Unit = {},
    onAdjustPin: (() -> Unit)? = null,
    highlightAdjustPin: Boolean = false,
    showRoofSnapPrompt: Boolean = false,
    onRoofSnap: (() -> Unit)? = null,
    accuracyTier: AccuracyTier? = null,
    refinement: DraftRefinementUi? = null,
    onSaveRequested: () -> Unit = {},
    onDismiss: () -> Unit,
    checkDuplicate: suspend (name: String, customerCode: String) -> Boolean,
    onConfirm: suspend (
        name: String,
        notes: String,
        category: String,
        address: String,
        phone: String,
        customerCode: String,
        floorFlat: String,
        boxInfo: String,
        photoPath: String,
    ) -> Boolean,
) {
    // Keyed on the initial values so reusing this sheet for a different
    // record (Home detail → Edit → another record) resets the fields
    // instead of showing the previous customer's text (v3.2.1 audit fix).
    // v3.3.12 audit STB-3: rememberSaveable keeps the same reset keys but
    // additionally survives configuration changes / process recreation, so
    // in-progress typing is never lost to a rotation. The photo staging
    // flags below stay plain `remember` on purpose: they track files staged
    // on disk for THIS sheet instance, and restoring a stale staged path
    // across a process death could double-discard an already-deleted file.
    var name by rememberSaveable(initialName) { mutableStateOf(initialName) }
    var notes by rememberSaveable(initialNotes) { mutableStateOf(initialNotes) }
    var category by rememberSaveable(initialCategory) { mutableStateOf(initialCategory) }
    var address by rememberSaveable(initialAddress) { mutableStateOf(initialAddress ?: "") }
    var phone by rememberSaveable(initialPhone) { mutableStateOf(initialPhone) }
    var customerCode by rememberSaveable(initialCustomerCode) { mutableStateOf(initialCustomerCode) }
    var floorFlat by rememberSaveable(initialFloorFlat) { mutableStateOf(initialFloorFlat) }
    var boxInfo by rememberSaveable(initialBoxInfo) { mutableStateOf(initialBoxInfo) }
    var photoPath by rememberSaveable(initialPhotoPath) { mutableStateOf(initialPhotoPath) }
    var stagedPhotoPath by remember { mutableStateOf("") }
    var photoCommitted by remember { mutableStateOf(false) }
    val currentStagedPhotoPath by rememberUpdatedState(stagedPhotoPath)
    val currentPhotoCommitted by rememberUpdatedState(photoCommitted)
    val currentDiscardPhoto by rememberUpdatedState(onDiscardPhoto)
    DisposableEffect(Unit) {
        onDispose {
            if (!currentPhotoCommitted && currentStagedPhotoPath.isNotBlank()) {
                currentDiscardPhoto(currentStagedPhotoPath)
            }
        }
    }
    var phoneError by remember { mutableStateOf(false) }
    var nameError by remember { mutableStateOf(false) }
    var customerCodeError by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf(false) }
    var showDuplicateDialog by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    suspend fun doSave() {
        saving = true
        val ok = onConfirm(
            name.trim(),
            notes,
            category,
            address,
            phone.trim(),
            customerCode.trim(),
            floorFlat.trim(),
            boxInfo.trim(),
            photoPath,
        )
        saving = false
        if (ok) {
            photoCommitted = true
            onDismiss()
        } else {
            saveError = true
        }
    }

    fun requestSave() {
        // v3.3.8: Save stops live draft refinement immediately.
        onSaveRequested()
        val trimmedCustomerCode = customerCode.trim()
        if (trimmedCustomerCode.isEmpty()) {
            customerCodeError = true
            return
        }
        // Optional phone: blank is fine; non-blank must pass the same rules
        // the repository enforces, so the error shows inline, not as a crash.
        val phoneValid = runCatching { Validation.validatePhone(phone) }.isSuccess
        if (!phoneValid) {
            phoneError = true
            return
        }
        phoneError = false
        customerCodeError = false
        saveError = false
        scope.launch {
            if (checkDuplicate(name.trim(), customerCode.trim())) {
                showDuplicateDialog = true
            } else {
                doSave()
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(heading, style = MaterialTheme.typography.titleLarge)
            if (subline.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    subline,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (refinement != null) {
                val currentAccuracyText = Format.accuracyUi(refinement.currentAccuracyMeters)
                val startingAccuracyText = Format.accuracyUi(refinement.startingAccuracyMeters)
                val showPill = if (refinement.locked) currentAccuracyText.isNotEmpty() else true
                if (showPill) {
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = if (refinement.locked) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                        contentColor = if (refinement.locked) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        },
                    ) {
                        Text(
                            text = if (refinement.locked) {
                                strings.refinementLocked(currentAccuracyText)
                            } else {
                                strings.refinementProgress(startingAccuracyText, currentAccuracyText)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }
            if (accuracyTier != null) {
                Spacer(Modifier.height(6.dp))
                val tierContainer = when (accuracyTier) {
                    AccuracyTier.HIGH -> MaterialTheme.colorScheme.primaryContainer
                    AccuracyTier.FAIR -> MaterialTheme.colorScheme.tertiaryContainer
                    AccuracyTier.INDOOR_DRIFT -> MaterialTheme.colorScheme.errorContainer
                }
                val tierContent = when (accuracyTier) {
                    AccuracyTier.HIGH -> MaterialTheme.colorScheme.onPrimaryContainer
                    AccuracyTier.FAIR -> MaterialTheme.colorScheme.onTertiaryContainer
                    AccuracyTier.INDOOR_DRIFT -> MaterialTheme.colorScheme.onErrorContainer
                }
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = tierContainer,
                    contentColor = tierContent,
                ) {
                    Text(
                        text = strings.accuracyTierLabel(accuracyTier),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))

            if (showRoofSnapPrompt && onRoofSnap != null) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = strings.roofSnapTitle,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = strings.roofSnapBody,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = onRoofSnap,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Place,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = strings.roofSnapAction,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            OutlinedTextField(
                value = customerCode,
                onValueChange = { customerCode = it },
                label = { Text(strings.customerCodeLabel) },
                placeholder = { Text(strings.customerCodeHint) },
                singleLine = true,
                isError = customerCodeError,
                supportingText = {
                    if (customerCodeError) {
                        Text(
                            strings.customerCodeRequiredError,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = name,
                onValueChange = {
                    name = it
                    nameError = false
                },
                label = { Text(strings.customerNameLabel) },
                placeholder = { Text(strings.customerNameHint) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = phone,
                onValueChange = {
                    // Live-sanitize: only phone characters survive typing/paste.
                    phone = Validation.sanitizePhone(it)
                    phoneError = false
                },
                label = { Text(strings.phoneOptional) },
                placeholder = { Text(strings.phoneHint) },
                singleLine = true,
                isError = phoneError,
                supportingText = {
                    if (phoneError) {
                        Text(
                            strings.phoneInvalidError,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = floorFlat,
                onValueChange = { floorFlat = it },
                label = { Text(strings.floorFlatOptional) },
                placeholder = { Text(strings.floorFlatHint) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = boxInfo,
                onValueChange = { boxInfo = it },
                label = { Text(strings.boxInfoOptional) },
                placeholder = { Text(strings.boxInfoHint) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))

            if (onSavePhoto != null) {
                CustomerPhotoEditor(
                    strings = strings,
                    photoPath = photoPath,
                    onPhotoPicked = { uri ->
                        onSavePhoto.invoke(uri)?.let { savedPath ->
                            if (stagedPhotoPath.isNotBlank()) {
                                onDiscardPhoto(stagedPhotoPath)
                            }
                            stagedPhotoPath = savedPath
                            photoPath = savedPath
                            photoCommitted = false
                        }
                    },
                    onRemovePhoto = {
                        if (stagedPhotoPath.isNotBlank()) {
                            onDiscardPhoto(stagedPhotoPath)
                            stagedPhotoPath = ""
                        }
                        photoPath = ""
                        photoCommitted = false
                    },
                )
                Spacer(Modifier.height(10.dp))
            }

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text(strings.notesOptional) },
                placeholder = { Text(strings.notesHint) },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = category,
                onValueChange = { category = it },
                label = { Text(strings.categoryOptional) },
                placeholder = { Text(strings.categoryHint) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            if (initialAddress != null) {
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text(strings.addressOptional) },
                    placeholder = { Text(strings.addressHint) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Satellite Pin-Adjust (v3.2.5): capture flow only — moves the
            // still-unnamed draft's coordinate; never offered when editing a
            // finalized record (coordinates are immutable after naming).
            if (onAdjustPin != null && !showRoofSnapPrompt) {
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onAdjustPin,
                    colors = if (highlightAdjustPin) {
                        ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    } else {
                        ButtonDefaults.outlinedButtonColors()
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Place,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (highlightAdjustPin) strings.adjustPinHighlighted else strings.adjustPinButton,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (saveError) {
                Spacer(Modifier.height(8.dp))
                Text(
                    strings.errorGeneric,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            Spacer(Modifier.height(20.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .heightIn(min = 48.dp),
                ) {
                    Text(strings.cancel, maxLines = 1, softWrap = false)
                }
                Spacer(Modifier.width(12.dp))
                Button(
                    onClick = ::requestSave,
                    enabled = !saving,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .heightIn(min = 48.dp),
                ) {
                    Text(strings.save, maxLines = 1, softWrap = false)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showDuplicateDialog) {
        AlertDialog(
            onDismissRequest = { showDuplicateDialog = false },
            title = { Text(strings.duplicateTitle) },
            text = { Text(strings.duplicateMessage) },
            confirmButton = {
                Button(onClick = {
                    showDuplicateDialog = false
                    scope.launch { doSave() }
                }) { Text(strings.saveAnyway) }
            },
            dismissButton = {
                OutlinedButton(onClick = { showDuplicateDialog = false }) {
                    Text(strings.cancel)
                }
            },
        )
    }
}
