package com.oneclick.locationfinder.core.update

import java.io.File

/**
 * v3.3.12 audit STB-5: startup hygiene for `cacheDir/updates`.
 *
 * Downloaded update APKs (~35 MB each) and half-finished `.part` streams
 * accumulate there across releases and interrupted downloads, quietly
 * eating storage on the low-end phones this app targets. A verified APK is
 * session-scoped by design — [UpdateViewModel] re-downloads on demand and a
 * dead process cannot re-serve the FileProvider install URI — so the
 * startup sweep deletes everything except the artifact of the last
 * validated cached manifest (kept for the rare case where the system
 * installer re-reads it after a process restart).
 *
 * Pure JVM logic (`java.io.File` only) — unit-tested on the host. The
 * caller ([PlusnetApp] startup) runs it on `Dispatchers.IO`, never on the
 * main thread.
 */
object UpdateCacheSweep {

    /** Subdirectory of `cacheDir` where [ApkDownloader] writes APKs. */
    const val UPDATES_DIR_NAME = "updates"

    /**
     * Files in [dir] the sweep should delete: every entry whose name is not
     * in [keepFileNames]. A missing directory yields an empty list (nothing
     * to sweep — the downloader creates it lazily).
     */
    fun staleFiles(dir: File, keepFileNames: Set<String> = emptySet()): List<File> =
        dir.listFiles()?.filter { it.name !in keepFileNames } ?: emptyList()

    /** Deletes [files]; returns how many were actually removed. */
    fun deleteFiles(files: List<File>): Int {
        var deleted = 0
        for (file in files) {
            if (runCatching { file.delete() }.getOrDefault(false)) deleted++
        }
        return deleted
    }
}