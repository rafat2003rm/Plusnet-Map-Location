package com.oneclick.locationfinder

import android.app.Application
import com.oneclick.locationfinder.core.data.CustomerRepository
import com.oneclick.locationfinder.core.database.AppDatabase
import com.oneclick.locationfinder.core.location.DefaultLocationProvider
import com.oneclick.locationfinder.core.location.LocationProvider
import com.oneclick.locationfinder.core.photo.CustomerPhotoStore
import com.oneclick.locationfinder.core.preferences.AppPreferences
import com.oneclick.locationfinder.core.update.UpdateNotificationManager
import com.oneclick.locationfinder.core.update.UpdateRepository
import com.oneclick.locationfinder.ui.strings.stringsFor

/**
 * Application-build singletons: Room database (source of truth), repository,
 * on-demand location provider and preferences. No backend, no account, no
 * background service — each installation belongs to its device owner.
 */
class PlusnetApp : Application() {

    override fun onCreate() {
        super.onCreate()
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
