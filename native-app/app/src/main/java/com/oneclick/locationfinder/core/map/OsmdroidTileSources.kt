package com.oneclick.locationfinder.core.map

import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.util.MapTileIndex
import com.oneclick.locationfinder.core.preferences.MapLayerMode

/**
 * Pure specification of a raster tile source. No Android imports so the URL
 * formatter and max-zoom ceilings are JVM-unit-testable.
 */
data class TileSourceSpec(
    val name: String,
    val minZoom: Int,
    val maxZoom: Int,
    val tileSizePixels: Int = 256,
    val imageExtension: String = "png",
    /** URL template with {z}, {x}, {y} placeholders (axis order varies per provider). */
    val urlTemplate: String,
)

/**
 * Keyless, watermark-free tile sources for Plusweb Location.
 *
 * Axis handling is exact:
 *   - OpenStreetMap:   {z}/{x}/{y}
 *   - Esri services:   {z}/{y}/{x}
 */
object OsmdroidTileSources {

    const val ATTRIBUTION_TEXT = "© Esri · © OpenStreetMap contributors"
    const val ATTRIBUTION_URL = "https://www.openstreetmap.org/copyright"

    val OSM_STREET = TileSourceSpec(
        name = "OpenStreetMap Street",
        minZoom = 0,
        maxZoom = 19,
        urlTemplate = "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
    )

    val ESRI_STREET = TileSourceSpec(
        name = "Esri World Street Map",
        minZoom = 0,
        maxZoom = 16,
        urlTemplate = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/{z}/{y}/{x}",
    )

    val ESRI_IMAGERY = TileSourceSpec(
        name = "Esri World Imagery",
        minZoom = 0,
        maxZoom = 18,
        urlTemplate = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}",
    )

    val ESRI_BOUNDARIES_PLACES = TileSourceSpec(
        name = "Esri World Boundaries and Places",
        minZoom = 0,
        maxZoom = 16,
        urlTemplate = "https://server.arcgisonline.com/ArcGIS/rest/services/Reference/World_Boundaries_and_Places/MapServer/tile/{z}/{y}/{x}",
        imageExtension = "png",
    )

    val ESRI_DARK_GRAY_BASE = TileSourceSpec(
        name = "Esri World Dark Gray Base",
        minZoom = 0,
        maxZoom = 15,
        urlTemplate = "https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Dark_Gray_Base/MapServer/tile/{z}/{y}/{x}",
    )

    /** Exact URL formatter: replaces {z}, {x}, {y} in the template. */
    fun tileUrl(spec: TileSourceSpec, zoom: Int, x: Int, y: Int): String {
        return spec.urlTemplate
            .replace("{z}", zoom.toString())
            .replace("{x}", x.toString())
            .replace("{y}", y.toString())
    }

    /** Layer resolution for the MapLayerMode switcher. */
    fun sourcesForMode(mode: MapLayerMode): List<TileSourceSpec> = when (mode) {
        MapLayerMode.STREET, MapLayerMode.RASTER_STREET -> listOf(OSM_STREET)
        MapLayerMode.SATELLITE -> listOf(ESRI_IMAGERY, ESRI_BOUNDARIES_PLACES)
        MapLayerMode.DARK -> listOf(ESRI_DARK_GRAY_BASE)
    }

    /** Base (bottom) tile source for a mode; overlays (labels) follow in [sourcesForMode]. */
    fun baseSourceForMode(mode: MapLayerMode): TileSourceSpec = sourcesForMode(mode).first()
}

/**
 * osmdroid [ITileSource] built from a [TileSourceSpec]. Overrides
 * [getTileURLString] so the axis order is exact. The tile index (long) is
 * decoded via [MapTileIndex] into z/x/y.
 */
class OsmdroidTileSource(private val spec: TileSourceSpec) :
    OnlineTileSourceBase(
        spec.name,
        spec.minZoom,
        spec.maxZoom,
        spec.tileSizePixels,
        spec.imageExtension,
        arrayOf(spec.urlTemplate),
    ) {
    override fun getTileURLString(tile: Long): String {
        val z = MapTileIndex.getZoom(tile)
        val x = MapTileIndex.getX(tile)
        val y = MapTileIndex.getY(tile)
        return OsmdroidTileSources.tileUrl(spec, z, x, y)
    }
}

/** Builds an osmdroid [ITileSource] from a spec for [org.osmdroid.views.MapView.setTileSource]. */
fun tileSourceFor(spec: TileSourceSpec): ITileSource = OsmdroidTileSource(spec)
