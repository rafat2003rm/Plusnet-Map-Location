package com.oneclick.locationfinder.core.update

import com.oneclick.locationfinder.core.backup.MiniJson
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * The public update manifest served from `version.json` on `main`.
 *
 * This is the ONLY remote artefact the updater trusts, and it carries no
 * user data: it describes the newest signed release (version, notes, APK
 * URL, SHA-256). Parsing is deliberately strict — any malformed, mismatched
 * or untrusted field rejects the whole manifest (see [UpdateManifestParser]).
 */
data class UpdateManifest(
    val schemaVersion: Int,
    val applicationId: String,
    val latestVersionName: String,
    val latestVersionCode: Int,
    val minimumSupportedVersionCode: Int,
    val forceUpdate: Boolean,
    val releaseTag: String,
    val releaseNotes: String,
    val apkUrl: String,
    val sha256: String,
    val publishedAt: String,
)

class UpdateManifestException(message: String) : Exception(message)

/**
 * The manifest endpoint answered with a non-success HTTP status. Carries
 * the status code so callers can distinguish "server unreachable" from
 * "server answered, but no manifest is published yet" without parsing
 * exception messages. Subclasses [java.io.IOException] so existing
 * IO-based call sites keep compiling; the repository catches this type
 * *before* plain [java.io.IOException].
 */
class UpdateHttpException(val statusCode: Int) :
    java.io.IOException("Manifest request failed: HTTP $statusCode")

/**
 * Strict parser/validator for `version.json`, built on the dependency-free
 * [MiniJson] parser so the format stays JVM-unit-testable without Android
 * or network stubs. Pure JVM logic: no Android imports.
 */
object UpdateManifestParser {

    const val EXPECTED_APPLICATION_ID = "com.oneclick.locationfinder"
    const val MANIFEST_URL =
        "https://raw.githubusercontent.com/rafat2003rm/Plusnet-Map-Location/main/version.json"
    const val REPOSITORY = "rafat2003rm/Plusnet-Map-Location"
    const val SUPPORTED_SCHEMA_VERSION = 1

    /**
     * SHA-256 of the initial no-op placeholder manifest committed before
     * the first production release (see RELEASE_GUIDE.md). It is shaped
     * like a real checksum so the strict parser accepts the file, but it
     * can never verify a real APK. [isPlaceholder] recognises it so the
     * policy layer can report "up to date" instead of offering a download
     * or blaming the user's connection.
     */
    const val PLACEHOLDER_SHA256: String =
        "0000000000000000000000000000000000000000000000000000000000000000"

    fun isPlaceholderSha256(sha256: String): Boolean =
        sha256.trim().lowercase(Locale.US) == PLACEHOLDER_SHA256

    /** True for the initial all-zero-checksum placeholder manifest. */
    fun isPlaceholder(manifest: UpdateManifest): Boolean =
        isPlaceholderSha256(manifest.sha256)

    /** Alias kept descriptive at call sites that mean the committed initial file. */
    fun isInitialPlaceholder(manifest: UpdateManifest): Boolean = isPlaceholder(manifest)

    private val VERSION_NAME_REGEX = Regex("^\\d+\\.\\d+\\.\\d+$")
    private val SHA256_REGEX = Regex("^[0-9a-f]{64}$")
    private val PUBLISHED_AT_REGEX =
        Regex("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z$")

    /** Parse and fully validate [json]; throws [UpdateManifestException]. */
    fun parse(json: String): UpdateManifest {
        val root = try {
            MiniJson.parse(json)
        } catch (e: MiniJson.ParseException) {
            throw UpdateManifestException("Manifest is not valid JSON: ${e.message}")
        }
        val map = root as? Map<*, *>
            ?: throw UpdateManifestException("Manifest root must be a JSON object.")

        val manifest = UpdateManifest(
            schemaVersion = requiredInt(map, "schemaVersion"),
            applicationId = requiredString(map, "applicationId"),
            latestVersionName = requiredString(map, "latestVersionName"),
            latestVersionCode = requiredInt(map, "latestVersionCode"),
            minimumSupportedVersionCode = requiredInt(map, "minimumSupportedVersionCode"),
            forceUpdate = requiredBoolean(map, "forceUpdate"),
            releaseTag = requiredString(map, "releaseTag"),
            releaseNotes = requiredString(map, "releaseNotes"),
            apkUrl = requiredString(map, "apkUrl"),
            sha256 = requiredString(map, "sha256").lowercase(Locale.US),
            publishedAt = requiredString(map, "publishedAt"),
        )
        validate(manifest)
        return manifest
    }

    /** Reject anything malformed, mismatched or untrusted. Pure + testable. */
    fun validate(manifest: UpdateManifest) {
        if (manifest.schemaVersion != SUPPORTED_SCHEMA_VERSION) {
            throw UpdateManifestException(
                "Unsupported manifest schemaVersion ${manifest.schemaVersion}.",
            )
        }
        if (manifest.applicationId != EXPECTED_APPLICATION_ID) {
            throw UpdateManifestException(
                "Manifest applicationId '${manifest.applicationId}' does not match this application.",
            )
        }
        if (!VERSION_NAME_REGEX.matches(manifest.latestVersionName)) {
            throw UpdateManifestException(
                "latestVersionName '${manifest.latestVersionName}' is not MAJOR.MINOR.PATCH.",
            )
        }
        if (manifest.latestVersionCode < 1) {
            throw UpdateManifestException("latestVersionCode must be >= 1.")
        }
        if (manifest.minimumSupportedVersionCode < 1 ||
            manifest.minimumSupportedVersionCode > manifest.latestVersionCode
        ) {
            throw UpdateManifestException(
                "minimumSupportedVersionCode must be between 1 and latestVersionCode.",
            )
        }
        val expectedTag = "v${manifest.latestVersionName}"
        if (manifest.releaseTag != expectedTag) {
            throw UpdateManifestException(
                "releaseTag '${manifest.releaseTag}' does not match latestVersionName (expected '$expectedTag').",
            )
        }
        if (!SHA256_REGEX.matches(manifest.sha256)) {
            throw UpdateManifestException("sha256 must be 64 lowercase/uppercase hex characters.")
        }
        if (!isTrustedApkUrl(manifest.apkUrl, manifest.releaseTag)) {
            throw UpdateManifestException("apkUrl is not a trusted HTTPS release URL for this repository.")
        }
        if (parsePublishedAtMs(manifest.publishedAt) == null) {
            throw UpdateManifestException("publishedAt must be an ISO-8601 UTC timestamp (yyyy-MM-dd'T'HH:mm:ss'Z').")
        }
    }

    /**
     * The only download URL this app will ever use: the exact GitHub
     * Releases asset URL for this repository and release tag, e.g.
     * `https://github.com/rafat2003rm/Plusnet-Map-Location/releases/download/v3.2.0/Plusnet-Map-Location-v3.2.0.apk`.
     * HTTPS only, this repository only, this release tag only.
     */
    fun isTrustedApkUrl(apkUrl: String, releaseTag: String): Boolean {
        if (!releaseTag.startsWith("v")) return false
        val version = releaseTag.removePrefix("v")
        if (!VERSION_NAME_REGEX.matches(version)) return false
        val expected = "https://github.com/$REPOSITORY/releases/download/" +
            "$releaseTag/Plusnet-Map-Location-$releaseTag.apk"
        return apkUrl == expected
    }

    /** Expected APK file name for [releaseTag] (single source of truth). */
    fun apkFileName(releaseTag: String): String = "Plusnet-Map-Location-$releaseTag.apk"

    /** Parse `yyyy-MM-dd'T'HH:mm:ss'Z'` in UTC, or null when malformed. */
    fun parsePublishedAtMs(publishedAt: String): Long? {
        if (!PUBLISHED_AT_REGEX.matches(publishedAt)) return null
        val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            isLenient = false
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return try {
            format.parse(publishedAt)?.time
        } catch (e: Exception) {
            null
        }
    }

    private fun requiredString(map: Map<*, *>, key: String): String {
        val value = map[key] as? String
            ?: throw UpdateManifestException("Manifest field '$key' must be a string.")
        return value
    }

    private fun requiredInt(map: Map<*, *>, key: String): Int {
        val value = map[key] as? Double
            ?: throw UpdateManifestException("Manifest field '$key' must be a number.")
        if (value % 1.0 != 0.0 || value < Int.MIN_VALUE || value > Int.MAX_VALUE) {
            throw UpdateManifestException("Manifest field '$key' must be an integer.")
        }
        return value.toInt()
    }

    private fun requiredBoolean(map: Map<*, *>, key: String): Boolean {
        return map[key] as? Boolean
            ?: throw UpdateManifestException("Manifest field '$key' must be a boolean.")
    }
}
