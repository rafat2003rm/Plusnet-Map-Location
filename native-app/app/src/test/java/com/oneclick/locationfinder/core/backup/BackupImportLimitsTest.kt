package com.oneclick.locationfinder.core.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream

/** v3.3.12 audit STB-2: backup import size-cap logic (pure JVM). */
class BackupImportLimitsTest {

    @Test
    fun `readBoundedUtf8 decodes small payloads including bangla`() {
        val payload = """{"app":"plusnet-map-location","name":"রহিম ট্রেডার্স"}"""
        val input = ByteArrayInputStream(payload.toByteArray(Charsets.UTF_8))
        assertEquals(payload, BackupImportLimits.readBoundedUtf8(input))
    }

    @Test
    fun `readBoundedUtf8 accepts exactly the cap and rejects one byte beyond`() {
        val cap = 64L
        val exact = ByteArrayInputStream(ByteArray(cap.toInt()) { 'a'.code.toByte() })
        assertEquals(cap.toInt(), BackupImportLimits.readBoundedUtf8(exact, cap).length)

        val beyond = ByteArrayInputStream(ByteArray(cap.toInt() + 1) { 'a'.code.toByte() })
        try {
            BackupImportLimits.readBoundedUtf8(beyond, cap)
            fail("one byte beyond the cap must be rejected")
        } catch (e: BackupParseException) {
            assertTrue(e.message!!.contains("too large", ignoreCase = true))
        }
    }

    @Test
    fun `readBoundedUtf8 rejects oversized streams before full allocation`() {
        // Simulates a huge imported file: the bound triggers while streaming,
        // long before any UTF-16 String is allocated (custom small cap here).
        val cap = 1024L
        val huge = object : java.io.InputStream() {
            private var sent = 0L
            override fun read(): Int = -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (sent >= 10L * 1024 * 1024) return -1
                val chunk = minOf(len.toLong(), 10L * 1024 * 1024 - sent).toInt()
                b.fill('x'.code.toByte())
                sent += chunk
                return chunk
            }
        }
        try {
            BackupImportLimits.readBoundedUtf8(huge, cap)
            fail("oversized stream must be rejected")
        } catch (e: BackupParseException) {
            assertTrue(e.message!!.contains("too large", ignoreCase = true))
        }
    }

    @Test
    fun `declared size gate allows unknown small and exact-cap sizes only`() {
        assertTrue(BackupImportLimits.declaredSizeAllowed(null))
        assertTrue(BackupImportLimits.declaredSizeAllowed(-1L)) // unknown
        assertTrue(BackupImportLimits.declaredSizeAllowed(0L))
        assertTrue(BackupImportLimits.declaredSizeAllowed(BackupImportLimits.MAX_BACKUP_BYTES))
        assertFalse(BackupImportLimits.declaredSizeAllowed(BackupImportLimits.MAX_BACKUP_BYTES + 1))
        assertFalse(BackupImportLimits.declaredSizeAllowed(Long.MAX_VALUE))
    }

    @Test
    fun `oversize message states the 50 MB limit`() {
        assertEquals(
            "This backup file is too large — the limit is 50 MB.",
            BackupImportLimits.oversizeMessage(),
        )
    }
}