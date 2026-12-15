package com.oneclick.locationfinder.core.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import com.oneclick.locationfinder.core.common.Validation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * High-accuracy, on-demand location acquisition using only the platform
 * [LocationManager] (GPS + network providers). No Play Services, no
 * Google dependency and no network are required: capture works fully
 * offline on any Android 7+ device.
 *
 * Fast path: a fresh (≤60 s), accurate (≤50 m) cached fix returns instantly.
 * Otherwise we stream fixes until a good one arrives or the timeout hits,
 * keeping the best fix seen (see [BestFixSelector]). The caller decides
 * what to do with a low-accuracy best fix (warn first, per product rules).
 * Updates are always removed afterwards — no continuous tracking.
 */
interface LocationProvider {
    suspend fun lastKnownFix(): LocationFix?
    suspend fun currentFix(
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        onBestUpdate: (LocationFix) -> Unit = {},
    ): LocationFix?

    companion object {
        const val DEFAULT_TIMEOUT_MS = 20_000L
    }
}

@SuppressLint("MissingPermission") // Caller guarantees a location permission.
class DefaultLocationProvider(context: Context) : LocationProvider {

    private val appContext: Context = context.applicationContext
    private val locationManager: LocationManager? by lazy {
        appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    }

    override suspend fun lastKnownFix(): LocationFix? {
        val manager = locationManager ?: return null
        val fixes = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER,
        ).mapNotNull { provider ->
            try {
                manager.getLastKnownLocation(provider)?.toFix()
            } catch (e: Exception) {
                null
            }
        }
        if (fixes.isEmpty()) return null
        // Best = most accurate, tie-broken by recency (pure selector rules).
        return fixes.reduce { best, candidate ->
            if (BestFixSelector.isBetter(candidate, best)) candidate else best
        }
    }

    override suspend fun currentFix(
        timeoutMs: Long,
        onBestUpdate: (LocationFix) -> Unit,
    ): LocationFix? {
        // 1) Fast path — fresh, good cached fix. No waiting at all.
        val cached = lastKnownFix()
        if (cached != null &&
            BestFixSelector.isGood(cached) &&
            BestFixSelector.ageMillis(cached, SystemClock.elapsedRealtimeNanos()) <=
            BestFixSelector.FAST_PATH_MAX_AGE_MS
        ) {
            onBestUpdate(cached)
            return cached
        }

        var best: LocationFix? = cached?.takeIf {
            BestFixSelector.ageMillis(it, SystemClock.elapsedRealtimeNanos()) <=
                BestFixSelector.LAST_RESORT_MAX_AGE_MS
        }
        best?.let(onBestUpdate)
        if (best != null && BestFixSelector.isGood(best)) return best

        // 2) Stream GPS/network fixes until a good one lands or the budget
        //    ends; the best fix seen is returned either way.
        val streamed = locationManagerFix(timeoutMs) { candidate ->
            if (BestFixSelector.isBetter(candidate, best)) {
                best = candidate
                onBestUpdate(candidate)
            }
            best != null && BestFixSelector.isGood(best!!)
        }
        if (streamed != null && BestFixSelector.isBetter(streamed, best)) {
            best = streamed
            onBestUpdate(streamed)
        }
        return best
    }

    /**
     * Stream GPS/network fixes until [isGoodEnough] accepts one or the budget
     * ends; updates are always removed (no continuous tracking).
     */
    private suspend fun locationManagerFix(
        timeoutMs: Long,
        onCandidate: (LocationFix) -> Boolean,
    ): LocationFix? {
        val manager = locationManager ?: return null
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { provider ->
                try {
                    manager.isProviderEnabled(provider)
                } catch (e: Exception) {
                    false
                }
            }
        if (providers.isEmpty()) return null

        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<LocationFix?> { cont ->
                var bestSeen: LocationFix? = null
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        val fix = location.toFix() ?: return
                        if (BestFixSelector.isBetter(fix, bestSeen)) bestSeen = fix
                        val done = onCandidate(fix)
                        if ((done || BestFixSelector.isGood(fix)) && cont.isActive) {
                            cont.resume(bestSeen)
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
                    override fun onProviderEnabled(provider: String) = Unit
                    override fun onProviderDisabled(provider: String) = Unit
                }
                cont.invokeOnCancellation {
                    try {
                        manager.removeUpdates(listener)
                    } catch (e: Exception) {
                        // Listener may already be gone; nothing to clean up.
                    }
                }
                for (provider in providers) {
                    try {
                        manager.requestLocationUpdates(
                            provider,
                            0L,
                            0f,
                            listener,
                            Looper.getMainLooper(),
                        )
                    } catch (e: Exception) {
                        // Provider vanished between check and request; keep going.
                    }
                }
                // Seed with each provider's last known fix when fresh enough.
                for (provider in providers) {
                    val last = try {
                        manager.getLastKnownLocation(provider)?.toFix()
                    } catch (e: Exception) {
                        null
                    }
                    if (last != null &&
                        BestFixSelector.ageMillis(last, SystemClock.elapsedRealtimeNanos()) <=
                        BestFixSelector.LAST_RESORT_MAX_AGE_MS
                    ) {
                        if (BestFixSelector.isBetter(last, bestSeen)) bestSeen = last
                        if (onCandidate(last) && cont.isActive) {
                            cont.resume(bestSeen)
                            break
                        }
                    }
                }
            }
        }
    }

    private fun Location.toFix(): LocationFix? {
        if (!Validation.isValidCoordinate(latitude, longitude)) return null
        return LocationFix(
            latitude = latitude,
            longitude = longitude,
            accuracyMeters = if (hasAccuracy()) accuracy else null,
            source = (provider ?: "unknown").lowercase(),
            fixTimeMillis = time,
            elapsedRealtimeNanos = elapsedRealtimeNanos,
        )
    }
}
