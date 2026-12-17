package com.oneclick.locationfinder.core.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.net.wifi.WifiManager
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.gms.tasks.Task
import com.oneclick.locationfinder.core.common.Validation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Hardware GNSS sampling interval during a precision capture (v3.3.5):
 * two fixes per second so `usedInFix` is real from the first second, with
 * zero distance filtering.
 */
private const val GPS_CAPTURE_INTERVAL_MS = 500L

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

data class PrecisionOutcome(
    val fix: LocationFix?,
    val kind: PrecisionOutcomeKind?,
)

data class GnssSnapshot(
    val satellitesUsed: Int? = null,
    val satellitesVisible: Int? = null,
    val lastGpsAccuracyMeters: Float? = null,
    val warmedUp: Boolean = false,
)

enum class WifiScanStatus {
    AVAILABLE,
    WIFI_DISABLED,
    UNKNOWN,
}

/**
 * Pure Wi-Fi guidance rule (v3.3.5).
 *
 * `WifiManager.isScanThrottleEnabled` is deliberately NOT consulted: on
 * Android 10+ it is `true` on every normal phone even when Wi-Fi and Wi-Fi
 * scanning are both switched ON, which permanently produced a false
 * "Wi-Fi scanning is limited" warning. The tip is only ever justified when
 * Wi-Fi is genuinely turned off.
 */
object WifiScanStatusRule {
    fun status(managerAvailable: Boolean, wifiEnabled: Boolean): WifiScanStatus = when {
        !managerAvailable -> WifiScanStatus.UNKNOWN
        !wifiEnabled -> WifiScanStatus.WIFI_DISABLED
        else -> WifiScanStatus.AVAILABLE
    }
}

class WifiScanChecker(context: Context) {
    private val appContext = context.applicationContext
    private val wifiManager by lazy {
        appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    }

    fun status(): WifiScanStatus = runCatching {
        val manager = wifiManager
            ?: return WifiScanStatusRule.status(managerAvailable = false, wifiEnabled = false)
        WifiScanStatusRule.status(
            managerAvailable = true,
            wifiEnabled = manager.isWifiEnabled,
        )
    }.getOrDefault(WifiScanStatus.UNKNOWN)
}

interface LocationProvider {
    suspend fun lastKnownFix(): LocationFix?

    /**
     * One-shot "where am I now" lookup (Map my-location FAB, v3.3.5).
     *
     * Asks the fused provider for a fresh high-accuracy fix (GPS + Wi-Fi +
     * cell + sensors — this is what works indoors), then its cached
     * `lastLocation`, then the platform `LocationManager` caches. It never
     * waits on the raw GPS provider alone, which is what made the FAB fail
     * indoors and show a generic error.
     */
    suspend fun singleShotFix(timeoutMs: Long = SINGLE_SHOT_TIMEOUT_MS): LocationFix?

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

    /** Gentle low-power blue-dot listener for the Map tab only (no GnssStatus.Callback). */
    fun startMapDotListener()
    fun stopMapDotListener()

    companion object {
        const val DEFAULT_TIMEOUT_MS = 20_000L

        /**
         * Cap for the one-shot my-location lookup (Map FAB). The fused
         * provider normally answers in well under a second, even indoors.
         */
        const val SINGLE_SHOT_TIMEOUT_MS = 8_000L

        /**
         * Hard cap for a precision capture: 18 s. A cold start (radio just
         * switched on indoors) can need most of that before the first usable
         * satellite lock lands — the old 6 s cap killed the radio mid cold
         * start and forced 20-30 m coarse fixes. Radios are always torn down
         * the moment the cap is reached.
         */
        const val PRECISION_TIMEOUT_MS = 18_000L
    }
}

@SuppressLint("MissingPermission")
class DefaultLocationProvider(context: Context) : LocationProvider {
    private val appContext: Context = context.applicationContext
    private val locationManager: LocationManager? by lazy {
        appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    }
    private val fusedClient: FusedLocationProviderClient? by lazy {
        try {
            if (GoogleApiAvailability.getInstance()
                    .isGooglePlayServicesAvailable(appContext) == ConnectionResult.SUCCESS
            ) {
                LocationServices.getFusedLocationProviderClient(appContext)
            } else {
                null
            }
        } catch (e: Exception) {
            null
        }
    }
    private val gnssTelemetry = GnssTelemetryStore()

    @Volatile private var satellitesUsed: Int? = null
    @Volatile private var satellitesVisible: Int? = null
    @Volatile private var prewarmLastFix: LocationFix? = null

    private var mapDotCallback: LocationCallback? = null
    @Volatile private var mapDotActive = false

    @Suppress("DEPRECATION")
    private fun readGnssTelemetry(status: GnssStatus): GnssTelemetrySnapshot {
        val observedAt = SystemClock.elapsedRealtimeNanos()
        return try {
            val usedCn0 = mutableListOf<Float>()
            val visible = status.satelliteCount
            var used = 0
            for (index in 0 until visible) {
                if (!status.usedInFix(index)) continue
                used++
                val cn0 = status.getCn0DbHz(index)
                if (cn0.isFinite() && cn0 >= 0f) usedCn0 += cn0
            }
            val medianCn0 = if (usedCn0.isEmpty()) {
                null
            } else {
                PrecisionFixAverager.median(usedCn0.map { it.toDouble() })
            }
            GnssTelemetrySnapshot(
                usedInFix = used,
                visible = visible,
                medianCn0DbHz = medianCn0,
                elapsedRealtimeNanos = observedAt,
            )
        } catch (e: Exception) {
            GnssTelemetrySnapshot(
                usedInFix = null,
                visible = null,
                medianCn0DbHz = null,
                elapsedRealtimeNanos = observedAt,
            )
        }
    }

    private fun newGnssCallback(onStatus: () -> Unit = {}): GnssStatus.Callback =
        object : GnssStatus.Callback() {
            override fun onSatelliteStatusChanged(status: GnssStatus) {
                val telemetry = readGnssTelemetry(status)
                gnssTelemetry.update(telemetry)
                satellitesUsed = telemetry.usedInFix
                satellitesVisible = telemetry.visible
                onStatus()
            }
        }

    private fun registerGnss(manager: LocationManager, callback: GnssStatus.Callback): Boolean {
        return try {
            manager.registerGnssStatusCallback(callback, Handler(Looper.getMainLooper()))
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun unregisterGnss(manager: LocationManager, callback: GnssStatus.Callback) {
        try {
            manager.unregisterGnssStatusCallback(callback)
        } catch (e: Exception) {
        }
    }

    override fun gnssSnapshot(): GnssSnapshot {
        val last = prewarmLastFix
        val used = satellitesUsed
        val accuracy = last?.accuracyMeters
        val fresh = last != null &&
            BestFixSelector.ageMillis(last, SystemClock.elapsedRealtimeNanos()) <= 30_000L
        val warmed = used != null &&
            used >= PrecisionFixAverager.MIN_SATELLITES_USED &&
            accuracy != null &&
            accuracy.isFinite() &&
            accuracy <= PrecisionFixAverager.CLEAN_ACCURACY_METERS &&
            fresh
        return GnssSnapshot(
            satellitesUsed = used,
            satellitesVisible = satellitesVisible,
            lastGpsAccuracyMeters = accuracy,
            warmedUp = warmed,
        )
    }

    override fun startMapDotListener() {
        if (mapDotActive) return
        val client = fusedClient ?: return
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                if (!mapDotActive) return
                for (location in result.locations) {
                    val measuredAt = location.elapsedRealtimeNanos.takeIf { it > 0L }
                        ?: SystemClock.elapsedRealtimeNanos()
                    val fix = location.toFix(
                        sourceOverride = PrecisionFixAverager.SOURCE_FUSED,
                        observedElapsedRealtimeNanos = measuredAt,
                        associateTelemetry = false,
                    ) ?: continue
                    if (PrecisionFixAverager.isCaptureSource(fix.source)) {
                        prewarmLastFix = fix
                    }
                }
            }
        }
        val request = LocationRequest.Builder(
            Priority.PRIORITY_BALANCED_POWER_ACCURACY,
            5_000L,
        ).setMinUpdateIntervalMillis(5_000L)
            .setMinUpdateDistanceMeters(8f)
            .build()
        mapDotCallback = callback
        try {
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
                .addOnFailureListener {
                    try {
                        client.removeLocationUpdates(callback)
                    } catch (e: Exception) {
                    }
                    mapDotCallback = null
                }
        } catch (e: Exception) {
            mapDotCallback = null
        }
        mapDotActive = true
    }

    override fun stopMapDotListener() {
        val callback = mapDotCallback
        if (callback != null) {
            try {
                fusedClient?.removeLocationUpdates(callback)
            } catch (e: Exception) {
            }
        }
        mapDotCallback = null
        mapDotActive = false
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
        return fixes.reduce { best, candidate ->
            if (BestFixSelector.isBetter(candidate, best)) candidate else best
        }
    }

    /**
     * Bridges a Play Services [Task] into a suspend call without pulling in
     * the optional `kotlinx-coroutines-play-services` artifact. Any failure
     * (or a manual cancellation) resolves to null — the caller falls through
     * to the next source in the chain.
     */
    private suspend fun <T> awaitTask(
        task: Task<T>?,
        onCancelled: () -> Unit = {},
    ): T? {
        if (task == null) return null
        return suspendCancellableCoroutine { continuation ->
            task.addOnSuccessListener { value ->
                if (continuation.isActive) continuation.resume(value)
            }
            task.addOnFailureListener {
                if (continuation.isActive) continuation.resume(null)
            }
            task.addOnCanceledListener {
                if (continuation.isActive) continuation.resume(null)
            }
            continuation.invokeOnCancellation { onCancelled() }
        }
    }

    /**
     * v3.3.5: fused-first single shot. `getCurrentLocation` with
     * `PRIORITY_HIGH_ACCURACY` resolves in well under a second indoors
     * because the fused provider fuses GPS + Wi-Fi + cell + sensors; only if
     * that times out or fails do we use its cached `lastLocation`, and only
     * then the platform `LocationManager` caches.
     */
    override suspend fun singleShotFix(timeoutMs: Long): LocationFix? {
        val client = fusedClient
        if (client != null) {
            val cancellation = CancellationTokenSource()
            val current = try {
                withTimeoutOrNull(timeoutMs) {
                    awaitTask(
                        task = try {
                            client.getCurrentLocation(
                                Priority.PRIORITY_HIGH_ACCURACY,
                                cancellation.token,
                            )
                        } catch (e: Exception) {
                            null
                        },
                        onCancelled = { cancellation.cancel() },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            current?.toFix(sourceOverride = PrecisionFixAverager.SOURCE_FUSED)?.let { return it }

            val last = try {
                awaitTask(client.lastLocation)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            last?.toFix(sourceOverride = PrecisionFixAverager.SOURCE_FUSED)?.let { return it }
        }
        return lastKnownFix()
    }

    private suspend fun lastKnownFixWithin(maxAgeMs: Long): LocationFix? {
        val fix = lastKnownFix() ?: return null
        val age = BestFixSelector.ageMillis(fix, SystemClock.elapsedRealtimeNanos())
        return if (age <= maxAgeMs) fix else null
    }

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
        if (!gpsEnabled) return lastKnownFixWithin(BestFixSelector.FAST_PATH_MAX_AGE_MS)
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
                LocationManager.GPS_PROVIDER,
                0L,
                0f,
                listener,
                Looper.getMainLooper(),
            )
            val streamed = try {
                withTimeout(timeoutMs) { deferred.await() }
            } catch (e: TimeoutCancellationException) {
                null
            }
            return streamed ?: lastKnownFixWithin(BestFixSelector.FAST_PATH_MAX_AGE_MS)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return lastKnownFixWithin(BestFixSelector.FAST_PATH_MAX_AGE_MS)
        } finally {
            try {
                manager.removeUpdates(listener)
            } catch (e: Exception) {
            }
        }
    }

    override suspend fun capturePrecisionFix(
        timeoutMs: Long,
        escapeRequested: () -> Boolean,
        onProgress: (PrecisionProgress) -> Unit,
    ): PrecisionOutcome {
        val manager = locationManager
        val warmedUp = gnssSnapshot().warmedUp
        val session = PrecisionSession(warmedUp = warmedUp)
        if (warmedUp) {
            session.onGnssStatus(satellitesUsed, satellitesVisible)
        } else {
            satellitesUsed = null
            satellitesVisible = null
        }
        val deferred = CompletableDeferred<PrecisionOutcome>()
        val handler = Handler(Looper.getMainLooper())
        val captureActive = AtomicBoolean(true)
        val radiosTornDown = AtomicBoolean(false)
        val fusedCandidateSeen = AtomicBoolean(false)
        val gpsRadioActive = AtomicBoolean(false)
        var fusedCallback: LocationCallback? = null
        var gpsListener: LocationListener? = null
        var networkListener: LocationListener? = null
        var gnssCallback: GnssStatus.Callback? = null
        var fusedWatchdog: Runnable? = null
        var lastUsableFusedNanos: Long? = null
        val captureStartElapsedNanos = SystemClock.elapsedRealtimeNanos()

        /**
         * Switches the hardware GNSS radio on for the whole capture (v3.3.5).
         *
         * It used to start only after the fused watchdog gave up waiting 2 s
         * for a usable fused fix, so an indoor capture ran fused-only; the raw
         * `GPS_PROVIDER` stream now runs alongside `FusedLocationProviderClient`
         * from the first millisecond (500 ms / 0 m), which is also what feeds
         * `GnssStatus.usedInFix(i)`.
         */
        fun activateGpsRadio() {
            if (!captureActive.get() || deferred.isCompleted || gpsRadioActive.get()) return
            gpsRadioActive.set(true)
            val currentManager = manager ?: return
            val listener = gpsListener ?: return
            try {
                currentManager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    GPS_CAPTURE_INTERVAL_MS,
                    0f,
                    listener,
                    Looper.getMainLooper(),
                )
            } catch (e: Exception) {
            }
        }

        /**
         * Shuts every radio down immediately (also called from [finally] and
         * the moment a fast-lock or a manual escape lands). Idempotent.
         */
        fun teardownRadios() {
            if (!radiosTornDown.compareAndSet(false, true)) return
            captureActive.set(false)
            val watchdog = fusedWatchdog
            if (watchdog != null) {
                handler.removeCallbacks(watchdog)
            }
            val callback = fusedCallback
            if (callback != null) {
                try {
                    fusedClient?.removeLocationUpdates(callback)
                } catch (e: Exception) {
                }
            }
            val currentManager = manager
            if (currentManager != null) {
                gpsListener?.let {
                    try {
                        currentManager.removeUpdates(it)
                    } catch (e: Exception) {
                    }
                }
                networkListener?.let {
                    try {
                        currentManager.removeUpdates(it)
                    } catch (e: Exception) {
                    }
                }
                gnssCallback?.let { unregisterGnss(currentManager, it) }
            }
        }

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
                    // Radios off immediately, exactly like a fast-lock.
                    teardownRadios()
                    deferred.complete(PrecisionOutcome(fix, PrecisionOutcomeKind.SINGLE_GPS))
                }
            }
        }
        fun processLocation(location: Location, source: String): LocationFix? {
            if (!captureActive.get()) return null
            if (source == PrecisionFixAverager.SOURCE_GPS && fusedCandidateSeen.get()) return null
            val observedAt = SystemClock.elapsedRealtimeNanos()
            val measuredAt = location.elapsedRealtimeNanos.takeIf { it > 0L } ?: observedAt
            val fix = location.toFix(
                sourceOverride = source,
                observedElapsedRealtimeNanos = measuredAt,
                associateTelemetry = true,
            ) ?: return null
            if (!PrecisionFixAverager.isFresh(fix, observedAt)) return null
            val event = session.onFix(fix, observedAt)
            emitProgress()
            when (event) {
                is PrecisionEvent.Ready -> if (!deferred.isCompleted) {
                    // Radios are switched off the instant the lock lands.
                    teardownRadios()
                    deferred.complete(PrecisionOutcome(event.fix, PrecisionOutcomeKind.AVERAGED))
                }
                else -> maybeEscape()
            }
            return fix
        }

        gpsListener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                processLocation(location, PrecisionFixAverager.SOURCE_GPS)
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
        }

        networkListener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                processLocation(location, "network")
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
        }

        gnssCallback = newGnssCallback {
            session.onGnssStatus(satellitesUsed, satellitesVisible)
            emitProgress()
            maybeEscape()
        }

        fusedWatchdog = object : Runnable {
            override fun run() {
                if (!captureActive.get()) return
                val now = SystemClock.elapsedRealtimeNanos()
                val lastUsable = lastUsableFusedNanos
                if (lastUsable == null ||
                    now - lastUsable > 2_000L * 1_000_000L
                ) {
                    // Safety net only: the GNSS radio is already running.
                    activateGpsRadio()
                }
                handler.postDelayed(this, 1_000L)
            }
        }

        emitProgress()
        try {
            if (manager != null) {
                if (!registerGnss(manager, gnssCallback)) {
                    satellitesUsed = 0
                    satellitesVisible = 0
                    session.onGnssStatus(0, 0)
                }
                val network = networkListener
                try {
                    manager.requestLocationUpdates(
                        LocationManager.NETWORK_PROVIDER,
                        0L,
                        0f,
                        network,
                        Looper.getMainLooper(),
                    )
                } catch (e: Exception) {
                }
            }

            val client = fusedClient
            if (client == null) {
                activateGpsRadio()
            } else {
                val callback = object : LocationCallback() {
                    override fun onLocationResult(result: LocationResult) {
                        var producedUsable = false
                        for (location in result.locations) {
                            val fix = processLocation(location, PrecisionFixAverager.SOURCE_FUSED)
                            if (fix?.accuracyMeters?.let {
                                    it.isFinite() &&
                                        it <= PrecisionFixAverager.FUSED_CLEAN_ACCURACY_METERS
                                } == true
                            ) {
                                producedUsable = true
                                fusedCandidateSeen.set(true)
                            }
                        }
                        if (producedUsable) {
                            lastUsableFusedNanos = SystemClock.elapsedRealtimeNanos()
                        }
                    }
                }
                fusedCallback = callback
                val request = LocationRequest.Builder(
                    Priority.PRIORITY_HIGH_ACCURACY,
                    1_000L,
                ).setMinUpdateIntervalMillis(1_000L).build()
                try {
                    client.requestLocationUpdates(request, callback, Looper.getMainLooper())
                        .addOnFailureListener {
                            activateGpsRadio()
                        }
                    handler.postDelayed(fusedWatchdog, 1_500L)
                } catch (e: Exception) {
                    activateGpsRadio()
                }
            }

            // v3.3.5: hardware GNSS runs alongside the fused provider for the
            // whole capture (500 ms / 0 m), so `usedInFix` is real from the
            // first second and a raw-GPS fix is available the moment the sky
            // clears — without ever gating a fused indoor fix.
            activateGpsRadio()

            if (deferred.isCompleted) return deferred.await()
            return try {
                withTimeout(timeoutMs) { deferred.await() }
            } catch (e: TimeoutCancellationException) {
                timeoutOutcome(
                    session = session,
                    elapsedMs = (
                        SystemClock.elapsedRealtimeNanos() -
                            captureStartElapsedNanos
                        ) / 1_000_000L,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } finally {
            teardownRadios()
        }
    }

    /**
     * Hard-cap finalization. The `finally` block of the caller has already
     * torn every radio down by the time this runs, so the best fix available
     * is finalized — but a coarse fix (>15 m) is only auto-finalized after
     * the 12 s satellite-lock window. Before that it is rejected outright,
     * so a 20-30 m cold-start sample can never be saved as the customer's
     * location.
     */
    private fun timeoutOutcome(
        session: PrecisionSession,
        elapsedMs: Long,
    ): PrecisionOutcome {
        val now = SystemClock.elapsedRealtimeNanos()
        // v3.3.5: a fused indoor burst is never satellite-gated, so it may be
        // finalized exactly like a GPS burst that passed the satellite gate.
        if (session.canFinalizePartial) {
            session.partialAverageOrNull(now)?.let { averaged ->
                return PrecisionOutcome(averaged, PrecisionOutcomeKind.AVERAGED)
            }
        }
        val coarseBlocked =
            elapsedMs < PrecisionFixAverager.COARSE_FINALIZE_MIN_ELAPSED_MS
        session.bestGpsFix
            ?.takeIf { PrecisionFixAverager.isFresh(it, now) }
            ?.takeIf { fix -> !coarseBlocked || isFinalizeQuality(fix) }
            ?.let { bestGps ->
                return PrecisionOutcome(bestGps, PrecisionOutcomeKind.WEAK_GPS)
            }
        session.networkFallbackFix
            ?.takeIf { PrecisionFixAverager.isFresh(it, now) }
            ?.takeIf { fix -> !coarseBlocked || isFinalizeQuality(fix) }
            ?.let { network ->
                return PrecisionOutcome(
                    network.copy(source = PrecisionFixAverager.SOURCE_NETWORK_FALLBACK),
                    PrecisionOutcomeKind.NETWORK_FALLBACK,
                )
            }
        return PrecisionOutcome(null, null)
    }

    /** Not a coarse cold-start sample: accuracy known and <= 15 m. */
    private fun isFinalizeQuality(fix: LocationFix): Boolean {
        val acc = fix.accuracyMeters ?: return false
        return acc.isFinite() && acc <= PrecisionFixAverager.AUTO_FINALIZE_MAX_ACCURACY_METERS
    }

    private fun Location.toFix(
        sourceOverride: String? = null,
        observedElapsedRealtimeNanos: Long = elapsedRealtimeNanos,
        associateTelemetry: Boolean = false,
    ): LocationFix? {
        if (!Validation.isValidCoordinate(latitude, longitude)) return null
        val providerName = sourceOverride ?: (provider ?: "unknown").lowercase(Locale.US)
        val fix = LocationFix(
            latitude = latitude,
            longitude = longitude,
            accuracyMeters = if (hasAccuracy()) accuracy else null,
            source = providerName.lowercase(Locale.US),
            fixTimeMillis = time,
            elapsedRealtimeNanos = elapsedRealtimeNanos,
        )
        return if (associateTelemetry) {
            gnssTelemetry.associate(fix, observedElapsedRealtimeNanos)
        } else {
            fix
        }
    }
}
