package com.oneclick.locationfinder.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.oneclick.locationfinder.ui.components.AppCard
import com.oneclick.locationfinder.ui.components.StatCard
import com.oneclick.locationfinder.ui.strings.AppStrings
import com.oneclick.locationfinder.ui.strings.pasteLinkAction

/**
 * Compact Home capture hero + 3 KPI counters (v3.2.3 redesign, v3.3.10
 * honest hot-lock pill):
 * - Zero duplicate brand header ("Plusweb Location" lives once in the TopAppBar).
 * - Sleek inline GPS status badge: while the foreground hot-lock engine
 *   warms it reports the truth — "Warming GPS… ±14.2 m (4 sats)" — and the
 *   instant the buffer converges it turns green: "✓ Pinpoint Ready ·
 *   ±4.6 m (11 sats)". Warning pill when permission/location is off.
 * - Balanced 3-up KPI row (Total saved / Today / Name pending).
 */
@Composable
internal fun HomeCaptureHero(
    strings: AppStrings,
    isLocating: Boolean,
    hasPermission: Boolean,
    locationOn: Boolean,
    hotLockRunning: Boolean,
    pinpointAccuracyMeters: Float?,
    pinpointSatellitesUsed: Int?,
    pinpointReady: Boolean,
    totalCount: Int,
    todayCount: Int,
    pendingCount: Int,
    onCaptureClick: () -> Unit,
    onAddByLinkClick: () -> Unit,
) {
    val gpsReady = hasPermission && locationOn && !isLocating
    val gpsWarning = !isLocating && (!hasPermission || !locationOn)
    // v3.3.10: while the foreground hot-lock engine runs on this tab the
    // badge tells the truth — "Warming GPS…" until the buffer converges,
    // then the green "✓ Pinpoint Ready" pill. The generic "GPS ready"
    // badge remains only for the rare engine-less case.
    val showPinpointPill = gpsReady && hotLockRunning
    val pinpointLocked = showPinpointPill && pinpointReady

    val badgeContainer = when {
        pinpointLocked -> MaterialTheme.colorScheme.primaryContainer
        showPinpointPill -> MaterialTheme.colorScheme.secondaryContainer
        gpsReady -> MaterialTheme.colorScheme.primaryContainer
        gpsWarning -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val badgeContent = when {
        pinpointLocked -> MaterialTheme.colorScheme.onPrimaryContainer
        showPinpointPill -> MaterialTheme.colorScheme.onSecondaryContainer
        gpsReady -> MaterialTheme.colorScheme.onPrimaryContainer
        gpsWarning -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    val satellitesText = pinpointSatellitesUsed?.toString()
    val statusText = when {
        isLocating -> strings.gpsSearching
        !hasPermission -> strings.noPermissionShort
        !locationOn -> strings.gpsOffShort
        pinpointLocked -> strings.gpsPinpointReady(
            com.oneclick.locationfinder.core.common.Format.accuracyUi(pinpointAccuracyMeters),
            satellitesText,
        )
        showPinpointPill -> strings.gpsWarming(
            com.oneclick.locationfinder.core.common.Format.accuracyUi(pinpointAccuracyMeters),
            satellitesText,
        )
        else -> strings.gpsReady
    }

    AppCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        // Sleek inline GPS status badge
        Surface(
            shape = RoundedCornerShape(percent = 50),
            color = badgeContainer,
            contentColor = badgeContent,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    isLocating || showPinpointPill && !pinpointLocked -> CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = badgeContent,
                    )
                    gpsReady -> Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                    else -> Icon(
                        imageVector = Icons.Filled.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        // THE one-tap action — immediately reachable, thumb-sized.
        Button(
            onClick = onCaptureClick,
            enabled = !isLocating,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp),
            shape = RoundedCornerShape(16.dp),
        ) {
            if (isLocating) {
                CircularProgressIndicator(
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.5.dp,
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.Place,
                    contentDescription = null,
                    modifier = Modifier.size(26.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = if (isLocating) strings.capturingLocation else strings.captureLocation,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // v3.3.13: compact secondary action right below Capture — add a
        // pinpoint from a Google Maps link / raw coords / shared text.
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = onAddByLinkClick,
            enabled = !isLocating,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            shape = RoundedCornerShape(14.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.LocationOn,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = strings.pasteLinkAction,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(Modifier.height(16.dp))

        // 3 KPI counters
        Row(modifier = Modifier.fillMaxWidth()) {
            StatCard(
                value = totalCount.toString(),
                label = strings.totalSaved,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            StatCard(
                value = todayCount.toString(),
                label = strings.todaysCaptures,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            StatCard(
                value = pendingCount.toString(),
                label = strings.pendingNames,
                modifier = Modifier.weight(1f),
                containerColor = if (pendingCount > 0) {
                    MaterialTheme.colorScheme.tertiaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
            )
        }
    }
}
