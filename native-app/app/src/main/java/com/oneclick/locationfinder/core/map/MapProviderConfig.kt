package com.oneclick.locationfinder.core.map

/**
 * Single source of truth for the embedded-map provider.
 *
 * Plusweb Location renders OpenStreetMap data with MapLibre Native —
 * no API key, no paid service, no Google dependency. v3.2.4 basemaps
 * (all free, all keyless; any of them failing degrades to the offline
 * marker list, never to lost records):
 *
 * - **Street (rich standard):** CARTO Voyager vector style — crisp
 *   high-contrast roads, green parks, blue water, Bangla/English labels.
 * - **Dark Street:** CARTO Dark Matter — used automatically in Street
 *   mode while the app theme resolves to Dark.
 * - **Satellite Hybrid:** Esri World Imagery raster tiles under a
 *   CARTO "voyager only labels" raster overlay (roads + place names).
 *
 * Swapping providers means changing the values here (and, at most, the
 * style), never the screens. The original OpenFreeMap Liberty style is
 * kept as [STYLE_URL] for reference/backfill.
 */
object MapProviderConfig {

    /** OpenFreeMap "Liberty" style (pre-v3.2.4 default; kept for reference). */
    const val STYLE_URL: String = "https://tiles.openfreemap.org/styles/liberty"

    /** CARTO Voyager: rich, Google-Maps-like standard street styling. */
    const val STREET_STYLE_URL: String =
        "https://basemaps.cartocdn.com/gl/voyager-gl-style/style.json"

    /** CARTO Dark Matter: street styling tuned for Dark theme. */
    const val DARK_STYLE_URL: String =
        "https://basemaps.cartocdn.com/gl/dark-matter-gl-style/style.json"

    /** Esri World Imagery satellite tiles (free with attribution). */
    const val SATELLITE_TILE_URL: String =
        "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"

    /** CARTO labels-only raster overlay (roads + place names over imagery). */
    const val SATELLITE_LABELS_TILE_URL: String =
        "https://basemaps.cartocdn.com/rastertiles/voyager_only_labels/{z}/{x}/{y}.png"

    /** Glyphs for cluster-count text on the raster satellite style. */
    const val GLYPHS_URL: String =
        "https://basemaps.cartocdn.com/fonts/{fontstack}/{range}.pbf"

    /** Human-readable attribution that must stay visible on the map. */
    const val ATTRIBUTION_TEXT: String = "© OpenStreetMap contributors"

    /** Attribution for the CARTO vector basemaps (Street / Dark Street). */
    const val STREET_ATTRIBUTION_TEXT: String = "© OpenStreetMap contributors © CARTO"

    /** Attribution while Satellite Hybrid imagery is on screen. */
    const val SATELLITE_ATTRIBUTION_TEXT: String =
        "© Esri · © OpenStreetMap contributors © CARTO"

    /** Link target for the attribution notice (ODbL copyright page). */
    const val ATTRIBUTION_URL: String = "https://www.openstreetmap.org/copyright"

    /** Identifying User-Agent for provider requests (Nominatim + docs). */
    const val USER_AGENT: String =
        "PluswebLocation/3.2.4 (com.oneclick.locationfinder; Android)"

    /** Optional reverse-geocode endpoint (explicit, throttled use only). */
    const val NOMINATIM_REVERSE_URL: String =
        "https://nominatim.openstreetmap.org/reverse"

    /**
     * Inline MapLibre style JSON for Satellite Hybrid: Esri imagery
     * (raster) with the CARTO labels-only overlay on top. Raster layers
     * need no glyphs beyond cluster-count text, which [GLYPHS_URL]
     * serves. Pure function of the constants above — unit-tested.
     */
    fun satelliteStyleJson(): String = """
        {"version":8,"name":"Plusweb Satellite Hybrid",
         "sources":{
           "esri":{"type":"raster","tiles":["$SATELLITE_TILE_URL"],"tileSize":256,
                   "attribution":"Esri, Maxar, Earthstar Geographics"},
           "labels":{"type":"raster","tiles":["$SATELLITE_LABELS_TILE_URL"],"tileSize":256,
                     "attribution":"© OpenStreetMap contributors © CARTO"}},
         "glyphs":"$GLYPHS_URL",
         "layers":[
           {"id":"bg","type":"background","paint":{"background-color":"#1a1d21"}},
           {"id":"esri-imagery","type":"raster","source":"esri"},
           {"id":"labels-overlay","type":"raster","source":"labels"}]}
    """.trimIndent()
}
