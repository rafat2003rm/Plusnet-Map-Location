package com.oneclick.locationfinder.feature.update

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.oneclick.locationfinder.core.update.PackageInstaller
import com.oneclick.locationfinder.core.update.UpdateError
import com.oneclick.locationfinder.core.update.UpdateUiState
import com.oneclick.locationfinder.ui.strings.AppStrings

/**
 * Mandatory update gate: replaces the whole app UI (no navigation, no
 * dismiss, Back is blocked) while the installed build is below the
 * manifest's minimum supported version. The only way forward is the
 * official Android installer with a verified, correctly-signed APK.
 * All customer records stay untouched on the device throughout.
 */
@Composable
fun MandatoryUpdateScreen(
    strings: AppStrings,
    state: UpdateUiState,
    installedVersionName: String,
    onDownload: () -> Unit,
    onRetry: () -> Unit,
) {
    BackHandler(enabled = true) { /* Mandatory gate: Back never dismisses. */ }

    val context = LocalContext.current
    val installer = remember { PackageInstaller() }
    var resumeTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // Recomputed after returning from system Settings (resumeTick changes).
    val canRequestInstalls = remember(state.verifiedApk, resumeTick) {
        installer.canRequestInstalls(context)
    }

    val manifest = state.manifest
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.Warning,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = strings.updateRequiredTitle,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = strings.updateRequiredBody,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(20.dp))
        if (manifest != null) {
            VersionLine(
                label = strings.currentVersionLabel,
                value = installedVersionName,
            )
            Spacer(Modifier.height(6.dp))
            VersionLine(
                label = strings.newVersionLabel,
                value = manifest.latestVersionName,
            )
            if (manifest.releaseNotes.isNotBlank()) {
                Spacer(Modifier.height(16.dp))
                Text(
                    text = strings.releaseNotesLabel,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = manifest.releaseNotes,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(24.dp))
        when {
            state.isChecking && manifest == null -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(0.dp))
                    Text(
                        text = strings.checkingForUpdates,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
            }
            state.isDownloading -> {
                Text(strings.downloadingUpdate)
                Spacer(Modifier.height(10.dp))
                val progress = state.downloadProgress
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("${(progress.coerceIn(0f, 1f) * 100).toInt()}%")
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
            state.isVerifying -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator()
                    Text(
                        text = strings.verifyingUpdate,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
            }
            state.verifiedApk != null -> {
                Text(
                    text = strings.updateReadyToInstall,
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (!canRequestInstalls) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = strings.updateInstallPermissionBody,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(14.dp))
                    OutlinedButton(
                        onClick = { installer.openInstallPermissionSettings(context) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(strings.openInstallSettings) }
                    Spacer(Modifier.height(10.dp))
                }
                Button(
                    onClick = {
                        val verified: java.io.File? = state.verifiedApk
                        if (installer.canRequestInstalls(context) && verified != null) {
                            installer.installApk(context, verified)
                        } else {
                            installer.openInstallPermissionSettings(context)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(strings.installUpdate) }
            }
            else -> {
                state.error?.let { error ->
                    Text(
                        text = updateErrorText(strings, error, mandatory = true),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(14.dp))
                }
                Button(
                    onClick = onDownload,
                    enabled = manifest != null && !state.isChecking,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (state.error != null) strings.retry else strings.downloadUpdate)
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onRetry,
                    enabled = !state.isChecking,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(strings.checkForUpdates) }
            }
        }
    }
}

/**
 * Non-blocking prompt for an optional newer release. "Later" skips this
 * exact version; downloading/verifying/installing happens in place and
 * can be cancelled while it is only an optional update.
 */
@Composable
fun OptionalUpdateDialog(
    strings: AppStrings,
    state: UpdateUiState,
    onDownload: () -> Unit,
    onSkip: () -> Unit,
    onCancelDownload: () -> Unit,
) {
    val manifest = state.manifest ?: return
    val context = LocalContext.current
    val installer = remember { PackageInstaller() }

    AlertDialog(
        onDismissRequest = {
            if (state.isDownloading) onCancelDownload() else onSkip()
        },
        title = { Text(strings.updateAvailableTitle) },
        text = {
            Column {
                Text(
                    strings.updateAvailableBody.replace(
                        "{v}",
                        manifest.latestVersionName,
                    ),
                )
                if (manifest.releaseNotes.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        manifest.releaseNotes.take(500),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                when {
                    state.isDownloading -> {
                        Spacer(Modifier.height(14.dp))
                        Text(strings.downloadingUpdate)
                        Spacer(Modifier.height(8.dp))
                        val progress = state.downloadProgress
                        if (progress != null) {
                            LinearProgressIndicator(
                                progress = { progress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                    state.isVerifying -> {
                        Spacer(Modifier.height(14.dp))
                        Text(strings.verifyingUpdate)
                    }
                    state.verifiedApk != null -> {
                        Spacer(Modifier.height(14.dp))
                        Text(strings.updateReadyToInstall)
                    }
                    state.error != null -> {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = updateErrorText(strings, state.error, mandatory = false),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        },
        confirmButton = {
            when {
                state.verifiedApk != null -> {
                    Button(onClick = {
                        val verified: java.io.File? = state.verifiedApk
                        if (installer.canRequestInstalls(context) && verified != null) {
                            installer.installApk(context, verified)
                        } else {
                            installer.openInstallPermissionSettings(context)
                        }
                    }) { Text(strings.installUpdate) }
                }
                state.isDownloading || state.isVerifying -> {
                    TextButton(onClick = onCancelDownload) { Text(strings.cancel) }
                }
                else -> {
                    Button(onClick = onDownload) {
                        Text(if (state.error != null) strings.retry else strings.updateNow)
                    }
                }
            }
        },
        dismissButton = {
            if (!state.isDownloading) {
                TextButton(onClick = onSkip) { Text(strings.updateLater) }
            }
        },
    )
}

@Composable
private fun VersionLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(end = 8.dp),
        )
        Text(text = value, style = MaterialTheme.typography.bodyLarge)
    }
}

fun updateErrorText(strings: AppStrings, error: UpdateError, mandatory: Boolean): String =
    when (error) {
        UpdateError.NETWORK_OFFLINE -> if (mandatory) {
            strings.updateOfflineBody
        } else {
            strings.updateErrorNetwork
        }
        UpdateError.INVALID_MANIFEST -> strings.updateErrorInvalidManifest
        UpdateError.DOWNLOAD_FAILED -> strings.updateErrorDownload
        UpdateError.CHECKSUM_MISMATCH -> strings.updateErrorChecksum
        UpdateError.PACKAGE_MISMATCH -> strings.updateErrorPackage
        UpdateError.SIGNATURE_MISMATCH -> strings.updateErrorSignature
        UpdateError.VERSION_TOO_LOW -> strings.updateErrorVersionTooLow
        UpdateError.INVALID_APK -> strings.updateErrorInvalidApk
        UpdateError.UNKNOWN -> strings.errorGeneric
    }
