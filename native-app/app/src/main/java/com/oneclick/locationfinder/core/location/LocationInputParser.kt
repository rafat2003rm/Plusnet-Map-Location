package com.oneclick.locationfinder.core.location

import com.oneclick.locationfinder.core.common.Validation

/**
 * Where a parsed coordinate came from. Drives the honest `gpsSource`
 * persisted for a paste-by-link draft (`pasted_link` vs `pasted_coords`)
 * and the preview label in the Paste sheet.
 */
enum class CoordinateParseSource {
    /** Exact Google Maps pin: `!3d<lat>!4d<lng>` (highest precision). */
    MAPS_PIN,

    /** `q=` / `query=` / `ll=` / `destination=` / `center=` query parameter. */
    QUERY_PARAM,

    /** Google Maps viewport fallback: `/@<lat>,<lng>`. */
    VIEWPORT,

    /** Degrees/minutes/seconds, e.g. `23°28'01.3"N 91°09'56.7"E`. */
    DMS,

    /** Raw decimal pair: `23.467039, 91.165739` / space / semicolon. */
    RAW_PAIR,
}

/**
 * Result of [LocationInputParser.parse] over arbitrary pasted or shared
 * text (a bare coordinate, a whole WhatsApp message, or a Google Maps URL).
 */
sealed interface LocationParseResult {
    /** Coordinates were extracted directly — no network needed. */
    data class Parsed(
        val latitude: Double,
        val longitude: Double,
        val source: CoordinateParseSource,
    ) : LocationParseResult

    /**
     * A short Google Maps URL (`maps.app.goo.gl/…`, `goo.gl/maps/…`) that
     * carries no coordinates in the text itself. Resolving it is a separate,
     * safety-checked network step ([GoogleMapsLinkResolver]) — the parser
     * itself never touches the network.
     */
    data class NeedsResolution(val url: String) : LocationParseResult

    /** No usable coordinate in the text (blank, junk, or invalid values). */
    data object NotFound : LocationParseResult
}

/**
 * v3.3.13: pure, thoroughly unit-tested parser that extracts a pinpoint
 * coordinate from ANY text a technician can paste or share — a raw
 * `lat, lng` pair, a whole WhatsApp message containing one, a full Google
 * Maps URL, or a short `maps.app.goo.gl` link.
 *
 * Priority order (first VALID match wins; a match rejected by
 * [Validation.isValidCoordinate] — NaN, Infinity, (0,0), out-of-range —
 * falls through to the next priority):
 *
 * 1. exact Google Maps pin: `!3d<lat>!4d<lng>`;
 * 2. query params `q=` / `query=` / `ll=` / `destination=` / `center=`
 *    containing `lat,lng` (URL-encoded `%2C` commas decoded);
 * 3. Google Maps viewport fallback `/@<lat>,<lng>`;
 * 4. DMS format, e.g. `23°28'01.3"N 91°09'56.7"E` (N/S + E/W hemispheres);
 * 5. raw decimal pair — `23.467039, 91.165739`, `23.467039;91.165739` or
 *    space-separated. Both numbers must carry a decimal point, so ordinary
 *    integers in surrounding message text ("Room 5, 6") never match.
 *
 * Only when NONE of the above yields a valid coordinate does the parser
 * detect a short Google Maps URL and return [LocationParseResult.NeedsResolution]
 * — direct coordinates in the same text always win over a link (higher
 * precision, fully offline).
 *
 * Pure Kotlin: no Android imports, no network — JVM-unit-testable.
 */
object LocationInputParser {

    private val mapsPinRegex = Regex("!3d(-?\\d+(?:\\.\\d+)?)!4d(-?\\d+(?:\\.\\d+)?)")

    private val queryParamRegex = Regex(
        "[?&](?:q|query|ll|destination|center)=([^&#\\s]+)",
        RegexOption.IGNORE_CASE,
    )

    /** `lat,lng` (optionally with spaces) inside one decoded param value. */
    private val commaPairRegex = Regex("""(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)""")

    private val viewportRegex = Regex("""/@(-?\d+(?:\.\d+)?),(-?\d+(?:\.\d+)?)""")

    /**
     * One DMS token: degrees required (the `°` sign is the reliable
     * discriminator), minutes/seconds optional, hemisphere letter required
     * (N/S for latitude, E/W for longitude). Accepts `'`/`′` and `"`/`″`
     * (or no quote chars at all) as minute/second marks.
     */
    private val dmsTokenRegex = Regex(
        """(-?\d+(?:\.\d+)?)\s*°\s*(?:(\d+(?:\.\d+)?)\s*['′]?\s*)?(?:(\d+(?:\.\d+)?)\s*["″]?\s*)?([NnSsEeWw])""",
    )

    /** Comma/semicolon-separated decimal pair — the strongest raw signal. */
    private val rawSeparatedRegex = Regex("""(-?\d+\.\d+)\s*[,;]\s*(-?\d+\.\d+)""")

    /** Space-separated decimal pair (both sides must be decimals). */
    private val rawSpaceRegex = Regex("""(-?\d+\.\d+)\s+(-?\d+\.\d+)""")

    /**
     * Short Google Maps links. Both `http` and `https` are detected here so
     * an insecure paste gets the honest "only https links are supported"
     * error from the resolver instead of a confusing "no coordinates".
     */
    private val shortMapsUrlRegex = Regex(
        """https?://(?:maps\.app\.goo\.gl|goo\.gl)/\S+""",
        RegexOption.IGNORE_CASE,
    )

    fun parse(rawText: String): LocationParseResult {
        if (rawText.isBlank()) return LocationParseResult.NotFound

        // Priority 1 — exact Google Maps pin (!3d<lat>!4d<lng>).
        for (match in mapsPinRegex.findAll(rawText)) {
            validPair(match.groupValues[1], match.groupValues[2])?.let { (lat, lng) ->
                return LocationParseResult.Parsed(lat, lng, CoordinateParseSource.MAPS_PIN)
            }
        }

        // Priority 2 — coordinate-bearing query params (q/query/ll/destination/center).
        for (match in queryParamRegex.findAll(rawText)) {
            val decoded = match.groupValues[1]
                .replace("%2C", ",")
                .replace("%2c", ",")
            for (pair in commaPairRegex.findAll(decoded)) {
                validPair(pair.groupValues[1], pair.groupValues[2])?.let { (lat, lng) ->
                    return LocationParseResult.Parsed(lat, lng, CoordinateParseSource.QUERY_PARAM)
                }
            }
        }

        // Priority 3 — Google Maps viewport fallback (/ @lat,lng).
        for (match in viewportRegex.findAll(rawText)) {
            validPair(match.groupValues[1], match.groupValues[2])?.let { (lat, lng) ->
                return LocationParseResult.Parsed(lat, lng, CoordinateParseSource.VIEWPORT)
            }
        }

        // Priority 4 — DMS (first valid N/S + E/W pair).
        parseDms(rawText)?.let { (lat, lng) ->
            return LocationParseResult.Parsed(lat, lng, CoordinateParseSource.DMS)
        }

        // Priority 5 — raw decimal pairs (comma/semicolon first, then space).
        for (match in rawSeparatedRegex.findAll(rawText)) {
            validPair(match.groupValues[1], match.groupValues[2])?.let { (lat, lng) ->
                return LocationParseResult.Parsed(lat, lng, CoordinateParseSource.RAW_PAIR)
            }
        }
        for (match in rawSpaceRegex.findAll(rawText)) {
            validPair(match.groupValues[1], match.groupValues[2])?.let { (lat, lng) ->
                return LocationParseResult.Parsed(lat, lng, CoordinateParseSource.RAW_PAIR)
            }
        }

        // Short Google Maps link — needs the safe resolver (network, IO).
        shortMapsUrlRegex.find(rawText)?.let { match ->
            return LocationParseResult.NeedsResolution(match.value)
        }

        return LocationParseResult.NotFound
    }

    /** Parses + strictly validates a decimal pair; null when invalid. */
    private fun validPair(latText: String, lngText: String): Pair<Double, Double>? {
        val lat = latText.toDoubleOrNull() ?: return null
        val lng = lngText.toDoubleOrNull() ?: return null
        return if (Validation.isValidCoordinate(lat, lng)) lat to lng else null
    }

    /** First valid N/S latitude + E/W longitude DMS pair, or null. */
    private fun parseDms(text: String): Pair<Double, Double>? {
        var lat: Double? = null
        var lng: Double? = null
        for (match in dmsTokenRegex.findAll(text)) {
            if (lat != null && lng != null) break
            // The hemisphere group is exactly one letter (NnSsEeWw).
            val hemisphere = match.groupValues[4].uppercase().first()
            val value = dmsToDecimal(
                match.groupValues[1],
                match.groupValues[2],
                match.groupValues[3],
                hemisphere,
            ) ?: continue
            if (lat == null && (hemisphere == 'N' || hemisphere == 'S')) lat = value
            if (lng == null && (hemisphere == 'E' || hemisphere == 'W')) lng = value
        }
        val resolvedLat = lat ?: return null
        val resolvedLng = lng ?: return null
        return if (Validation.isValidCoordinate(resolvedLat, resolvedLng)) {
            resolvedLat to resolvedLng
        } else {
            null
        }
    }

    /**
     * `deg + min/60 + sec/3600` with the hemisphere sign (S/W negative).
     * Rejects malformed values (negative minutes/seconds, ≥60 overflow,
     * non-finite) instead of fabricating a coordinate.
     */
    private fun dmsToDecimal(
        degText: String,
        minText: String,
        secText: String,
        hemisphere: Char,
    ): Double? {
        val deg = degText.toDoubleOrNull() ?: return null
        val min = (minText.ifBlank { "0" }).toDoubleOrNull() ?: return null
        val sec = (secText.ifBlank { "0" }).toDoubleOrNull() ?: return null
        if (!deg.isFinite() || !min.isFinite() || !sec.isFinite()) return null
        if (min < 0.0 || sec < 0.0 || min >= 60.0 || sec >= 60.0) return null
        var value = kotlin.math.abs(deg) + min / 60.0 + sec / 3600.0
        if (deg < 0.0) value = -value
        return if (hemisphere == 'S' || hemisphere == 'W') {
            -kotlin.math.abs(value)
        } else {
            value
        }
    }
}