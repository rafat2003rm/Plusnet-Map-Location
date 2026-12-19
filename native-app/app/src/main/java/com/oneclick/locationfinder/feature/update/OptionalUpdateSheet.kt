package com.oneclick.locationfinder.feature.update

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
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
 * Non-blocking prompt for an optional newer release, as a Material 3
 * bottom sheet (v3.2.3): version-transition pill, structured changelog
 * card, byte-level progress, and full-width actions. "Later" skips this
 * exact version; downloading/verifying/installing happens in place and
 * can be cancelled while it is only an optional update.
 *
 * v3.3.7 audit M-8: swipe-down / outside-tap closes the sheet WITHOUT
 * recording a permanent skip — only the explicit "Later" button does.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OptionalUpdateSheet(
    strings: AppStrings,
    state: UpdateUiState,
    installedVersionName: String,
    onDownload: () -> Unit,
    onSkip: () -> Unit,
    onCancelDownload: () -> Unit,
    onDismissSheet: () -> Unit,
    onError: (MessageKey) -> Unit = {},
) {
    val manifest = state.manifest ?: return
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
    val canRequestInstalls = remember(state.verifiedApk, resumeTick) {
        installer.canRequestInstalls(context)
    }

    ModalBottomSheet(
        onDismissRequest = {
            // v3.3.7 audit M-8: swipe/outside-tap only closes the sheet
            // (cancelling an active download first, so no bytes keep
            // flowing). The permanent skip is written ONLY by the explicit
            // "Later" button below — never by a stray gesture.
            if (state.isDownloading) onCancelDownload()
            onDismissSheet()
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding(),
        ) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Image(
                    painter = painterResource(R.drawable.brand_logo),
                    contentDescription = null,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp)),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = strings.updateAvailableTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = strings.updateAvailableBody.replace("{v}", manifest.latestVersionName),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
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

            Spacer(Modifier.height(16.dp))
            when {
                state.isDownloading -> {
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
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!canRequestInstalls) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = strings.updateInstallPermissionBody,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = { installer.openInstallPermissionSettings(context, onError) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text(strings.openInstallSettings) }
                    }
                }
                state.error != null -> {
                    Text(
                        text = updateErrorText(strings, state.error, mandatory = false),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    UpdateErrorDetail(
                        detail = state.errorDetail,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            when {
                state.verifiedApk != null -> {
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
                state.isDownloading || state.isVerifying -> {
                    OutlinedButton(
                        onClick = onCancelDownload,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text(strings.cancel) }
                }
                else -> {
                    Button(
                        onClick = onDownload,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    ) {
                        Text(if (state.error != null) strings.retry else strings.updateNow)
                    }
                }
            }
            if (!state.isDownloading && !state.isVerifying) {
                Spacer(Modifier.height(8.dp))
                TextButton(
                    onClick = onSkip,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(strings.updateLater) }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
