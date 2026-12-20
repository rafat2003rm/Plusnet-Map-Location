package com.oneclick.locationfinder.core.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * v3.3.12 audit SEC-1: password-strength rules for backup encryption.
 * NEW encryption requires >= [BackupCrypto.MIN_PASSWORD_LENGTH] characters,
 * while decryption stays backward-compatible with existing backups that were
 * encrypted with older, shorter passwords.
 */
class BackupCryptoTest {

    @Test
    fun `encrypt rejects passwords shorter than the minimum`() {
        val short = "a".repeat(BackupCrypto.MIN_PASSWORD_LENGTH - 1)
        try {
            BackupCrypto.encrypt("payload", short)
            fail("a ${BackupCrypto.MIN_PASSWORD_LENGTH - 1}-char password must be rejected for new encryption")
        } catch (e: IllegalArgumentException) {
            // expected
        }
        // The serializer path enforces the same rule end to end.
        try {
            BackupSerializer.buildBackupJson(emptyList(), exportedAt = 1L, password = short)
            fail("buildBackupJson must reject a too-short password")
        } catch (e: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun `encrypt accepts the minimum length and round-trips`() {
        val password = "a".repeat(BackupCrypto.MIN_PASSWORD_LENGTH)
        val cipher = BackupCrypto.encrypt("রহিম ট্রেডার্স — 23.810332,90.412518", password)
        assertEquals(
            "রহিম ট্রেডার্স — 23.810332,90.412518",
            BackupCrypto.decrypt(cipher, password),
        )
    }

    @Test
    fun `decrypt stays backward-compatible with legacy short passwords`() {
        // Simulate a backup encrypted by an older build with a 4-character
        // password (the pre-v3.3.12 minimum), using the exact same primitives
        // (PBKDF2-HMAC-SHA256/210k + AES-256-GCM). Decryption must still work:
        // existing backups are never locked out by the new export-side rule.
        val legacyPassword = "abcd"
        val random = SecureRandom()
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val spec = PBEKeySpec(legacyPassword.toCharArray(), salt, BackupCrypto.PBKDF2_ITERATIONS, 256)
        val keyBytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(keyBytes, "AES"),
            GCMParameterSpec(128, iv),
        )
        val ciphertext = cipher.doFinal("legacy payload".toByteArray(Charsets.UTF_8))
        val cipherData = BackupCrypto.CipherData(
            saltBase64 = BackupCrypto.encodeBase64(salt),
            ivBase64 = BackupCrypto.encodeBase64(iv),
            ciphertextBase64 = BackupCrypto.encodeBase64(ciphertext),
        )
        assertEquals("legacy payload", BackupCrypto.decrypt(cipherData, legacyPassword))
    }
}