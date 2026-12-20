package com.oneclick.locationfinder.core.location

import android.annotation.SuppressLint
import android.content.Context
import android.content.IntentSender
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

/**
 * v3.3.10 foreground hot-lock engine cadence: fused HIGH_ACCURACY at a 1 s
 * interval with a 500 ms minimum update interval (the provider may deliver
 * bursts up to 2 Hz while tightening) and hardware GPS_PROVIDER at 1 s.
 */
private const val HOT_LOCK_FUSED_INTERVAL_MS = 1_000L
private const val HOT_LOCK_MIN_UPDATE_INTERVAL_MS = 500L
private const val HOT_LOCK_GPS_INTERVAL_MS = 1_000L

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

    /**
     * v3.3.9 initial-fix cascade, used the instant Capture is tapped:
     * in-memory fix (<= 60 s, any accuracy) -> fused `lastLocation` ->
     * fused current location (maxUpdateAge 30 s / duration 3 s) -> platform
     * last-known (GPS, then NETWORK). Returns null only when no source has
     * any fix yet — the v3.3.10 direct-capture tighten keeps running on the
     * hot-lock stream when the first fix lands.
     */
    suspend fun getImmediateBestFix(): LocationFix?

    /**
     * v3.3.10 foreground hot-lock buffer: every fix the hot-lock engine (and
     * the bounded draft-refinement stream) accepts is offered here, so a
     * Capture tap can read the converged pinpoint synchronously.
     */
    val pinpointBuffer: RollingPinpointBuffer

    /**
     * v3.3.10 continuous FOREGROUND hot-lock engine: fused HIGH_ACCURACY
     * (1 s interval, 500 ms min interval, FINE granularity, never
     * wait-for-accurate) + hardware GPS_PROVIDER (1 s) + GnssStatus
     * (`usedInFix` read directly). Every valid non-mock fix is offered to
     * [pinpointBuffer] and the converged estimate (or null) is reported.
     * Runs ONLY while the app is resumed on Home/Map; [stopHotLockEngine]
     * is called the instant the app pauses, leaves Home/Map, or the
     * ViewModel clears — zero background GPS, ever.
     */
    fun startHotLockEngine(onEstimate: (PinpointEstimate?) -> Unit)
    fun stopHotLockEngine()

    /**
     * v3.3.11 smoothed fused heading (0f..360f degrees) from the
     * rotation-vector sensor, or null when no heading sensor is available
     * or the monitor is stopped. The Map blue dot draws its compass beam
     * from this flow while the hot-lock engine runs; it resets to null the
     * instant the engine stops (ON_PAUSE / tab exit / clear).
     */
    val headingDegrees: StateFlow<Float?>

    /** v3.3.11 latest motion classification (UNKNOWN when sensors are off). */
    fun currentMotionState(): MotionState = MotionState.UNKNOWN

    fun pinpointEstimate(nowElapsedRealtimeNanos: Long): PinpointEstimate? =
        pinpointBuffer.estimate(nowElapsedRealtimeNanos)

    fun isPinpointReady(nowElapsedRealtimeNanos: Long): Boolean =
        pinpointBuffer.isPinpointReady(nowElapsedRealtimeNanos)

    /** Gentle low-power blue-dot listener for the Map tab only (no GnssStatus.Callback). */
    fun startMapDotListener()
    fun stopMapDotListener()

    /**
     * v3.3.8/v3.3.10: bounded 12 s live draft-refinement stream while the
     * PPPoE form is open. Fixes are also offered to [pinpointBuffer];
     * callers apply acceptance/stop rules from the buffer estimate.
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

    // v3.3.11 foreground-only motion/heading sensors. Started ONLY inside
    // startHotLockEngine()/startLiveRefinement() and unregistered 100% in
    // the matching stop calls (ON_PAUSE / tab exit / onCleared).
    private val _headingDegrees = MutableStateFlow<Float?>(null)
    override val headingDegrees: StateFlow<Float?> = _headingDegrees.asStateFlow()

    private val motionSensorMonitor = MotionSensorMonitor(appContext) { heading ->
        _headingDegrees.value = heading
    }

    override fun currentMotionState(): MotionState = motionSensorMonitor.motionState

    @Volatile private var satellitesUsed: Int? = null
    @Volatile private var l5UsedCount: Int? = null
    @Volatile private var prewarmLastFix: LocationFix? = null

    private var mapDotCallback: LocationCallback? = null
    @Volatile private var mapDotActive = false

    // v3.3.10 continuous FOREGROUND hot-lock engine + bounded refinement.
    // The engine runs ONLY between ON_RESUME and ON_PAUSE on Home/Map; the
    // AtomicBoolean makes start/stop idempotent so every teardown path
    // (pause, tab switch, ViewModel clear) unregisters all radios at once.
    private val mainHandler = Handler(Looper.getMainLooper())
    private val hotLockRunning = AtomicBoolean(false)
    private var hotLockCallback: LocationCallback? = null
    private var hotLockGpsListener: LocationListener? = null
    private var hotLockGnssCallback: GnssStatus.Callback? = null
    @Volatile private var hotLockOnEstimate: ((PinpointEstimate?) -> Unit)? = null

    private var refinementCallback: LocationCallback? = null
    private var refinementGpsListener: LocationListener? = null
    private var refinementStopRunnable: Runnable? = null
    @Volatile private var refinementActive = false

    // v3.3.9: last usable fix (immediate-fix cascade step 1 source).
    @Volatile private var lastLiveFix: LocationFix? = null

    /** v3.3.10 rolling pinpoint buffer fed by the hot-lock engine. */
    override val pinpointBuffer = RollingPinpointBuffer()

    /** Remember every usable fix so the next capture cascade starts warm. */
    private fun rememberFix(fix: LocationFix) {
        if (!LiveCapturePolicy.isUsableLiveFix(fix)) return
        lastLiveFix = fix
        if (PrecisionFixAverager.isCaptureSource(fix.source)) {
            prewarmLastFix = fix
        }
    }

    @Suppress("DEPRECATION")
    private fun readGnssTelemetry(status: GnssStatus): GnssTelemetrySnapshot {
        val observedAt = SystemClock.elapsedRealtimeNanos()
        return try {
            val usedCn0 = mutableListOf<Float>()
            val visible = status.satelliteCount
            var used = 0
            var l5Used = 0
            var l5Known = false
            for (index in 0 until visible) {
                if (!status.usedInFix(index)) continue
                used++
                val cn0 = status.getCn0DbHz(index)
                if (cn0.isFinite() && cn0 >= 0f) usedCn0 += cn0
                // v3.3.11 dual-frequency: count used L5-band satellites
                // (1164-1189 MHz). Carrier-frequency APIs are API 26+, and
                // some devices report none — degrade cleanly to "unknown".
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    try {
                        if (status.hasCarrierFrequencyHz(index)) {
                            l5Known = true
                            if (GnssL5Band.isL5FrequencyHz(
                                status.getCarrierFrequencyHz(index).toDouble(),
                            )) {
                                l5Used++
                            }
                        }
                    } catch (e: Exception) {
                        // Per-satellite carrier quirks must never break telemetry.
                    }
                }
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
                l5UsedCount = if (l5Known) l5Used else null,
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
                l5UsedCount = telemetry.l5UsedCount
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
                    rememberFix(fix)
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
     * v3.3.10 continuous FOREGROUND hot-lock engine. The ViewModel starts it
     * ONLY on ON_RESUME while Home/Map is active with location permission and
     * stops it the instant the app pauses, leaves Home/Map, or clears — so
     * the GNSS chip and [RollingPinpointBuffer] are already locked onto
     * pinpoint accuracy BEFORE the user taps Capture, and ZERO background
     * GPS ever runs.
     *
     * Radios: fused `PRIORITY_HIGH_ACCURACY` (1 s interval, 500 ms min
     * update interval, `GRANULARITY_FINE`, never wait-for-accurate) +
     * hardware `LocationManager.GPS_PROVIDER` (1 s) + `GnssStatus.Callback`
     * (`usedInFix` read directly). Every valid non-mock fix is offered to
     * [pinpointBuffer]; the converged weighted estimate (or null while no
     * fresh sample exists) is reported to [onEstimate]. Idempotent — safe to
     * call repeatedly while already running.
     */
    override fun startHotLockEngine(onEstimate: (PinpointEstimate?) -> Unit) {
        hotLockOnEstimate = onEstimate
        if (!hotLockRunning.compareAndSet(false, true)) return
        var anySourceStarted = false
        val client = fusedClient
        if (client != null) {
            val callback = object : LocationCallback() {
                override fun onLocationResult(result: LocationResult) {
                    if (!hotLockRunning.get()) return
                    val now = SystemClock.elapsedRealtimeNanos()
                    for (location in result.locations) {
                        val fix = location.toFix(
                            sourceOverride = PrecisionFixAverager.SOURCE_FUSED,
                            observedElapsedRealtimeNanos = now,
                            associateTelemetry = true,
                        ) ?: continue
                        offerHotLockFix(fix)
                    }
                }
            }
            val request = LocationRequest.Builder(
                Priority.PRIORITY_HIGH_ACCURACY,
                HOT_LOCK_FUSED_INTERVAL_MS,
            ).setMinUpdateIntervalMillis(HOT_LOCK_MIN_UPDATE_INTERVAL_MS)
                .setGranularity(Granularity.GRANULARITY_FINE)
                .setWaitForAccurateLocation(false)
                .build()
            hotLockCallback = callback
            try {
                client.requestLocationUpdates(request, callback, Looper.getMainLooper())
                anySourceStarted = true
            } catch (e: Exception) {
                hotLockCallback = null
            }
        }
        val manager = locationManager
        if (manager != null) {
            val gpsListener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    if (!hotLockRunning.get()) return
                    val now = SystemClock.elapsedRealtimeNanos()
                    val fix = location.toFix(
                        sourceOverride = PrecisionFixAverager.SOURCE_GPS,
                        observedElapsedRealtimeNanos = now,
                        associateTelemetry = true,
                    ) ?: return
                    offerHotLockFix(fix)
                }

                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
                override fun onProviderEnabled(provider: String) = Unit
                override fun onProviderDisabled(provider: String) = Unit
            }
            try {
                manager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    HOT_LOCK_GPS_INTERVAL_MS,
                    0f,
                    gpsListener,
                    Looper.getMainLooper(),
                )
                hotLockGpsListener = gpsListener
                anySourceStarted = true
            } catch (e: Exception) {
            }
            // Direct GnssStatus telemetry: usedInFix feeds the buffer's
            // honest satellite count (and the C/N0 weighting via
            // gnssTelemetry association on every fix above).
            val gnssCallback = newGnssCallback {
                pinpointBuffer.updateSatellitesUsed(satellitesUsed)
                pinpointBuffer.updateL5UsedCount(l5UsedCount)
            }
            if (registerGnss(manager, gnssCallback)) {
                hotLockGnssCallback = gnssCallback
                anySourceStarted = true
            }
        }
        // v3.3.11: foreground motion/heading sensors ride the SAME engine
        // lifecycle — started here (ON_RESUME on Home/Map only) and torn
        // down 100% in stopHotLockEngine(). SENSOR_DELAY_UI costs <1 mA;
        // missing sensors (cheap phones) simply never deliver samples.
        motionSensorMonitor.start()
        if (!anySourceStarted) {
            // No radio could start (no Play Services AND no LocationManager):
            // stay cleanly inactive instead of pretending to run.
            motionSensorMonitor.stop()
            hotLockRunning.set(false)
            hotLockOnEstimate = null
        }
    }

    private fun offerHotLockFix(fix: LocationFix) {
        if (!LiveCapturePolicy.isUsableLiveFix(fix)) return
        rememberFix(fix)
        val estimate = pinpointBuffer.offer(
            fix,
            satellitesUsed,
            SystemClock.elapsedRealtimeNanos(),
            motionSensorMonitor.motionState,
            fix.l5UsedCount ?: l5UsedCount,
        )
        hotLockOnEstimate?.invoke(estimate)
    }

    /**
     * Idempotent full teardown: unregisters the fused callback, the hardware
     * GPS listener and the GnssStatus callback together. Called the instant
     * the app is backgrounded/minimized/closed or leaves Home/Map — after it
     * returns, ZERO GPS/GNSS listeners of this engine remain registered.
     */
    override fun stopHotLockEngine() {
        hotLockRunning.set(false)
        hotLockOnEstimate = null
        // v3.3.11 HARD RULE: motion/heading sensors unregister FIRST, in the
        // same teardown instant as GPS/GNSS — zero background sensors after
        // ON_PAUSE / tab exit / onCleared, exactly like zero background GPS.
        motionSensorMonitor.stop()
        hotLockCallback?.let { callback ->
            try {
                fusedClient?.removeLocationUpdates(callback)
            } catch (e: Exception) {
            }
        }
        hotLockCallback = null
        hotLockGpsListener?.let { listener ->
            try {
                locationManager?.removeUpdates(listener)
            } catch (e: Exception) {
            }
        }
        hotLockGpsListener = null
        hotLockGnssCallback?.let { callback ->
            val manager = locationManager
            if (manager != null) unregisterGnss(manager, callback)
        }
        hotLockGnssCallback = null
    }

    /**
     * v3.3.9 initial-fix cascade (see [ImmediateFixCascade]): memory ->
     * fused lastLocation -> fused current location (30 s max age / 3 s
     * duration) -> platform last-known. Any valid accuracy inside the 60 s
     * window wins — indoor fixes are never thrown away here.
     */
    override suspend fun getImmediateBestFix(): LocationFix? {
        val now = SystemClock.elapsedRealtimeNanos()
        ImmediateFixCascade.select(listOf(lastLiveFix, prewarmLastFix), now)?.let { return it }
        val client = fusedClient
        if (client != null) {
            val last = try {
                withTimeoutOrNull(2_000L) { awaitTask(client.lastLocation) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            val lastFix = last?.toFix(sourceOverride = PrecisionFixAverager.SOURCE_FUSED)
            ImmediateFixCascade.select(listOf(lastFix), now)?.let {
                rememberFix(it)
                return it
            }

            val tokenSource = CancellationTokenSource()
            val currentLocation = try {
                withTimeoutOrNull(4_000L) {
                    awaitTask(
                        task = try {
                            val request = com.google.android.gms.location.CurrentLocationRequest
                                .Builder()
                                .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
                                .setGranularity(Granularity.GRANULARITY_FINE)
                                .setMaxUpdateAgeMillis(30_000L)
                                .setDurationMillis(3_000L)
                                .build()
                            client.getCurrentLocation(request, tokenSource.token)
                        } catch (e: Exception) {
                            client.getCurrentLocation(
                                Priority.PRIORITY_HIGH_ACCURACY,
                                tokenSource.token,
                            )
                        },
                        onCancelled = { tokenSource.cancel() },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            val currentFix = currentLocation?.toFix(
                sourceOverride = PrecisionFixAverager.SOURCE_FUSED,
            )
            ImmediateFixCascade.select(
                listOf(currentFix),
                SystemClock.elapsedRealtimeNanos(),
            )?.let {
                rememberFix(it)
                return it
            }
        }
        val platform = lastKnownFix()
        return ImmediateFixCascade.select(
            listOf(platform),
            SystemClock.elapsedRealtimeNanos(),
        )
    }

    /**
     * v3.3.8/v3.3.10 live draft refinement: bounded 12 s background stream
     * (fused HIGH_ACCURACY 1 s + hardware GPS 500 ms; no GnssStatus callback),
     * used ONLY when the foreground hot-lock engine is not running (e.g. a
     * pending draft re-opened from the Saved/Export tabs). Every usable fix
     * is also offered to [pinpointBuffer] so the ViewModel's refinement loop
     * can read the converged estimate through one single source. The ViewModel
     * applies acceptance and stop rules and may stop earlier.
     */
    override fun startLiveRefinement(onFix: (LocationFix) -> Unit) {
        stopLiveRefinement()
        // v3.3.11: the bounded refinement stream also starts the motion
        // sensors (drafts re-opened from Saved/Export have no hot-lock
        // engine); stopLiveRefinement() tears them down again.
        motionSensorMonitor.start()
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
                        associateTelemetry = true,
                    ) ?: return
                    if (!LiveCapturePolicy.isUsableLiveFix(fix)) return
                    pinpointBuffer.offer(fix, satellitesUsed, now, motionSensorMonitor.motionState, fix.l5UsedCount ?: l5UsedCount)
                    onFix(fix)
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
                            associateTelemetry = true,
                        ) ?: continue
                        if (!LiveCapturePolicy.isUsableLiveFix(fix)) continue
                        pinpointBuffer.offer(fix, satellitesUsed, now, motionSensorMonitor.motionState, fix.l5UsedCount ?: l5UsedCount)
                        onFix(fix)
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
            if (!hotLockRunning.get()) motionSensorMonitor.stop()
            return
        }
        val stop = Runnable { stopLiveRefinement() }
        refinementStopRunnable = stop
        mainHandler.postDelayed(stop, DraftRefinementPolicy.STREAM_DURATION_MS)
    }

    override fun stopLiveRefinement() {
        refinementActive = false
        // Sensors stop with the refinement stream — unless the foreground
        // hot-lock engine is (also) running, which owns them until pause.
        if (!hotLockRunning.get()) {
            motionSensorMonitor.stop()
        }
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
        val best = fixes.reduce { bestFix, candidate ->
            if (BestFixSelector.isBetter(candidate, bestFix)) candidate else bestFix
        }
        rememberFix(best)
        return best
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
            current?.toFix(sourceOverride = PrecisionFixAverager.SOURCE_FUSED)?.let {
                rememberFix(it)
                return it
            }

            val last = try {
                awaitTask(client.lastLocation)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            last?.toFix(sourceOverride = PrecisionFixAverager.SOURCE_FUSED)?.let {
                rememberFix(it)
                return it
            }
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

    @Suppress("DEPRECATION")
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
        val mock = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            isMock
        } else {
            isFromMockProvider
        }
        val fix = LocationFix(
            latitude = latitude,
            longitude = longitude,
            accuracyMeters = if (hasAccuracy()) accuracy else null,
            source = providerName.lowercase(Locale.US),
            fixTimeMillis = time,
            elapsedRealtimeNanos = measuredAt,
            isMock = mock,
        )
        return if (associateTelemetry) {
            gnssTelemetry.associate(fix, observedAt)
        } else {
            fix
        }
    }
}
