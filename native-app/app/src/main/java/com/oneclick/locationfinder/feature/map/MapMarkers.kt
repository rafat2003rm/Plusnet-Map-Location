package com.oneclick.locationfinder.feature.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Path
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import kotlin.math.hypot

internal const val SOURCE_NAMED = "customers-named"
internal const val SOURCE_DRAFTS = "customers-drafts"
internal const val SOURCE_SELECTED = "customer-selected"
internal const val SOURCE_MY_LOCATION = "my-location"
private const val LAYER_NAMED = "customers-named-layer"
private const val LAYER_DRAFTS = "customers-drafts-layer"
private const val LAYER_SELECTED = "customer-selected-layer"
private const val LAYER_MY_LOCATION = "my-location-layer"
internal const val LAYER_CLUSTERS = "customers-clusters-layer"
internal const val LAYER_CLUSTER_COUNT = "customers-cluster-count-layer"
private const val ICON_NAMED = "pin-named"
private const val ICON_DRAFT = "pin-draft"
private const val ICON_SELECTED = "pin-selected"

internal data class MapStyleSources(
    val named: GeoJsonSource,
    val drafts: GeoJsonSource,
    val selected: GeoJsonSource,
    val myLocation: GeoJsonSource,
)

/**
 * Installs the custom marker icons, GeoJSON sources and symbol/circle layers
 * onto the loaded MapLibre [Style]. Pin colours stay fixed brand hues on the
 * map canvas for clear contrast against light/dark vector map tiles.
 *
 * Named customers use MapLibre's native GeoJSON **clustering** (GPU/native
 * layer, zero heavy CPU work): nearby pins collapse into emerald count
 * bubbles that expand on tap (see MapScreen). Drafts stay individual pins
 * because they are few and need their amber "name pending" affordance.
 */
internal fun installMapStyleLayers(style: Style): MapStyleSources {
    style.addImage(ICON_NAMED, createPinBitmap(AndroidColor.rgb(0, 148, 68)))
    style.addImage(ICON_DRAFT, createPinBitmap(AndroidColor.rgb(230, 150, 10)))
    style.addImage(ICON_SELECTED, createSelectedPinBitmap())
    val named = GeoJsonSource(
        SOURCE_NAMED,
        GeoJsonOptions()
            .withCluster(true)
            .withClusterRadius(56)
            .withClusterMaxZoom(14)
            .withClusterMinPoints(2),
    )
    val drafts = GeoJsonSource(SOURCE_DRAFTS)
    val selectedSrc = GeoJsonSource(SOURCE_SELECTED)
    val mine = GeoJsonSource(SOURCE_MY_LOCATION)
    style.addSource(named)
    style.addSource(drafts)
    style.addSource(selectedSrc)
    style.addSource(mine)

    // Cluster bubbles + counts (rendered below individual pins).
    style.addLayer(
        CircleLayer(LAYER_CLUSTERS, SOURCE_NAMED).withFilter(Expression.has("point_count")).withProperties(
            PropertyFactory.circleRadius(
                Expression.step(
                    Expression.get("point_count"),
                    Expression.literal(20f),
                    Expression.stop(20, Expression.literal(26f)),
                    Expression.stop(80, Expression.literal(32f)),
                ),
            ),
            PropertyFactory.circleColor(AndroidColor.rgb(0, 105, 63)),
            PropertyFactory.circleStrokeColor(AndroidColor.WHITE),
            PropertyFactory.circleStrokeWidth(2.5f),
        ),
    )
    style.addLayer(
        SymbolLayer(LAYER_CLUSTER_COUNT, SOURCE_NAMED).withFilter(Expression.has("point_count")).withProperties(
            PropertyFactory.textField(Expression.toString(Expression.get("point_count"))),
            PropertyFactory.textFont(arrayOf("Noto Sans Regular")),
            PropertyFactory.textSize(13f),
            PropertyFactory.textColor(AndroidColor.WHITE),
            PropertyFactory.textAllowOverlap(true),
            PropertyFactory.textIgnorePlacement(true),
        ),
    )

    // Individual pins (non-clustered points only).
    style.addLayer(
        SymbolLayer(LAYER_NAMED, SOURCE_NAMED).withFilter(Expression.not(Expression.has("point_count"))).withProperties(
            PropertyFactory.iconImage(ICON_NAMED),
            PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
            PropertyFactory.iconSize(0.55f),
        ),
    )
    style.addLayer(
        SymbolLayer(LAYER_DRAFTS, SOURCE_DRAFTS).withProperties(
            PropertyFactory.iconImage(ICON_DRAFT),
            PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
            PropertyFactory.iconSize(0.55f),
        ),
    )
    style.addLayer(
        SymbolLayer(LAYER_SELECTED, SOURCE_SELECTED).withProperties(
            PropertyFactory.iconImage(ICON_SELECTED),
            PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
            PropertyFactory.iconSize(0.62f),
        ),
    )
    style.addLayer(
        CircleLayer(LAYER_MY_LOCATION, SOURCE_MY_LOCATION).withProperties(
            PropertyFactory.circleRadius(22f),
            PropertyFactory.circleColor(AndroidColor.argb(55, 33, 110, 240)),
            PropertyFactory.circleStrokeWidth(0f),
        ),
    )
    style.addLayer(
        CircleLayer("$LAYER_MY_LOCATION-dot", SOURCE_MY_LOCATION).withProperties(
            PropertyFactory.circleRadius(8f),
            PropertyFactory.circleColor(AndroidColor.rgb(33, 110, 240)),
            PropertyFactory.circleStrokeColor(AndroidColor.WHITE),
            PropertyFactory.circleStrokeWidth(2.5f),
        ),
    )
    return MapStyleSources(
        named = named,
        drafts = drafts,
        selected = selectedSrc,
        myLocation = mine,
    )
}

internal fun customerFeature(c: CustomerLocationEntity): Feature =
    Feature.fromGeometry(org.maplibre.geojson.Point.fromLngLat(c.longitude, c.latitude)).apply {
        addStringProperty("id", c.id)
        addStringProperty("customerCode", c.customerCode)
    }

/** Nearest saved marker within touch distance of a map tap, or null. */
internal fun nearestCustomer(
    map: MapLibreMap,
    tapped: org.maplibre.android.geometry.LatLng,
    customers: List<CustomerLocationEntity>,
    density: Float,
): CustomerLocationEntity? {
    val projection = map.projection
    val tappedPoint = projection.toScreenLocation(tapped)
    var best: CustomerLocationEntity? = null
    var bestDistance = Double.MAX_VALUE
    for (customer in customers) {
        val point = projection.toScreenLocation(
            org.maplibre.android.geometry.LatLng(customer.latitude, customer.longitude),
        )
        val distance = hypot(
            (point.x - tappedPoint.x).toDouble(),
            (point.y - tappedPoint.y).toDouble(),
        )
        if (distance < bestDistance) {
            bestDistance = distance
            best = customer
        }
    }
    // 56 dp in pixels (density-aware tap target).
    val thresholdPx = 56.0 * density.coerceAtLeast(1f)
    return if (bestDistance <= thresholdPx) best else null
}

/**
 * Flat teardrop location pin with a crisp white border, soft drop shadow
 * and a white centre dot, drawn at 2x. The white border keeps the pin
 * legible over both bright satellite imagery and pale street tiles.
 */
private fun createPinBitmap(color: Int): Bitmap {
    val width = 144
    val height = 208
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val path = Path().apply {
        moveTo(72f, 202f)
        cubicTo(48f, 158f, 10f, 122f, 10f, 72f)
        cubicTo(10f, 38f, 38f, 10f, 72f, 10f)
        cubicTo(106f, 10f, 134f, 38f, 134f, 72f)
        cubicTo(134f, 122f, 96f, 158f, 72f, 202f)
        close()
    }
    // Soft ground shadow (offset dark copy under the pin).
    val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = AndroidColor.argb(70, 0, 0, 0)
    }
    canvas.save()
    canvas.translate(0f, 5f)
    canvas.drawPath(path, shadow)
    canvas.restore()
    // White border pass (stroke centred on the path edge), then the fill.
    val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 9f
        this.color = AndroidColor.WHITE
    }
    canvas.drawPath(path, border)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    canvas.drawPath(path, fill)
    val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = AndroidColor.WHITE }
    canvas.drawCircle(72f, 72f, 25f, dot)
    return bitmap
}

/** Larger, white-ringed pin for the currently selected customer. */
private fun createSelectedPinBitmap(): Bitmap {
    val bitmap = createPinBitmap(AndroidColor.rgb(0, 105, 63))
    val canvas = Canvas(bitmap)
    val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 10f
        color = AndroidColor.WHITE
    }
    canvas.drawCircle(72f, 72f, 50f, ring)
    val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.WHITE }
    canvas.drawCircle(72f, 72f, 21f, dot)
    return bitmap
}
