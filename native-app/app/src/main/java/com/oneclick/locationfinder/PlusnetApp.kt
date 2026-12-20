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
import com.oneclick.locationfinder.core.update.UpdateCacheSweep
import com.oneclick.locationfinder.core.update.UpdateManifestParser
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
        // osmdroid app-private persistent SQLite tile cache (120 MB) — zero
        // storage permissions, tiles survive tab switches and app restarts.
        // v3.3.11 zoom/tab-switch fix: the old 18-tile in-memory cache could
        // not even hold a single FHD+ screen of tiles, so every pinch zoom or
        // pan immediately evicted tiles (broken rectangular blocks) and every
        // Home ↔ Map switch refetched from scratch. 96 tiles hold the visible
        // screen plus its zoom neighbourhood; 8 download threads + a 120-slot
        // queue keep refetches fast; the 14-day disk freshness makes
        // previously viewed areas load instantaneously from SQLite.
        // Must be configured before any MapView is created — the only part
        // of startup that stays synchronous in onCreate().
        val config = Configuration.getInstance()
        config.userAgentValue = "PluswebLocation/${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID})"
        config.osmdroidBasePath = File(cacheDir, "osmdroid")
        config.osmdroidTileCache = File(cacheDir, "osmdroid/tiles")
        config.tileFileSystemCacheMaxBytes = 120L * 1024L * 1024L
        config.tileFileSystemCacheTrimBytes = 90L * 1024L * 1024L
        config.tileDownloadThreads = 8
        config.tileDownloadMaxQueueSize = 120
        config.cacheMapTileCount = 96
        config.expirationOverrideDuration = 14L * 24L * 60L * 60L * 1000L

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
            // v3.3.12 audit STB-5: sweep stale downloaded update APKs and
            // half-finished .part streams off cacheDir/updates. A verified
            // APK is session-scoped (UpdateViewModel re-downloads on demand),
            // so only the artifact of the last validated cached manifest is
            // kept — for the rare case the system installer re-reads it after
            // a process restart. Everything else (old-release APKs, stranded
            // .part files) is deleted. Runs on this IO scope, never on Main.
            runCatching {
                val updatesDir = File(cacheDir, UpdateCacheSweep.UPDATES_DIR_NAME)
                val cachedManifest = UpdateRepository(this@PlusnetApp).cachedManifest()
                val keep = if (cachedManifest != null &&
                    !UpdateManifestParser.isPlaceholder(cachedManifest)
                ) {
                    setOf(UpdateManifestParser.apkFileName(cachedManifest.releaseTag))
                } else {
                    emptySet()
                }
                val deleted = UpdateCacheSweep.deleteFiles(
                    UpdateCacheSweep.staleFiles(updatesDir, keep),
                )
                if (deleted > 0) {
                    Log.i(TAG, "Startup update-cache sweep: $deleted stale file(s) removed")
                }
            }.onFailure {
                Log.w(TAG, "Startup update-cache sweep skipped: ${it.javaClass.simpleName}")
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
