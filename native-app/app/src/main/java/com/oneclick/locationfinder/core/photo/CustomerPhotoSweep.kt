package com.oneclick.locationfinder.core.photo

import java.io.File

/**
 * Pure filesystem helpers for startup photo hygiene (v3.3.7 audit M-4),
 * deliberately free of Android imports so they are JVM-unit-testable.
 * [CustomerPhotoStore] delegates to these on `Dispatchers.IO` once during
 * app startup:
 *
 * - [deleteOrphans] removes `.webp` files under the private photo directory
 *   that Room no longer references (crash leftovers, records deleted by an
 *   older build, staged files whose owning save never completed).
 * - [clearDirectory] wipes the camera temp-capture directory, which only
 *   ever holds files mid-capture and is safe to empty at startup.
 *
 * Nothing outside the given directories is ever touched, and referenced
 * paths are matched on absolute-path equality, so a live customer photo can
 * never be swept.
 */
object CustomerPhotoSweep {

    /**
     * Deletes `.webp` files directly inside [directory] whose absolute path
     * is not in [referencedPaths]. Returns the number of files deleted.
     * Unreadable/unremovable files are left in place (never throws).
     */
    fun deleteOrphans(directory: File, referencedPaths: Set<String>): Int {
        if (!directory.isDirectory) return 0
        val referenced = referencedPaths
            .mapNotNull { it.trim().takeIf { path -> path.isNotEmpty() } }
            .map { File(it).absolutePath }
            .toSet()
        val children = directory.listFiles() ?: return 0
        var deleted = 0
        for (file in children) {
            if (!file.isFile) continue
            if (!file.name.endsWith(".webp", ignoreCase = true)) continue
            if (file.absolutePath in referenced) continue
            if (file.delete()) deleted++
        }
        return deleted
    }

    /**
     * Deletes every file directly inside [directory] (camera temp captures).
     * Returns the number of files deleted. Never throws.
     */
    fun clearDirectory(directory: File): Int {
        if (!directory.isDirectory) return 0
        val children = directory.listFiles() ?: return 0
        var deleted = 0
        for (file in children) {
            if (file.isFile && file.delete()) deleted++
        }
        return deleted
    }
}