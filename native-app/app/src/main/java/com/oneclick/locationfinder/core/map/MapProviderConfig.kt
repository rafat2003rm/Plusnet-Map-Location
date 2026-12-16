package com.oneclick.locationfinder.core.map

enum class MapEngineType {
    GOOGLE,
    MAPLIBRE,
}

object MapProviderConfig {

    const val STYLE_URL: String = "https://tiles.openfreemap.org/styles/liberty"

    const val STREET_STYLE_URL: String = STYLE_URL

    const val DARK_STYLE_URL: String =
        "https://basemaps.cartocdn.com/gl/dark-matter-gl-style/style.json"

    const val SATELLITE_TILE_URL: String =
        "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"

    const val SATELLITE_LABELS_TILE_URL: String =
        "https://basemaps.cartocdn.com/rastertiles/light_only_labels/{z}/{x}/{y}.png"

    const val GLYPHS_URL: String =
        "https://basemaps.cartocdn.com/fonts/{fontstack}/{range}.pbf"

    const val ATTRIBUTION_TEXT: String = "© OpenStreetMap contributors"

    const val STREET_ATTRIBUTION_TEXT: String =
        "© OpenFreeMap © OpenStreetMap contributors"

    const val DARK_ATTRIBUTION_TEXT: String =
        "© OpenStreetMap contributors © CARTO"

    const val SATELLITE_ATTRIBUTION_TEXT: String =
        "© Esri · © OpenStreetMap contributors © CARTO"

    const val GOOGLE_ATTRIBUTION_TEXT: String = "© Google"

    const val ATTRIBUTION_URL: String = "https://www.openstreetmap.org/copyright"

    const val GOOGLE_ATTRIBUTION_URL: String = "https://www.google.com/maps/about/terms/"

    const val USER_AGENT: String =
        "PluswebLocation/3.2.8 (com.oneclick.locationfinder; Android)"

    const val NOMINATIM_REVERSE_URL: String =
        "https://nominatim.openstreetmap.org/reverse"

    fun engineForApiKey(apiKey: String): MapEngineType =
        if (apiKey.isBlank()) MapEngineType.MAPLIBRE else MapEngineType.GOOGLE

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
