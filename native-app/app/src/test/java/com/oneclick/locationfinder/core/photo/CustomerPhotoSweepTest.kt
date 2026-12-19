package com.oneclick.locationfinder.core.photo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * v3.3.7 audit M-4: the pure sweep logic behind
 * [CustomerPhotoStore.sweepOrphans] / [CustomerPhotoStore.clearCameraTempCache].
 * Only `.webp` files directly inside the photo directory that Room does NOT
 * reference may ever be deleted; the camera-temp wipe only empties files
 * inside its own directory.
 */
class CustomerPhotoSweepTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun fileIn(dir: File, name: String, bytes: ByteArray = byteArrayOf(1, 2, 3)): File =
        File(dir, name).apply { writeBytes(bytes) }

    @Test
    fun `deleteOrphans removes unreferenced webp files only`() {
        val dir = temp.newFolder("customer_photos")
        val referenced = fileIn(dir, "keep.webp", byteArrayOf(9))
        val orphanOne = fileIn(dir, "orphan-1.webp")
        val orphanTwo = fileIn(dir, "ORPHAN-2.WEBP")
        val notAPhoto = File(dir, "notes.txt").apply { writeText("x") }

        // Blank/whitespace reference entries are ignored, never treated as paths.
        val deleted = CustomerPhotoSweep.deleteOrphans(
            dir,
            setOf(referenced.absolutePath, "   ", ""),
        )

        assertEquals(2, deleted)
        assertTrue(referenced.isFile) // the referenced photo survives untouched
        assertFalse(orphanOne.exists())
        assertFalse(orphanTwo.exists())
        assertTrue(notAPhoto.isFile) // non-webp files are never swept here
    }

    @Test
    fun `deleteOrphans matches referenced paths after trimming`() {
        val dir = temp.newFolder("photos")
        val referenced = fileIn(dir, "keep.webp")
        fileIn(dir, "orphan.webp")

        val deleted = CustomerPhotoSweep.deleteOrphans(
            dir,
            setOf("  ${referenced.absolutePath}  "),
        )

        assertEquals(1, deleted)
        assertTrue(referenced.isFile)
        assertFalse(File(dir, "orphan.webp").exists())
    }

    @Test
    fun `deleteOrphans ignores missing directories and never descends into subdirectories`() {
        val missing = File(temp.root, "nope")
        assertEquals(0, CustomerPhotoSweep.deleteOrphans(missing, emptySet()))

        val dir = temp.newFolder("photos")
        val sub = File(dir, "sub").apply { mkdirs() }
        val deep = fileIn(sub, "deep.webp")

        assertEquals(0, CustomerPhotoSweep.deleteOrphans(dir, emptySet()))
        assertTrue(sub.isDirectory) // the subdirectory itself is untouched
        assertTrue(deep.isFile) // and so is everything inside it
    }

    @Test
    fun `clearDirectory wipes files but keeps the directory itself`() {
        val dir = temp.newFolder("camera_capture")
        fileIn(dir, "a.jpg")
        fileIn(dir, "b.webp")
        val sub = File(dir, "sub").apply { mkdirs() }

        val deleted = CustomerPhotoSweep.clearDirectory(dir)

        assertEquals(2, deleted)
        assertTrue(dir.isDirectory)
        assertFalse(File(dir, "a.jpg").exists())
        assertFalse(File(dir, "b.webp").exists())
        assertTrue(sub.isDirectory) // recursion is deliberately out of scope
    }

    @Test
    fun `clearDirectory on a missing directory is a no-op`() {
        assertEquals(0, CustomerPhotoSweep.clearDirectory(File(temp.root, "missing")))
    }
}