package com.oneclick.locationfinder.core.location

import com.oneclick.locationfinder.core.common.GeoDistance
import com.oneclick.locationfinder.core.common.Validation
import java.util.Locale
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/** GNSS telemetry captured at a specific monotonic time. */
data class GnssTelemetrySnapshot(
    val usedInFix: Int?,
    val visible: Int?,
    val medianCn0DbHz: Double?,
    val elapsedRealtimeNanos: Long,
    /** v3.3.11: used-in-fix L5-band satellites (null when unknown/no API). */
    val l5UsedCount: Int? = null,
)

/** Keeps only fresh GNSS telemetry and attaches its median C/N0 to streamed fixes. */
class GnssTelemetryStore(private val maxAgeMs: Long = 2_000L) {
    @Volatile private var latest: GnssTelemetrySnapshot? = null

    fun update(snapshot: GnssTelemetrySnapshot) {
        latest = snapshot
    }

    fun freshAt(observedElapsedRealtimeNanos: Long): GnssTelemetrySnapshot? {
        val snapshot = latest ?: return null
        val ageNanos = observedElapsedRealtimeNanos - snapshot.elapsedRealtimeNanos
        return if (ageNanos in 0..(maxAgeMs * 1_000_000L)) snapshot else null
    }

    fun associate(
        fix: LocationFix,
        observedElapsedRealtimeNanos: Long = fix.elapsedRealtimeNanos,
    ): LocationFix {
        val fresh = freshAt(observedElapsedRealtimeNanos) ?: return fix
        var result = fix
        if (result.cn0DbHz == null && fresh.medianCn0DbHz != null) {
            result = result.copy(cn0DbHz = fresh.medianCn0DbHz)
        }
        if (result.l5UsedCount == null && fresh.l5UsedCount != null) {
            result = result.copy(l5UsedCount = fresh.l5UsedCount)
        }
        return result
    }
}

object PrecisionFixAverager {
    const val MAX_FIX_AGE_MS = 4_000L
    const val CLEAN_ACCURACY_METERS = 10f

    /**
     * Clean-accuracy ceiling for `FusedLocationProvider` fixes (v3.3.5).
     *
     * Indoors the fused provider fuses GPS + Wi-Fi + cell + sensors and can
     * legitimately report 8-12 m while `usedInFix` is 0-4. Those fixes stay
     * eligible up to this ceiling; raw platform GPS fixes still use
     * [CLEAN_ACCURACY_METERS].
     */
    const val FUSED_CLEAN_ACCURACY_METERS = 12.0f

    const val FAST_LOCK_MIN_SAMPLES = 2
    const val FAST_LOCK_MAX_SAMPLES = 3

    /**
     * Tier-1 fast-lock ceiling (v3.3.5): 2-3 fresh converged fixes at or under
     * 10 m, so an indoor capture locks in 2-5 seconds instead of waiting for
     * the full 2 s stabilization burst.
     */
    const val FAST_LOCK_MAX_ACCURACY_METERS = 10.0f

    /** Tier-1 fast-lock pairwise spread ceiling (v3.3.5). */
    const val FAST_LOCK_MAX_SPREAD_METERS = 6.0
    /**
     * A coarse fix worse than this may not be auto-finalized before the
     * satellite-lock window below has elapsed — 20-30 m cold-start samples
     * must never be silently saved as a customer's location.
     */
    const val AUTO_FINALIZE_MAX_ACCURACY_METERS = 15.0f

    /** Cold-start window during which coarse (>15 m) fixes are blocked. */
    const val COARSE_FINALIZE_MIN_ELAPSED_MS = 12_000L

    /** Manual "use current fix" escape: offered after this much elapsed time. */
    const val MANUAL_ESCAPE_MIN_ELAPSED_MS = 8_000L

    /** Manual "use current fix" escape: only with a valid fix <= 20 m. */
    const val MANUAL_ESCAPE_MAX_ACCURACY_METERS = 20f
    const val BURST_START_ACCURACY_METERS = CLEAN_ACCURACY_METERS
    const val BURST_MIN_SAMPLES = 3
    const val STABILIZATION_MIN_MS = 2_000L
    const val STABILIZATION_MAX_MS = 4_000L
    const val MIN_SATELLITES_USED = 5
    const val OUTLIER_RADIUS_METERS = 12.0
    const val NEUTRAL_CN0_DB_HZ = 15.0
    const val MIN_SIGMA_METERS = 1.0
    const val MIN_REFINED_ACCURACY_METERS = 1.5
    const val SOURCE_FUSED = "fused"
    const val SOURCE_GPS = "gps"
    const val SOURCE_FUSED_AVERAGED = "fused_averaged"
    const val SOURCE_GPS_AVERAGED = "gps_averaged"
    const val SOURCE_NETWORK_FALLBACK = "network_fallback"

    private const val DEFAULT_SIGMA_METERS = 25.0

    fun isCaptureSource(source: String): Boolean {
        val normalized = source.lowercase(Locale.US)
        if (normalized.contains("network") || normalized.contains("passive")) return false
        return normalized == SOURCE_FUSED ||
            normalized.contains("fused") ||
            normalized.contains("gps") ||
            normalized.contains("gnss")
    }

    fun isHardwareGps(fix: LocationFix): Boolean = isCaptureSource(fix.source)

    fun isNetworkFix(fix: LocationFix): Boolean =
        fix.source.lowercase(Locale.US).contains("network")

    /**
     * True for `FusedLocationProviderClient` fixes (source label "fused" /
     * "fused_averaged"). These combine GPS + Wi-Fi + cell + sensors and carry
     * no satellite count of their own, so they are never satellite-gated.
     */
    fun isFusedFix(fix: LocationFix): Boolean =
        fix.source.lowercase(Locale.US).contains("fused")

    /**
     * True for a raw platform `LocationManager.GPS_PROVIDER` fix (as opposed
     * to a fused fix). Only these carry a meaningful `usedInFix` count, so
     * only these are subject to the 5-satellite gate.
     */
    fun isPlatformGpsFix(fix: LocationFix): Boolean =
        isCaptureSource(fix.source) && !isFusedFix(fix)

    fun haversineMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double =
        GeoDistance.distanceMeters(lat1, lng1, lat2, lng2)

    fun distanceMeters(a: LocationFix, b: LocationFix): Double =
        haversineMeters(a.latitude, a.longitude, b.latitude, b.longitude)

    internal fun median(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
    }

    fun isFresh(fix: LocationFix, nowElapsedRealtimeNanos: Long): Boolean =
        BestFixSelector.ageMillis(fix, nowElapsedRealtimeNanos) <= MAX_FIX_AGE_MS

    fun filterFreshValid(
        samples: List<LocationFix>,
        referenceElapsedNanos: Long,
    ): List<LocationFix> = samples
        .filter { isCaptureSource(it.source) }
        .filter { Validation.isValidCoordinate(it.latitude, it.longitude) }
        .filter { fix ->
            val accuracy = fix.accuracyMeters
            accuracy == null || (accuracy.isFinite() && accuracy > 0f)
        }
        .filter { fix ->
            BestFixSelector.ageMillis(fix, referenceElapsedNanos) <= MAX_FIX_AGE_MS
        }
        .sortedBy { it.elapsedRealtimeNanos }

    fun filterJumps(samples: List<LocationFix>): List<LocationFix> {
        val kept = mutableListOf<LocationFix>()
        for (fix in samples) {
            val last = kept.lastOrNull()
            if (last != null) {
                val dtMs = (fix.elapsedRealtimeNanos - last.elapsedRealtimeNanos) / 1_000_000L
                if (dtMs in 0..1_000L &&
                    distanceMeters(fix, last) > 20.0
                ) {
                    continue
                }
            }
            kept += fix
        }
        return kept
    }

    /** Removes every sample farther than 12 m from the 2D median coordinate. */
    fun trimOutliers(samples: List<LocationFix>): List<LocationFix> {
        if (samples.size < 2) return samples
        val medianLatitude = median(samples.map { it.latitude })
        val medianLongitude = median(samples.map { it.longitude })
        return samples.filter { fix ->
            haversineMeters(
                fix.latitude,
                fix.longitude,
                medianLatitude,
                medianLongitude,
            ) <= OUTLIER_RADIUS_METERS
        }
    }

    fun rawSigmaMeters(fix: LocationFix): Double {
        val accuracy = fix.accuracyMeters?.toDouble() ?: return DEFAULT_SIGMA_METERS
        return if (accuracy.isFinite() && accuracy > 0.0) accuracy else DEFAULT_SIGMA_METERS
    }

    fun sigmaMeters(fix: LocationFix): Double =
        max(rawSigmaMeters(fix), MIN_SIGMA_METERS)

    fun weightFor(fix: LocationFix): Double {
        val cn0 = fix.cn0DbHz
            ?.takeIf { it.isFinite() }
            ?: NEUTRAL_CN0_DB_HZ
        val signalFactor = max(cn0, NEUTRAL_CN0_DB_HZ)
        val sigma = max(sigmaMeters(fix), MIN_SIGMA_METERS)
        return signalFactor.pow(2) / sigma.pow(2)
    }

    fun averagedSource(samples: List<LocationFix>): String {
        val hasFused = samples.any { fix ->
            fix.source.lowercase(Locale.US).contains("fused")
        }
        return if (hasFused) SOURCE_FUSED_AVERAGED else SOURCE_GPS_AVERAGED
    }

    /** Weighted average using C/N0 and accuracy, with a bounded RMS accuracy. */
    fun average(samples: List<LocationFix>): LocationFix? {
        val eligible = samples.filter { isCaptureSource(it.source) }
        if (eligible.isEmpty()) return null
        var sumWeight = 0.0
        var sumLatitude = 0.0
        var sumLongitude = 0.0
        var sumWeightedSigmaSquared = 0.0
        val rawSigmas = DoubleArray(eligible.size)
        eligible.forEachIndexed { index, fix ->
            val rawSigma = rawSigmaMeters(fix)
            val sigma = max(rawSigma, MIN_SIGMA_METERS)
            val weight = weightFor(fix)
            rawSigmas[index] = rawSigma
            sumWeight += weight
            sumLatitude += weight * fix.latitude
            sumLongitude += weight * fix.longitude
            sumWeightedSigmaSquared += weight * sigma * sigma
        }
        val weightedRms = sqrt(sumWeightedSigmaSquared / sumWeight)
        val medianRawSigma = median(rawSigmas.toList())
        val upperBound = max(medianRawSigma, MIN_REFINED_ACCURACY_METERS)
        val refinedAccuracy = weightedRms.coerceIn(
            MIN_REFINED_ACCURACY_METERS,
            upperBound,
        )
        val latest = eligible.maxByOrNull { it.elapsedRealtimeNanos } ?: eligible.last()
        return LocationFix(
            latitude = sumLatitude / sumWeight,
            longitude = sumLongitude / sumWeight,
            accuracyMeters = refinedAccuracy.toFloat(),
            source = averagedSource(eligible),
            fixTimeMillis = latest.fixTimeMillis,
            elapsedRealtimeNanos = latest.elapsedRealtimeNanos,
            cn0DbHz = eligible.mapNotNull { it.cn0DbHz }.takeIf { it.isNotEmpty() }?.let {
                median(it)
            },
        )
    }

    /**
     * Tier-1 fast-lock: returns the C/N0-weighted average when 2-3 fresh,
     * converged fixes all meet <= 10.0m accuracy and pairwise spread <= 6.0m.
     * Otherwise null (caller falls through to the normal stabilization path).
     * Pure and unit-testable.
     */
    fun fastLockConverged(samples: List<LocationFix>): LocationFix? {
        val reference = samples.maxOfOrNull { it.elapsedRealtimeNanos } ?: return null
        val eligible = filterFreshValid(samples, reference).take(FAST_LOCK_MAX_SAMPLES)
        if (eligible.size < FAST_LOCK_MIN_SAMPLES || eligible.size > FAST_LOCK_MAX_SAMPLES) {
            return null
        }
        if (eligible.any { fix -> (fix.accuracyMeters ?: Float.POSITIVE_INFINITY) > FAST_LOCK_MAX_ACCURACY_METERS }) {
            return null
        }
        var maxSpread = 0.0
        for (i in eligible.indices) {
            for (j in i + 1 until eligible.size) {
                maxSpread = max(maxSpread, distanceMeters(eligible[i], eligible[j]))
            }
        }
        if (maxSpread > FAST_LOCK_MAX_SPREAD_METERS) return null
        return average(eligible)
    }

    fun averageCleaned(samples: List<LocationFix>): LocationFix? {
        val eligible = samples.filter { isCaptureSource(it.source) }
        val reference = eligible.maxOfOrNull { it.elapsedRealtimeNanos } ?: return null
        val clean = filterJumps(filterFreshValid(eligible, reference))
        return convergedAverage(clean)
    }

    /**
     * Iteratively median-trims outliers until the sample set is stable or
     * [maxIterations] is reached. The while loop is intentional: trimming can
     * expose a new outlier, and a fixed number of `repeat` passes could stop
     * early or spin. An empty/invalid set is rejected by [average].
     */
    fun convergedAverage(
        samples: List<LocationFix>,
        maxIterations: Int = 8,
    ): LocationFix? {
        var current = samples.filter { isCaptureSource(it.source) }
        if (current.isEmpty()) return null
        var iterations = 0
        while (iterations < maxIterations) {
            val trimmed = trimOutliers(current)
            if (trimmed.size == current.size) break
            current = trimmed
            iterations++
        }
        return average(current)
    }
}

sealed interface PrecisionEvent {
    data object ColdStartDiscarded : PrecisionEvent
    data object RejectedStale : PrecisionEvent
    data object RejectedSource : PrecisionEvent
    data object RejectedAccuracy : PrecisionEvent
    data object RejectedSatellites : PrecisionEvent
    data object NetworkTracked : PrecisionEvent
    data object RejectedJump : PrecisionEvent
    data class Accepted(val burstCount: Int) : PrecisionEvent
    data class Ready(val fix: LocationFix) : PrecisionEvent
}

/** Pure streaming state machine for one precision capture. */
class PrecisionSession(@Suppress("UNUSED_PARAMETER") warmedUp: Boolean = false) {
    private var newestElapsedNanos: Long = Long.MIN_VALUE
    private var cleanRunStartedNanos: Long? = null
    private var lastCleanElapsedNanos: Long? = null
    private val burst = mutableListOf<LocationFix>()

    var bestGpsFix: LocationFix? = null
        private set

    var networkFallbackFix: LocationFix? = null
        private set

    var satellitesUsedInFix: Int? = null
        private set

    var satellitesVisible: Int? = null
        private set

    val burstCount: Int get() = burst.size

    /**
     * Manual "use current fix" escape qualifies only with a valid fix at or
     * under [PrecisionFixAverager.MANUAL_ESCAPE_MAX_ACCURACY_METERS] (20 m).
     */
    val canUseNow: Boolean
        get() = bestGpsFix?.accuracyMeters?.let {
            it.isFinite() &&
                it <= PrecisionFixAverager.MANUAL_ESCAPE_MAX_ACCURACY_METERS
        } == true

    val satelliteGatePassed: Boolean
        get() = satellitesUsedInFix != null &&
            satellitesUsedInFix!! >= PrecisionFixAverager.MIN_SATELLITES_USED

    /**
     * True when the burst collected so far may be finalized at the capture
     * hard cap: a raw GPS burst past the satellite gate, or a fused indoor
     * burst with at least [PrecisionFixAverager.BURST_MIN_SAMPLES] samples
     * (which is never satellite-gated).
     */
    val canFinalizePartial: Boolean
        get() = satelliteGatePassed ||
            burst.count { PrecisionFixAverager.isFusedFix(it) } >=
            PrecisionFixAverager.BURST_MIN_SAMPLES

    fun onGnssStatus(usedInFix: Int?, visible: Int?) {
        if (usedInFix != null) {
            satellitesUsedInFix = usedInFix
            // A falling satellite count only invalidates a raw GPS run. A
            // fused indoor burst (Wi-Fi + cell + sensors assisted) is never
            // satellite-gated, so it survives `usedInFix` = 0.
            if (usedInFix < PrecisionFixAverager.MIN_SATELLITES_USED && hasPlatformGpsSample) {
                resetCleanRun()
            }
        }
        if (visible != null) satellitesVisible = visible
    }

    /** True when the open burst contains at least one raw GPS_PROVIDER fix. */
    private val hasPlatformGpsSample: Boolean
        get() = burst.any { PrecisionFixAverager.isPlatformGpsFix(it) }

    fun onFix(
        fix: LocationFix,
        nowElapsedRealtimeNanos: Long? = null,
    ): PrecisionEvent {
        val referenceNanos = maxOf(newestElapsedNanos, fix.elapsedRealtimeNanos)
        val referenceAge = BestFixSelector.ageMillis(fix, referenceNanos)
        val observedAge = nowElapsedRealtimeNanos?.let {
            BestFixSelector.ageMillis(fix, it)
        }
        if (referenceAge > PrecisionFixAverager.MAX_FIX_AGE_MS ||
            observedAge?.let { it > PrecisionFixAverager.MAX_FIX_AGE_MS } == true ||
            !Validation.isValidCoordinate(fix.latitude, fix.longitude)
        ) {
            return PrecisionEvent.RejectedStale
        }

        if (PrecisionFixAverager.isNetworkFix(fix)) {
            trackNetworkFallback(fix)
            return PrecisionEvent.NetworkTracked
        }
        if (!PrecisionFixAverager.isCaptureSource(fix.source)) {
            return PrecisionEvent.RejectedSource
        }

        newestElapsedNanos = maxOf(newestElapsedNanos, fix.elapsedRealtimeNanos)
        trackBest(fix)

        // v3.3.5: fused indoor fixes are eligible up to 12 m and are never
        // satellite-gated; raw platform GPS fixes keep the 10 m / 5-satellite
        // rules below.
        val fused = PrecisionFixAverager.isFusedFix(fix)
        val cleanCeiling = if (fused) {
            PrecisionFixAverager.FUSED_CLEAN_ACCURACY_METERS
        } else {
            PrecisionFixAverager.CLEAN_ACCURACY_METERS
        }
        val accuracy = fix.accuracyMeters
        if (accuracy == null || !accuracy.isFinite() || accuracy > cleanCeiling) {
            resetCleanRun()
            return PrecisionEvent.RejectedAccuracy
        }
        if (!fused && !satelliteGatePassed) {
            resetCleanRun()
            return PrecisionEvent.RejectedSatellites
        }

        val lastClean = lastCleanElapsedNanos
        if (lastClean != null && fix.elapsedRealtimeNanos <= lastClean) {
            resetCleanRun()
            return PrecisionEvent.RejectedStale
        }

        var runStart = cleanRunStartedNanos
        if (runStart == null ||
            fix.elapsedRealtimeNanos - runStart > PrecisionFixAverager.STABILIZATION_MAX_MS * 1_000_000L
        ) {
            runStart = fix.elapsedRealtimeNanos
            cleanRunStartedNanos = runStart
            burst.clear()
        }
        cleanRunStartedNanos = runStart
        lastCleanElapsedNanos = fix.elapsedRealtimeNanos
        burst += fix

        // Tier-1 fast-lock: 2-3 fresh converged fixes (<=10m, spread <=6m) → lock immediately.
        if (burst.size in PrecisionFixAverager.FAST_LOCK_MIN_SAMPLES..PrecisionFixAverager.FAST_LOCK_MAX_SAMPLES) {
            val fastLock = PrecisionFixAverager.fastLockConverged(burst.toList())
            if (fastLock != null) return PrecisionEvent.Ready(fastLock)
        }

        val stabilizationMs =
            (fix.elapsedRealtimeNanos - runStart) / 1_000_000L
        if (burst.size >= PrecisionFixAverager.BURST_MIN_SAMPLES &&
            stabilizationMs >= PrecisionFixAverager.STABILIZATION_MIN_MS
        ) {
            val averaged = PrecisionFixAverager.convergedAverage(
                burst.toList(),
            )
            if (averaged != null) return PrecisionEvent.Ready(averaged)
        }
        return PrecisionEvent.Accepted(burst.size)
    }

    fun partialAverageOrNull(nowElapsedRealtimeNanos: Long? = null): LocationFix? {
        if (burst.size < PrecisionFixAverager.BURST_MIN_SAMPLES) return null
        val runStart = cleanRunStartedNanos ?: return null
        val lastClean = lastCleanElapsedNanos ?: return null
        val stabilizationMs = (lastClean - runStart) / 1_000_000L
        if (stabilizationMs < PrecisionFixAverager.STABILIZATION_MIN_MS ||
            stabilizationMs > PrecisionFixAverager.STABILIZATION_MAX_MS
        ) {
            return null
        }
        if (nowElapsedRealtimeNanos != null &&
            BestFixSelector.ageMillis(
                LocationFix(
                    latitude = 0.0,
                    longitude = 0.0,
                    accuracyMeters = null,
                    source = "gps",
                    fixTimeMillis = 0L,
                    elapsedRealtimeNanos = lastClean,
                ),
                nowElapsedRealtimeNanos,
            ) > PrecisionFixAverager.MAX_FIX_AGE_MS
        ) {
            return null
        }
        return PrecisionFixAverager.convergedAverage(burst.toList())
    }

    private fun trackNetworkFallback(fix: LocationFix) {
        val current = networkFallbackFix
        if (current == null ||
            (fix.accuracyMeters ?: Float.POSITIVE_INFINITY) <
            (current.accuracyMeters ?: Float.POSITIVE_INFINITY)
        ) {
            networkFallbackFix = fix
        }
    }

    private fun trackBest(fix: LocationFix) {
        val current = bestGpsFix
        if (current == null || BestFixSelector.isBetter(fix, current)) {
            bestGpsFix = fix
        }
    }

    private fun resetCleanRun() {
        cleanRunStartedNanos = null
        lastCleanElapsedNanos = null
        burst.clear()
    }
}
