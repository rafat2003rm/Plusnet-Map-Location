package com.oneclick.locationfinder.core.location

import android.annotation.SuppressLint
import android.content.Context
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
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.oneclick.locationfinder.core.common.Validation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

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
    THROTTLED,
    UNKNOWN,
}

class WifiScanChecker(context: Context) {
    private val appContext = context.applicationContext
    private val wifiManager by lazy {
        appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    }

    fun status(): WifiScanStatus = runCatching {
        val manager = wifiManager ?: return WifiScanStatus.UNKNOWN
        if (!manager.isWifiEnabled) return WifiScanStatus.WIFI_DISABLED
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return WifiScanStatus.UNKNOWN
        if (manager.isScanThrottleEnabled) {
            WifiScanStatus.THROTTLED
        } else {
            WifiScanStatus.AVAILABLE
        }
    }.getOrDefault(WifiScanStatus.UNKNOWN)
}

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

    private var prewarmListener: LocationListener? = null
    private var prewarmCallback: GnssStatus.Callback? = null
    private var prewarmFusedCallback: LocationCallback? = null
    @Volatile private var prewarmActive = false

    @Suppress("DEPRECATION")
    private fun readGnssTelemetry(status: GnssStatus): GnssTelemetrySnapshot {
        val observedAt = SystemClock.elapsedRealtimeNanos()
        return try {
            val usedCn0 = mutableListOf<Float>()
            var visible: Int
            var used = 0
            val satelliteList = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching {
                    status.javaClass.getMethod("getSatellites").invoke(status) as? List<*>
                }.getOrNull()
            } else {
                null
            }
            if (satelliteList != null) {
                visible = satelliteList.size
                for (satellite in satelliteList) {
                    if (satellite == null) continue
                    val inFix = satellite.javaClass.getMethod("usedInFix").invoke(satellite) as? Boolean
                    if (inFix != true) continue
                    used++
                    val cn0 = satellite.javaClass.getMethod("getCn0DbHz").invoke(satellite) as? Float
                    if (cn0 != null && cn0.isFinite() && cn0 >= 0f) usedCn0 += cn0
                }
            } else {
                val total = status.javaClass.getMethod("getSatelliteCount").invoke(status) as Int
                visible = total
                for (index in 0 until total) {
                    val satellite = status.javaClass.getMethod(
                        "getSatellite",
                        Int::class.javaPrimitiveType,
                    ).invoke(status, index) ?: continue
                    val inFix = satellite.javaClass.getMethod("usedInFix").invoke(satellite) as? Boolean
                    if (inFix != true) continue
                    used++
                    val cn0 = satellite.javaClass.getMethod("getCn0DbHz").invoke(satellite) as? Float
                    if (cn0 != null && cn0.isFinite() && cn0 >= 0f) usedCn0 += cn0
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

    private fun registerGnss(manager: LocationManager, callback: GnssStatus.Callback) {
        try {
            manager.registerGnssStatusCallback(callback, Handler(Looper.getMainLooper()))
        } catch (e: Exception) {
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

    override fun startPrewarm() {
        if (prewarmActive) return
        val manager = locationManager ?: return
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val fix = location.toFix() ?: return
                if (PrecisionFixAverager.isCaptureSource(fix.source)) {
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
                LocationManager.GPS_PROVIDER,
                1_000L,
                0f,
                listener,
                Looper.getMainLooper(),
            )
        } catch (e: Exception) {
            return
        }
        val callback = newGnssCallback()
        registerGnss(manager, callback)
        prewarmListener = listener
        prewarmCallback = callback
        prewarmActive = true

        val client = fusedClient
        if (client != null) {
            val fusedCallback = object : LocationCallback() {
                override fun onLocationResult(result: LocationResult) {
                    if (!prewarmActive) return
                    for (location in result.locations) {
                        val fix = location.toFix(
                            sourceOverride = PrecisionFixAverager.SOURCE_FUSED,
                            observedElapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos(),
                            associateTelemetry = true,
                        ) ?: continue
                        if (PrecisionFixAverager.isCaptureSource(fix.source)) {
                            prewarmLastFix = fix
                        }
                    }
                }
            }
            val request = LocationRequest.Builder(
                Priority.PRIORITY_HIGH_ACCURACY,
                1_000L,
            ).setMinUpdateIntervalMillis(1_000L).build()
            prewarmFusedCallback = fusedCallback
            try {
                client.requestLocationUpdates(request, fusedCallback, Looper.getMainLooper())
                    .addOnFailureListener {
                        try {
                            client.removeLocationUpdates(fusedCallback)
                        } catch (e: Exception) {
                        }
                    }
            } catch (e: Exception) {
                prewarmFusedCallback = null
            }
        }
    }

    override fun stopPrewarm() {
        val manager = locationManager
        prewarmListener?.let { listener ->
            try {
                manager?.removeUpdates(listener)
            } catch (e: Exception) {
            }
        }
        val callback = prewarmCallback
        if (manager != null && callback != null) unregisterGnss(manager, callback)
        val fusedCallback = prewarmFusedCallback
        if (fusedCallback != null) {
            try {
                fusedClient?.removeLocationUpdates(fusedCallback)
            } catch (e: Exception) {
            }
        }
        prewarmListener = null
        prewarmCallback = null
        prewarmFusedCallback = null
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
        return fixes.reduce { best, candidate ->
            if (BestFixSelector.isBetter(candidate, best)) candidate else best
        }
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
            return streamed ?: lastKnownFix()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return lastKnownFix()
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
        val session = PrecisionSession(warmedUp = gnssSnapshot().warmedUp)
        session.onGnssStatus(satellitesUsed, satellitesVisible)
        val deferred = CompletableDeferred<PrecisionOutcome>()
        val handler = Handler(Looper.getMainLooper())
        val captureActive = AtomicBoolean(true)
        val fusedCandidateSeen = AtomicBoolean(false)
        var fusedCallback: LocationCallback? = null
        var gpsFallbackActive = false
        var lastUsableFusedNanos: Long? = null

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

        fun processLocation(location: Location, source: String): LocationFix? {
            if (!captureActive.get()) return null
            if (source == PrecisionFixAverager.SOURCE_GPS && fusedCandidateSeen.get()) return null
            val observedAt = SystemClock.elapsedRealtimeNanos()
            val fix = location.toFix(
                sourceOverride = source,
                            observedElapsedRealtimeNanos = observedAt,

                associateTelemetry = true,
            ) ?: return null
            if (!PrecisionFixAverager.isFresh(fix, observedAt)) return null
            val event = session.onFix(fix, observedAt)
            emitProgress()
            when (event) {
                is PrecisionEvent.Ready -> if (!deferred.isCompleted) {
                    deferred.complete(PrecisionOutcome(event.fix, PrecisionOutcomeKind.AVERAGED))
                }
                else -> maybeEscape()
            }
            return fix
        }

        lateinit var gpsListener: LocationListener
        fun activateGpsFallback() {
            if (gpsFallbackActive) return
            gpsFallbackActive = true
            val currentManager = manager ?: return
            try {
                currentManager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    0L,
                    0f,
                    gpsListener,
                    Looper.getMainLooper(),
                )
            } catch (e: Exception) {
            }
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

        val networkListener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                processLocation(location, "network")
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
        }

        val gnssCallback = newGnssCallback {
            session.onGnssStatus(satellitesUsed, satellitesVisible)
            emitProgress()
            maybeEscape()
        }

        val fusedWatchdog = object : Runnable {
            override fun run() {
                if (!captureActive.get()) return
                val now = SystemClock.elapsedRealtimeNanos()
                val lastUsable = lastUsableFusedNanos
                if (lastUsable == null ||
                    now - lastUsable > 2_000L * 1_000_000L
                ) {
                    activateGpsFallback()
                }
                handler.postDelayed(this, 1_000L)
            }
        }

        emitProgress()
        try {
            if (manager != null) {
                registerGnss(manager, gnssCallback)
                try {
                    manager.requestLocationUpdates(
                        LocationManager.NETWORK_PROVIDER,
                        0L,
                        0f,
                        networkListener,
                        Looper.getMainLooper(),
                    )
                } catch (e: Exception) {
                }
            }

            val client = fusedClient
            if (client == null) {
                activateGpsFallback()
            } else {
                val callback = object : LocationCallback() {
                    override fun onLocationResult(result: LocationResult) {
                        var producedUsable = false
                        for (location in result.locations) {
                            val fix = processLocation(location, PrecisionFixAverager.SOURCE_FUSED)
                            if (fix?.accuracyMeters?.let {
                                    it.isFinite() &&
                                        it <= PrecisionFixAverager.CLEAN_ACCURACY_METERS
                                } == true
                            ) {
                                producedUsable = true
                                fusedCandidateSeen.set(true)
                            }
                        }
                        if (producedUsable) {
                            lastUsableFusedNanos = SystemClock.elapsedRealtimeNanos()
                        } else {
                            activateGpsFallback()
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
                            activateGpsFallback()
                        }
                    handler.postDelayed(fusedWatchdog, 1_500L)
                } catch (e: Exception) {
                    activateGpsFallback()
                }
            }

            if (deferred.isCompleted) return deferred.await()
            return try {
                withTimeout(timeoutMs) { deferred.await() }
            } catch (e: TimeoutCancellationException) {
                timeoutOutcome(session)
            }
        } catch (e: CancellationException) {
            throw e
        } finally {
            handler.removeCallbacks(fusedWatchdog)
            val callback = fusedCallback
            if (callback != null) {
                try {
                    fusedClient?.removeLocationUpdates(callback)
                } catch (e: Exception) {
                }
            }
            if (manager != null) {
                try {
                    manager.removeUpdates(gpsListener)
                } catch (e: Exception) {
                }
                try {
                    manager.removeUpdates(networkListener)
                } catch (e: Exception) {
                }
                unregisterGnss(manager, gnssCallback)
            }
        }
    }

    private fun timeoutOutcome(session: PrecisionSession): PrecisionOutcome {
        val now = SystemClock.elapsedRealtimeNanos()
        if (session.satelliteGatePassed) {
            session.partialAverageOrNull(now)?.let { averaged ->
                return PrecisionOutcome(averaged, PrecisionOutcomeKind.AVERAGED)
            }
        }
        session.bestGpsFix
            ?.takeIf { PrecisionFixAverager.isFresh(it, now) }
            ?.let { bestGps ->
                return PrecisionOutcome(bestGps, PrecisionOutcomeKind.WEAK_GPS)
            }
        session.networkFallbackFix
            ?.takeIf { PrecisionFixAverager.isFresh(it, now) }
            ?.let { network ->
                return PrecisionOutcome(
                    network.copy(source = PrecisionFixAverager.SOURCE_NETWORK_FALLBACK),
                    PrecisionOutcomeKind.NETWORK_FALLBACK,
                )
            }
        return PrecisionOutcome(null, null)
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
