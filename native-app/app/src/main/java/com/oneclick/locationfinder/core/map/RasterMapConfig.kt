package com.oneclick.locationfinder.core.map

data class RasterSourceSpec(
    val id: String,
    val tileUrl: String,
    val minZoom: Int,
    val maxZoom: Int,
    val attribution: String,
)

object RasterMapConfig {

    const val TILE_SIZE = 256
    const val OSM_MAX_ZOOM = 19
    const val ESRI_STREET_MAX_ZOOM = 16
    const val ESRI_REFERENCE_MAX_ZOOM = 16
    const val ESRI_SATELLITE_MAX_ZOOM = 18
    const val ESRI_DARK_MAX_ZOOM = 15

    const val ESRI_STREET_TILE_URL =
        "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/{z}/{y}/{x}"
    const val OSM_STREET_TILE_URL = "https://tile.openstreetmap.org/{z}/{x}/{y}.png"
    const val SATELLITE_TILE_URL =
        "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"
    const val SATELLITE_ROADS_TILE_URL =
        "https://server.arcgisonline.com/ArcGIS/rest/services/Reference/World_Transportation/MapServer/tile/{z}/{y}/{x}"
    const val SATELLITE_LABELS_TILE_URL =
        "https://server.arcgisonline.com/ArcGIS/rest/services/Reference/World_Boundaries_and_Places/MapServer/tile/{z}/{y}/{x}"
    const val DARK_BASE_TILE_URL =
        "https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Dark_Gray_Base/MapServer/tile/{z}/{y}/{x}"
    const val DARK_REFERENCE_TILE_URL =
        "https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Dark_Gray_Reference/MapServer/tile/{z}/{y}/{x}"

    const val ATTRIBUTION_TEXT = "© Esri · © OpenStreetMap contributors"
    const val GLYPHS_URL = "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf"

    fun streetSources(): List<RasterSourceSpec> = listOf(
        RasterSourceSpec(
            id = "osm-street",
            tileUrl = OSM_STREET_TILE_URL,
            minZoom = 0,
            maxZoom = OSM_MAX_ZOOM,
            attribution = "© OpenStreetMap contributors",
        ),
        RasterSourceSpec(
            id = "esri-street",
            tileUrl = ESRI_STREET_TILE_URL,
            minZoom = 0,
            maxZoom = ESRI_STREET_MAX_ZOOM,
            attribution = "© Esri",
        ),
    )

    fun satelliteSources(): List<RasterSourceSpec> = listOf(
        RasterSourceSpec(
            id = "esri-imagery",
            tileUrl = SATELLITE_TILE_URL,
            minZoom = 0,
            maxZoom = ESRI_SATELLITE_MAX_ZOOM,
            attribution = "© Esri",
        ),
        RasterSourceSpec(
            id = "esri-roads",
            tileUrl = SATELLITE_ROADS_TILE_URL,
            minZoom = 0,
            maxZoom = ESRI_REFERENCE_MAX_ZOOM,
            attribution = "© Esri",
        ),
        RasterSourceSpec(
            id = "esri-labels",
            tileUrl = SATELLITE_LABELS_TILE_URL,
            minZoom = 0,
            maxZoom = ESRI_REFERENCE_MAX_ZOOM,
            attribution = "© Esri",
        ),
    )

    fun darkSources(): List<RasterSourceSpec> = listOf(
        RasterSourceSpec(
            id = "esri-dark-base",
            tileUrl = DARK_BASE_TILE_URL,
            minZoom = 0,
            maxZoom = ESRI_DARK_MAX_ZOOM,
            attribution = "© Esri",
        ),
        RasterSourceSpec(
            id = "esri-dark-reference",
            tileUrl = DARK_REFERENCE_TILE_URL,
            minZoom = 0,
            maxZoom = ESRI_DARK_MAX_ZOOM,
            attribution = "© Esri",
        ),
    )

    fun osmStreetSources(): List<RasterSourceSpec> = listOf(
        RasterSourceSpec(
            id = "osm-street",
            tileUrl = OSM_STREET_TILE_URL,
            minZoom = 0,
            maxZoom = OSM_MAX_ZOOM,
            attribution = "© OpenStreetMap contributors",
        ),
    )

    fun streetStyleJson(): String = styleJson(
        name = "Plusweb OpenStreetMap Street",
        backgroundColor = "#f8f9fa",
        sources = streetSources(),
        rasterLayers = listOf("osm-street", "esri-street"),
    )

    fun satelliteStyleJson(): String = styleJson(
        name = "Plusweb Satellite Hybrid",
        backgroundColor = "#1a1d21",
        sources = satelliteSources(),
        rasterLayers = listOf("esri-imagery", "esri-roads", "esri-labels"),
    )

    fun darkStyleJson(): String = styleJson(
        name = "Plusweb Dark Street",
        backgroundColor = "#202124",
        sources = darkSources(),
        rasterLayers = listOf("esri-dark-base", "esri-dark-reference"),
    )

    fun rasterStreetStyleJson(): String = styleJson(
        name = "Plusweb OpenStreetMap Street",
        backgroundColor = "#f8f9fa",
        sources = osmStreetSources(),
        rasterLayers = listOf("osm-street"),
    )

    private fun styleJson(
        name: String,
        backgroundColor: String,
        sources: List<RasterSourceSpec>,
        rasterLayers: List<String>,
    ): String {
        val sourceJson = sources.joinToString(",") { source ->
            """"${source.id}":{"type":"raster","tiles":["${source.tileUrl}"],"tileSize":$TILE_SIZE,"minzoom":${source.minZoom},"maxzoom":${source.maxZoom},"attribution":"${source.attribution}"}"""
        }
        val layerJson = buildList {
            add("""{"id":"bg","type":"background","paint":{"background-color":"$backgroundColor"}}""")
            rasterLayers.forEach { sourceId ->
                add("""{"id":"$sourceId","type":"raster","source":"$sourceId"}""")
            }
        }.joinToString(",")
        return """{"version":8,"name":"$name","glyphs":"$GLYPHS_URL","sources":{$sourceJson},"layers":[$layerJson]}"""
    }
}
