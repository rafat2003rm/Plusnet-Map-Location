package com.oneclick.locationfinder.core.update

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.security.MessageDigest

sealed interface VerificationResult {
    data object Ok : VerificationResult
    data class Failed(val error: UpdateError) : VerificationResult
}

/**
 * Verifies a downloaded APK *before* the system installer is ever invoked.
 * Every check must pass or the file is rejected and never opened:
 *
 * 1. SHA-256 of the file equals the manifest checksum.
 * 2. APK package id equals this application id.
 * 3. APK versionCode is at least the manifest's latestVersionCode.
 * 4. APK signing certificate fingerprint equals the *currently installed*
 *    app's certificate — i.e. the update must be signed by the same
 *    identity as the running app (Android also enforces this for
 *    upgrades; checking here gives a clear, honest error for the
 *    one-time debug-to-release signing migration, see RELEASE_GUIDE.md).
 *
 * The hash/fingerprint helpers are pure JVM logic and unit-tested.
 */
object ApkVerifier {

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun normalizeFingerprint(fingerprint: String): String =
        fingerprint.replace(":", "").replace(" ", "").lowercase()

    fun fingerprintsMatch(a: String, b: String): Boolean =
        normalizeFingerprint(a) == normalizeFingerprint(b)

    fun verifyDownloadedApk(
        context: Context,
        apk: File,
        manifest: UpdateManifest,
    ): VerificationResult {
        // The all-zero placeholder checksum can never be a real release:
        // reject before any other check so it can never verify by accident.
        if (UpdateManifestParser.isPlaceholder(manifest)) {
            return VerificationResult.Failed(UpdateError.INVALID_MANIFEST)
        }
        if (!apk.exists() || apk.length() <= 0L) {
            return VerificationResult.Failed(UpdateError.INVALID_APK)
        }
        val actualSha = try {
            sha256Hex(apk)
        } catch (e: Exception) {
            return VerificationResult.Failed(UpdateError.INVALID_APK)
        }
        if (!actualSha.equals(manifest.sha256, ignoreCase = true)) {
            return VerificationResult.Failed(UpdateError.CHECKSUM_MISMATCH)
        }

        val packageManager = context.packageManager
        val archiveInfo = packageArchiveInfo(packageManager, apk.absolutePath)
            ?: return VerificationResult.Failed(UpdateError.INVALID_APK)
        if (archiveInfo.packageName != UpdateManifestParser.EXPECTED_APPLICATION_ID) {
            return VerificationResult.Failed(UpdateError.PACKAGE_MISMATCH)
        }
        val apkVersionCode = versionCodeOf(archiveInfo)
        if (apkVersionCode < manifest.latestVersionCode) {
            return VerificationResult.Failed(UpdateError.VERSION_TOO_LOW)
        }

        val apkCert = signingCertificateSha256Hex(archiveInfo)
            ?: return VerificationResult.Failed(UpdateError.SIGNATURE_MISMATCH)
        val installedCert = installedAppCertificateSha256Hex(context)
        if (installedCert != null && !fingerprintsMatch(apkCert, installedCert)) {
            return VerificationResult.Failed(UpdateError.SIGNATURE_MISMATCH)
        }
        return VerificationResult.Ok
    }

    @SuppressLint("WrongConstant")
    @Suppress("DEPRECATION")
    private fun packageArchiveInfo(packageManager: PackageManager, path: String): PackageInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packageManager.getPackageArchiveInfo(path, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            packageManager.getPackageArchiveInfo(path, PackageManager.GET_SIGNATURES)
        }

    @SuppressLint("WrongConstant")
    @Suppress("DEPRECATION")
    private fun installedPackageInfo(context: Context): PackageInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.GET_SIGNING_CERTIFICATES,
            )
        } else {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
        }

    @Suppress("DEPRECATION")
    private fun versionCodeOf(info: PackageInfo): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode.toInt()
        } else {
            info.versionCode
        }

    /** SHA-256 hex of the first signing certificate, or null if unsigned/unreadable. */
    @Suppress("DEPRECATION")
    fun signingCertificateSha256Hex(info: PackageInfo): String? {
        val certificateBytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signers = info.signingInfo?.apkContentsSigners
            signers?.firstOrNull()?.toByteArray()
        } else {
            info.signatures?.firstOrNull()?.toByteArray()
        }
        return certificateBytes?.let { sha256Hex(it) }
    }

    fun installedAppCertificateSha256Hex(context: Context): String? =
        installedPackageInfo(context)?.let { signingCertificateSha256Hex(it) }
}
