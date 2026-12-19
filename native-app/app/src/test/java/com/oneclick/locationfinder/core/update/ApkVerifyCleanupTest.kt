package com.oneclick.locationfinder.core.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * v3.3.7 audit M-3: the verification-with-cleanup contract extracted from
 * [UpdateViewModel.startDownload]. An unverified APK must NEVER be stranded
 * on disk — a [CancellationException] mid-verification (user swiped the
 * optional-update sheet away, process teardown) deletes the file under
 * `NonCancellable` and rethrows; everything else propagates unchanged so
 * the ViewModel can map it to `INVALID_APK`.
 */
class ApkVerifyCleanupTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `cancellation during verification deletes the unverified apk and rethrows`() = runBlocking {
        val apk = File(temp.root, "Plusnet-Map-Location-v9.9.9.apk")
            .apply { writeBytes(byteArrayOf(1, 2, 3)) }

        try {
            verifyApkWithCleanup(apk) {
                throw CancellationException("cancelled mid-verify")
            }
            throw AssertionError("expected CancellationException to propagate")
        } catch (e: CancellationException) {
            // expected — rethrown after the cleanup delete
        }

        assertFalse("unverified APK must never survive cancellation", apk.exists())
    }

    @Test
    fun `successful verification keeps the apk and returns the result`() = runBlocking {
        val apk = File(temp.root, "release.apk").apply { writeBytes(byteArrayOf(1)) }

        val result = verifyApkWithCleanup(apk) { VerificationResult.Ok }

        assertEquals(VerificationResult.Ok, result)
        assertTrue(apk.exists())
    }

    @Test
    fun `a Failed verification result is returned untouched for the caller to clean up`() = runBlocking {
        val apk = File(temp.root, "release.apk").apply { writeBytes(byteArrayOf(1)) }

        val result = verifyApkWithCleanup(apk) {
            VerificationResult.Failed(UpdateError.CHECKSUM_MISMATCH)
        }

        assertEquals(VerificationResult.Failed(UpdateError.CHECKSUM_MISMATCH), result)
        // The ViewModel's existing Failed branch owns the delete here.
        assertTrue(apk.exists())
    }

    @Test
    fun `unexpected exceptions propagate unchanged so the caller can map them`() = runBlocking {
        val apk = File(temp.root, "release.apk").apply { writeBytes(byteArrayOf(1)) }

        try {
            verifyApkWithCleanup(apk) { throw IllegalStateException("boom") }
            throw AssertionError("expected IllegalStateException to propagate")
        } catch (e: IllegalStateException) {
            assertEquals("boom", e.message)
        }

        // The ViewModel's generic handler owns the delete on this path.
        assertTrue(apk.exists())
    }
}