package com.oneclick.locationfinder.core.update

/** What the updater decided for the installed build. */
enum class UpdateDecision {
    /** Installed build is current (or newer than the manifest — never downgrade). */
    UP_TO_DATE,

    /** A newer release exists; the user may install it or skip this version. */
    OPTIONAL_UPDATE_AVAILABLE,

    /** forceUpdate=true and installed < minimumSupported: block normal use. */
    MANDATORY_UPDATE_REQUIRED,
}

/**
 * User/dev-facing update failure kinds; the UI maps these to localized copy.
 *
 * The kinds are deliberately distinct (v3.2.2 fix): a genuine transport
 * failure ([NETWORK_OFFLINE]) must never be confused with the server
 * answering ([HTTP_ERROR] / [MANIFEST_NOT_AVAILABLE]) or with the fetched
 * bytes failing validation ([INVALID_MANIFEST]). Earlier builds collapsed
 * every non-2xx HTTP response and every unexpected exception into
 * [NETWORK_OFFLINE], which showed "no internet connection" on a phone
 * that was perfectly online.
 */
enum class UpdateError {
    /** Genuine transport failure: DNS/connect/timeout/read failed. */
    NETWORK_OFFLINE,

    /** Server answered with a non-success HTTP status (403, 429, 5xx, …). */
    HTTP_ERROR,

    /** TLS handshake or certificate validation failed before an HTTP response. */
    TLS_ERROR,

    /** Server answered 404/410: no update manifest is published (yet). */
    MANIFEST_NOT_AVAILABLE,

    INVALID_MANIFEST,
    DOWNLOAD_FAILED,
    CHECKSUM_MISMATCH,
    PACKAGE_MISMATCH,
    SIGNATURE_MISMATCH,
    VERSION_TOO_LOW,
    INVALID_APK,
    UNKNOWN,
}

/**
 * Pure mandatory-update policy (no Android imports, fully unit-tested).
 *
 * Gate rule (exactly):
 *   forceUpdate == true AND installedVersionCode < minimumSupportedVersionCode
 *   => [UpdateDecision.MANDATORY_UPDATE_REQUIRED]
 *
 * No gate when the installed build already meets the minimum, when the
 * release is optional, or when the manifest release is older/equal
 * (an older manifest never forces a downgrade).
 *
 * Expiry policy (documented in RELEASE_GUIDE.md): `version.json` is the
 * *latest* manifest until the next release replaces it, so it never
 * "ages out". A manifest is rejected as untrusted/expired only when its
 * `publishedAt` is malformed (parser check) or more than
 * [MAX_FUTURE_SKEW_MS] in the future relative to the device clock —
 * future-dated manifests are a tampering/clock-spoof signal.
 */
object UpdatePolicy {

    const val MAX_FUTURE_SKEW_MS: Long = 48L * 60L * 60L * 1000L

    fun decide(installedVersionCode: Int, manifest: UpdateManifest): UpdateDecision {
        // The initial committed version.json is a no-op placeholder
        // (all-zero SHA-256, forceUpdate=false) that exists only until the
        // first production release is published. It must never trigger a
        // download, an optional prompt, or the mandatory gate — the
        // installed build simply reports UP_TO_DATE. This check comes
        // first and is pure policy: placeholder detection never weakens
        // parsing/verification of a real, downloadable manifest.
        if (UpdateManifestParser.isPlaceholder(manifest)) {
            return UpdateDecision.UP_TO_DATE
        }
        if (manifest.latestVersionCode <= installedVersionCode) {
            return UpdateDecision.UP_TO_DATE
        }
        return if (manifest.forceUpdate &&
            installedVersionCode < manifest.minimumSupportedVersionCode
        ) {
            UpdateDecision.MANDATORY_UPDATE_REQUIRED
        } else {
            UpdateDecision.OPTIONAL_UPDATE_AVAILABLE
        }
    }

    fun isMandatoryGateRequired(installedVersionCode: Int, manifest: UpdateManifest): Boolean =
        decide(installedVersionCode, manifest) == UpdateDecision.MANDATORY_UPDATE_REQUIRED

    /** True when `publishedAt` is unparseable or implausibly in the future. */
    fun isExpiredOrFutureDated(manifest: UpdateManifest, nowMs: Long): Boolean {
        val publishedMs = UpdateManifestParser.parsePublishedAtMs(manifest.publishedAt) ?: return true
        return publishedMs > nowMs + MAX_FUTURE_SKEW_MS
    }

    /** True when this exact optional version was previously skipped by the user. */
    fun isOptionalSkipped(manifest: UpdateManifest, skippedVersionCode: Int): Boolean =
        skippedVersionCode == manifest.latestVersionCode
}

object UpdateNotificationPolicy {
    const val PREFS_NAME = "update_prefs"
    const val KEY_LAST_NOTIFIED_VERSION_CODE = "last_notified_version_code"
    const val KEY_LAST_OPTIONAL_NOTIFIED_VERSION_CODE = "last_optional_notified_version_code"
    const val KEY_LAST_MANDATORY_NOTIFIED_VERSION_CODE = "last_mandatory_notified_version_code"
    const val KEY_SKIPPED_OPTIONAL_VERSION_CODE = "skipped_optional_version_code"
    const val KEY_NOTIFICATION_PERMISSION_REQUESTED = "notification_permission_requested"

    fun shouldNotify(latestVersionCode: Int, lastNotifiedVersionCode: Int): Boolean =
        latestVersionCode > lastNotifiedVersionCode

    fun shouldNotify(
        latestVersionCode: Int,
        isMandatory: Boolean,
        lastOptionalNotifiedVersionCode: Int,
        lastMandatoryNotifiedVersionCode: Int,
        skippedOptionalVersionCode: Int,
    ): Boolean = if (isMandatory) {
        latestVersionCode > lastMandatoryNotifiedVersionCode
    } else {
        latestVersionCode > lastOptionalNotifiedVersionCode &&
            latestVersionCode > lastMandatoryNotifiedVersionCode &&
            latestVersionCode != skippedOptionalVersionCode
    }
}

object UpdateWorkPolicy {
    fun shouldRetry(error: UpdateError?, httpStatusCode: Int?): Boolean = when (error) {
        null -> false
        UpdateError.NETWORK_OFFLINE,
        UpdateError.TLS_ERROR,
        UpdateError.UNKNOWN -> true
        UpdateError.HTTP_ERROR -> httpStatusCode == 408 ||
            httpStatusCode == 429 ||
            (httpStatusCode != null && httpStatusCode in 500..599)
        else -> false
    }
}
