package com.oneclick.locationfinder.feature.update

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.oneclick.locationfinder.core.update.UpdateError
import com.oneclick.locationfinder.core.update.UpdateUiState
import com.oneclick.locationfinder.ui.strings.AppStrings
import java.util.Locale

/** Shared update-UI pieces used by both the mandatory gate and the optional sheet. */

/** Localized, failure-kind-specific copy for an update error. */
fun updateErrorText(strings: AppStrings, error: UpdateError, mandatory: Boolean): String =
    when (error) {
        UpdateError.NETWORK_OFFLINE -> if (mandatory) {
            strings.updateOfflineBody
        } else {
            strings.updateErrorNetwork
        }
        UpdateError.HTTP_ERROR -> strings.updateErrorHttp
        UpdateError.TLS_ERROR -> strings.updateErrorTls
        UpdateError.MANIFEST_NOT_AVAILABLE -> strings.updateErrorManifestNotAvailable
        UpdateError.INVALID_MANIFEST -> strings.updateErrorInvalidManifest
        UpdateError.DOWNLOAD_FAILED -> strings.updateErrorDownload
        UpdateError.CHECKSUM_MISMATCH -> strings.updateErrorChecksum
        UpdateError.PACKAGE_MISMATCH -> strings.updateErrorPackage
        // Signing-cert mismatch STAYS blocked (never weakened) — but the copy
        // now explains the one-time debug/test → production migration path so
        // the first production install is guided, not a dead end (v3.2.4).
        UpdateError.SIGNATURE_MISMATCH -> strings.updateErrorSignatureMigration
        UpdateError.VERSION_TOO_LOW -> strings.updateErrorVersionTooLow
        UpdateError.INVALID_APK -> strings.updateErrorInvalidApk
        UpdateError.UNKNOWN -> strings.errorGeneric
    }

/**
 * Compact version-transition pill: `v3.2.2 → v3.3.0`. Used on both the
 * mandatory gate and the optional update sheet instead of raw label rows.
 */
@Composable
fun UpdateVersionPill(
    currentVersion: String,
    newVersion: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(percent = 50),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "v$currentVersion",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                modifier = Modifier
                    .padding(horizontal = 6.dp)
                    .size(14.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = "v$newVersion",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/**
 * Subtle, non-sensitive diagnostic line shown under error states
 * (exception class name or "HTTP <status>") so a real-device failure is
 * diagnosable instead of a blind "Something went wrong". Renders nothing
 * when there is no detail.
 */
@Composable
fun UpdateErrorDetail(detail: String?, modifier: Modifier = Modifier) {
    if (detail.isNullOrBlank()) return
    Text(
        text = detail,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

/** `"62% · 21.4 MB / 35.6 MB"` caption for the download progress row. */
internal fun downloadProgressCaption(state: UpdateUiState): String {
    val percent = state.downloadProgress?.let { "${(it.coerceIn(0f, 1f) * 100).toInt()}%" }
    val bytes = when {
        state.totalBytes > 0 -> "${formatMb(state.bytesDownloaded)} / ${formatMb(state.totalBytes)}"
        state.bytesDownloaded > 0 -> formatMb(state.bytesDownloaded)
        else -> null
    }
    return listOfNotNull(percent, bytes).joinToString(" · ")
}

private fun formatMb(bytes: Long): String =
    String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
