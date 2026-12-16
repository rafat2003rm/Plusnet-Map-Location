package com.oneclick.locationfinder.core.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.sql.DriverManager

class AppDatabaseMigrationTest {

    @Test
    fun `database is declared schema version 3 with explicit lossless migration`() {
        val source = File(
            "src/main/java/com/oneclick/locationfinder/core/database/AppDatabase.kt",
        ).readText()

        assertTrue(source.contains("version = 3"))
        assertTrue(source.contains("MIGRATION_1_2, MIGRATION_2_3"))
        assertTrue(source.contains("MIGRATION_2_3_SQL"))
        assertFalse(source.contains("fallbackToDestructiveMigration()"))
        assertFalse(source.contains("fallbackToDestructiveMigrationOnDowngrade()"))
    }

    @Test
    fun `migration 2 to 3 preserves existing rows and adds default identity and photo columns`() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { connection ->
            connection.createStatement().use { statement ->
                statement.executeUpdate(
                    """
                    CREATE TABLE customers (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        latitude REAL NOT NULL,
                        longitude REAL NOT NULL,
                        accuracyMeters REAL,
                        gpsSource TEXT NOT NULL,
                        address TEXT NOT NULL,
                        notes TEXT NOT NULL,
                        category TEXT NOT NULL,
                        isDraft INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        phone TEXT NOT NULL DEFAULT ''
                    )
                    """.trimIndent(),
                )
                statement.executeUpdate(
                    """
                    INSERT INTO customers (
                        id, name, latitude, longitude, accuracyMeters, gpsSource,
                        address, notes, category, isDraft, createdAt, updatedAt, phone
                    ) VALUES (
                        'legacy-1', 'Legacy Customer', 23.810332, 90.412518, 7.5,
                        'gps', 'Dhaka', 'Call first', 'Shop', 0, 1700000000000,
                        1700000001000, '+88017123456'
                    )
                    """.trimIndent(),
                )
            }

            connection.createStatement().use { statement ->
                AppDatabase.MIGRATION_2_3_SQL.forEach(statement::executeUpdate)
            }

            connection.createStatement().use { statement ->
                statement.executeQuery("PRAGMA table_info(customers)").use { columns ->
                    val names = mutableSetOf<String>()
                    while (columns.next()) names += columns.getString("name")
                    assertTrue(names.containsAll(listOf("customerCode", "floorFlat", "boxInfo", "photoPath")))
                }
                statement.executeQuery(
                    """
                    SELECT id, name, latitude, longitude, accuracyMeters, gpsSource,
                           address, notes, category, isDraft, createdAt, updatedAt, phone,
                           customerCode, floorFlat, boxInfo, photoPath
                    FROM customers WHERE id = 'legacy-1'
                    """.trimIndent(),
                ).use { row ->
                    assertTrue(row.next())
                    assertEquals("legacy-1", row.getString("id"))
                    assertEquals("Legacy Customer", row.getString("name"))
                    assertEquals(23.810332, row.getDouble("latitude"), 0.0)
                    assertEquals(90.412518, row.getDouble("longitude"), 0.0)
                    assertEquals(7.5, row.getDouble("accuracyMeters"), 0.0)
                    assertEquals("gps", row.getString("gpsSource"))
                    assertEquals("Dhaka", row.getString("address"))
                    assertEquals("Call first", row.getString("notes"))
                    assertEquals("Shop", row.getString("category"))
                    assertEquals(0, row.getInt("isDraft"))
                    assertEquals(1700000000000L, row.getLong("createdAt"))
                    assertEquals(1700000001000L, row.getLong("updatedAt"))
                    assertEquals("+88017123456", row.getString("phone"))
                    assertEquals("", row.getString("customerCode"))
                    assertEquals("", row.getString("floorFlat"))
                    assertEquals("", row.getString("boxInfo"))
                    assertEquals("", row.getString("photoPath"))
                }
                statement.executeQuery("PRAGMA integrity_check").use { integrity ->
                    assertTrue(integrity.next())
                    assertEquals("ok", integrity.getString(1))
                }
            }
        }
    }
}
