package com.oneclick.locationfinder.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Local Room database — the single source of truth.
 *
 * Schema history:
 * - v1 (≤ v3.2.3): customers table without `phone`.
 * - v2 (v3.2.4): adds the optional `phone` column via [MIGRATION_1_2].
 *
 * Schema changes always add an explicit [Migration] — never
 * `fallbackToDestructiveMigration`, which would erase customer records.
 */
@Database(
    entities = [CustomerLocationEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun customerDao(): CustomerLocationDao

    companion object {
        /** Exact SQL of the v1 → v2 step (kept as a constant for JVM tests). */
        const val MIGRATION_1_2_SQL: String =
            "ALTER TABLE customers ADD COLUMN phone TEXT NOT NULL DEFAULT ''"

        /**
         * v1 → v2: add the optional customer `phone` column. Existing rows
         * survive untouched and read back with `phone = ""` (SQL DEFAULT).
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(MIGRATION_1_2_SQL)
            }
        }

        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "oneclick-location-finder.db",
                ).addMigrations(MIGRATION_1_2).build().also { instance = it }
            }
    }
}
