package com.oneclick.locationfinder.core.backup

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Optional password encryption for backup files: PBKDF2-HMAC-SHA256
 * (210,000 iterations, 128-bit salt) → AES-256-GCM (96-bit IV, 128-bit tag).
 * These are the same primitives/parameters the v2 web backup used, so an
 * encrypted v2 backup can be opened with the same derivation; a wrong
 * password fails GCM authentication and is reported, never silently accepted.
 *
 * Base64 is hand-rolled (RFC 4648) so this file stays pure JVM — minSdk 24
 * has no `java.util.Base64`, and the logic is unit-tested on the host.
 */
object BackupCrypto {

    data class CipherData(val saltBase64: String, val ivBase64: String, val ciphertextBase64: String)

    const val PBKDF2_ITERATIONS = 210_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val KEY_BITS = 256

    /**
     * v3.3.12 audit SEC-1: NEW backup encryption requires at least this many
     * password characters. [decrypt] deliberately keeps NO minimum so backups
     * encrypted with older (4–7 character) passwords remain importable —
     * backward compatibility with existing backups is a hard contract.
     */
    const val MIN_PASSWORD_LENGTH = 8

    fun encrypt(plaintext: String, password: String): CipherData {
        require(password.length >= MIN_PASSWORD_LENGTH) {
            "Backup password is too short (minimum $MIN_PASSWORD_LENGTH characters)."
        }
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }
        val key = deriveKey(password, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return CipherData(
            saltBase64 = encodeBase64(salt),
            ivBase64 = encodeBase64(iv),
            ciphertextBase64 = encodeBase64(ciphertext),
        )
    }

    /** Throws `GeneralSecurityException` (e.g. AEADBadTagException) on a wrong password. */
    fun decrypt(cipher: CipherData, password: String): String {
        val salt = decodeBase64(cipher.saltBase64)
        val iv = decodeBase64(cipher.ivBase64)
        val ciphertext = decodeBase64(cipher.ciphertextBase64)
        val key = deriveKey(password, salt)
        val decryptCipher = Cipher.getInstance("AES/GCM/NoPadding")
        decryptCipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(decryptCipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    private fun deriveKey(password: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val keyBytes = factory.generateSecret(spec).encoded
        return SecretKeySpec(keyBytes, "AES")
    }

    // ---- RFC 4648 Base64 (standard alphabet, with padding) ----

    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun encodeBase64(bytes: ByteArray): String {
        val sb = StringBuilder((bytes.size + 2) / 3 * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else 0
            sb.append(ALPHABET[b0 ushr 2])
            sb.append(ALPHABET[((b0 and 0x03) shl 4) or (b1 ushr 4)])
            sb.append(if (i + 1 < bytes.size) ALPHABET[((b1 and 0x0F) shl 2) or (b2 ushr 6)] else '=')
            sb.append(if (i + 2 < bytes.size) ALPHABET[b2 and 0x3F] else '=')
            i += 3
        }
        return sb.toString()
    }

    fun decodeBase64(value: String): ByteArray {
        val clean = value.filterNot { it.isWhitespace() }
        require(clean.length % 4 == 0) { "Invalid Base64 length." }
        val valueOf = IntArray(128) { -1 }
        ALPHABET.forEachIndexed { index, ch -> valueOf[ch.code] = index }
        val out = mutableListOf<Byte>()
        var i = 0
        while (i < clean.length) {
            val c0 = clean[i]; val c1 = clean[i + 1]; val c2 = clean[i + 2]; val c3 = clean[i + 3]
            fun v(ch: Char): Int = if (ch == '=') 0 else valueOf[ch.code].also {
                require(it >= 0) { "Invalid Base64 character: $ch" }
            }
            val triple = (v(c0) shl 18) or (v(c1) shl 12) or (v(c2) shl 6) or v(c3)
            out += ((triple shr 16) and 0xFF).toByte()
            if (c2 != '=') out += ((triple shr 8) and 0xFF).toByte()
            if (c3 != '=') out += (triple and 0xFF).toByte()
            i += 4
        }
        return out.toByteArray()
    }
}
