package com.oneclick.locationfinder.core.map

/**
 * Pure raster basemap configuration for the embedded MapLibre map.
 *
 * The satellite hybrid and the optional raster Street layer are both built
 * from raster tile sources (Esri World Imagery + CARTO labels, or CARTO
 * Positron + CARTO label-only tiles). Keeping the JSON in one pure object
 * makes the tile URLs, layer order and attribution testable without an
 * Android device or a map engine.
 *
 * No API key, billing or Google Play Services is involved: CARTO/Esri serve
 * public raster tiles over HTTPS, and MapLibre renders them natively.
 */
object RasterMapConfig {

    const val TILE_SIZE = 256

    const val SATELLITE_TILE_URL =
        "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"

    const val SATELLITE_LABELS_TILE_URL =
        "https://basemaps.cartocdn.com/rastertiles/light_only_labels/{z}/{x}/{y}.png"

    const val RASTER_STREET_TILE_URL =
        "https://basemaps.cartocdn.com/rastertiles/positron/{z}/{x}/{y}.png"

    const val RASTER_STREET_LABELS_TILE_URL =
        "https://basemaps.cartocdn.com/rastertiles/positron_only_labels/{z}/{x}/{y}.png"

    const val GLYPHS_URL =
        "https://basemaps.cartocdn.com/fonts/{fontstack}/{range}.pbf"

    const val SATELLITE_ATTRIBUTION_TEXT =
        "© Esri · © OpenStreetMap contributors © CARTO"

    const val RASTER_STREET_ATTRIBUTION_TEXT =
        "© OpenStreetMap contributors © CARTO"

    fun satelliteStyleJson(): String = """
        {"version":8,"name":"Plusweb Satellite Hybrid",
         "sources":{
           "esri":{"type":"raster","tiles":["$SATELLITE_TILE_URL"],"tileSize":$TILE_SIZE,
                   "attribution":"Esri, Maxar, Earthstar Geographics"},
           "labels":{"type":"raster","tiles":["$SATELLITE_LABELS_TILE_URL"],"tileSize":$TILE_SIZE,
                     "attribution":"© OpenStreetMap contributors © CARTO"}},
         "glyphs":"$GLYPHS_URL",
         "layers":[
           {"id":"bg","type":"background","paint":{"background-color":"#1a1d21"}},
           {"id":"esri-imagery","type":"raster","source":"esri"},
           {"id":"labels-overlay","type":"raster","source":"labels"}]}
    """.trimIndent()

    fun rasterStreetStyleJson(): String = """
        {"version":8,"name":"Plusweb Raster Street",
         "sources":{
           "positron":{"type":"raster","tiles":["$RASTER_STREET_TILE_URL"],"tileSize":$TILE_SIZE,
                       "attribution":"© OpenStreetMap contributors © CARTO"},
           "labels":{"type":"raster","tiles":["$RASTER_STREET_LABELS_TILE_URL"],"tileSize":$TILE_SIZE,
                     "attribution":"© OpenStreetMap contributors © CARTO"}},
         "layers":[
           {"id":"bg","type":"background","paint":{"background-color":"#f8f9fa"}},
           {"id":"positron-base","type":"raster","source":"positron"},
           {"id":"labels-overlay","type":"raster","source":"labels"}]}
    """.trimIndent()
}