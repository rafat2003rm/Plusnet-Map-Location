package com.oneclick.locationfinder.feature.capture

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.oneclick.locationfinder.R
import com.oneclick.locationfinder.core.common.Format
import com.oneclick.locationfinder.core.location.AccuracyTier
import com.oneclick.locationfinder.core.location.AccuracyTierPolicy
import com.oneclick.locationfinder.core.location.LocationFix
import com.oneclick.locationfinder.core.map.MapZoomPolicy
import com.oneclick.locationfinder.core.map.OsmdroidTileSources
import com.oneclick.locationfinder.core.map.tileSourceFor
import com.oneclick.locationfinder.core.preferences.MapLayerMode
import com.oneclick.locationfinder.feature.map.MapCoordinate
import com.oneclick.locationfinder.ui.components.Intents
import com.oneclick.locationfinder.ui.strings.AppStrings
import com.oneclick.locationfinder.ui.strings.MessageKey
import kotlinx.coroutines.delay
import org.osmdroid.api.IMapController
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay

private const val LIVE_CAPTURE_ZOOM = 18.5
private const val LIVE_CAPTURE_CAMERA_MS = 450L

/**
 * v3.3.9 Instant Live Map Capture (Uber/WhatsApp/Pathao pattern).
 *
 * Opens in <0.5 s on the Capture tap — Satellite Hybrid by default, a fixed
 * centre teardrop pin, a live blue dot + accuracy halo, and an accuracy pill
 * (green <=8 m / amber refining 8.1-15 m / amber indoor >15 m / "Locating…"
 * before the first fix). While the technician has not grabbed the map
 * (`userPanned == false`) fresher fixes auto-centre the map; the instant
 * they drag, GPS updates never move the centre again (recenter FAB restores
 * auto-follow). Confirm is 1 tap and works fully offline: cached tiles,
 * the blue dot, the coordinate readout and the button need no network.
 *
 * The centre coordinate is polled with the v3.3.7 H-3 guard
 * (`isLayoutOccurred && width > 0 && height > 0`, null projection skipped),
 * so confirming can never write a pre-layout (0,0)-pixel corner coordinate.
 */
@Composable
fun LiveCaptureMapSheet(
    strings: AppStrings,
    liveFix: LocationFix?,
    userPanned: Boolean,
    fallbackLatitude: Double,
    fallbackLongitude: Double,
    onUserTouch: () -> Unit,
    onRecenter: () -> Unit,
    onConfirm: (latitude: Double, longitude: Double) -> Unit,
    onCancel: () -> Unit,
    onError: (MessageKey) -> Unit = {},
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val onConfirmState by rememberUpdatedState(onConfirm)
    val onErrorState by rememberUpdatedState(onError)

    var layerMode by remember { mutableStateOf(MapLayerMode.SATELLITE) }
    var ready by remember { mutableStateOf(false) }
    var centerCoordinate by remember { mutableStateOf<MapCoordinate?>(null) }

    val initial = remember {
        liveFix?.let { MapCoordinate(it.latitude, it.longitude) }
            ?: MapCoordinate(fallbackLatitude, fallbackLongitude)
    }

    val accuracy = liveFix?.accuracyMeters
    val tier = AccuracyTierPolicy.tier(accuracy)
    val pillText = when {
        liveFix == null || accuracy == null -> strings.liveCaptureLocating
        tier == AccuracyTier.HIGH -> strings.liveCaptureHighPrecision(Format.accuracyUi(accuracy))
        tier == AccuracyTier.FAIR -> strings.liveCaptureRefining(Format.accuracyUi(accuracy))
        else -> strings.liveCaptureIndoor(Format.accuracyUi(accuracy))
    }
    val pillContainer = when {
        liveFix == null || accuracy == null -> MaterialTheme.colorScheme.surfaceVariant
        tier == AccuracyTier.HIGH -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.tertiaryContainer
    }
    val pillContent = when {
        liveFix == null || accuracy == null -> MaterialTheme.colorScheme.onSurfaceVariant
        tier == AccuracyTier.HIGH -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onTertiaryContainer
    }
    // Offline-safe confirm: a polled centre plus either a live fix or a
    // deliberate manual drag is enough — tiles/network are never required.
    val canConfirm = centerCoordinate != null && (liveFix != null || userPanned)
    val centerForConfirm = centerCoordinate

    Box(modifier = Modifier.fillMaxSize()) {
        LiveCaptureCanvas(
            context = context,
            density = density,
            layerMode = layerMode,
            initialLatitude = initial.latitude,
            initialLongitude = initial.longitude,
            liveLatitude = liveFix?.latitude,
            liveLongitude = liveFix?.longitude,
            liveAccuracyMeters = liveFix?.accuracyMeters,
            userPanned = userPanned,
            onUserTouch = onUserTouch,
            onCenterChanged = { centerCoordinate = it },
            onReady = { ready = true },
            modifier = Modifier.fillMaxSize(),
        )

        // Fixed centre teardrop: tip exactly on the screen centre, which is
        // the coordinate the guarded poll reports as the capture point.
        val teardropColor = MaterialTheme.colorScheme.primary
        val teardropDot = MaterialTheme.colorScheme.onPrimary
        ComposeCanvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val bodyRadius = 15.dp.toPx()
            val bodyCenter = Offset(cx, cy - 26.dp.toPx())
            drawOval(
                color = ComposeColor.Black.copy(alpha = 0.25f),
                topLeft = Offset(cx - 14.dp.toPx(), cy - 2.dp.toPx()),
                size = Size(28.dp.toPx(), 7.dp.toPx()),
            )
            drawCircle(color = teardropColor, radius = bodyRadius, center = bodyCenter)
            val tip = Path().apply {
                moveTo(bodyCenter.x - bodyRadius * 0.72f, bodyCenter.y + bodyRadius * 0.5f)
                lineTo(bodyCenter.x + bodyRadius * 0.72f, bodyCenter.y + bodyRadius * 0.5f)
                lineTo(cx, cy)
                close()
            }
            drawPath(tip, teardropColor)
            drawCircle(color = teardropDot, radius = 6.dp.toPx(), center = bodyCenter)
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Place,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = strings.liveCaptureTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = strings.liveCaptureHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(percent = 50),
                        color = pillContainer,
                        contentColor = pillContent,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            if (liveFix == null || accuracy == null) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = pillContent,
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(
                                text = pillText,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        FilterChip(
                            selected = layerMode == MapLayerMode.STREET,
                            onClick = { layerMode = MapLayerMode.STREET },
                            label = { Text(strings.layerStreet, maxLines = 1) },
                        )
                        Spacer(Modifier.width(8.dp))
                        FilterChip(
                            selected = layerMode == MapLayerMode.SATELLITE,
                            onClick = { layerMode = MapLayerMode.SATELLITE },
                            label = { Text(strings.layerSatellite, maxLines = 1) },
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            AttributionNoticeLiveCapture(
                text = OsmdroidTileSources.ATTRIBUTION_TEXT,
                onClick = {
                    Intents.openUrl(context, OsmdroidTileSources.ATTRIBUTION_URL, onErrorState)
                },
                modifier = Modifier.align(Alignment.Start),
            )
        }

        if (!ready) {
            Card(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(top = 84.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(strings.mapLoading, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        FloatingActionButton(
            onClick = { if (liveFix != null) onRecenter() },
            containerColor = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 16.dp, bottom = 168.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_my_location),
                contentDescription = strings.locateMe,
                tint = if (liveFix != null) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(percent = 50),
                color = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                tonalElevation = 2.dp,
                modifier = Modifier.align(Alignment.Start),
            ) {
                Text(
                    text = "${strings.coordsLabel}: " +
                        (centerForConfirm?.let {
                            Format.coordinatePair(it.latitude, it.longitude)
                        } ?: "—"),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(strings.cancel, maxLines = 1, softWrap = false)
                }
                Spacer(Modifier.width(10.dp))
                Button(
                    onClick = {
                        centerForConfirm?.let { onConfirmState(it.latitude, it.longitude) }
                    },
                    enabled = canConfirm,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(
                        strings.liveCaptureConfirm,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun AttributionNoticeLiveCapture(
    modifier: Modifier = Modifier,
    text: String,
    onClick: () -> Unit,
) {
    Card(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

/** Google-style blue dot + accuracy halo for the raw live fix (v3.3.9). */
private class LiveCaptureDotOverlay(density: Float) : Overlay() {
    private var latitude: Double? = null
    private var longitude: Double? = null
    private var accuracyMeters: Float? = null

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BLUE_DOT }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BLUE_DOT_HALO }
    private val pulsePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BLUE_DOT_PULSE }

    private val dotRadiusPx = 7f * density
    private val borderPx = 2f * density

    fun update(latitude: Double?, longitude: Double?, accuracyMeters: Float?) {
        this.latitude = latitude
        this.longitude = longitude
        this.accuracyMeters = accuracyMeters
    }

    override fun draw(c: Canvas, mapView: MapView, shadow: Boolean) {
        val lat = latitude
        val lng = longitude
        if (shadow || lat == null || lng == null) return
        val projection = mapView.projection ?: return
        val point = android.graphics.Point()
        projection.toPixels(GeoPoint(lat, lng), point)
        val haloRadius = accuracyMeters
            ?.takeIf { it.isFinite() && it > 0f }
            ?.let {
                projection.metersToPixels(it).coerceAtLeast(18f).coerceAtMost(200f)
            }
            ?: 22f
        val cx = point.x.toFloat()
        val cy = point.y.toFloat()
        c.drawCircle(cx, cy, haloRadius * 1.7f, pulsePaint)
        c.drawCircle(cx, cy, haloRadius, haloPaint)
        c.drawCircle(cx, cy, dotRadiusPx + borderPx, borderPaint)
        c.drawCircle(cx, cy, dotRadiusPx, dotPaint)
    }

    private companion object {
        const val BLUE_DOT = 0xFF1A73E8.toInt()
        const val BLUE_DOT_HALO = 0x261A73E8.toInt()
        const val BLUE_DOT_PULSE = 0x121A73E8.toInt()
    }
}

@Composable
// The MapView touch listener only observes ACTION_MOVE (thumb override) and
// never consumes the event — osmdroid handles the gesture itself and all
// accessibility actions live on the Compose buttons/FAB.
@SuppressLint("ClickableViewAccessibility")
@Suppress("UNUSED_PARAMETER")
private fun LiveCaptureCanvas(
    context: Context,
    density: Float,
    layerMode: MapLayerMode,
    initialLatitude: Double,
    initialLongitude: Double,
    liveLatitude: Double?,
    liveLongitude: Double?,
    liveAccuracyMeters: Float?,
    userPanned: Boolean,
    onUserTouch: () -> Unit,
    onCenterChanged: (MapCoordinate) -> Unit,
    onReady: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val onUserTouchState by rememberUpdatedState(onUserTouch)
    val onCenterChangedState by rememberUpdatedState(onCenterChanged)
    var controller by remember { mutableStateOf<IMapController?>(null) }
    var disposed by remember { mutableStateOf(false) }
    var styleReady by remember { mutableStateOf(false) }
    var cameraInitialized by remember { mutableStateOf(false) }
    var followZoomApplied by remember { mutableStateOf(false) }
    var wasPanned by remember { mutableStateOf(false) }
    val dotOverlays: MutableList<LiveCaptureDotOverlay> = remember { mutableListOf() }

    val mapViewRef = remember(context) {
        MapView(context).apply {
            val spec = OsmdroidTileSources.baseSourceForMode(MapLayerMode.SATELLITE)
            setUseDataConnection(true)
            setTileSource(tileSourceFor(spec))
            isTilesScaledToDpi = true
            setMinZoomLevel(MapZoomPolicy.MIN_ZOOM)
            setMaxZoomLevel(MapZoomPolicy.viewMaxZoomFor(spec.maxZoom))
            setMultiTouchControls(true)
            zoomController.setVisibility(
                org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER,
            )
            // Thumb override (v3.3.9): any drag hands map-centre ownership to
            // the technician immediately; GPS keeps updating only the dot.
            setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_MOVE) {
                    onUserTouchState()
                }
                false
            }
        }
    }

    DisposableEffect(lifecycleOwner, mapViewRef) {
        controller = mapViewRef.controller
        var resumed = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> if (!resumed) {
                    resumed = true
                    mapViewRef.onResume()
                    styleReady = true
                    onReady()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    if (resumed) {
                        resumed = false
                        mapViewRef.onPause()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            disposed = true
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (resumed) {
                resumed = false
                runCatching { mapViewRef.onPause() }
            }
            for (overlay in dotOverlays) {
                runCatching { mapViewRef.overlayManager.remove(overlay) }
            }
            dotOverlays.clear()
            // Explicit osmdroid teardown (v3.3.6 leak fix pattern): releases
            // tile provider/projection/handlers when the sheet closes.
            runCatching { mapViewRef.onDetach() }
            controller = null
        }
    }

    LaunchedEffect(mapViewRef, layerMode) {
        val spec = OsmdroidTileSources.baseSourceForMode(layerMode)
        mapViewRef.setTileSource(tileSourceFor(spec))
        mapViewRef.setMaxZoomLevel(MapZoomPolicy.viewMaxZoomFor(spec.maxZoom))
    }

    LaunchedEffect(mapViewRef, controller, styleReady) {
        val ctrl = controller ?: return@LaunchedEffect
        if (!styleReady || cameraInitialized) return@LaunchedEffect
        cameraInitialized = true
        ctrl.setCenter(GeoPoint(initialLatitude, initialLongitude))
        ctrl.zoomTo(LIVE_CAPTURE_ZOOM)
        onCenterChangedState(MapCoordinate(initialLatitude, initialLongitude))
    }

    // Blue dot follows every live fix, panned or not (it never moves the pin).
    LaunchedEffect(mapViewRef, liveLatitude, liveLongitude, liveAccuracyMeters) {
        val mv = mapViewRef
        if (dotOverlays.isEmpty()) {
            val overlay = LiveCaptureDotOverlay(density)
            mv.overlayManager.add(overlay)
            dotOverlays.add(overlay)
        }
        dotOverlays.first().update(liveLatitude, liveLongitude, liveAccuracyMeters)
        mv.invalidate()
    }

    // Smart auto-follow: while the technician has not grabbed the map, every
    // fresher fix smoothly recentres (first snap and every recenter land at
    // 18.5; later fixes keep the current zoom). While panned: never move.
    LaunchedEffect(
        mapViewRef,
        controller,
        styleReady,
        liveLatitude,
        liveLongitude,
        userPanned,
    ) {
        val ctrl = controller ?: return@LaunchedEffect
        if (!styleReady || disposed) return@LaunchedEffect
        val wasPannedBefore = wasPanned
        wasPanned = userPanned
        if (userPanned) return@LaunchedEffect
        val lat = liveLatitude ?: return@LaunchedEffect
        val lng = liveLongitude ?: return@LaunchedEffect
        val zoom = if (!followZoomApplied || wasPannedBefore) {
            LIVE_CAPTURE_ZOOM
        } else {
            mapViewRef.zoomLevelDouble
        }
        followZoomApplied = true
        ctrl.animateTo(GeoPoint(lat, lng), zoom, LIVE_CAPTURE_CAMERA_MS)
    }

    // Poll the map centre so the confirm coordinate follows the user's pan.
    LaunchedEffect(mapViewRef, controller, styleReady) {
        val mv = mapViewRef
        if (!styleReady) return@LaunchedEffect
        var lastLat = initialLatitude
        var lastLng = initialLongitude
        while (true) {
            delay(250L)
            if (disposed) return@LaunchedEffect
            // v3.3.7 H-3 guard: never sample pre-layout geometry (0,0 pixels
            // would resolve to the top-left corner) or a null projection.
            if (!mv.isLayoutOccurred || mv.width <= 0 || mv.height <= 0) continue
            val projection = mv.projection ?: continue
            val center = projection.fromPixels(mv.width / 2, mv.height / 2)
            if (Math.abs(center.latitude - lastLat) > 0.00005 ||
                Math.abs(center.longitude - lastLng) > 0.00005
            ) {
                lastLat = center.latitude
                lastLng = center.longitude
                onCenterChangedState(MapCoordinate(center.latitude, center.longitude))
            }
        }
    }

    AndroidView(factory = { mapViewRef }, modifier = modifier)
}
