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
            val manifest = outcome.manifest
            if (manifest != null) {
                val decision = UpdatePolicy.decide(
                    com.oneclick.locationfinder.BuildConfig.VERSION_CODE,
                    manifest,
                )
                val isMandatory = decision == UpdateDecision.MANDATORY_UPDATE_REQUIRED
                if (decision == UpdateDecision.OPTIONAL_UPDATE_AVAILABLE || isMandatory) {
                    val prefs = applicationContext.getSharedPreferences(
                        UpdateNotificationPolicy.PREFS_NAME,
                        Context.MODE_PRIVATE,
                    )
                    val legacyLastNotified = prefs.getInt(
                        UpdateNotificationPolicy.KEY_LAST_NOTIFIED_VERSION_CODE,
                        -1,
                    )
                    val lastOptional = maxOf(
                        legacyLastNotified,
                        prefs.getInt(
                            UpdateNotificationPolicy.KEY_LAST_OPTIONAL_NOTIFIED_VERSION_CODE,
                            -1,
                        ),
                    )
                    val lastMandatory = maxOf(
                        legacyLastNotified,
                        prefs.getInt(
                            UpdateNotificationPolicy.KEY_LAST_MANDATORY_NOTIFIED_VERSION_CODE,
                            -1,
                        ),
                    )
                    val skipped = prefs.getInt(
                        UpdateNotificationPolicy.KEY_SKIPPED_OPTIONAL_VERSION_CODE,
                        -1,
                    )
                    if (UpdateNotificationPolicy.shouldNotify(
                            manifest.latestVersionCode,
                            isMandatory,
                            lastOptional,
                            lastMandatory,
                            skipped,
                        )
                    ) {
                        val strings = com.oneclick.locationfinder.ui.strings.stringsFor(
                            com.oneclick.locationfinder.core.preferences.AppPreferences(applicationContext).language
                        )
                        val notificationManager = UpdateNotificationManager(applicationContext, strings)
                        val posted = notificationManager.postUpdateNotification(
                            manifest,
                            isMandatory,
                        )
                        if (posted) {
                            val editor = prefs.edit()
                            if (isMandatory) {
                                editor.putInt(
                                    UpdateNotificationPolicy.KEY_LAST_MANDATORY_NOTIFIED_VERSION_CODE,
                                    manifest.latestVersionCode,
                                )
                            } else {
                                editor.putInt(
                                    UpdateNotificationPolicy.KEY_LAST_OPTIONAL_NOTIFIED_VERSION_CODE,
                                    manifest.latestVersionCode,
                                )
                            }
                            editor.putInt(
                                UpdateNotificationPolicy.KEY_LAST_NOTIFIED_VERSION_CODE,
                                maxOf(manifest.latestVersionCode, legacyLastNotified),
                            ).apply()
                        }
                    }
                }
            }
            if (UpdateWorkPolicy.shouldRetry(outcome.error, outcome.httpStatusCode)) {
                Result.retry()
            } else {
                Result.success()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            com.oneclick.locationfinder.core.update.UpdateLog.e("Background update check failed", e)
            Result.retry()
        }
    }

    companion object {
        const val WORK_NAME = "periodic_update_check"
        const val INTERVAL_HOURS = 6L
    }
}