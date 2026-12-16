package com.oneclick.locationfinder.core.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import com.oneclick.locationfinder.core.common.Validation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import java.util.Locale

/** Live telemetry snapshot for the capture dialog's precision meter. */
data class PrecisionProgress(
    val bestAccuracyMeters: Float? = null,
    val satellitesUsed: Int? = null,
    val satellitesVisible: Int? = null,
    val acceptedSamples: Int = 0,
    val targetSamples: Int = PrecisionFixAverager.BURST_MIN_SAMPLES,
    val canUseNow: Boolean = false,
)

enum class PrecisionOutcomeKind { AVERAGED, SINGLE_GPS, WEAK_GPS, NETWORK_FALLBACK }

/** Final result of a precision capture attempt. [fix] is null only when no fix arrived at all. */
data class PrecisionOutcome(
    val fix: LocationFix?,
    val kind: PrecisionOutcomeKind?,
)

/** Point-in-time GNSS health used for the warmed-up fast path and pre-warm state. */
data class GnssSnapshot(
    val satellitesUsed: Int? = null,
    val satellitesVisible: Int? = null,
    val lastGpsAccuracyMeters: Float? = null,
    val warmedUp: Boolean = false,
)

/**
 * Offline Precision GNSS engine access (v3.2.5) over the platform
 * [LocationManager] only — no Play Services, no network requirement:
 *
 * - [capturePrecisionFix] streams **hardware GPS exclusively** for the
 *   auto-lock burst (multi-GNSS: GPS/GLONASS/BeiDou/Galileo as the chipset
 *   reports), feeds the pure [PrecisionSession] gates, and tracks
 *   `GnssStatus` satellite counts. Network fixes are tracked only as an
 *   explicit-consent fallback candidate — never auto-accepted, and
 *   `getLastKnownLocation()` is never used as a capture coordinate.
 * - [startPrewarm]/[stopPrewarm] run a foreground-only lightweight listener
 *   (callers bind it to ON_RESUME/ON_PAUSE); zero background drain.
 * - [currentFix] remains for the map recenter dot (not a capture coordinate).
 *
 * Every registration is removed in `finally`/cancellation — no leaks.
 */
interface LocationProvider {
    suspend fun lastKnownFix(): LocationFix?
    suspend fun currentFix(
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        onBestUpdate: (LocationFix) -> Unit = {},
    ): LocationFix?

    suspend fun capturePrecisionFix(
        timeoutMs: Long = PRECISION_TIMEOUT_MS,
        escapeRequested: () -> Boolean = { false },
        onProgress: (PrecisionProgress) -> Unit = {},
    ): PrecisionOutcome

    fun gnssSnapshot(): GnssSnapshot
    fun startPrewarm()
    fun stopPrewarm()

    companion object {
        const val DEFAULT_TIMEOUT_MS = 20_000L

        /** Cold lock + burst budget; the dialog stays cancellable throughout. */
        const val PRECISION_TIMEOUT_MS = 60_000L
    }
}

@SuppressLint("MissingPermission") // Caller guarantees a location permission.
class DefaultLocationProvider(context: Context) : LocationProvider {

    private val appContext: Context = context.applicationContext
    private val locationManager: LocationManager? by lazy {
        appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    }

    @Volatile private var satellitesUsed: Int? = null
    @Volatile private var satellitesVisible: Int? = null
    @Volatile private var prewarmLastFix: LocationFix? = null

    private var prewarmListener: LocationListener? = null
    private var prewarmCallback: GnssStatus.Callback? = null
    @Volatile private var prewarmActive = false

    /**
     * Shared GNSS callback core: counts used/visible satellites. The
     * list-based `getSatellites()` exists only on API 30+, while the legacy
     * indexed getter was removed from newer SDK stubs — so both shapes are
     * reached reflectively, keeping minSdk 24 safe with graceful nulls on
     * hardware that reports nothing.
     */
    private fun countSatellites(status: GnssStatus) {
        try {
            val satellites: List<*>? = try {
                status.javaClass.getMethod("getSatellites").invoke(status) as? List<*>
            } catch (e: Exception) {
                null
            }
            if (satellites != null) {
                var used = 0
                for (satellite in satellites) {
                    val inFix = satellite?.javaClass?.getMethod("usedInFix")
                        ?.invoke(satellite) as? Boolean
                    if (inFix == true) used++
                }
                satellitesVisible = satellites.size
                satellitesUsed = used
                return
            }
            val total = status.javaClass.getMethod("getSatelliteCount")
                .invoke(status) as Int
            var used = 0
            for (i in 0 until total) {
                val satellite = status.javaClass.getMethod("getSatellite", Int::class.javaPrimitiveType)
                    .invoke(status, i) ?: continue
                val inFix = satellite.javaClass.getMethod("usedInFix")
                    .invoke(satellite) as? Boolean
                if (inFix == true) used++
            }
            satellitesVisible = total
            satellitesUsed = used
        } catch (e: Exception) {
            // Hardware without GNSS status: counts stay null (gate passes unreported).
        }
    }

    private fun newGnssCallback(onStatus: () -> Unit = {}): GnssStatus.Callback =
        object : GnssStatus.Callback() {
            override fun onSatelliteStatusChanged(status: GnssStatus) {
                countSatellites(status)
                onStatus()
            }
        }

    private fun registerGnss(manager: LocationManager, callback: GnssStatus.Callback) {
        try {
            manager.registerGnssStatusCallback(callback)
        } catch (e: Exception) {
            // No GNSS callback support on this device; capture still works via fixes.
        }
    }

    private fun unregisterGnss(manager: LocationManager, callback: GnssStatus.Callback) {
        try {
            manager.unregisterGnssStatusCallback(callback)
        } catch (e: Exception) {
            // Already unregistered.
        }
    }

    override fun gnssSnapshot(): GnssSnapshot {
        val last = prewarmLastFix
        val used = satellitesUsed
        val acc = last?.accuracyMeters
        val fresh = last != null &&
            BestFixSelector.ageMillis(last, SystemClock.elapsedRealtimeNanos()) <= 30_000L
        val warmed = used != null && used >= PrecisionFixAverager.MIN_SATELLITES_USED &&
            acc != null && acc.isFinite() && acc <= 10f && fresh
        return GnssSnapshot(
            satellitesUsed = used,
            satellitesVisible = satellitesVisible,
            lastGpsAccuracyMeters = acc,
            warmedUp = warmed,
        )
    }

    override fun startPrewarm() {
        if (prewarmActive) return
        val manager = locationManager ?: return
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val fix = location.toFix() ?: return
                if (PrecisionFixAverager.isHardwareGps(fix)) {
                    prewarmLastFix = fix
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
        }
        try {
            manager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER, 1_000L, 0f, listener, Looper.getMainLooper(),
            )
        } catch (e: Exception) {
            return // No permission / no GPS provider: pre-warm is best-effort only.
        }
        val callback = newGnssCallback()
        registerGnss(manager, callback)
        prewarmListener = listener
        prewarmCallback = callback
        prewarmActive = true
    }

    override fun stopPrewarm() {
        val manager = locationManager
        prewarmListener?.let { listener ->
            try {
                manager?.removeUpdates(listener)
            } catch (e: Exception) {
                // Already gone.
            }
        }
        val callback = prewarmCallback
        if (manager != null && callback != null) unregisterGnss(manager, callback)
        prewarmListener = null
        prewarmCallback = null
        prewarmActive = false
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
        // NOTE: display/recenter only — never used as a capture coordinate.
        return fixes.reduce { best, candidate ->
            if (BestFixSelector.isBetter(candidate, best)) candidate else best
        }
    }

    /**
     * Recenter-dot helper (Map "My Location"): short GPS-only stream.
     * Deliberately NOT the capture path — capture uses [capturePrecisionFix].
     */
    override suspend fun currentFix(
        timeoutMs: Long,
        onBestUpdate: (LocationFix) -> Unit,
    ): LocationFix? {
        val manager = locationManager ?: return null
        val gpsEnabled = try {
            manager.isProviderEnabled(LocationManager.GPS_PROVIDER)
        } catch (e: Exception) {
            false
        }
        if (!gpsEnabled) return lastKnownFix()
        val deferred = CompletableDeferred<LocationFix?>()
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val fix = location.toFix() ?: return
                onBestUpdate(fix)
                if (!deferred.isCompleted) deferred.complete(fix)
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
        }
        try {
            manager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER, 0L, 0f, listener, Looper.getMainLooper(),
            )
            val streamed = try {
                withTimeout(timeoutMs) { deferred.await() }
            } catch (e: TimeoutCancellationException) {
                null
            }
            return streamed ?: lastKnownFix()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return lastKnownFix()
        } finally {
            try {
                manager.removeUpdates(listener)
            } catch (e: Exception) {
                // Already gone.
            }
        }
    }

    override suspend fun capturePrecisionFix(
        timeoutMs: Long,
        escapeRequested: () -> Boolean,
        onProgress: (PrecisionProgress) -> Unit,
    ): PrecisionOutcome {
        val manager = locationManager ?: return PrecisionOutcome(null, null)
        val session = PrecisionSession(warmedUp = gnssSnapshot().warmedUp)
        session.onGnssStatus(satellitesUsed, satellitesVisible)
        val deferred = CompletableDeferred<PrecisionOutcome>()

        fun emitProgress() {
            onProgress(
                PrecisionProgress(
                    bestAccuracyMeters = session.bestGpsFix?.accuracyMeters
                        ?: session.networkFallbackFix?.accuracyMeters,
                    satellitesUsed = satellitesUsed,
                    satellitesVisible = satellitesVisible,
                    acceptedSamples = session.burstCount,
                    targetSamples = PrecisionFixAverager.BURST_MIN_SAMPLES,
                    canUseNow = session.canUseNow,
                ),
            )
        }

        fun maybeEscape() {
            if (escapeRequested() && session.canUseNow && !deferred.isCompleted) {
                val fix = session.bestGpsFix
                if (fix != null) {
                    deferred.complete(PrecisionOutcome(fix, PrecisionOutcomeKind.SINGLE_GPS))
                }
            }
        }

        val gpsListener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val fix = location.toFix() ?: return
                val event = session.onFix(fix)
                emitProgress()
                when (event) {
                    is PrecisionEvent.Ready -> if (!deferred.isCompleted) {
                        deferred.complete(PrecisionOutcome(event.fix, PrecisionOutcomeKind.AVERAGED))
                    }
                    else -> maybeEscape()
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
        }
        // Network listener exists ONLY to track the explicit-consent fallback
        // candidate; its fixes can never auto-lock (session enforces this).
        val networkListener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val fix = location.toFix() ?: return
                session.onFix(fix)
                emitProgress()
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
        }
        val gnssCallback = newGnssCallback {
            session.onGnssStatus(satellitesUsed, satellitesVisible)
            emitProgress()
            // Gate may have just opened with a full burst already collected.
            if (session.burstCount >= PrecisionFixAverager.BURST_MIN_SAMPLES &&
                session.satelliteGatePassed && !deferred.isCompleted
            ) {
                session.partialAverageOrNull()?.let { averaged ->
                    deferred.complete(PrecisionOutcome(averaged, PrecisionOutcomeKind.AVERAGED))
                }
            }
            maybeEscape()
        }

        emitProgress()
        try {
            try {
                manager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER, 0L, 0f, gpsListener, Looper.getMainLooper(),
                )
            } catch (e: Exception) {
                // GPS unavailable/disabled: network fallback tracking may still serve.
            }
            try {
                manager.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER, 0L, 0f, networkListener, Looper.getMainLooper(),
                )
            } catch (e: Exception) {
                // No network provider: hardware-only capture continues.
            }
            registerGnss(manager, gnssCallback)
            if (deferred.isCompleted) return deferred.await()
            return try {
                withTimeout(timeoutMs) { deferred.await() }
            } catch (e: TimeoutCancellationException) {
                timeoutOutcome(session)
            }
        } catch (e: CancellationException) {
            throw e
        } finally {
            try {
                manager.removeUpdates(gpsListener)
            } catch (e: Exception) {
                // Already gone.
            }
            try {
                manager.removeUpdates(networkListener)
            } catch (e: Exception) {
                // Already gone.
            }
            unregisterGnss(manager, gnssCallback)
        }
    }

    private fun timeoutOutcome(session: PrecisionSession): PrecisionOutcome {
        // Partial averaging at timeout still honours the satellite gate:
        // a blocked gate drops to the consent dialog (WEAK_GPS) instead.
        if (session.satelliteGatePassed) {
            session.partialAverageOrNull()?.let { averaged ->
                return PrecisionOutcome(averaged, PrecisionOutcomeKind.AVERAGED)
            }
        }
        session.bestGpsFix?.let { bestGps ->
            return PrecisionOutcome(bestGps, PrecisionOutcomeKind.WEAK_GPS)
        }
        session.networkFallbackFix?.let { network ->
            // Honest provenance: persisted only after explicit user consent.
            return PrecisionOutcome(
                network.copy(source = PrecisionFixAverager.SOURCE_NETWORK_FALLBACK),
                PrecisionOutcomeKind.NETWORK_FALLBACK,
            )
        }
        return PrecisionOutcome(null, null)
    }

    private fun Location.toFix(): LocationFix? {
        if (!Validation.isValidCoordinate(latitude, longitude)) return null
        val providerName = (provider ?: "unknown").lowercase(Locale.US)
        return LocationFix(
            latitude = latitude,
            longitude = longitude,
            accuracyMeters = if (hasAccuracy()) accuracy else null,
            source = providerName,
            fixTimeMillis = time,
            elapsedRealtimeNanos = elapsedRealtimeNanos,
        )
    }
}
