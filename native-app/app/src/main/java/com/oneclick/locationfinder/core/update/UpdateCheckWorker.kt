package com.oneclick.locationfinder.core.update

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Periodic WorkManager worker that checks for app updates in the background.
 * Runs every 6 hours with network constraint.
 */
class UpdateCheckWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val repository = UpdateRepository(applicationContext)
            val outcome = repository.fetchLatest()
            val manifest = outcome.manifest ?: return@withContext Result.success()

            val decision = UpdatePolicy.decide(
                com.oneclick.locationfinder.BuildConfig.VERSION_CODE,
                manifest,
            )

            if (decision == UpdateDecision.OPTIONAL_UPDATE_AVAILABLE ||
                decision == UpdateDecision.MANDATORY_UPDATE_REQUIRED) {

                val prefs = applicationContext.getSharedPreferences(
                    UpdateNotificationPolicy.PREFS_NAME,
                    Context.MODE_PRIVATE,
                )
                val lastNotifiedVersionCode = prefs.getInt(
                    UpdateNotificationPolicy.KEY_LAST_NOTIFIED_VERSION_CODE,
                    -1,
                )

                if (UpdateNotificationPolicy.shouldNotify(
                        manifest.latestVersionCode,
                        lastNotifiedVersionCode,
                    )
                ) {
                    val strings = com.oneclick.locationfinder.ui.strings.stringsFor(
                        com.oneclick.locationfinder.core.preferences.AppPreferences(applicationContext).language
                    )
                    val notificationManager = UpdateNotificationManager(applicationContext, strings)
                    val posted = notificationManager.postUpdateNotification(
                        manifest,
                        decision == UpdateDecision.MANDATORY_UPDATE_REQUIRED,
                    )

                    if (posted) {
                        prefs.edit()
                            .putInt(
                                UpdateNotificationPolicy.KEY_LAST_NOTIFIED_VERSION_CODE,
                                manifest.latestVersionCode,
                            )
                            .apply()
                    }
                }
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Log error but don't retry - periodic work will run again on next interval
            com.oneclick.locationfinder.core.update.UpdateLog.e("Background update check failed", e)
            Result.success()
        }
    }

    companion object {
        const val WORK_NAME = "periodic_update_check"
        const val INTERVAL_HOURS = 6L
    }
}