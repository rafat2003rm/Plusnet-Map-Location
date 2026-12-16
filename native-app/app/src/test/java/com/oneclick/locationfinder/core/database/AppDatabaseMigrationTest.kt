package com.oneclick.locationfinder.core.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Schema v1 → v2 validation (v3.2.4 phone column).
 *
 * A JVM test cannot open a real SQLite file, so this pins the migration
 * contract exactly: version numbers, the precise ALTER statement (which
 * adds `phone TEXT NOT NULL DEFAULT ''` — existing rows survive untouched
 * and read back `""`), the entity default, and the agreement between the
 * `@Database` version and the migration's start/end versions.
 */
class AppDatabaseMigrationTest {

    @Test
    fun `database is declared schema version 2`() {
        // Room's @Database uses CLASS retention (invisible to reflection), so
        // pin the declaration in the source the compiler/KSP consumes. The
        // migration's endVersion must agree, or Room would never apply it.
        // Gradle's test working dir varies (module dir vs project dir), so
        // walk up a few parents looking for the source file.
        val relative = "app/src/main/java/com/oneclick/locationfinder/core/database/AppDatabase.kt"
        var dir: java.io.File? = java.io.File("").absoluteFile
        var found: java.io.File? = null
        repeat(4) {
            val cwd = dir ?: return@repeat
            // Test working dir is the Gradle project dir locally (native-app/)
            // but the repo root in some CI setups — try both layouts.
            val candidates = listOf(
                java.io.File(cwd, relative),
                java.io.File(cwd, "native-app/$relative"),
            )
            val hit = candidates.firstOrNull { it.isFile }
            if (hit != null) {
                found = hit
                return@repeat
            }
            dir = cwd.parentFile
        }
        assertTrue("AppDatabase.kt must exist at the pinned path", found != null)
        assertTrue(found!!.readText().contains("version = 2"))
        assertEquals(2, AppDatabase.MIGRATION_1_2.endVersion)
    }

    @Test
    fun `migration 1_2 adds phone with empty-string default`() {
        assertEquals(1, AppDatabase.MIGRATION_1_2.startVersion)
        assertEquals(2, AppDatabase.MIGRATION_1_2.endVersion)
        assertEquals(
            "ALTER TABLE customers ADD COLUMN phone TEXT NOT NULL DEFAULT ''",
            AppDatabase.MIGRATION_1_2_SQL,
        )
        // The SQL never drops/recreates the table: rows cannot be lost.
        assertTrue(!AppDatabase.MIGRATION_1_2_SQL.contains("DROP", ignoreCase = true))
        assertTrue(!AppDatabase.MIGRATION_1_2_SQL.contains("CREATE TABLE", ignoreCase = true))
    }

    @Test
    fun `entity phone defaults to empty for pre-v2 style constructions`() {
        val entity = CustomerLocationEntity(
            id = "id-1",
            name = "Rahim",
            latitude = 23.810332,
            longitude = 90.412518,
            accuracyMeters = 12f,
            gpsSource = "gps",
            createdAt = 1_000L,
            updatedAt = 1_000L,
        )
        assertEquals("", entity.phone)
    }
}
