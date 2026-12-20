package com.oneclick.locationfinder.feature.capture

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.oneclick.locationfinder.core.common.Format
import com.oneclick.locationfinder.ui.strings.AppStrings

/**
 * v3.3.10 Path B bounded precision-tighten card — deliberately plain and
 * calm: NO full-screen map, NO fly-in animation, NO raster tiles. It shows
 * the live tightening (`±13 m → ±6.2 m`) while the already-running
 * foreground hot-lock engine keeps improving the estimate, and locks the
 * instant the pinpoint rule is met (or the 5 s best-available cap). A
 * single Cancel button aborts; the draft is never half-written.
 */
@Composable
fun PinpointLockingCard(
    strings: AppStrings,
    startAccuracyMeters: Float?,
    currentAccuracyMeters: Float?,
    onCancel: () -> Unit,
) {
    val startText = Format.accuracyUi(startAccuracyMeters)
    val currentText = Format.accuracyUi(currentAccuracyMeters)
    val progressText = when {
        startText.isNotEmpty() && currentText.isNotEmpty() && startText != currentText ->
            strings.pinpointLockingProgress(startText, currentText)
        currentText.isNotEmpty() -> currentText
        else -> "—"
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.45f))
            // Swallow stray taps on the scrim so the tabs below cannot be
            // reached while the capture is locking (the card itself is a
            // child and keeps its own clicks). No ripple: the card is calm
            // and non-animated by design.
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = strings.pinpointLockingTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = progressText,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(18.dp))
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(strings.cancel, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}