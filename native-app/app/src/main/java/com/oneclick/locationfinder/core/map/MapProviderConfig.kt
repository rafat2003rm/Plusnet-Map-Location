package com.oneclick.locationfinder.core.map

/**
 * Single source of truth for the embedded-map provider.
 *
 * Plusnet Map Location renders OpenStreetMap data with MapLibre Native
 * using OpenFreeMap's public style/tiles — no API key, no paid service,
 * no Google dependency. Swapping providers means changing the values
 * here (and, at most, the style), never the screens.
 *
 * OpenFreeMap is free but provided without an SLA, so the UI must always
 * keep saved records and GPS capture fully usable when tiles fail.
 */
object MapProviderConfig {

    /** OpenFreeMap "Liberty" style: colourful, high-contrast streets —
     *  the most readable OpenFreeMap style for field navigation. */
    const val STYLE_URL: String = "https://tiles.openfreemap.org/styles/liberty"

    /** Human-readable attribution that must stay visible on the map. */
    const val ATTRIBUTION_TEXT: String = "© OpenStreetMap contributors"

    /** Link target for the attribution notice (ODbL copyright page). */
    const val ATTRIBUTION_URL: String = "https://www.openstreetmap.org/copyright"

    /** Identifying User-Agent for provider requests (Nominatim + docs). */
    const val USER_AGENT: String =
        "PlusnetMapLocation/3.2.0 (com.oneclick.locationfinder; Android)"

    /** Optional reverse-geocode endpoint (explicit, throttled use only). */
    const val NOMINATIM_REVERSE_URL: String =
        "https://nominatim.openstreetmap.org/reverse"
}
