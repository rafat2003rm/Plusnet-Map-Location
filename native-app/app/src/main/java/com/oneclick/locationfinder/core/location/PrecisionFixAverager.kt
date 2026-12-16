package com.oneclick.locationfinder.core.location

import com.oneclick.locationfinder.core.common.Validation
import java.util.Locale
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure Offline Precision GNSS engine (v3.2.5) — no Android imports, fully
 * JVM-unit-testable. Pipeline per capture:
 *
 * 1. **Hardware GNSS only for auto-lock:** `NETWORK_PROVIDER` samples are
 *    tracked as an explicit user-consented fallback candidate, never
 *    auto-accepted.
 * 2. **Freshness:** fixes older than [MAX_FIX_AGE_MS] against the newest
 *    streamed fix are rejected; cached last-known fixes never enter.
 * 3. **Cold-start discard:** the first [COLD_START_DISCARD] hardware GPS
 *    fixes after provider activation are dropped (multipath drift), unless
 *    the session starts already warmed up.
 * 4. **Jump filter:** a sample >[JUMP_DISTANCE_METERS] from the last accepted
 *    fix within [JUMP_WINDOW_MS] is rejected as an outlier spike.
 * 5. **Burst averaging:** once a fix reaches ≤[BURST_START_ACCURACY_METERS],
 *    collect [BURST_MIN]–[BURST_MAX] fresh samples, trim the farthest
 *    1–2 from the median, and compute the inverse-variance weighted average
 *    $w_i = 1/\max(\sigma_i, 1)^2$. The refined accuracy is honest
 *    ($\sqrt{1/\sum w_i}$, floored — never faked as 0 m).
 */
object PrecisionFixAverager {

    const val MAX_FIX_AGE_MS = 5_000L
    const val COLD_START_DISCARD = 2
    const val BURST_MIN_SAMPLES = 5
    const val BURST_MAX_SAMPLES = 7
    const val BURST_START_ACCURACY_METERS = 12f
    const val ESCAPE_ACCURACY_METERS = 25f
    const val MIN_SATELLITES_USED = 6
    const val JUMP_DISTANCE_METERS = 20.0
    const val JUMP_WINDOW_MS = 1_000L
    const val SOURCE_AVERAGED = "gps_averaged"
    const val SOURCE_NETWORK_FALLBACK = "network_fallback"

    private const val EARTH_RADIUS_METERS = 6_371_000.0
    private const val DEFAULT_SIGMA_METERS = 25.0

    /** Hardware GNSS providers whose fixes may auto-lock a capture. */
    fun isHardwareGps(fix: LocationFix): Boolean =
        !fix.source.lowercase(Locale.US).contains("network") &&
            !fix.source.lowercase(Locale.US).contains("passive")

    fun isNetworkFix(fix: LocationFix): Boolean =
        fix.source.lowercase(Locale.US).contains("network")

    /** Haversine distance in metres between two coordinates. */
    fun haversineMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).pow(2)
        return 2 * EARTH_RADIUS_METERS * asin(sqrt(a).coerceIn(0.0, 1.0))
    }

    fun distanceMeters(a: LocationFix, b: LocationFix): Double =
        haversineMeters(a.latitude, a.longitude, b.latitude, b.longitude)

    internal fun median(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
    }

    /**
     * Drop samples whose coordinates fall outside valid range or that are
     * older than [MAX_FIX_AGE_MS] relative to [referenceElapsedNanos]
     * (use the newest streamed fix's monotonic clock). Order preserved,
     * time-sorted.
     */
    fun filterFreshValid(
        samples: List<LocationFix>,
        referenceElapsedNanos: Long,
    ): List<LocationFix> = samples
        .filter { Validation.isValidCoordinate(it.latitude, it.longitude) }
        .filter { fix ->
            val acc = fix.accuracyMeters
            acc == null || (acc.isFinite() && acc > 0f)
        }
        .filter { fix ->
            BestFixSelector.ageMillis(fix, referenceElapsedNanos) <= MAX_FIX_AGE_MS
        }
        .sortedBy { it.elapsedRealtimeNanos }

    /**
     * Sequential jump filter: after the first kept sample, any sample within
     * [JUMP_WINDOW_MS] of the last kept sample but farther than
     * [JUMP_DISTANCE_METERS] away is rejected (single-fix spike).
     */
    fun filterJumps(samples: List<LocationFix>): List<LocationFix> {
        val kept = mutableListOf<LocationFix>()
        for (fix in samples) {
            val last = kept.lastOrNull()
            if (last != null) {
                val dtMs = (fix.elapsedRealtimeNanos - last.elapsedRealtimeNanos) / 1_000_000L
                if (dtMs in 0..JUMP_WINDOW_MS &&
                    distanceMeters(fix, last) > JUMP_DISTANCE_METERS
                ) {
                    continue
                }
            }
            kept += fix
        }
        return kept
    }

    /**
     * Trim the samples farthest from the median coordinate: 2 when there are
     * at least [BURST_MAX_SAMPLES], 1 when at least [BURST_MIN_SAMPLES],
     * otherwise none. This removes spikes (e.g. a 150 m multipath jump) that
     * survived the sequential filter.
     */
    fun trimOutliers(samples: List<LocationFix>): List<LocationFix> {
        val dropCount = when {
            samples.size >= BURST_MAX_SAMPLES -> 2
            samples.size >= BURST_MIN_SAMPLES -> 1
            else -> 0
        }
        if (dropCount == 0 || samples.size <= dropCount) return samples
        val medLat = median(samples.map { it.latitude })
        val medLng = median(samples.map { it.longitude })
        val byDistance = samples.sortedBy { fix ->
            haversineMeters(fix.latitude, fix.longitude, medLat, medLng)
        }
        return byDistance.dropLast(dropCount).sortedBy { it.elapsedRealtimeNanos }
    }

    /**
     * Inverse-variance weighted average of [samples] (assumed already
     * freshness/jump/outlier filtered). $w_i = 1/\max(\sigma_i, 1)^2$;
     * null accuracy counts as σ=25 m. Refined accuracy is
     * $\sqrt{1/\sum w_i}$ floored at 1.5 m and never above the median σ —
     * realistic, never faked as 0.0 m. Returns null for empty input.
     */
    fun average(samples: List<LocationFix>): LocationFix? {
        if (samples.isEmpty()) return null
        var sumW = 0.0
        var sumLat = 0.0
        var sumLng = 0.0
        val sigmas = DoubleArray(samples.size)
        samples.forEachIndexed { index, fix ->
            val sigma = (fix.accuracyMeters?.toDouble() ?: DEFAULT_SIGMA_METERS)
                .coerceAtLeast(1.0)
            sigmas[index] = sigma
            val w = 1.0 / (sigma * sigma)
            sumW += w
            sumLat += w * fix.latitude
            sumLng += w * fix.longitude
        }
        val theoretical = sqrt(1.0 / sumW)
        val medianSigma = median(sigmas.toList())
        val refined = theoretical.coerceAtLeast(1.5).coerceAtMost(medianSigma.coerceAtLeast(1.5))
        val latest = samples.maxByOrNull { it.elapsedRealtimeNanos } ?: samples.last()
        return LocationFix(
            latitude = sumLat / sumW,
            longitude = sumLng / sumW,
            accuracyMeters = refined.toFloat(),
            source = SOURCE_AVERAGED,
            fixTimeMillis = latest.fixTimeMillis,
            elapsedRealtimeNanos = latest.elapsedRealtimeNanos,
        )
    }

    /** Full batch pipeline: fresh/valid → jumps → outlier trim → average. */
    fun averageCleaned(samples: List<LocationFix>): LocationFix? {
        val reference = samples.maxOfOrNull { it.elapsedRealtimeNanos } ?: return null
        val clean = trimOutliers(filterJumps(filterFreshValid(samples, reference)))
        return average(clean)
    }
}

/** Result of feeding one streamed fix into [PrecisionSession]. */
sealed interface PrecisionEvent {
    /** Cold-start fix discarded (first fixes after activation). */
    data object ColdStartDiscarded : PrecisionEvent

    /** Stale (>5 s) or invalid fix rejected. */
    data object RejectedStale : PrecisionEvent

    /** Network-provider fix: tracked as fallback only, never auto-accepted. */
    data object NetworkTracked : PrecisionEvent

    /** Sudden-jump outlier rejected. */
    data object RejectedJump : PrecisionEvent

    /** Accepted into the burst (or warm-up best tracking). */
    data class Accepted(val burstCount: Int) : PrecisionEvent

    /** Burst complete and satellite gate passed — [fix] is the averaged fix. */
    data class Ready(val fix: LocationFix) : PrecisionEvent
}

/**
 * Streaming state machine for one capture attempt (pure; the Android
 * provider feeds it `Location`s + GNSS satellite counts). Create with
 * [warmedUp] = true only when the foreground pre-warm already has a strong
 * lock (usedInFix ≥ 6 and a ≤10 m fix moments ago) — then cold-start
 * discard is skipped and the burst starts immediately.
 */
class PrecisionSession(private val warmedUp: Boolean = false) {

    private var coldStartRemaining = if (warmedUp) 0 else PrecisionFixAverager.COLD_START_DISCARD
    private var newestElapsedNanos: Long = Long.MIN_VALUE

    private val burst = mutableListOf<LocationFix>()

    /** Latest hardware GPS fix (any accuracy) — the "use now" escape and UI meter. */
    var bestGpsFix: LocationFix? = null
        private set

    /** Latest network fix, persisted ONLY after explicit user consent. */
    var networkFallbackFix: LocationFix? = null
        private set

    /** Satellites used in fix as last reported by hardware; null = unreported. */
    var satellitesUsedInFix: Int? = null
        private set

    var satellitesVisible: Int? = null
        private set

    val burstCount: Int get() = burst.size

    /** True once a ≤[PrecisionFixAverager.ESCAPE_ACCURACY_METERS] GPS fix exists. */
    val canUseNow: Boolean
        get() = bestGpsFix?.accuracyMeters?.let { it.isFinite() && it <= PrecisionFixAverager.ESCAPE_ACCURACY_METERS } == true

    fun onGnssStatus(usedInFix: Int?, visible: Int?) {
        if (usedInFix != null) satellitesUsedInFix = usedInFix
        if (visible != null) satellitesVisible = visible
    }

    /** Satellite gate: passes when unreported, else needs ≥6 satellites used. */
    val satelliteGatePassed: Boolean
        get() = satellitesUsedInFix == null ||
            satellitesUsedInFix!! >= PrecisionFixAverager.MIN_SATELLITES_USED

    fun onFix(fix: LocationFix): PrecisionEvent {
        if (fix.elapsedRealtimeNanos > newestElapsedNanos) {
            newestElapsedNanos = fix.elapsedRealtimeNanos
        }
        // Freshness first: never build a capture on stale fixes.
        val ageMs = BestFixSelector.ageMillis(fix, newestElapsedNanos)
        if (ageMs > PrecisionFixAverager.MAX_FIX_AGE_MS ||
            !Validation.isValidCoordinate(fix.latitude, fix.longitude)
        ) {
            return PrecisionEvent.RejectedStale
        }
        // Network fixes never auto-lock; remember the best as consent fallback.
        if (PrecisionFixAverager.isNetworkFix(fix)) {
            val current = networkFallbackFix
            if (current == null ||
                PrecisionFixAverager.distanceMeters(fix, fix) >= 0.0 &&
                    (fix.accuracyMeters ?: Float.POSITIVE_INFINITY) <=
                    (current.accuracyMeters ?: Float.POSITIVE_INFINITY)
            ) {
                networkFallbackFix = fix
            }
            return PrecisionEvent.NetworkTracked
        }
        if (!PrecisionFixAverager.isHardwareGps(fix)) {
            return PrecisionEvent.RejectedStale
        }
        if (coldStartRemaining > 0) {
            coldStartRemaining--
            trackBest(fix)
            return PrecisionEvent.ColdStartDiscarded
        }
        trackBest(fix)
        val accuracy = fix.accuracyMeters
        if (accuracy == null || !accuracy.isFinite() ||
            accuracy > PrecisionFixAverager.BURST_START_ACCURACY_METERS
        ) {
            // Warm-up best only — burst collection starts at ≤12 m.
            return PrecisionEvent.Accepted(burst.size)
        }
        // Jump filter against the last burst sample (or warm-up best).
        val anchor = burst.lastOrNull() ?: bestGpsFix
        if (anchor != null && anchor !== fix) {
            val dtMs = (fix.elapsedRealtimeNanos - anchor.elapsedRealtimeNanos) / 1_000_000L
            if (dtMs in 0..PrecisionFixAverager.JUMP_WINDOW_MS &&
                PrecisionFixAverager.distanceMeters(fix, anchor) >
                PrecisionFixAverager.JUMP_DISTANCE_METERS
            ) {
                return PrecisionEvent.RejectedJump
            }
        }
        burst += fix
        if (burst.size >= PrecisionFixAverager.BURST_MIN_SAMPLES && satelliteGatePassed) {
            val averaged = PrecisionFixAverager.average(
                PrecisionFixAverager.trimOutliers(burst.toList()),
            )
            if (averaged != null) return PrecisionEvent.Ready(averaged)
        }
        return PrecisionEvent.Accepted(burst.size)
    }

    /**
     * Timeout/escape partial result: averaged fix from whatever clean burst
     * samples exist (≥3), else null. Caller decides consent fallbacks.
     */
    fun partialAverageOrNull(): LocationFix? {
        if (burst.size < 3) return null
        return PrecisionFixAverager.average(PrecisionFixAverager.trimOutliers(burst.toList()))
    }

    private fun trackBest(fix: LocationFix) {
        val current = bestGpsFix
        if (current == null || BestFixSelector.isBetter(fix, current)) {
            bestGpsFix = fix
        }
    }
}
