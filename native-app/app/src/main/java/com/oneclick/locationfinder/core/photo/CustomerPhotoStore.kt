package com.oneclick.locationfinder.core.photo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

interface CustomerPhotoManager {
    suspend fun delete(path: String)
}

class CustomerPhotoStore(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : CustomerPhotoManager {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val photosDirectory = File(appContext.filesDir, "customer_photos")

    suspend fun createCaptureTarget(): File = withContext(ioDispatcher) {
        val directory = File(appContext.cacheDir, "camera_capture").apply { mkdirs() }
        File(directory, "${UUID.randomUUID()}.jpg")
    }

    fun captureUri(file: File): Uri = FileProvider.getUriForFile(
        appContext,
        "${appContext.packageName}.fileprovider",
        file,
    )

    suspend fun store(source: Uri): String = withContext(ioDispatcher) {
        photosDirectory.mkdirs()
        val destination = File(photosDirectory, "${UUID.randomUUID()}.webp")
        val temporary = File(photosDirectory, "${destination.name}.tmp")
        try {
            val bitmap = decodeBitmap(source) ?: error("Photo could not be decoded")
            val rotated = applyExifRotation(bitmap, source)
            val scaled = scaleToWidth(rotated, MAX_WIDTH)
            var quality = WEBP_QUALITY
            var bytes: Long
            do {
                bytes = writeWebp(scaled, temporary, quality)
                if (bytes <= MAX_PREFERRED_BYTES || quality <= MIN_FALLBACK_QUALITY) break
                quality -= QUALITY_STEP
            } while (true)
            if (!temporary.renameTo(destination)) {
                temporary.copyTo(destination, overwrite = true)
                temporary.delete()
            }
            destination.absolutePath
        } catch (e: Exception) {
            temporary.delete()
            destination.delete()
            throw e
        } finally {
            deleteTemporaryCapture(source)
        }
    }

    override suspend fun delete(path: String) = withContext(ioDispatcher) {
        if (path.isBlank()) return@withContext
        deleteManagedFile(path)
    }

    fun exists(path: String): Boolean = path.isNotBlank() && managedFile(path)?.isFile == true

    /**
     * Startup orphan sweep (v3.3.7 audit M-4): deletes every `.webp` in the
     * private photo directory that is not in [referencedPaths] (the paths
     * Room still points at). Runs on [ioDispatcher]; returns the deleted
     * count for diagnostics.
     */
    suspend fun sweepOrphans(referencedPaths: Set<String>): Int = withContext(ioDispatcher) {
        CustomerPhotoSweep.deleteOrphans(photosDirectory, referencedPaths)
    }

    /**
     * Startup camera-temp sweep (v3.3.7 audit M-4): wipes
     * `cacheDir/camera_capture` — it only ever holds files mid-capture, so
     * anything left from a previous process is garbage. Runs on
     * [ioDispatcher]; returns the deleted count.
     */
    suspend fun clearCameraTempCache(): Int = withContext(ioDispatcher) {
        CustomerPhotoSweep.clearDirectory(File(appContext.cacheDir, "camera_capture"))
    }

    private fun decodeBitmap(source: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = calculateSampleSize(bounds.outWidth, bounds.outHeight)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return resolver.openInputStream(source)?.use {
            BitmapFactory.decodeStream(it, null, options)
        }
    }

    private fun calculateSampleSize(width: Int, height: Int): Int {
        var sample = 1
        while (width / (sample * 2) >= MAX_WIDTH || height / (sample * 2) >= MAX_WIDTH) {
            sample *= 2
        }
        return sample
    }

    private fun applyExifRotation(bitmap: Bitmap, source: Uri): Bitmap {
        val orientation = runCatching {
            resolver.openInputStream(source)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        val rotated = Bitmap.createBitmap(
            bitmap,
            0,
            0,
            bitmap.width,
            bitmap.height,
            matrix,
            true,
        )
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    private fun scaleToWidth(bitmap: Bitmap, maxWidth: Int): Bitmap {
        if (bitmap.width <= maxWidth) return bitmap
        val height = (bitmap.height.toFloat() * maxWidth / bitmap.width).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bitmap, maxWidth, height, true)
        if (scaled !== bitmap) bitmap.recycle()
        return scaled
    }

    private fun writeWebp(bitmap: Bitmap, destination: File, quality: Int): Long {
        destination.outputStream().use { output ->
            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
            if (!bitmap.compress(format, quality, output)) {
                error("Photo could not be encoded")
            }
        }
        return destination.length()
    }

    private fun deleteTemporaryCapture(source: Uri) {
        val path = source.path ?: return
        runCatching {
            val root = File(appContext.cacheDir, "camera_capture").canonicalFile
            val file = File(path).canonicalFile
            if (file.parentFile == root) file.delete()
        }
    }

    private fun deleteManagedFile(path: String) {
        val file = managedFile(path) ?: return
        file.delete()
    }

    private fun managedFile(path: String): File? = runCatching {
        val root = photosDirectory.canonicalFile
        val file = File(path).canonicalFile
        if (file.parentFile == root) file else null
    }.getOrNull()

    companion object {
        const val MAX_WIDTH = 800
        const val WEBP_QUALITY = 75
        const val MAX_PREFERRED_BYTES = 90_000L
        const val MIN_FALLBACK_QUALITY = 55
        const val QUALITY_STEP = 10
    }
}
