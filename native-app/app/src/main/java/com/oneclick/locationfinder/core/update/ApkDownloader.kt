package com.oneclick.locationfinder.core.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Streaming APK downloader (HTTPS only).
 *
 * Writes to `<destination>.part` first and renames atomically on success,
 * so a cancelled/failed download can never leave a half-written file at
 * the final path. Progress is reported as a 0..1 fraction when the server
 * sends Content-Length, otherwise null (indeterminate). Retry is simply
 * invoking [download] again after a failure.
 *
 * Callers must verify the file with [ApkVerifier] before any install
 * attempt — this class only transports bytes.
 */
class ApkDownloader {

    suspend fun download(
        url: String,
        destination: File,
        onProgress: (Float?) -> Unit = {},
    ): File = withContext(Dispatchers.IO) {
        require(url.startsWith("https://")) { "APK downloads must use HTTPS." }
        destination.parentFile?.mkdirs()
        val partFile = File(destination.parentFile, destination.name + ".part")
        partFile.delete()

        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty(
                "User-Agent",
                "PlusnetMapLocation (com.oneclick.locationfinder; Android update download)",
            )
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("APK download failed: HTTP $code")
            val total = connection.contentLengthLong.takeIf { it > 0 }
            if (total != null && total > MAX_APK_BYTES) {
                throw IOException("APK download refused: implausibly large ($total bytes).")
            }
            var downloaded = 0L
            connection.inputStream.use { input ->
                partFile.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (downloaded > MAX_APK_BYTES) {
                            throw IOException("APK download refused: exceeds size limit.")
                        }
                        onProgress(total?.let { downloaded.toFloat() / it.toFloat() })
                    }
                }
            }
            if (downloaded <= 0L) throw IOException("APK download produced an empty file.")
            if (destination.exists()) destination.delete()
            if (!partFile.renameTo(destination)) {
                partFile.copyTo(destination, overwrite = true)
                partFile.delete()
            }
            destination
        } catch (e: Exception) {
            partFile.delete()
            throw e
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        /** Sanity ceiling (200 MiB); real releases are ~35 MB. */
        const val MAX_APK_BYTES: Long = 200L * 1024L * 1024L
    }
}
