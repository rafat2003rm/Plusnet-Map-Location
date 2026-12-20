package com.oneclick.locationfinder.core.backup

import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * v3.3.12 audit STB-2: backup import size guard.
 *
 * Import used to slurp the entire selected file into a UTF-16 String before
 * any size check — a huge or hostile "backup" could OOM a 2–3 GB low-end
 * phone (UTF-16 doubles every byte). The import now:
 *
 * 1. rejects early when the SAF provider advertises an oversized
 *    `OpenableColumns.SIZE` ([declaredSizeAllowed] — the UI layer maps this
 *    to a clean [BackupParseException]); and
 * 2. counts bytes while streaming ([readBoundedUtf8]), so a lying or absent
 *    declared size still stops at [MAX_BACKUP_BYTES] *before* any UTF-16
 *    String allocation.
 *
 * Pure JVM logic (java.io only) — unit-tested on the host. Real JSON-only
 * backups are typically well under 1 MB, so the 50 MB ceiling is generous.
 */
object BackupImportLimits {

    /** Hard ceiling for one backup import (bytes, UTF-8 on disk). */
    const val MAX_BACKUP_BYTES: Long = 50L * 1024L * 1024L

    /** Clean, localized-free message shown when an import exceeds the cap. */
    fun oversizeMessage(maxBytes: Long = MAX_BACKUP_BYTES): String =
        "This backup file is too large — the limit is ${maxBytes / (1024L * 1024L)} MB."

    /**
     * True when a provider-declared file size ([android.provider.OpenableColumns.SIZE])
     * is within the cap. `null` means the provider did not disclose a size —
     * allowed here; [readBoundedUtf8] then enforces the cap while streaming.
     * Negative values (unknown) are treated like `null`.
     */
    fun declaredSizeAllowed(declaredBytes: Long?): Boolean =
        declaredBytes == null || declaredBytes < 0L || declaredBytes <= MAX_BACKUP_BYTES

    /**
     * Reads [input] as UTF-8, throwing [BackupParseException] once more than
     * [maxBytes] bytes have been consumed — the bound is checked on every
     * chunk, before any String allocation.
     */
    fun readBoundedUtf8(input: InputStream, maxBytes: Long = MAX_BACKUP_BYTES): String {
        val out = ByteArrayOutputStream((1L shl 20).toInt())
        val buffer = ByteArray(8 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) throw BackupParseException(oversizeMessage(maxBytes))
            out.write(buffer, 0, read)
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }
}