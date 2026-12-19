package com.oneclick.locationfinder

import android.app.Application
import android.util.Log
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import java.io.File

/**
 * Application-build singletons: Room database (source of truth), repository,
 * on-demand location provider and preferences. No backend, no account, no
 * background service — each installation belongs to its device owner.
 */
class PlusnetApp : Application() {

    /**
     * Application-scoped scope for startup work that touches disk
     * (v3.3.7 audit M-5). Lives as long as the process; every launch below
     * runs on [Dispatchers.IO] so cold start never blocks the main thread.
     */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // osmdroid app-private persistent SQLite tile cache (80 MB) — zero
        // storage permissions, tiles survive tab switches and app restarts.
        // Worker/queue/in-memory cache sizes keep tiles hot for smooth pinch
        // zoom-in/zoom-out instead of blanking while tiles refetch.
        // Must be configured before any MapView is created — the only part
        // of startup that stays synchronous in onCreate().
        val config = Configuration.getInstance()
        config.userAgentValue = "PluswebLocation/${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID})"
        config.osmdroidBasePath = File(cacheDir, "osmdroid")
        config.osmdroidTileCache = File(cacheDir, "osmdroid/tiles")
        config.tileFileSystemCacheMaxBytes = 80L * 1024L * 1024L
        config.tileFileSystemCacheTrimBytes = 60L * 1024L * 1024L
        config.tileDownloadThreads = 6
        config.tileDownloadMaxQueueSize = 80
        config.cacheMapTileCount = 18

        // v3.3.7 audit M-4 + M-5: the language pref read (first
        // SharedPreferences disk load), the notification channel, the
        // WorkManager periodic schedule, and the orphan-photo/camera-temp
        // sweep all touch disk — none of it may run on the main thread at
        // startup. Room itself is built lazily inside this IO coroutine.
        appScope.launch {
            val strings = stringsFor(preferences.language)
            UpdateNotificationManager(this@PlusnetApp, strings).createChannel()
            UpdateRepository.schedulePeriodicUpdateCheck(this@PlusnetApp)
            runCatching {
                val referenced = repository.referencedPhotoPaths()
                val sweptOrphans = customerPhotoStore.sweepOrphans(referenced)
                val sweptTemp = customerPhotoStore.clearCameraTempCache()
                if (sweptOrphans > 0 || sweptTemp > 0) {
                    Log.i(TAG, "Startup photo sweep: $sweptOrphans orphan photo(s), $sweptTemp camera temp file(s) removed")
                }
            }.onFailure {
                // Never block startup over hygiene cleanup; log the class
                // only (no customer data, no paths).
                Log.w(TAG, "Startup photo sweep skipped: ${it.javaClass.simpleName}")
            }
        }
    }

    private companion object {
        const val TAG = "PluswebApp"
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
