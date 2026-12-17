package com.oneclick.locationfinder

import android.app.Application
import com.oneclick.locationfinder.BuildConfig
import com.oneclick.locationfinder.core.data.CustomerRepository
import com.oneclick.locationfinder.core.database.AppDatabase
import com.oneclick.locationfinder.core.location.DefaultLocationProvider
import com.oneclick.locationfinder.core.location.LocationProvider
import com.oneclick.locationfinder.core.photo.CustomerPhotoStore
import com.oneclick.locationfinder.core.preferences.AppPreferences
import com.oneclick.locationfinder.core.update.UpdateNotificationManager
import com.oneclick.locationfinder.core.update.UpdateRepository
import com.oneclick.locationfinder.ui.strings.stringsFor
import org.osmdroid.config.Configuration
import java.io.File

/**
 * Application-build singletons: Room database (source of truth), repository,
 * on-demand location provider and preferences. No backend, no account, no
 * background service — each installation belongs to its device owner.
 */
class PlusnetApp : Application() {

    override fun onCreate() {
        super.onCreate()
        // osmdroid app-private persistent SQLite tile cache (80 MB) — zero
        // storage permissions, tiles survive tab switches and app restarts.
        // Worker/queue/in-memory cache sizes keep tiles hot for smooth pinch
        // zoom-in/zoom-out instead of blanking while tiles refetch.
        // Must be configured before any MapView is created.
        val config = Configuration.getInstance()
        config.userAgentValue = "PluswebLocation/${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID})"
        config.osmdroidBasePath = File(cacheDir, "osmdroid")
        config.osmdroidTileCache = File(cacheDir, "osmdroid/tiles")
        config.tileFileSystemCacheMaxBytes = 80L * 1024L * 1024L
        config.tileFileSystemCacheTrimBytes = 60L * 1024L * 1024L
        config.tileDownloadThreads = 6
        config.tileDownloadMaxQueueSize = 80
        config.cacheMapTileCount = 18

        // Initialize notification channel and schedule periodic background update check
        val strings = stringsFor(preferences.language)
        UpdateNotificationManager(this, strings).createChannel()
        UpdateRepository.schedulePeriodicUpdateCheck(this)
    }

    val customerPhotoStore: CustomerPhotoStore by lazy { CustomerPhotoStore(this) }

    val repository: CustomerRepository by lazy {
        CustomerRepository(
            AppDatabase.get(this).customerDao(),
            customerPhotoStore,
        )
    }

    val locationProvider: LocationProvider by lazy {
        DefaultLocationProvider(this)
    }

    val preferences: AppPreferences by lazy { AppPreferences(this) }
}
