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

/** User/dev-facing update failure kinds; the UI maps these to localized copy. */
enum class UpdateError {
    NETWORK_OFFLINE,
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
