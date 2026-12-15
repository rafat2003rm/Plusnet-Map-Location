package com.oneclick.locationfinder.feature.settings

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.unit.dp
import com.oneclick.locationfinder.BuildConfig
import com.oneclick.locationfinder.app.ImportPreview
import com.oneclick.locationfinder.app.MainViewModel
import com.oneclick.locationfinder.core.backup.BackupParseException
import com.oneclick.locationfinder.core.backup.ParsedBackup
import com.oneclick.locationfinder.core.common.Format
import com.oneclick.locationfinder.core.preferences.AppLanguage
import com.oneclick.locationfinder.core.preferences.ThemeMode
import com.oneclick.locationfinder.core.update.UpdateDecision
import com.oneclick.locationfinder.core.update.UpdateUiState
import com.oneclick.locationfinder.feature.update.updateErrorText
import com.oneclick.locationfinder.ui.components.SectionTitle
import com.oneclick.locationfinder.ui.strings.AppStrings
import com.oneclick.locationfinder.ui.strings.MessageKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings: Bangla/English language, light/dark/system theme, local backup
 * export (optional password encryption) and backup import with a validated
 * preview — including legacy v2 web-app backups for migration. Duplicate
 * records are always skipped; nothing on the device is ever overwritten.
 */
@Composable
fun SettingsScreen(
    strings: AppStrings,
    viewModel: MainViewModel,
    language: AppLanguage,
    themeMode: ThemeMode,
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
            pendingParsed = parsed
            importPreview = viewModel.previewImport(parsed)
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
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            input.bufferedReader(Charsets.UTF_8).readText()
                        } ?: throw BackupParseException("Could not read the selected file.")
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
        SectionTitle(strings.settingsLanguage)
        RadioRow(
            label = strings.languageBn,
            selected = language == AppLanguage.BANGLA,
            onClick = { viewModel.setLanguage(AppLanguage.BANGLA) },
        )
        RadioRow(
            label = strings.languageEn,
            selected = language == AppLanguage.ENGLISH,
            onClick = { viewModel.setLanguage(AppLanguage.ENGLISH) },
        )

        Spacer(Modifier.height(20.dp))
        SectionTitle(strings.settingsTheme)
        RadioRow(
            label = strings.themeSystem,
            selected = themeMode == ThemeMode.SYSTEM,
            onClick = { viewModel.setThemeMode(ThemeMode.SYSTEM) },
        )
        RadioRow(
            label = strings.themeLight,
            selected = themeMode == ThemeMode.LIGHT,
            onClick = { viewModel.setThemeMode(ThemeMode.LIGHT) },
        )
        RadioRow(
            label = strings.themeDark,
            selected = themeMode == ThemeMode.DARK,
            onClick = { viewModel.setThemeMode(ThemeMode.DARK) },
        )

        Spacer(Modifier.height(20.dp))
        SectionTitle(strings.backupTitle)
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    strings.backupDesc,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = { showExportPasswordDialog = true },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(strings.exportBackup)
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(strings.importBackup)
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        SectionTitle(strings.updateTitle)
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    "${strings.aboutVersion}: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = when {
                        updateState.isChecking -> strings.checkingForUpdates
                        updateState.decision == UpdateDecision.OPTIONAL_UPDATE_AVAILABLE &&
                            updateState.manifest != null -> strings.updateAvailableBody.replace(
                            "{v}",
                            updateState.manifest.latestVersionName,
                        )
                        updateState.error != null -> updateErrorText(
                            strings,
                            updateState.error,
                            mandatory = false,
                        )
                        else -> strings.upToDate
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onCheckForUpdates,
                    enabled = !updateState.isChecking,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(strings.checkForUpdates) }
            }
        }

        Spacer(Modifier.height(20.dp))
        SectionTitle(strings.aboutTitle)
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    "${strings.aboutVersion}: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.bodyLarge,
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
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(strings.aboutTitle)
                }
            }
        }
    }

    if (showExportPasswordDialog) {
        AlertDialog(
            onDismissRequest = { showExportPasswordDialog = false },
            title = { Text(strings.exportBackup) },
            text = {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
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
                Button(onClick = {
                    pendingExportPassword = if (exportUsePassword) exportPassword.trim() else null
                    showExportPasswordDialog = false
                    val name = "plusweb-location-backup-${Format.fileStamp(System.currentTimeMillis())}.json"
                    exportLauncher.launch(name)
                }) { Text(strings.exportBackup) }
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
            },
            title = { Text(strings.importPreviewTitle) },
            text = {
                Column {
                    Text(strings.importWillImport.replace("{n}", preview.willImport.toString()))
                    if (preview.duplicatesSkipped > 0) {
                        Spacer(Modifier.height(6.dp))
                        Text(strings.importDuplicates.replace("{n}", preview.duplicatesSkipped.toString()))
                    }
                    if (preview.invalidSkipped > 0) {
                        Spacer(Modifier.height(6.dp))
                        Text(strings.importInvalidSkipped.replace("{n}", preview.invalidSkipped.toString()))
                    }
                    if (preview.encrypted) {
                        Spacer(Modifier.height(6.dp))
                        Text(strings.importEncryptedNote)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val toImport = parsed
                    importPreview = null
                    pendingParsed = null
                    pendingImportContent = null
                    busy = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                viewModel.importBackup(toImport)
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
                }) { Text(strings.cancel) }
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

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
