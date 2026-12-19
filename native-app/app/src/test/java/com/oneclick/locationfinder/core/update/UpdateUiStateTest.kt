package com.oneclick.locationfinder.core.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.3.7 audit M-8: the optional-update sheet visibility contract.
 *
 * - A transient dismiss (swipe-down / outside tap) hides the sheet for that
 *   exact versionCode only — in-memory, never a permanent skip.
 * - A newer release is still offered despite an old dismissal.
 * - The permanent skip ("Later" button) keeps hiding the sheet as before.
 */
class UpdateUiStateTest {

    private fun manifest(code: Int): UpdateManifest = UpdateManifest(
        schemaVersion = 1,
        applicationId = UpdateManifestParser.EXPECTED_APPLICATION_ID,
        latestVersionName = "3.3.7",
        latestVersionCode = code,
        minimumSupportedVersionCode = 12,
        forceUpdate = false,
        releaseTag = "v3.3.7",
        releaseNotes = "",
        apkUrl = "https://github.com/rafat2003rm/Plusnet-Map-Location/releases/download/v3.3.7/Plusnet-Map-Location-v3.3.7.apk",
        sha256 = "a".repeat(64),
        publishedAt = "2026-12-19T00:00:00Z",
    )

    @Test
    fun `optional sheet is visible for a newer optional release`() {
        val state = UpdateUiState(
            decision = UpdateDecision.OPTIONAL_UPDATE_AVAILABLE,
            manifest = manifest(22),
        )
        assertTrue(state.isOptionalDialogVisible)
    }

    @Test
    fun `transient dismiss hides the sheet only for that exact version (v3_3_7 M-8)`() {
        val dismissed = UpdateUiState(
            decision = UpdateDecision.OPTIONAL_UPDATE_AVAILABLE,
            manifest = manifest(22),
            dismissedOptionalVersionCode = 22,
        )
        assertFalse(dismissed.isOptionalDialogVisible)

        // A newer release is still offered — the dismissal never leaks forward.
        val newer = dismissed.copy(manifest = manifest(23))
        assertTrue(newer.isOptionalDialogVisible)
    }

    @Test
    fun `permanent skip still hides the sheet for the skipped version`() {
        val skipped = UpdateUiState(
            decision = UpdateDecision.OPTIONAL_UPDATE_AVAILABLE,
            manifest = manifest(22),
            skippedOptionalVersionCode = 22,
        )
        assertFalse(skipped.isOptionalDialogVisible)
    }

    @Test
    fun `mandatory decision never shows the optional sheet`() {
        val state = UpdateUiState(
            decision = UpdateDecision.MANDATORY_UPDATE_REQUIRED,
            manifest = manifest(22),
        )
        assertFalse(state.isOptionalDialogVisible)
        assertTrue(state.isMandatoryGateVisible)
    }

    @Test
    fun `placeholder manifests never show the optional sheet`() {
        val placeholder = UpdateUiState(
            decision = UpdateDecision.OPTIONAL_UPDATE_AVAILABLE,
            manifest = manifest(22).copy(sha256 = UpdateManifestParser.PLACEHOLDER_SHA256),
        )
        assertFalse(placeholder.isOptionalDialogVisible)
    }
}