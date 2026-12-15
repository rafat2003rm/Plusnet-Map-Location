package com.oneclick.locationfinder.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Local Room database — the single source of truth. Version 1 for the native
 * rewrite; future schema changes must add a Migration (never
 * `fallbackToDestructiveMigration`, which would erase customer records).
 */
@Database(
    entities = [CustomerLocationEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun customerDao(): CustomerLocationDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "oneclick-location-finder.db",
                ).build().also { instance = it }
            }
    }
}
