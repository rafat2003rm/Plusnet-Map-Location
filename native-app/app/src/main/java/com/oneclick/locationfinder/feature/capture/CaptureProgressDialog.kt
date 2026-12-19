package com.oneclick.locationfinder.feature.capture

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.oneclick.locationfinder.app.CapturePhase
import com.oneclick.locationfinder.app.CaptureUiState
import com.oneclick.locationfinder.core.common.Format
import com.oneclick.locationfinder.core.location.AccuracyTier
import com.oneclick.locationfinder.core.location.AccuracyTierPolicy
import com.oneclick.locationfinder.ui.strings.AppStrings

@Composable
fun CaptureProgressDialog(
    state: CaptureUiState.Locating,
    strings: AppStrings,
    showWifiScanTip: Boolean = false,
    onOpenWifiScanSettings: () -> Unit = {},
    onUseCurrentFix: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
) {
    val accuracy = state.bestAccuracyMeters
    val tier = accuracy?.let { AccuracyTierPolicy.tier(it) }
    val bandContainer = when (tier) {
        null -> MaterialTheme.colorScheme.surfaceVariant
        AccuracyTier.HIGH -> MaterialTheme.colorScheme.primaryContainer
        AccuracyTier.FAIR -> MaterialTheme.colorScheme.tertiaryContainer
        AccuracyTier.INDOOR_DRIFT -> MaterialTheme.colorScheme.errorContainer
    }
    val bandContent = when (tier) {
        null -> MaterialTheme.colorScheme.onSurfaceVariant
        AccuracyTier.HIGH -> MaterialTheme.colorScheme.onPrimaryContainer
        AccuracyTier.FAIR -> MaterialTheme.colorScheme.onTertiaryContainer
        AccuracyTier.INDOOR_DRIFT -> MaterialTheme.colorScheme.onErrorContainer
    }
    val bandLabel = when (tier) {
        null -> strings.gpsSearching
        else -> strings.accuracyTierLabel(tier)
    }
    val activeStep = when (state.phase) {
        CapturePhase.ACQUIRING_SATELLITES -> 0
        CapturePhase.STABILIZING_PRECISION -> 1
        CapturePhase.LOCKED -> 2
    }
    val steps = listOf(
        strings.captureStepAcquiring,
        strings.captureStepStabilizing,
        strings.captureStepLocked,
    )

    AlertDialog(
        onDismissRequest = onCancel,
        icon = { CircularProgressIndicator() },
        title = { Text(strings.capturingLocation) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                steps.forEachIndexed { index, label ->
                    CaptureStepRow(
                        number = index + 1,
                        label = label,
                        complete = index < activeStep || state.phase == CapturePhase.LOCKED,
                        active = index == activeStep && state.phase != CapturePhase.LOCKED,
                    )
                    if (index < steps.lastIndex) Spacer(Modifier.height(8.dp))
                }
                Spacer(Modifier.height(12.dp))
                if (state.satellitesVisible != null) {
                    Text(
                        text = strings.satellitesLabel
                            .replace("{used}", (state.satellitesUsed ?: 0).toString())
                            .replace("{visible}", state.satellitesVisible.toString()),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = bandContainer,
                    contentColor = bandContent,
                ) {
                    Text(
                        text = bandLabel + accuracy?.let { " · ${Format.accuracyUi(it)}" }.orEmpty(),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
                if (state.acceptedSamples > 0) {
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(
                        progress = {
                            (state.acceptedSamples.toFloat() / state.targetSamples.coerceAtLeast(1))
                                .coerceIn(0f, 1f)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = strings.refiningPrecision
                            .replace("{n}", state.acceptedSamples.toString())
                            .replace("{m}", state.targetSamples.toString()),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.showIndoorFallback) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = strings.captureIndoorHint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (showWifiScanTip) {
                    Spacer(Modifier.height(12.dp))
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = strings.wifiScanLimitedTitle,
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = strings.wifiScanLimitedBody,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = onOpenWifiScanSettings,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(
                                    text = strings.openWifiScanSettings,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (state.showIndoorFallback) {
                Button(
                    onClick = if (state.canUseNow) onUseCurrentFix else onRetry,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        text = if (state.canUseNow) strings.useCurrentFixNow else strings.retry,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(strings.cancel)
            }
        },
    )
}

@Composable
private fun CaptureStepRow(
    number: Int,
    label: String,
    complete: Boolean,
    active: Boolean,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Surface(
            modifier = Modifier.size(24.dp),
            shape = CircleShape,
            color = when {
                complete -> MaterialTheme.colorScheme.primary
                active -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.surfaceVariant
            },
            contentColor = when {
                complete -> MaterialTheme.colorScheme.onPrimary
                active -> MaterialTheme.colorScheme.onPrimaryContainer
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
        ) {
            if (complete) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    modifier = Modifier.padding(4.dp),
                )
            } else {
                Text(
                    text = number.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (active || complete) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}
