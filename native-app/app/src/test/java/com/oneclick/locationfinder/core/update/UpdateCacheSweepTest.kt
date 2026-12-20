package com.oneclick.locationfinder.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** v3.3.12 audit STB-5: startup sweep of stale downloaded update APKs. */
class UpdateCacheSweepTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun fileNamed(dir: File, name: String): File =
        File(dir, name).apply { writeText("x") }

    @Test
    fun `missing updates dir yields nothing to sweep`() {
        val missing = File(tempFolder.root, "updates")
        assertEquals(emptyList<File>(), UpdateCacheSweep.staleFiles(missing))
        assertEquals(0, UpdateCacheSweep.deleteFiles(emptyList()))
    }

    @Test
    fun `empty keep-set sweeps every stale apk and part file`() {
        val dir = tempFolder.newFolder("updates")
        val oldApk = fileNamed(dir, "Plusnet-Map-Location-v3.3.10.apk")
        val currentApk = fileNamed(dir, "Plusnet-Map-Location-v3.3.11.apk")
        val strandedPart = fileNamed(dir, "Plusnet-Map-Location-v3.3.11.apk.part")

        val stale = UpdateCacheSweep.staleFiles(dir)
        assertEquals(3, stale.size)
        assertEquals(3, UpdateCacheSweep.deleteFiles(stale))
        assertFalse(oldApk.exists())
        assertFalse(currentApk.exists())
        assertFalse(strandedPart.exists())
    }

    @Test
    fun `the current release artifact is kept when named in the keep-set`() {
        val dir = tempFolder.newFolder("updates")
        val keepName = "Plusnet-Map-Location-v3.3.12.apk"
        val keep = fileNamed(dir, keepName)
        val stalePart = fileNamed(dir, "$keepName.part")
        val oldApk = fileNamed(dir, "Plusnet-Map-Location-v3.3.9.apk")

        val stale = UpdateCacheSweep.staleFiles(dir, setOf(keepName))
        assertEquals(listOf(stalePart, oldApk).toSet(), stale.toSet())
        assertEquals(2, UpdateCacheSweep.deleteFiles(stale))
        assertTrue(keep.exists())
        assertFalse(stalePart.exists())
        assertFalse(oldApk.exists())
    }

    @Test
    fun `deleteFiles tolerates already-removed files`() {
        val dir = tempFolder.newFolder("updates")
        val gone = fileNamed(dir, "a.apk")
        gone.delete()
        val remaining = fileNamed(dir, "b.apk")
        assertEquals(1, UpdateCacheSweep.deleteFiles(listOf(gone, remaining)))
        assertFalse(remaining.exists())
    }
}