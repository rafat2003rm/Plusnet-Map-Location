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

    const val RASTER_STREET_ATTRIBUTION_TEXT: String =
        RasterMapConfig.RASTER_STREET_ATTRIBUTION_TEXT

    const val GOOGLE_ATTRIBUTION_TEXT: String = "© Google"

    const val ATTRIBUTION_URL: String = "https://www.openstreetmap.org/copyright"

    const val GOOGLE_ATTRIBUTION_URL: String = "https://www.google.com/maps/about/terms/"

    const val USER_AGENT: String =
        "PluswebLocation/3.2.10 (com.oneclick.locationfinder; Android)"

    const val NOMINATIM_REVERSE_URL: String =
        "https://nominatim.openstreetmap.org/reverse"

    fun engineForApiKey(apiKey: String): MapEngineType =
        if (apiKey.isBlank()) MapEngineType.MAPLIBRE else MapEngineType.GOOGLE

    fun satelliteStyleJson(): String = RasterMapConfig.satelliteStyleJson()

    fun rasterStreetStyleJson(): String = RasterMapConfig.rasterStreetStyleJson()
}
