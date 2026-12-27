package com.oneclick.locationfinder.feature.settings

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.oneclick.locationfinder.BuildConfig
import com.oneclick.locationfinder.app.ImportPreview
import com.oneclick.locationfinder.app.MainViewModel
import com.oneclick.locationfinder.core.backup.BackupCrypto
import com.oneclick.locationfinder.core.backup.BackupImportLimits
import com.oneclick.locationfinder.core.backup.BackupParseException
import com.oneclick.locationfinder.core.backup.CsvImporter
import com.oneclick.locationfinder.core.backup.ParsedBackup
import com.oneclick.locationfinder.core.common.Format
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import com.oneclick.locationfinder.core.preferences.AppLanguage
import com.oneclick.locationfinder.core.preferences.ThemeMode
import com.oneclick.locationfinder.core.update.UpdateDecision
import com.oneclick.locationfinder.core.update.UpdateUiState
import com.oneclick.locationfinder.feature.update.UpdateErrorDetail
import com.oneclick.locationfinder.feature.update.updateErrorText
import com.oneclick.locationfinder.ui.components.AppCard
import com.oneclick.locationfinder.ui.components.SectionTitle
import com.oneclick.locationfinder.ui.strings.AppStrings
import com.oneclick.locationfinder.ui.strings.MessageKey
import com.oneclick.locationfinder.ui.strings.csvInvalidSkipped
import com.oneclick.locationfinder.ui.strings.csvPreviewTitle
import com.oneclick.locationfinder.ui.strings.csvRowsFound
import com.oneclick.locationfinder.ui.strings.csvTooLarge
import com.oneclick.locationfinder.ui.strings.importCompleteTitle
import com.oneclick.locationfinder.ui.strings.importCsv
import com.oneclick.locationfinder.ui.strings.importCsvDesc
import com.oneclick.locationfinder.ui.strings.importDoneOk
import com.oneclick.locationfinder.ui.strings.importModeAddOnly
import com.oneclick.locationfinder.ui.strings.importModeSmartMerge
import com.oneclick.locationfinder.ui.strings.importModeSmartMergeFull
import com.oneclick.locationfinder.ui.strings.mergeSummary
import com.oneclick.locationfinder.ui.strings.teamSyncDesc
import com.oneclick.locationfinder.ui.strings.teamSyncTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** v3.3.13 backup import mode — Smart Merge is the team-sync default. */
private enum class BackupImportMode { SMART_MERGE, ADD_ONLY }

/** Parsed CSV awaiting confirmation: entities + honest counts + merge preview. */
private data class CsvPreviewState(
    val entities: List<CustomerLocationEntity>,
    val dataRows: Int,
    val invalidSkipped: Int,
    val mergePreview: MainViewModel.MergePreview,
)

/**
 * Settings: Bangla/English language, light/dark/system theme, local backup
 * export (optional password encryption) and backup import with a validated
 * preview — including legacy v2 web-app backups for migration. Duplicate
 * records are always skipped; nothing on the device is ever overwritten.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    strings: AppStrings,
    locale: Locale,
    viewModel: MainViewModel,
    language: AppLanguage,
    themeMode: ThemeMode,
    fastGpsPrewarm: Boolean,
    contentPadding: PaddingValues,
    updateState: UpdateUiState,
    onCheckForUpdates: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showExportPasswordDialog by remember { mutableStateOf(false) }
    var exportUsePassword by remember { mutableStateOf(false) }
    var exportPassword by remember { mutableStateOf("") }
    var pendingExportPassword by remember { mutableStateOf<String?>(null) }

    var pendingImportContent by remember { mutableStateOf<String?>(null) }
    var pendingParsed by remember { mutableStateOf<ParsedBackup?>(null) }
    var importPreview by remember { mutableStateOf<ImportPreview?>(null) }
    var showImportPasswordDialog by remember { mutableStateOf(false) }
    var importPassword by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    // v3.3.13 zero-server team sync: Smart Merge is the recommended default
    // import mode; Add-only keeps the legacy skip-duplicates behaviour.
    var importMode by remember { mutableStateOf(BackupImportMode.SMART_MERGE) }
    var mergePreview by remember { mutableStateOf<MainViewModel.MergePreview?>(null) }
    var mergeResult by remember { mutableStateOf<MainViewModel.MergePreview?>(null) }

    // v3.3.13 bulk CSV (Excel) import flow.
    var csvPreview by remember { mutableStateOf<CsvPreviewState?>(null) }
    var csvResult by remember { mutableStateOf<MainViewModel.MergePreview?>(null) }
    var csvError by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                try {
                    val json = withContext(Dispatchers.IO) {
                        viewModel.buildBackupJsonAsync(pendingExportPassword)
                    }
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(json.toByteArray(Charsets.UTF_8))
                        }
                    }
                    viewModel.emitMessage(MessageKey.BACKUP_DONE)
                } catch (e: Exception) {
                    viewModel.emitMessage(MessageKey.ERROR_GENERIC)
                } finally {
                    busy = false
                }
            }
        }
    }

    fun showParsed(parsed: ParsedBackup) {
        scope.launch {
            // Both previews computed before any state is set, so the dialog
            // never renders half-ready (Smart Merge default + Add-only).
            val legacyPreview = viewModel.previewImport(parsed)
            val smartPreview = viewModel.previewSmartMerge(
                parsed.locations.map { it.toEntity() },
            )
            pendingParsed = parsed
            importPreview = legacyPreview
            mergePreview = smartPreview
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                try {
                    val content = withContext(Dispatchers.IO) {
                        readBackupImportBounded(context, uri)
                    }
                    pendingImportContent = content
                    try {
                        val parsed = withContext(Dispatchers.IO) {
                            viewModel.parseBackup(content, null)
                        }
                        showParsed(parsed)
                    } catch (e: BackupParseException) {
                        if (e.message?.contains("password", ignoreCase = true) == true) {
                            showImportPasswordDialog = true
                        } else {
                            errorMessage = e.message ?: strings.errorGeneric
                        }
                    }
                } catch (e: BackupParseException) {
                    errorMessage = e.message ?: strings.errorGeneric
                } catch (e: Exception) {
                    errorMessage = strings.errorGeneric
                } finally {
                    busy = false
                }
            }
        }
    }

    // v3.3.13: bulk CSV (Excel) import — same bounded-read hardening as the
    // backup import (50 MB declared SIZE + streamed byte cap), pure RFC 4180
    // parse, honest invalid-row count, then the Smart Merge preview.
    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                try {
                    val content = withContext(Dispatchers.IO) {
                        readCsvImportBounded(context, uri)
                    }
                    val parsed = withContext(Dispatchers.IO) {
                        CsvImporter.parse(content)
                    }
                    val merge = viewModel.previewSmartMerge(parsed.entities)
                    csvPreview = CsvPreviewState(
                        entities = parsed.entities,
                        dataRows = parsed.dataRows,
                        invalidSkipped = parsed.invalidSkipped,
                        mergePreview = merge,
                    )
                } catch (e: CsvOversizeException) {
                    csvError = strings.csvTooLarge
                } catch (e: CsvImporter.CsvParseException) {
                    csvError = e.message ?: strings.errorGeneric
                } catch (e: Exception) {
                    csvError = strings.errorGeneric
                } finally {
                    busy = false
                }
            }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                start = 16.dp,
                end = 16.dp,
                top = contentPadding.calculateTopPadding() + 12.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp,
            ),
    ) {
        // Appearance (theme) — grouped card with a Material 3 segmented
        // selector. SYSTEM is the stored default (AppPreferences), so a
        // fresh install follows the device Light/Dark setting; Light/Dark
        // are manual overrides. No loose radio rows (v3.2.2).
        SectionTitle(strings.settingsTheme)
        AppCard {
            Text(
                strings.themeSystemHint,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                val themeOptions = listOf(
                    ThemeMode.SYSTEM to strings.themeSystem,
                    ThemeMode.LIGHT to strings.themeLight,
                    ThemeMode.DARK to strings.themeDark,
                )
                themeOptions.forEachIndexed { index, (mode, label) ->
                    SegmentedButton(
                        selected = themeMode == mode,
                        onClick = { viewModel.setThemeMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = themeOptions.size,
                        ),
                        label = {
                            Text(
                                label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        // Foreground-only GNSS pre-warm (v3.2.5): runs strictly between
        // ON_RESUME/ON_PAUSE while the app is on screen — never background.
        SectionTitle(strings.fastGpsPrewarmTitle)
        AppCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = strings.fastGpsPrewarmTitle,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = strings.fastGpsPrewarmDesc,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = fastGpsPrewarm,
                    onCheckedChange = { viewModel.setFastGpsPrewarm(it) },
                )
            }
        }

        Spacer(Modifier.height(20.dp))
        SectionTitle(strings.settingsLanguage)
        AppCard {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                val languageOptions = listOf(
                    AppLanguage.BANGLA to strings.languageBn,
                    AppLanguage.ENGLISH to strings.languageEn,
                )
                languageOptions.forEachIndexed { index, (code, label) ->
                    SegmentedButton(
                        selected = language == code,
                        onClick = { viewModel.setLanguage(code) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = languageOptions.size,
                        ),
                        label = {
                            Text(
                                label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        SectionTitle(strings.backupTitle)
        AppCard {
            Text(
                strings.backupDesc,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // v3.3.7 audit H-2: honest photo-exclusion notice — backups are
            // lightweight JSON-only by design (photos stay on the device).
            Spacer(Modifier.height(6.dp))
            Text(
                strings.backupPhotoNote,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = { showExportPasswordDialog = true },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(strings.exportBackup)
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(strings.importBackup)
            }
        }

        Spacer(Modifier.height(20.dp))
        // v3.3.13 zero-server team sync: bulk CSV (Excel) import merged
        // through CustomerMergePolicy — never duplicates a PPPoE ID.
        SectionTitle(strings.teamSyncTitle)
        AppCard {
            Text(
                strings.teamSyncDesc,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            OutlinedButton(
                onClick = {
                    csvLauncher.launch(
                        arrayOf(
                            "text/csv",
                            "text/plain",
                            "application/octet-stream",
                            "*/*",
                        ),
                    )
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(strings.importCsv)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                strings.importCsvDesc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(20.dp))
        SectionTitle(strings.updateTitle)
        AppCard {
            // Status only here — the app's own build metadata lives once in
            // the About card below. Priority: checking > optional-available >
            // clean up-to-date (valid manifest, incl. placeholder) > classified
            // error > neutral prompt before the first check completes.
            val isUpToDate = updateState.decision == UpdateDecision.UP_TO_DATE &&
                updateState.manifest != null &&
                !updateState.isChecking
            when {
                updateState.isChecking -> {
                    Text(
                        text = strings.checkingForUpdates,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                updateState.decision == UpdateDecision.OPTIONAL_UPDATE_AVAILABLE &&
                    updateState.manifest != null -> {
                    Text(
                        text = strings.updateAvailableBody.replace(
                            "{v}",
                            updateState.manifest.latestVersionName,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                isUpToDate -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = strings.upToDateVersion.replace("{v}", BuildConfig.VERSION_NAME),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                updateState.error != null -> {
                    Text(
                        text = updateErrorText(strings, updateState.error, mandatory = false),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    UpdateErrorDetail(
                        detail = updateState.errorDetail,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                else -> {
                    Text(
                        text = strings.updateStatusPrompt,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (updateState.lastCheckedAtMs > 0L && !updateState.isChecking) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = strings.lastCheckedLabel.replace(
                        "{t}",
                        Format.dateTime(updateState.lastCheckedAtMs, locale),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(14.dp))
            OutlinedButton(
                onClick = onCheckForUpdates,
                enabled = !updateState.isChecking,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                if (updateState.isChecking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(10.dp))
                }
                Text(strings.checkForUpdates)
            }

            // Notification permission row (Android 13+)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                val notificationManager = com.oneclick.locationfinder.core.update.UpdateNotificationManager(context, strings)
                val hasPermission = notificationManager.hasNotificationPermission()
                if (!hasPermission) {
                    Spacer(Modifier.height(14.dp))
                    OutlinedButton(
                        onClick = {
                            notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(strings.enableUpdateNotifications)
                    }
                } else {
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = strings.updateNotificationsEnabled,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        SectionTitle(strings.aboutTitle)
        AppCard {
            Text(
                "${strings.aboutVersion}: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "${strings.aboutPackage}: ${context.packageName}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                strings.privacyNote,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            OutlinedButton(
                onClick = onOpenAbout,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(strings.aboutTitle)
            }
        }
    }

    if (showExportPasswordDialog) {
        AlertDialog(
            onDismissRequest = { showExportPasswordDialog = false },
            title = { Text(strings.exportBackup) },
            text = {
                Column {
                    // v3.3.7 audit H-2: repeat the photo-exclusion notice at
                    // the moment of export confirmation.
                    Text(
                        strings.backupPhotoNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { exportUsePassword = !exportUsePassword },
                    ) {
                        Switch(
                            checked = exportUsePassword,
                            onCheckedChange = { exportUsePassword = it },
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(strings.usePassword)
                    }
                    if (exportUsePassword) {
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = exportPassword,
                            onValueChange = { exportPassword = it },
                            label = { Text(strings.backupPasswordLabel) },
                            supportingText = { Text(strings.backupPasswordHint) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                // v3.3.12 audit SEC-1: NEW backup encryption requires at least
                // BackupCrypto.MIN_PASSWORD_LENGTH characters; the field hint
                // states the minimum, so the disabled confirm is never a
                // mystery. Decryption/import stays compatible with older
                // (shorter-password) backups — this gate only blocks export.
                val passwordTooShort = exportUsePassword &&
                    exportPassword.trim().length < BackupCrypto.MIN_PASSWORD_LENGTH
                Button(
                    onClick = {
                        pendingExportPassword = if (exportUsePassword) exportPassword.trim() else null
                        showExportPasswordDialog = false
                        val name = "plusweb-location-backup-${Format.fileStamp(System.currentTimeMillis())}.json"
                        exportLauncher.launch(name)
                    },
                    enabled = !passwordTooShort,
                ) { Text(strings.exportBackup) }
            },
            dismissButton = {
                TextButton(onClick = { showExportPasswordDialog = false }) {
                    Text(strings.cancel)
                }
            },
        )
    }

    if (showImportPasswordDialog) {
        AlertDialog(
            onDismissRequest = { showImportPasswordDialog = false },
            title = { Text(strings.importBackup) },
            text = {
                Column {
                    Text(strings.importEncryptedNote)
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = importPassword,
                        onValueChange = { importPassword = it },
                        label = { Text(strings.backupPasswordLabel) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val content = pendingImportContent
                    val password = importPassword
                    showImportPasswordDialog = false
                    if (content != null) {
                        busy = true
                        scope.launch {
                            try {
                                val parsed = withContext(Dispatchers.IO) {
                                    viewModel.parseBackup(content, password)
                                }
                                showParsed(parsed)
                            } catch (e: BackupParseException) {
                                errorMessage = e.message ?: strings.errorGeneric
                            } finally {
                                busy = false
                            }
                        }
                    }
                }) { Text(strings.importConfirm) }
            },
            dismissButton = {
                TextButton(onClick = { showImportPasswordDialog = false }) {
                    Text(strings.cancel)
                }
            },
        )
    }

    val preview = importPreview
    val parsed = pendingParsed
    if (preview != null && parsed != null) {
        AlertDialog(
            onDismissRequest = {
                importPreview = null
                pendingParsed = null
                pendingImportContent = null
                // Next import starts from the recommended default again.
                importMode = BackupImportMode.SMART_MERGE
            },
            title = { Text(strings.importPreviewTitle) },
            text = {
                Column {
                    // v3.3.13: Smart Merge (recommended for team sync) is the
                    // default; Add-only keeps the legacy skip-duplicates mode.
                    Text(
                        strings.importModeSmartMergeFull,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(8.dp))
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = importMode == BackupImportMode.SMART_MERGE,
                            onClick = { importMode = BackupImportMode.SMART_MERGE },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            label = {
                                Text(strings.importModeSmartMerge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                        )
                        SegmentedButton(
                            selected = importMode == BackupImportMode.ADD_ONLY,
                            onClick = { importMode = BackupImportMode.ADD_ONLY },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            label = {
                                Text(strings.importModeAddOnly, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    when (importMode) {
                        BackupImportMode.SMART_MERGE -> {
                            val smart = mergePreview
                            if (smart != null) {
                                Text(strings.mergeSummary(smart.inserted, smart.merged, smart.unchanged))
                            }
                            if (preview.invalidSkipped > 0) {
                                Spacer(Modifier.height(6.dp))
                                Text(strings.importInvalidSkipped.replace("{n}", preview.invalidSkipped.toString()))
                            }
                        }
                        BackupImportMode.ADD_ONLY -> {
                            Text(strings.importWillImport.replace("{n}", preview.willImport.toString()))
                            if (preview.duplicatesSkipped > 0) {
                                Spacer(Modifier.height(6.dp))
                                Text(strings.importDuplicates.replace("{n}", preview.duplicatesSkipped.toString()))
                            }
                            if (preview.invalidSkipped > 0) {
                                Spacer(Modifier.height(6.dp))
                                Text(strings.importInvalidSkipped.replace("{n}", preview.invalidSkipped.toString()))
                            }
                        }
                    }
                    if (preview.encrypted) {
                        Spacer(Modifier.height(6.dp))
                        Text(strings.importEncryptedNote)
                    }
                    // v3.3.7 audit H-2: set expectations before import — the
                    // backup file never carries gate/pole photos.
                    Spacer(Modifier.height(6.dp))
                    Text(
                        strings.backupPhotoNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val toImport = parsed
                    val mode = importMode
                    importPreview = null
                    pendingParsed = null
                    pendingImportContent = null
                    importMode = BackupImportMode.SMART_MERGE
                    busy = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                if (mode == BackupImportMode.SMART_MERGE) {
                                    val result = viewModel.applySmartMerge(
                                        toImport.locations.map { it.toEntity() },
                                    )
                                    mergeResult = result
                                } else {
                                    viewModel.importBackup(toImport)
                                }
                            }
                        } catch (e: Exception) {
                            viewModel.emitMessage(MessageKey.ERROR_GENERIC)
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(strings.importConfirm) }
            },
            dismissButton = {
                TextButton(onClick = {
                    importPreview = null
                    pendingParsed = null
                    pendingImportContent = null
                    importMode = BackupImportMode.SMART_MERGE
                }) { Text(strings.cancel) }
            },
        )
    }

    // v3.3.13: applied Smart Merge result for a backup import.
    mergeResult?.let { result ->
        AlertDialog(
            onDismissRequest = { mergeResult = null },
            title = { Text(strings.importCompleteTitle) },
            text = { Text(strings.mergeSummary(result.inserted, result.merged, result.unchanged)) },
            confirmButton = {
                TextButton(onClick = { mergeResult = null }) { Text(strings.importDoneOk) }
            },
        )
    }

    // v3.3.13: CSV import preview + result + error dialogs.
    val csv = csvPreview
    if (csv != null) {
        AlertDialog(
            onDismissRequest = { csvPreview = null },
            title = { Text(strings.csvPreviewTitle) },
            text = {
                Column {
                    Text(strings.csvRowsFound(csv.dataRows))
                    if (csv.invalidSkipped > 0) {
                        Spacer(Modifier.height(6.dp))
                        Text(strings.csvInvalidSkipped(csv.invalidSkipped))
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        strings.mergeSummary(
                            csv.mergePreview.inserted,
                            csv.mergePreview.merged,
                            csv.mergePreview.unchanged,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val toImport = csv.entities
                    csvPreview = null
                    busy = true
                    scope.launch {
                        try {
                            val result = viewModel.applySmartMerge(toImport)
                            csvResult = result
                        } catch (e: Exception) {
                            viewModel.emitMessage(MessageKey.ERROR_GENERIC)
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(strings.importConfirm) }
            },
            dismissButton = {
                TextButton(onClick = { csvPreview = null }) { Text(strings.cancel) }
            },
        )
    }

    csvResult?.let { result ->
        AlertDialog(
            onDismissRequest = { csvResult = null },
            title = { Text(strings.importCompleteTitle) },
            text = {
                Text(
                    strings.mergeSummary(result.inserted, result.merged, result.unchanged),
                )
            },
            confirmButton = {
                TextButton(onClick = { csvResult = null }) { Text(strings.importDoneOk) }
            },
        )
    }

    csvError?.let { message ->
        AlertDialog(
            onDismissRequest = { csvError = null },
            title = { Text(strings.importCsv) },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { csvError = null }) { Text(strings.cancel) }
            },
        )
    }

    errorMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { errorMessage = null },
            title = { Text(strings.errorGeneric) },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { errorMessage = null }) { Text(strings.cancel) }
            },
        )
    }
}

/**
 * v3.3.12 audit STB-2: bounded backup-import read. Runs on IO: first
 * rejects an oversized file when the SAF provider honestly advertises
 * [OpenableColumns.SIZE], then streams the bytes through
 * [BackupImportLimits.readBoundedUtf8] so a lying/absent size still cannot
 * force a full UTF-16 String allocation beyond the cap. Oversized files
 * surface a clean [BackupParseException] message instead of risking an OOM
 * on 2–3 GB low-end phones.
 */
private fun readBackupImportBounded(context: Context, uri: Uri): String {
    val declaredSize = runCatching {
        context.contentResolver
            .query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
            }
    }.getOrNull()
    if (!BackupImportLimits.declaredSizeAllowed(declaredSize)) {
        throw BackupParseException(BackupImportLimits.oversizeMessage())
    }
    return context.contentResolver.openInputStream(uri)?.use { input ->
        BackupImportLimits.readBoundedUtf8(input)
    } ?: throw BackupParseException("Could not read the selected file.")
}

/** v3.3.13: CSV exceeded the 50 MB cap (the caller shows the localized message). */
private class CsvOversizeException : Exception("CSV file exceeds the import size cap")

/**
 * v3.3.13: bounded CSV-import read — the same STB-2 hardening as the backup
 * import: first rejects an oversized file when the SAF provider honestly
 * advertises [OpenableColumns.SIZE], then counts streamed bytes through
 * [BackupImportLimits.readBoundedUtf8] so a lying/absent size still cannot
 * force a full UTF-16 allocation beyond the 50 MB cap before parsing.
 */
private fun readCsvImportBounded(context: Context, uri: Uri): String {
    val declaredSize = runCatching {
        context.contentResolver
            .query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
            }
    }.getOrNull()
    if (!BackupImportLimits.declaredSizeAllowed(declaredSize)) {
        throw CsvOversizeException()
    }
    val input = context.contentResolver.openInputStream(uri)
        ?: throw CsvImporter.CsvParseException("Could not read the selected file.")
    return input.use {
        try {
            BackupImportLimits.readBoundedUtf8(it)
        } catch (e: BackupParseException) {
            // The streamed byte counter caught a lying/absent declared size.
            throw CsvOversizeException()
        }
    }
}
