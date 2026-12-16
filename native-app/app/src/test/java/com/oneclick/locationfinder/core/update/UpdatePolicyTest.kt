package com.oneclick.locationfinder.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatePolicyTest {

    private fun manifest(
        latestVersionCode: Int = 4,
        minimumSupportedVersionCode: Int = 4,
        forceUpdate: Boolean = true,
        publishedAt: String = "2026-12-15T10:30:00Z",
        sha256: String = "a".repeat(64),
    ) = UpdateManifest(
        schemaVersion = 1,
        applicationId = "com.oneclick.locationfinder",
        latestVersionName = "3.2.0",
        latestVersionCode = latestVersionCode,
        minimumSupportedVersionCode = minimumSupportedVersionCode,
        forceUpdate = forceUpdate,
        releaseTag = "v3.2.0",
        releaseNotes = "Notes",
        apkUrl = "https://github.com/rafat2003rm/Plusnet-Map-Location/releases/download/" +
            "v3.2.0/Plusnet-Map-Location-v3.2.0.apk",
        sha256 = sha256,
        publishedAt = publishedAt,
    )

    @Test
    fun `mandatory gate when forced and below minimum`() {
        val m = manifest()
        assertEquals(
            UpdateDecision.MANDATORY_UPDATE_REQUIRED,
            UpdatePolicy.decide(installedVersionCode = 3, m),
        )
        assertTrue(UpdatePolicy.isMandatoryGateRequired(3, m))
    }

    @Test
    fun `no gate when installed already meets minimum`() {
        val m = manifest()
        assertEquals(UpdateDecision.UP_TO_DATE, UpdatePolicy.decide(4, m))
        assertFalse(UpdatePolicy.isMandatoryGateRequired(4, m))
    }

    @Test
    fun `above minimum but behind latest is optional not mandatory`() {
        val m = manifest(latestVersionCode = 5, minimumSupportedVersionCode = 4)
        assertEquals(
            UpdateDecision.OPTIONAL_UPDATE_AVAILABLE,
            UpdatePolicy.decide(installedVersionCode = 4, m),
        )
    }

    @Test
    fun `v3 2 10 optional release below minimum is optional not mandatory`() {
        val m = manifest(
            latestVersionCode = 14,
            minimumSupportedVersionCode = 12,
            forceUpdate = false,
        )
        assertEquals(
            UpdateDecision.OPTIONAL_UPDATE_AVAILABLE,
            UpdatePolicy.decide(12, m),
        )
        assertEquals(
            UpdateDecision.OPTIONAL_UPDATE_AVAILABLE,
            UpdatePolicy.decide(11, m),
        )
        assertEquals(UpdateDecision.UP_TO_DATE, UpdatePolicy.decide(14, m))
        assertFalse(UpdatePolicy.isMandatoryGateRequired(12, m))
        assertFalse(UpdatePolicy.isMandatoryGateRequired(11, m))
    }

    @Test
    fun `same 3 2 10 release forced below minimum is mandatory`() {
        val m = manifest(
            latestVersionCode = 14,
            minimumSupportedVersionCode = 12,
            forceUpdate = true,
        )
        assertEquals(
            UpdateDecision.MANDATORY_UPDATE_REQUIRED,
            UpdatePolicy.decide(11, m),
        )
        assertEquals(
            UpdateDecision.OPTIONAL_UPDATE_AVAILABLE,
            UpdatePolicy.decide(12, m),
        )
        assertTrue(UpdatePolicy.isMandatoryGateRequired(11, m))
        assertFalse(UpdatePolicy.isMandatoryGateRequired(12, m))
    }

    @Test
    fun `forceUpdate false below minimum stays optional`() {
        val m = manifest(forceUpdate = false)
        assertEquals(
            UpdateDecision.OPTIONAL_UPDATE_AVAILABLE,
            UpdatePolicy.decide(installedVersionCode = 3, m),
        )
        assertFalse(UpdatePolicy.isMandatoryGateRequired(3, m))
    }

    @Test
    fun `never force an older or equal version`() {
        val older = manifest(latestVersionCode = 2, minimumSupportedVersionCode = 1)
        assertEquals(UpdateDecision.UP_TO_DATE, UpdatePolicy.decide(4, older))
        val equal = manifest(latestVersionCode = 4, minimumSupportedVersionCode = 4)
        assertEquals(UpdateDecision.UP_TO_DATE, UpdatePolicy.decide(4, equal))
        assertEquals(UpdateDecision.UP_TO_DATE, UpdatePolicy.decide(9, equal))
    }

    @Test
    fun `future dated manifest is rejected as expired`() {
        val now = UpdateManifestParser.parsePublishedAtMs("2026-12-15T10:30:00Z")!!
        val future = manifest(publishedAt = "2099-01-01T00:00:00Z")
        assertTrue(UpdatePolicy.isExpiredOrFutureDated(future, now))
        assertFalse(UpdatePolicy.isExpiredOrFutureDated(manifest(), now))
    }

    @Test
    fun `placeholder manifest is always up to date never a gate`() {
        val placeholder = manifest(
            latestVersionCode = 99,
            minimumSupportedVersionCode = 99,
            forceUpdate = true,
            sha256 = "0".repeat(64),
        )
        assertEquals(UpdateDecision.UP_TO_DATE, UpdatePolicy.decide(1, placeholder))
        assertEquals(UpdateDecision.UP_TO_DATE, UpdatePolicy.decide(5, placeholder))
        assertFalse(UpdatePolicy.isMandatoryGateRequired(1, placeholder))
    }

    @Test
    fun `skipped optional is per exact version`() {
        val m = manifest(latestVersionCode = 5, minimumSupportedVersionCode = 1, forceUpdate = false)
        assertTrue(UpdatePolicy.isOptionalSkipped(m, skippedVersionCode = 5))
        assertFalse(UpdatePolicy.isOptionalSkipped(m, skippedVersionCode = 4))
    }
}
