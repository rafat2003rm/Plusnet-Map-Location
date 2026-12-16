package com.oneclick.locationfinder.core.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.annotation.SuppressLint
import androidx.core.content.FileProvider
import com.oneclick.locationfinder.ui.strings.MessageKey
import java.io.File

/**
 * Hands a *verified* APK to Android's official installer
 * (`android.content.pm.PackageInstaller` UI).
 *
 * A normal third-party app cannot silently install updates on ordinary
 * consumer devices: Android 8+ additionally requires the user to allow
 * installs from this app ([canRequestInstalls] /
 * [openInstallPermissionSettings]), and the system installer always asks
 * the user to confirm. A "forced" in-app update therefore means normal
 * app use stays blocked until the user completes this official,
 * user-approved install — never a bypass of Android installation security.
 */
class PackageInstaller {

    /** Android 8+ gate: may this app request installs from unknown sources? */
    fun canRequestInstalls(context: Context): Boolean =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            true
        } else {
            context.packageManager.canRequestPackageInstalls()
        }

    /** Guide the user to Settings → "Install unknown apps" for this app. */
    @SuppressLint("InlinedApi")
    fun openInstallPermissionSettings(
        context: Context,
        onError: (MessageKey) -> Unit = {},
    ) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false).let { opened ->
            if (opened) return
            // Fall back to the app-details screen, which links to the same toggle.
            val fallback = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val fallbackOpened = runCatching {
                context.startActivity(fallback)
                true
            }.getOrDefault(false)
            if (!fallbackOpened) onError(MessageKey.ERROR_INTENT_FAILED)
        }
    }

    /**
     * Open the system package installer for [apk] via a FileProvider URI.
     * Callers must have verified the file with [ApkVerifier] first.
     * Returns false (and logs) if the URI cannot be prepared or no system
     * installer activity handles the intent, rather than crashing the UI.
     */
    fun installApk(
        context: Context,
        apk: File,
        onError: (MessageKey) -> Unit = {},
    ): Boolean = runCatching {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apk,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.onFailure {
        UpdateLog.e("Unable to launch system package installer", it)
        onError(MessageKey.ERROR_INTENT_FAILED)
    }.getOrDefault(false)
}
