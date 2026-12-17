package com.oneclick.locationfinder.core.map

enum class MapEngineType {
    GOOGLE,
    MAPLIBRE,
}

object MapProviderConfig {

    const val ATTRIBUTION_TEXT: String = RasterMapConfig.ATTRIBUTION_TEXT
    const val STREET_ATTRIBUTION_TEXT: String = RasterMapConfig.ATTRIBUTION_TEXT
    const val DARK_ATTRIBUTION_TEXT: String = RasterMapConfig.ATTRIBUTION_TEXT
    const val SATELLITE_ATTRIBUTION_TEXT: String = RasterMapConfig.ATTRIBUTION_TEXT
    const val RASTER_STREET_ATTRIBUTION_TEXT: String = RasterMapConfig.ATTRIBUTION_TEXT
    const val GOOGLE_ATTRIBUTION_TEXT: String = "© Google"

    const val ATTRIBUTION_URL: String = "https://www.openstreetmap.org/copyright"
    const val GOOGLE_ATTRIBUTION_URL: String = "https://www.google.com/maps/about/terms/"

    const val USER_AGENT: String =
        "PluswebLocation/3.3.1 (com.oneclick.locationfinder; +https://github.com/rafat2003rm/Plusnet-Map-Location)"

    const val NOMINATIM_REVERSE_URL: String =
        "https://nominatim.openstreetmap.org/reverse"

    fun engineForApiKey(apiKey: String): MapEngineType =
        if (apiKey.isBlank()) MapEngineType.MAPLIBRE else MapEngineType.GOOGLE

    fun streetStyleJson(): String = RasterMapConfig.streetStyleJson()

    fun satelliteStyleJson(): String = RasterMapConfig.satelliteStyleJson()

    fun darkStyleJson(): String = RasterMapConfig.darkStyleJson()

    fun rasterStreetStyleJson(): String = RasterMapConfig.rasterStreetStyleJson()
}
