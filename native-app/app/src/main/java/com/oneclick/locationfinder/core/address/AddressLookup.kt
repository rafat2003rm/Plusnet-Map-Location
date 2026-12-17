package com.oneclick.locationfinder.core.address

import com.oneclick.locationfinder.BuildConfig
import com.oneclick.locationfinder.core.backup.MiniJson
import com.oneclick.locationfinder.core.common.Validation
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Optional, strictly user-triggered reverse geocoding via OpenStreetMap
 * Nominatim.
 *
 * Policy compliance (https://operations.osmfoundation.org/policies/nominatim/):
 * - Coordinates only — customer names/notes are NEVER sent.
 * - At most one request per second across the app ([RequestThrottle]).
 * - Identifying the app User-Agent on every request.
 * - Local result cache keyed by rounded coordinates.
 * - No autocomplete, no bulk lookups: one call = one explicit tap.
 *
 * GPS saving never waits for this: the address is a best-effort extra
 * filled in afterwards via `CustomerRepository.updateAddress`.
 */
class AddressLookup(
    private val throttle: RequestThrottle = RequestThrottle(),
    private val cache: MutableMap<String, String> = mutableMapOf(),
) {

    /** Cache key at ~11 m precision (5 decimal places). */
    fun cacheKey(latitude: Double, longitude: Double): String =
        Nominatim.cacheKey(latitude, longitude)

    /**
     * Resolve a display address for [latitude]/[longitude], or null when
     * unavailable (offline, no result, throttled-away error). Runs the
     * HTTP call on the caller's dispatcher — callers use Dispatchers.IO.
     * Results (including hits) are cached locally.
     */
    fun reverseGeocode(latitude: Double, longitude: Double): String? {
        if (!Validation.isValidCoordinate(latitude, longitude)) return null
        val key = cacheKey(latitude, longitude)
        synchronized(cache) { cache[key]?.let { return it } }

        throttle.awaitSlot()
        val json = try {
            val connection = (URL(Nominatim.buildUrl(latitude, longitude))
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("User-Agent", "PluswebLocation/${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID})")
                setRequestProperty("Accept", "application/json")
            }
            try {
                if (connection.responseCode !in 200..299) return null
                connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                connection.disconnect()
            }
        } catch (e: Exception) {
            return null
        }
        val displayName = Nominatim.parseDisplayName(json)?.takeIf { it.isNotBlank() }
            ?: return null
        val trimmed = displayName.take(Validation.MAX_ADDRESS_LENGTH)
        synchronized(cache) {
            if (cache.size >= MAX_CACHE_ENTRIES) cache.clear()
            cache[key] = trimmed
        }
        return trimmed
    }

    private companion object {
        const val MAX_CACHE_ENTRIES = 64
    }
}

/** Pure helpers for the Nominatim request/response shape (unit-tested). */
object Nominatim {

    fun cacheKey(latitude: Double, longitude: Double): String =
        String.format(Locale.US, "%.5f,%.5f", latitude, longitude)

    fun buildUrl(latitude: Double, longitude: Double): String {
        val lat = String.format(Locale.US, "%.6f", latitude)
        val lng = String.format(Locale.US, "%.6f", longitude)
        return "https://nominatim.openstreetmap.org/reverse" +
            "?format=jsonv2&lat=$lat&lon=$lng&zoom=18&addressdetails=1"
    }

    /** Extract `display_name` from a Nominatim JSON response, or null. */
    fun parseDisplayName(json: String): String? {
        val root = try {
            MiniJson.parse(json)
        } catch (e: Exception) {
            return null
        }
        return (root as? Map<*, *>)?.get("display_name") as? String
    }
}

/**
 * Enforces a minimum interval between network calls (Nominatim policy:
 * max 1 request/second). Uses an injectable clock + sleeper so the logic
 * is unit-testable without real delays.
 */
class RequestThrottle(
    private val minIntervalMs: Long = MIN_INTERVAL_MS,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
) {
    @Volatile
    private var lastCallMs: Long = Long.MIN_VALUE / 2

    @Synchronized
    fun awaitSlot() {
        val now = nowMs()
        val earliest = lastCallMs + minIntervalMs
        if (now < earliest) {
            sleep(earliest - now)
        }
        lastCallMs = nowMs()
    }

    companion object {
        const val MIN_INTERVAL_MS: Long = 1_100L
    }
}
