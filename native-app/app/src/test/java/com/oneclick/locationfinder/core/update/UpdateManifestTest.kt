package com.oneclick.locationfinder.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class UpdateManifestTest {

    private fun validJson(
        applicationId: String = "com.oneclick.locationfinder",
        latestVersionName: String = "3.2.0",
        latestVersionCode: Int = 4,
        minimumSupportedVersionCode: Int = 4,
        forceUpdate: Boolean = true,
        releaseTag: String = "v3.2.0",
        apkUrl: String =
            "https://github.com/rafat2003rm/Plusnet-Map-Location/releases/download/" +
                "v3.2.0/Plusnet-Map-Location-v3.2.0.apk",
        sha256: String = "a".repeat(64),
        publishedAt: String = "2026-12-15T10:30:00Z",
        schemaVersion: Int = 1,
    ): String = """
        {
          "schemaVersion": $schemaVersion,
          "applicationId": "$applicationId",
          "latestVersionName": "$latestVersionName",
          "latestVersionCode": $latestVersionCode,
          "minimumSupportedVersionCode": $minimumSupportedVersionCode,
          "forceUpdate": $forceUpdate,
          "releaseTag": "$releaseTag",
          "releaseNotes": "Bug fixes and security improvements.",
          "apkUrl": "$apkUrl",
          "sha256": "$sha256",
          "publishedAt": "$publishedAt"
        }
    """.trimIndent()

    private fun assertRejected(json: String) {
        try {
            UpdateManifestParser.parse(json)
            fail("Expected UpdateManifestException")
        } catch (e: UpdateManifestException) {
            // expected
        }
    }

    @Test
    fun `valid manifest parses fully`() {
        val manifest = UpdateManifestParser.parse(validJson())
        assertEquals(1, manifest.schemaVersion)
        assertEquals("com.oneclick.locationfinder", manifest.applicationId)
        assertEquals("3.2.0", manifest.latestVersionName)
        assertEquals(4, manifest.latestVersionCode)
        assertEquals(4, manifest.minimumSupportedVersionCode)
        assertTrue(manifest.forceUpdate)
        assertEquals("v3.2.0", manifest.releaseTag)
        assertEquals("a".repeat(64), manifest.sha256)
    }

    @Test
    fun `wrong application id is rejected`() {
        assertRejected(validJson(applicationId = "com.example.other"))
    }

    @Test
    fun `malformed json is rejected`() {
        assertRejected("{not json")
        assertRejected("[1,2,3]")
        assertRejected("""{"schemaVersion": 1}""")
    }

    @Test
    fun `unsupported schema version is rejected`() {
        assertRejected(validJson(schemaVersion = 2))
    }

    @Test
    fun `non-semver version name is rejected`() {
        assertRejected(validJson(latestVersionName = "3.2", releaseTag = "v3.2"))
    }

    @Test
    fun `tag mismatch is rejected`() {
        assertRejected(validJson(releaseTag = "v3.2.1"))
    }

    @Test
    fun `minimum above latest is rejected`() {
        assertRejected(validJson(minimumSupportedVersionCode = 5))
    }

    @Test
    fun `bad checksum shape is rejected`() {
        assertRejected(validJson(sha256 = "xyz"))
    }

    @Test
    fun `http and untrusted urls are rejected`() {
        assertFalse(
            UpdateManifestParser.isTrustedApkUrl(
                "http://github.com/rafat2003rm/Plusnet-Map-Location/releases/download/v3.2.0/Plusnet-Map-Location-v3.2.0.apk",
                "v3.2.0",
            ),
        )
        assertFalse(
            UpdateManifestParser.isTrustedApkUrl(
                "https://evil.example/Plusnet-Map-Location-v3.2.0.apk",
                "v3.2.0",
            ),
        )
        assertFalse(
            UpdateManifestParser.isTrustedApkUrl(
                "https://github.com/rafat2003rm/Plusnet-Map-Location/releases/download/v9.9.9/Plusnet-Map-Location-v9.9.9.apk",
                "v3.2.0",
            ),
        )
        assertRejected(validJson(apkUrl = "https://evil.example/Plusnet-Map-Location-v3.2.0.apk"))
    }

    @Test
    fun `trusted release url is accepted`() {
        assertTrue(
            UpdateManifestParser.isTrustedApkUrl(
                "https://github.com/rafat2003rm/Plusnet-Map-Location/releases/download/v3.2.0/Plusnet-Map-Location-v3.2.0.apk",
                "v3.2.0",
            ),
        )
        assertEquals(
            "Plusnet-Map-Location-v3.2.0.apk",
            UpdateManifestParser.apkFileName("v3.2.0"),
        )
        assertEquals(
            "https://raw.githubusercontent.com/rafat2003rm/Plusnet-Map-Location/main/version.json",
            UpdateManifestParser.MANIFEST_URL,
        )
    }

    @Test
    fun `all-zero placeholder checksum is recognised`() {
        assertEquals("0".repeat(64), UpdateManifestParser.PLACEHOLDER_SHA256)
        assertTrue(UpdateManifestParser.isPlaceholderSha256("0".repeat(64)))
        assertFalse(UpdateManifestParser.isPlaceholderSha256("a".repeat(64)))
        val placeholder = UpdateManifestParser.parse(validJson(sha256 = "0".repeat(64)))
        assertTrue(UpdateManifestParser.isPlaceholder(placeholder))
        assertTrue(UpdateManifestParser.isInitialPlaceholder(placeholder))
        val real = UpdateManifestParser.parse(validJson())
        assertFalse(UpdateManifestParser.isPlaceholder(real))
    }

    @Test
    fun `http exception carries its status code`() {
        val e = UpdateHttpException(404)
        assertEquals(404, e.statusCode)
        assertEquals(UpdateError.MANIFEST_NOT_AVAILABLE, UpdateRepository.httpErrorForCode(e.statusCode))
    }

    @Test
    fun `malformed publishedAt is rejected`() {
        assertRejected(validJson(publishedAt = "15/12/2026"))
        assertRejected(validJson(publishedAt = "2026-13-40T99:99:99Z"))
    }

    @Test
    fun `live version json parses and decides up to date for versionCode 7`() {
        // Verbatim snapshot of the manifest currently served at
        // https://raw.githubusercontent.com/rafat2003rm/Plusnet-Map-Location/main/version.json
        // (fetched 2026-12-16). It is the initial all-zero placeholder, so a
        // v3.2.3 (versionCode 7) install must cleanly decide UP_TO_DATE
        // without throwing — this is the exact check that surfaced as the
        // on-device "Something went wrong" in v3.2.2.
        val liveJson = """
            {
              "schemaVersion": 1,
              "applicationId": "com.oneclick.locationfinder",
              "latestVersionName": "3.2.0",
              "latestVersionCode": 4,
              "minimumSupportedVersionCode": 4,
              "forceUpdate": false,
              "releaseTag": "v3.2.0",
              "releaseNotes": "Initial manifest for the updater-bearing v3.2.0 build. The release workflow replaces the placeholder checksum only after the signed APK is published.",
              "apkUrl": "https://github.com/rafat2003rm/Plusnet-Map-Location/releases/download/v3.2.0/Plusnet-Map-Location-v3.2.0.apk",
              "sha256": "0000000000000000000000000000000000000000000000000000000000000000",
              "publishedAt": "2026-12-16T00:00:00Z"
            }
        """.trimIndent()

        val manifest = UpdateManifestParser.parse(liveJson)

        assertEquals("3.2.0", manifest.latestVersionName)
        assertEquals(4, manifest.latestVersionCode)
        assertTrue(UpdateManifestParser.isPlaceholder(manifest))
        assertTrue(UpdateManifestParser.isInitialPlaceholder(manifest))
        assertEquals(UpdateDecision.UP_TO_DATE, UpdatePolicy.decide(7, manifest))
        // And for the still-outstanding v3.2.2 install (versionCode 6):
        assertEquals(UpdateDecision.UP_TO_DATE, UpdatePolicy.decide(6, manifest))
    }
}
