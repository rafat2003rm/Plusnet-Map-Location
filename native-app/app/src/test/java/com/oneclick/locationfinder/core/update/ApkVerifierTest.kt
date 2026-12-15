package com.oneclick.locationfinder.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ApkVerifierTest {

    @Test
    fun `sha256 of known bytes matches`() {
        // FIPS 180-4 example: SHA-256("abc").
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            ApkVerifier.sha256Hex("abc".toByteArray(Charsets.UTF_8)),
        )
    }

    @Test
    fun `sha256 of file matches sha256 of bytes`() {
        val file = File.createTempFile("apk-verifier-test", ".bin")
        try {
            val bytes = "fake-apk-bytes".toByteArray(Charsets.UTF_8)
            file.writeBytes(bytes)
            assertEquals(ApkVerifier.sha256Hex(bytes), ApkVerifier.sha256Hex(file))
        } finally {
            file.delete()
        }
    }

    @Test
    fun `checksum comparison is case-insensitive`() {
        val file = File.createTempFile("apk-verifier-test-2", ".bin")
        try {
            file.writeBytes("x".toByteArray(Charsets.UTF_8))
            val actual = ApkVerifier.sha256Hex(file)
            assertTrue(actual.equals(actual.uppercase(), ignoreCase = true))
            assertFalse(actual.equals("0".repeat(64)))
        } finally {
            file.delete()
        }
    }

    @Test
    fun `certificate fingerprints ignore separators and case`() {
        val debugCert =
            "51:18:0C:11:57:2C:AA:B1:3D:48:70:81:F7:3A:CC:09:A6:6E:62:1B:E1:BA:2B:40:15:1E:2D:1B:32:BA:EE:B5"
        assertTrue(ApkVerifier.fingerprintsMatch(debugCert, debugCert.lowercase()))
        assertTrue(
            ApkVerifier.fingerprintsMatch(
                debugCert,
                debugCert.replace(":", ""),
            ),
        )
        assertFalse(
            ApkVerifier.fingerprintsMatch(
                debugCert,
                "00:18:0C:11:57:2C:AA:B1:3D:48:70:81:F7:3A:CC:09:A6:6E:62:1B:E1:BA:2B:40:15:1E:2D:1B:32:BA:EE:B5",
            ),
        )
        assertEquals(
            "51180c11572caab13d487081f73acc09a66e621be1ba2b40151e2d1b32baeeb5",
            ApkVerifier.normalizeFingerprint(debugCert),
        )
    }
}
