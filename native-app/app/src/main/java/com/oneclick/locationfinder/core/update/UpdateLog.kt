package com.oneclick.locationfinder.core.update

import android.annotation.SuppressLint
import android.util.Log

/**
 * Minimal logcat diagnostics for the update pipeline (v3.2.3 fix).
 *
 * Until now every catch block in `core/update` discarded the exception
 * object, so a real-device failure surfaced only as the generic
 * "Something went wrong" (`UNKNOWN`) with nothing in logcat to diagnose.
 * All mapped catches now log the exception class + message under one tag.
 *
 * The update flow never touches customer names, coordinates, notes or
 * backups, so these logs are safe by construction; they carry exception
 * metadata and HTTP status codes only.
 *
 * The default sink wraps `android.util.Log` in try/catch: JVM unit tests
 * run against the unmocked android.jar stubs, which throw when `Log` is
 * called — logging must stay best-effort there. Tests may replace
 * [sink] (or null it) to assert on / silence diagnostics.
 */
@SuppressLint("LogNotTimber")
internal object UpdateLog {
    const val TAG: String = "PluswebUpdater"

    @Volatile
    var sink: ((message: String, error: Throwable?) -> Unit)? = { message, error ->
        try {
            if (error != null) {
                Log.e(TAG, message, error)
            } else {
                Log.e(TAG, message)
            }
        } catch (_: Throwable) {
            // android.util.Log is unmocked on the JVM test host; logging is
            // deliberately best-effort and never fails the pipeline.
        }
    }

    fun e(message: String, error: Throwable? = null) {
        sink?.invoke(message, error)
    }
}
