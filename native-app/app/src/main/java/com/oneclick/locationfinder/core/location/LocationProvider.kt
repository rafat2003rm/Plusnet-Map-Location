package com.oneclick.locationfinder.core.location

import android.annotation.SuppressLint
import android.content.Context
import android.content.IntentSender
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
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.Granularity
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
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

    /**
     * v3.3.8: bounded 10 s high-accuracy warm burst on Home/Map resume
     * (throttled by the ViewModel, no GnssStatus callback). Caches the first
     * fresh fix as a [WarmFixCache] so a capture tap can skip the spinner.
     */
    fun startWarmBurst()
    fun stopWarmBurst()
    fun warmFixCache(): WarmFixCache?

    /**
     * v3.3.8: bounded 15 s live draft-refinement stream while the PPPoE form
     * is open. No GnssStatus callback; callers apply acceptance/stop rules.
     */
    fun startLiveRefinement(onFix: (LocationFix) -> Unit)
    fun stopLiveRefinement()

    /**
     * v3.3.8: Play-Services-safe `SettingsClient.checkLocationSettings`.
     * Returns a resolvable dialog's [IntentSender], or null when settings are
     * already satisfied / Play Services is unavailable / check fails. Never
     * blocks capture.
     */
    suspend fun locationSettingsResolution(): IntentSender?

    companion object {
        const val DEFAULT_TIMEOUT_MS = 20_000L

        /**
         * Cap for the one-shot my-location lookup (Map FAB). The fused
         * provider normally answers in well under a second, even indoors.
         */
        const val SINGLE_SHOT_TIMEOUT_MS = 8_000L

        /**
         * v3.3.8: the locating spinner is capped at 12 s. Fast entry accepts a
         * fresh fix <= 10 m immediately, two converged fresh fixes <= 12 m, or
         * at 5 s any fresh fix <= 25 m (then live draft refinement takes
         * over). Zero usable fix by 12 s becomes a retryable failure — no
         * blocking low-accuracy modal.
         */
        const val PRECISION_TIMEOUT_MS = 12_000L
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

    // v3.3.8 lifecycle-bounded warm burst + live refinement + warm cache.
    private val mainHandler = Handler(Looper.getMainLooper())
    private var warmBurstCallback: LocationCallback? = null
    private var warmStopRunnable: Runnable? = null
    @Volatile private var warmBurstActive = false
    @Volatile private var lastWarmCache: WarmFixCache? = null

    private var refinementCallback: LocationCallback? = null
    private var refinementGpsListener: LocationListener? = null
    private var refinementStopRunnable: Runnable? = null
    @Volatile private var refinementActive = false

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

    /**
     * v3.3.8 warm burst: bounded 10 s HIGH_ACCURACY fused request (1 s
     * interval, GRANULARITY_FINE, no wait-for-accurate, no GnssStatus).
     * Auto-stops on the first fresh fix <= 8 m; the ViewModel enforces the
     * 45 s throttle and cancels on pause / tab switch.
     */
    override fun startWarmBurst() {
        if (warmBurstActive) return
        val client = fusedClient ?: return
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                if (!warmBurstActive) return
                val now = SystemClock.elapsedRealtimeNanos()
                for (location in result.locations) {
                    val fix = location.toFix(
                        sourceOverride = PrecisionFixAverager.SOURCE_FUSED,
                        observedElapsedRealtimeNanos = now,
                        associateTelemetry = false,
                    ) ?: continue
                    val cache = WarmBurstPolicy.cacheIfFresh(fix, now) ?: continue
                    val existing = lastWarmCache
                    val existingFresh = existing != null &&
                        WarmBurstPolicy.canInstantCapture(existing, now)
                    val existingAcc = existing?.fix?.accuracyMeters
                    val newAcc = fix.accuracyMeters ?: Float.POSITIVE_INFINITY
                    if (!existingFresh || existingAcc == null || newAcc <= existingAcc) {
                        lastWarmCache = cache
                    }
                    prewarmLastFix = fix
                    if (WarmBurstPolicy.isEarlyStopFix(fix, now)) {
                        stopWarmBurst()
                        return
                    }
                }
            }
        }
        val request = LocationRequest.Builder(
            Priority.PRIORITY_HIGH_ACCURACY,
            WarmBurstPolicy.UPDATE_INTERVAL_MS,
        ).setMinUpdateIntervalMillis(WarmBurstPolicy.UPDATE_INTERVAL_MS)
            .setGranularity(Granularity.GRANULARITY_FINE)
            .setWaitForAccurateLocation(false)
            .setDurationMillis(WarmBurstPolicy.BURST_DURATION_MS)
            .build()
        warmBurstActive = true
        warmBurstCallback = callback
        val stop = Runnable { stopWarmBurst() }
        warmStopRunnable = stop
        mainHandler.postDelayed(stop, WarmBurstPolicy.BURST_DURATION_MS)
        try {
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
                .addOnFailureListener { stopWarmBurst() }
        } catch (e: Exception) {
            stopWarmBurst()
        }
    }

    override fun stopWarmBurst() {
        warmBurstActive = false
        warmStopRunnable?.let { mainHandler.removeCallbacks(it) }
        warmStopRunnable = null
        val callback = warmBurstCallback
        warmBurstCallback = null
        if (callback != null) {
            try {
                fusedClient?.removeLocationUpdates(callback)
            } catch (e: Exception) {
            }
        }
    }

    override fun warmFixCache(): WarmFixCache? = lastWarmCache

    /**
     * v3.3.8 live draft refinement: bounded 15 s background stream (fused
     * HIGH_ACCURACY 1 s + hardware GPS 500 ms; no GnssStatus callback). The
     * ViewModel applies acceptance and stop rules and may stop earlier.
     */
    override fun startLiveRefinement(onFix: (LocationFix) -> Unit) {
        stopLiveRefinement()
        val manager = locationManager
        val client = fusedClient
        if (manager == null && client == null) return
        refinementActive = true
        if (manager != null) {
            val gpsListener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    if (!refinementActive) return
                    val now = SystemClock.elapsedRealtimeNanos()
                    val fix = location.toFix(
                        sourceOverride = PrecisionFixAverager.SOURCE_GPS,
                        observedElapsedRealtimeNanos = now,
                        associateTelemetry = false,
                    ) ?: return
                    if (WarmBurstPolicy.isFreshFix(fix, now)) onFix(fix)
                }

                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
                override fun onProviderEnabled(provider: String) = Unit
                override fun onProviderDisabled(provider: String) = Unit
            }
            try {
                manager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    GPS_CAPTURE_INTERVAL_MS,
                    0f,
                    gpsListener,
                    Looper.getMainLooper(),
                )
                refinementGpsListener = gpsListener
            } catch (e: Exception) {
            }
        }
        if (client != null) {
            val callback = object : LocationCallback() {
                override fun onLocationResult(result: LocationResult) {
                    if (!refinementActive) return
                    val now = SystemClock.elapsedRealtimeNanos()
                    for (location in result.locations) {
                        val fix = location.toFix(
                            sourceOverride = PrecisionFixAverager.SOURCE_FUSED,
                            observedElapsedRealtimeNanos = now,
                            associateTelemetry = false,
                        ) ?: continue
                        if (WarmBurstPolicy.isFreshFix(fix, now)) onFix(fix)
                    }
                }
            }
            val request = LocationRequest.Builder(
                Priority.PRIORITY_HIGH_ACCURACY,
                DraftRefinementPolicy.UPDATE_INTERVAL_MS,
            ).setMinUpdateIntervalMillis(DraftRefinementPolicy.UPDATE_INTERVAL_MS)
                .setGranularity(Granularity.GRANULARITY_FINE)
                .setWaitForAccurateLocation(false)
                .setDurationMillis(DraftRefinementPolicy.STREAM_DURATION_MS)
                .build()
            refinementCallback = callback
            try {
                client.requestLocationUpdates(request, callback, Looper.getMainLooper())
                    .addOnFailureListener {
                        if (refinementCallback === callback) {
                            try {
                                client.removeLocationUpdates(callback)
                            } catch (e: Exception) {
                            }
                            refinementCallback = null
                        }
                    }
            } catch (e: Exception) {
                refinementCallback = null
            }
        }
        if (refinementGpsListener == null && refinementCallback == null) {
            refinementActive = false
            return
        }
        val stop = Runnable { stopLiveRefinement() }
        refinementStopRunnable = stop
        mainHandler.postDelayed(stop, DraftRefinementPolicy.STREAM_DURATION_MS)
    }

    override fun stopLiveRefinement() {
        refinementActive = false
        refinementStopRunnable?.let { mainHandler.removeCallbacks(it) }
        refinementStopRunnable = null
        refinementCallback?.let { callback ->
            try {
                fusedClient?.removeLocationUpdates(callback)
            } catch (e: Exception) {
            }
        }
        refinementCallback = null
        refinementGpsListener?.let { listener ->
            try {
                locationManager?.removeUpdates(listener)
            } catch (e: Exception) {
            }
        }
        refinementGpsListener = null
    }

    override suspend fun locationSettingsResolution(): IntentSender? {
        // Skip gracefully when Google Play Services is unavailable.
        if (fusedClient == null) return null
        val client = try {
            LocationServices.getSettingsClient(appContext)
        } catch (e: Exception) {
            return null
        }
        val request = try {
            LocationSettingsRequest.Builder()
                .addLocationRequest(
                    LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1_000L)
                        .setGranularity(Granularity.GRANULARITY_FINE)
                        .setWaitForAccurateLocation(false)
                        .build(),
                )
                .build()
        } catch (e: Exception) {
            return null
        }
        return try {
            suspendCancellableCoroutine { continuation ->
                val task = try {
                    client.checkLocationSettings(request)
                } catch (e: Exception) {
                    if (continuation.isActive) continuation.resume(null)
                    return@suspendCancellableCoroutine
                }
                task.addOnSuccessListener {
                    if (continuation.isActive) continuation.resume(null)
                }
                task.addOnFailureListener { error ->
                    if (continuation.isActive) {
                        val resolution = (error as? ResolvableApiException)?.resolution
                        continuation.resume(resolution?.intentSender)
                    }
                }
                task.addOnCanceledListener {
                    if (continuation.isActive) continuation.resume(null)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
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
        if (!warmedUp) {
            satellitesUsed = null
            satellitesVisible = null
        }
        val deferred = CompletableDeferred<PrecisionOutcome>()
        val handler = Handler(Looper.getMainLooper())
        val captureActive = AtomicBoolean(true)
        val radiosTornDown = AtomicBoolean(false)
        val gpsRadioActive = AtomicBoolean(false)
        var fusedCallback: LocationCallback? = null
        var gpsListener: LocationListener? = null
        var gnssCallback: GnssStatus.Callback? = null
        var fallbackCheck: Runnable? = null
        val policySamples = mutableListOf<LocationFix>()
        val captureStartElapsedNanos = SystemClock.elapsedRealtimeNanos()

        fun elapsedMs(nowNanos: Long = SystemClock.elapsedRealtimeNanos()): Long =
            ((nowNanos - captureStartElapsedNanos) / 1_000_000L).coerceAtLeast(0L)

        fun bestFreshFix(nowNanos: Long = SystemClock.elapsedRealtimeNanos()): LocationFix? =
            synchronized(policySamples) {
                policySamples.asSequence()
                    .filter { fix ->
                        fix.accuracyMeters?.let { it.isFinite() && it > 0f } == true &&
                            WarmBurstPolicy.isFreshFix(fix, nowNanos)
                    }
                    .minByOrNull { it.accuracyMeters!! }
            }

        /**
         * Switches the hardware GNSS radio on for the whole capture (v3.3.5).
         * From v3.3.8 it runs alongside the fused provider from the first
         * millisecond (500 ms / 0 m) so raw GPS fixes feed fast entry and
         * `GnssStatus.usedInFix(i)` is real from the first second.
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

        /** Shuts every radio and GNSS callback down immediately. Idempotent. */
        fun teardownRadios() {
            if (!radiosTornDown.compareAndSet(false, true)) return
            captureActive.set(false)
            fallbackCheck?.let { handler.removeCallbacks(it) }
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
                gnssCallback?.let { unregisterGnss(currentManager, it) }
            }
        }

        fun emitProgress() {
            val now = SystemClock.elapsedRealtimeNanos()
            val best = bestFreshFix(now)
            val elapsed = elapsedMs(now)
            val sampleCount = synchronized(policySamples) { policySamples.size }
            onProgress(
                PrecisionProgress(
                    bestAccuracyMeters = best?.accuracyMeters,
                    satellitesUsed = satellitesUsed,
                    satellitesVisible = satellitesVisible,
                    acceptedSamples = sampleCount.coerceAtMost(
                        PrecisionFixAverager.BURST_MIN_SAMPLES,
                    ),
                    targetSamples = PrecisionFixAverager.BURST_MIN_SAMPLES,
                    canUseNow = elapsed >= PrecisionFixAverager.MANUAL_ESCAPE_MIN_ELAPSED_MS &&
                        best?.accuracyMeters?.let {
                            it.isFinite() &&
                                it <= PrecisionFixAverager.MANUAL_ESCAPE_MAX_ACCURACY_METERS
                        } == true,
                ),
            )
        }

        fun outcomeFor(fix: LocationFix): PrecisionOutcome = when {
            fix.source.equals(PrecisionFixAverager.SOURCE_NETWORK_FALLBACK, ignoreCase = true) ||
                fix.source.equals("network", ignoreCase = true) ->
                PrecisionOutcome(fix, PrecisionOutcomeKind.NETWORK_FALLBACK)
            fix.source.contains("averaged", ignoreCase = true) ->
                PrecisionOutcome(fix, PrecisionOutcomeKind.AVERAGED)
            else -> PrecisionOutcome(fix, PrecisionOutcomeKind.SINGLE_GPS)
        }

        fun completeAccepted(fix: LocationFix) {
            if (deferred.isCompleted) return
            teardownRadios()
            deferred.complete(outcomeFor(fix))
        }

        fun checkAcceptance(nowNanos: Long = SystemClock.elapsedRealtimeNanos()) {
            if (!captureActive.get() || deferred.isCompleted) return
            val elapsed = elapsedMs(nowNanos)
            val accepted = synchronized(policySamples) {
                FastCapturePolicy.selectAcceptedFix(policySamples.toList(), elapsed, nowNanos)
            }
            if (accepted != null) completeAccepted(accepted)
        }

        fun maybeEscape() {
            if (!escapeRequested() || deferred.isCompleted) return
            val now = SystemClock.elapsedRealtimeNanos()
            if (elapsedMs(now) < PrecisionFixAverager.MANUAL_ESCAPE_MIN_ELAPSED_MS) return
            val fix = bestFreshFix(now) ?: return
            val acc = fix.accuracyMeters ?: return
            if (!acc.isFinite() || acc > PrecisionFixAverager.MANUAL_ESCAPE_MAX_ACCURACY_METERS) return
            completeAccepted(fix)
        }

        fun processLocation(location: Location, source: String): LocationFix? {
            if (!captureActive.get() || deferred.isCompleted) return null
            val observedAt = SystemClock.elapsedRealtimeNanos()
            val fix = location.toFix(
                sourceOverride = source,
                observedElapsedRealtimeNanos = observedAt,
                associateTelemetry = true,
            ) ?: return null
            if (!PrecisionFixAverager.isFresh(fix, observedAt)) return null
            synchronized(policySamples) { policySamples += fix }
            emitProgress()
            checkAcceptance(observedAt)
            if (!deferred.isCompleted) maybeEscape()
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

        val gnss = newGnssCallback {
            emitProgress()
            maybeEscape()
        }
        gnssCallback = gnss
        val fallback = Runnable { checkAcceptance() }
        fallbackCheck = fallback

        emitProgress()
        try {
            val managerNow = manager
            if (managerNow != null) {
                if (!registerGnss(managerNow, gnss)) {
                    satellitesUsed = 0
                    satellitesVisible = 0
                }
            }

            val client = fusedClient
            if (client != null) {
                val callback = object : LocationCallback() {
                    override fun onLocationResult(result: LocationResult) {
                        for (location in result.locations) {
                            processLocation(location, PrecisionFixAverager.SOURCE_FUSED)
                        }
                    }
                }
                fusedCallback = callback
                val request = LocationRequest.Builder(
                    Priority.PRIORITY_HIGH_ACCURACY,
                    GPS_CAPTURE_INTERVAL_MS,
                ).setMinUpdateIntervalMillis(GPS_CAPTURE_INTERVAL_MS)
                    .setGranularity(Granularity.GRANULARITY_FINE)
                    .setWaitForAccurateLocation(false)
                    .build()
                try {
                    client.requestLocationUpdates(request, callback, Looper.getMainLooper())
                        .addOnFailureListener {
                            activateGpsRadio()
                        }
                } catch (e: Exception) {
                    activateGpsRadio()
                }
            }

            // v3.3.8: hardware GPS + fused both run from the start; no
            // continuous GNSS polling beyond the bounded capture stream.
            activateGpsRadio()
            handler.postDelayed(fallback, FastCapturePolicy.FALLBACK_ENTRY_AT_MS)

            if (deferred.isCompleted) return deferred.await()
            val effectiveTimeoutMs = minOf(timeoutMs, FastCapturePolicy.MAX_WAIT_MS)
            return try {
                withTimeout(effectiveTimeoutMs) { deferred.await() }
            } catch (e: TimeoutCancellationException) {
                // Zero usable fix within the 12 s spinner cap: cleanup and
                // report failure (no blocking low-accuracy modal).
                PrecisionOutcome(null, null)
            }
        } catch (e: CancellationException) {
            throw e
        } finally {
            teardownRadios()
        }
    }

    private fun Location.toFix(
        sourceOverride: String? = null,
        observedElapsedRealtimeNanos: Long = elapsedRealtimeNanos,
        associateTelemetry: Boolean = false,
    ): LocationFix? {
        if (!Validation.isValidCoordinate(latitude, longitude)) return null
        val providerName = sourceOverride ?: (provider ?: "unknown").lowercase(Locale.US)
        val measuredAt = elapsedRealtimeNanos.takeIf { it > 0L }
            ?: SystemClock.elapsedRealtimeNanos()
        val observedAt = observedElapsedRealtimeNanos.takeIf { it > 0L } ?: measuredAt
        val fix = LocationFix(
            latitude = latitude,
            longitude = longitude,
            accuracyMeters = if (hasAccuracy()) accuracy else null,
            source = providerName.lowercase(Locale.US),
            fixTimeMillis = time,
            elapsedRealtimeNanos = measuredAt,
        )
        return if (associateTelemetry) {
            gnssTelemetry.associate(fix, observedAt)
        } else {
            fix
        }
    }
}
