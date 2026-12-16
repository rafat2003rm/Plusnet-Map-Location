package com.oneclick.locationfinder.feature.update

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.oneclick.locationfinder.R
import com.oneclick.locationfinder.core.update.PackageInstaller
import com.oneclick.locationfinder.core.update.UpdateUiState
import com.oneclick.locationfinder.ui.components.UpdateChangelogCard
import com.oneclick.locationfinder.ui.strings.AppStrings
import com.oneclick.locationfinder.ui.strings.MessageKey

/**
 * Mandatory update gate: replaces the whole app UI (no navigation, no
 * dismiss, Back is blocked) while the installed build is below the
 * manifest's minimum supported version. The only way forward is the
 * official Android installer with a verified, correctly-signed APK.
 * All customer records stay untouched on the device throughout.
 *
 * v3.2.3 executive restyle: brand badge header, version-transition pill,
 * structured changelog card (parsed bullets), byte-level download
 * progress, and a subtle diagnostic line under error states.
 */
@Composable
fun MandatoryUpdateScreen(
    strings: AppStrings,
    state: UpdateUiState,
    installedVersionName: String,
    onDownload: () -> Unit,
    onRetry: () -> Unit,
    onError: (MessageKey) -> Unit = {},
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
            // This gate replaces the whole UI (no Scaffold), so it must
            // consume the system-bar insets itself — edge-to-edge content
            // otherwise draws under the status/navigation bars.
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Brand badge (owner-supplied v3.2.4 logo): crisp at any size, in
        // both themes, with an amber warning chip so the gate still reads urgent.
        Box(contentAlignment = Alignment.TopEnd) {
            Image(
                painter = painterResource(R.drawable.brand_logo),
                contentDescription = null,
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(16.dp)),
            )
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .background(MaterialTheme.colorScheme.tertiaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = strings.updateRequiredTitle,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = strings.updateRequiredBody,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )

        if (manifest != null) {
            Spacer(Modifier.height(16.dp))
            UpdateVersionPill(
                currentVersion = installedVersionName,
                newVersion = manifest.latestVersionName,
            )
            if (manifest.releaseNotes.isNotBlank()) {
                Spacer(Modifier.height(16.dp))
                UpdateChangelogCard(
                    title = strings.releaseNotesLabel,
                    notes = manifest.releaseNotes,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        Spacer(Modifier.height(24.dp))
        Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            when {
                state.isChecking && manifest == null -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator()
                        Spacer(Modifier.width(12.dp))
                        Text(text = strings.checkingForUpdates)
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
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = downloadProgressCaption(state),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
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
                        textAlign = TextAlign.Center,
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
                            onClick = { installer.openInstallPermissionSettings(context, onError) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text(strings.openInstallSettings) }
                        Spacer(Modifier.height(10.dp))
                    }
                    Button(
                        onClick = {
                            val verified: java.io.File? = state.verifiedApk
                            if (installer.canRequestInstalls(context) && verified != null) {
                                installer.installApk(context, verified, onError)
                            } else {
                                installer.openInstallPermissionSettings(context, onError)
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    ) { Text(strings.installUpdate) }
                }
                else -> {
                    state.error?.let { error ->
                        Text(
                            text = updateErrorText(strings, error, mandatory = true),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                        )
                        UpdateErrorDetail(
                            detail = state.errorDetail,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        Spacer(Modifier.height(14.dp))
                    }
                    Button(
                        onClick = onDownload,
                        enabled = manifest != null && !state.isChecking,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    ) {
                        Text(if (state.error != null) strings.retry else strings.downloadUpdate)
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onRetry,
                        enabled = !state.isChecking,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text(strings.checkForUpdates) }
                }
            }
        }
    }
}
