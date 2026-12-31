package io.github.panizzutti.pitstop.ui

import android.graphics.RectF
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.journal.TracePoint
import io.github.panizzutti.pitstop.journal.segments
import io.github.panizzutti.pitstop.stops.*
import kotlin.math.*
import kotlinx.coroutines.*
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.*
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.*
import org.maplibre.android.style.expressions.Expression as Expr
import org.maplibre.android.style.layers.*
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.*
import org.maplibre.geojson.Point

private const val PUMPS = "ps-pumps"
private const val GROUPS = "ps-groups"
private const val DOTS = "ps-dots"
private const val SELECT = "ps-selected"
private const val HERE = "ps-here"
private const val EMPTY = "{\"type\":\"FeatureCollection\",\"features\":[]}"

internal data class MapTarget(val pin: Pin, val zoom: Double, val request: Int)

private fun Pin.latLng() = LatLng(lat, lon)

private fun Pin?.json() =
    if (this == null) EMPTY else "{\"type\":\"Point\",\"coordinates\":[$lon,$lat]}"

// Use the vector renderer's actual cluster geometry but draw labels on the device.
// Prices must work even when no street names or map glyphs can be downloaded.
private data class Mark(
    val x: Float,
    val y: Float,
    val sid: String?,
    val count: String,
    val pin: Pin,
)

private data class Badge(val mark: Mark, val rect: RectF, val label: String)

private data class LayoutPoints(val width: Int, val height: Int, val points: List<Mark>)

private fun MapLibreMap.visiblePoints(width: Int, height: Int): LayoutPoints? {
    if (width <= 0 || height <= 0) return null
    val frame = RectF(0f, 0f, width.toFloat(), height.toFloat())
    val points =
        queryRenderedFeatures(frame, DOTS, GROUPS)
            .mapNotNull { hit ->
                val geometry = hit.geometry() as? Point ?: return@mapNotNull null
                val pin = Pin(geometry.latitude(), geometry.longitude())
                val p = projection.toScreenLocation(pin.latLng())
                val group = hit.hasProperty("point_count")
                val sid =
                    if (group) null else hit.getStringProperty("sid") ?: return@mapNotNull null
                val count =
                    if (group)
                        hit.getStringProperty("point_count_abbreviated")
                            ?: hit.getNumberProperty("point_count").toString()
                    else ""
                Mark(p.x, p.y, sid, count, pin)
            }
            .distinctBy { it.sid ?: it.pin }
    return LayoutPoints(width, height, points)
}

// MapLibre may still be rendering the previous filter. Join only by station ID and
// always read the price from the exact same result as the card and the list.
private fun LayoutPoints.labels(
    offers: Map<String, Offer>,
    density: Float,
    italian: Boolean,
    selected: Pin?,
): List<Badge> {
    if (offers.isEmpty()) return emptyList()
    val frame = RectF(0f, 0f, width.toFloat(), height.toFloat())
    val marks =
        points
            .filter { it.sid == null || it.sid in offers }
            .sortedBy {
                when {
                    it.sid == null -> -2
                    it.pin == selected -> -1
                    else -> offers[it.sid]?.displayMills ?: Int.MAX_VALUE
                }
            }
    val occupied =
        mutableListOf(
            RectF(
                width - 57 * density,
                height / 2f - 51 * density,
                width.toFloat(),
                height / 2f + 51 * density,
            ),
            RectF(0f, height - 27 * density, width.toFloat(), height.toFloat()),
        )
    fun rect(x: Float, y: Float, w: Float, h: Float) =
        RectF(x - w * density / 2, y - h * density / 2, x + w * density / 2, y + h * density / 2)
    for (m in marks) if (m.sid != null) occupied += rect(m.x, m.y, 12f, 12f)
    return buildList {
        for (m in marks) {
            val label = m.sid?.let { offers[it]?.mapPrice(italian) } ?: m.count
            if (label.isBlank()) continue
            val rect =
                if (m.sid == null) rect(m.x, m.y, 38f, 38f)
                else {
                    val x = m.x.coerceIn(34 * density, max(34 * density, width - 34 * density))
                    listOf(-23f, 23f)
                        .map { dy -> rect(x, m.y + dy * density, 64f, 29f) }
                        .firstOrNull { r ->
                            frame.contains(r) && occupied.none { RectF.intersects(r, it) }
                        } ?: continue
                }
            occupied += RectF(rect).apply { inset(-2 * density, -2 * density) }
            add(Badge(m, rect, label))
        }
    }
}

private fun Style.attachPumps() {
    addSource(
        GeoJsonSource(
            PUMPS,
            GeoJsonOptions().withCluster(true).withClusterRadius(42).withClusterMaxZoom(14),
        )
    )
    addSource(GeoJsonSource(SELECT))
    addSource(GeoJsonSource(HERE))
    val group = Expr.has("point_count")
    addLayer(
        CircleLayer(GROUPS, PUMPS)
            .withFilter(group)
            .withProperties(
                circleColor(Mint.toArgb()),
                circleRadius(19f),
                circleStrokeWidth(2.4f),
                circleStrokeColor(Ink.toArgb()),
            )
    )
    addLayer(
        CircleLayer(DOTS, PUMPS)
            .withFilter(Expr.not(group))
            .withProperties(
                circleColor(Mint.toArgb()),
                circleRadius(5.2f),
                circleStrokeWidth(1.7f),
                circleStrokeColor(Ink.toArgb()),
            )
    )
    addLayer(
        CircleLayer("ps-picked", SELECT)
            .withProperties(
                circleColor(Coral.toArgb()),
                circleRadius(7.5f),
                circleStrokeWidth(2f),
                circleStrokeColor(White.toArgb()),
            )
    )
    addLayer(
        CircleLayer("ps-accuracy", HERE)
            .withProperties(circleColor(Blue.toArgb()), circleRadius(16f), circleOpacity(.24f))
    )
    addLayer(
        CircleLayer("ps-you", HERE)
            .withProperties(
                circleColor(Blue.toArgb()),
                circleRadius(6.5f),
                circleStrokeColor(White.toArgb()),
                circleStrokeWidth(2.5f),
            )
    )
}

@Composable
internal fun StationTiles(
    json: String,
    offers: Map<String, Offer>,
    target: MapTarget,
    selected: Pin?,
    here: Pin?,
    onStation: (String) -> Unit,
    onMove: (Viewport) -> Unit,
    onFailure: () -> Unit,
    track: List<TracePoint> = emptyList(),
    onPin: ((Pin) -> Unit)? = null,
    currency: String = "€",
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val owner = LocalLifecycleOwner.current
    val t = LocalLang.current
    val select by rememberUpdatedState(onStation)
    val mapPin by rememberUpdatedState(onPin)
    val visible by rememberUpdatedState(onMove)
    val fail by rememberUpdatedState(onFailure)
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var points by remember { mutableStateOf<LayoutPoints?>(null) }
    val badges by
        rememberUpdatedState(
            remember(points, offers, density, t.decimalComma, selected) {
                points?.labels(offers, density, t.decimalComma, selected).orEmpty()
            }
        )
    val view =
        remember(context, density) {
            try {
                MapLibre.getInstance(context.applicationContext)
                org.maplibre.android.module.http.HttpRequestUtil.setLogEnabled(false)
                val margin = (8 * density).roundToInt()
                MapView(
                    context,
                    MapLibreMapOptions.createFromAttributes(context)
                        .textureMode(true)
                        .logoEnabled(false)
                        .attributionEnabled(true)
                        .compassEnabled(false)
                        .foregroundLoadColor(Panel.toArgb())
                        .attributionTintColor(Mint.toArgb())
                        .attributionGravity(
                            android.view.Gravity.BOTTOM or android.view.Gravity.START
                        )
                        .attributionMargins(intArrayOf(margin, 0, 0, margin))
                        .minZoomPreference(3.0)
                        .maxZoomPreference(18.5)
                        .camera(
                            CameraPosition.Builder()
                                .target(target.pin.latLng())
                                .zoom(target.zoom)
                                .build()
                        ),
                )
            } catch (_: LinkageError) {
                null
            } catch (_: Exception) {
                null
            }
        }
    if (view == null) {
        LaunchedEffect(Unit) { fail() }
        return
    }
    DisposableEffect(view, owner) {
        var disposed = false
        view.onCreate(null)
        val listener = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(listener)
        view.addOnDidFailLoadingMapListener { if (!disposed && style == null) fail() }
        view.getMapAsync { m ->
            if (!disposed) {
                map = m
                m.uiSettings.setRotateGesturesEnabled(false)
                m.uiSettings.setTiltGesturesEnabled(false)
                fun snapshot() {
                    if (disposed || view.width == 0 || view.height == 0) return
                    val p = m.cameraPosition
                    val c = p.target ?: return
                    val b = m.projection.visibleRegion.latLngBounds
                    visible(
                        Viewport(
                            Pin(c.latitude, c.longitude),
                            p.zoom,
                            b.latitudeSouth,
                            b.longitudeWest,
                            b.latitudeNorth,
                            b.longitudeEast,
                        )
                    )
                }
                var moving = false
                var scheduled = false
                var changed = true
                var nextCheck = 0L
                fun renderLabels() {
                    if (disposed || moving || scheduled || style == null) return
                    scheduled = true
                    view.postDelayed(
                        {
                            scheduled = false
                            if (!disposed && !moving) {
                                changed = false
                                nextCheck = SystemClock.elapsedRealtime() + 550
                                points = m.visiblePoints(view.width, view.height)
                            }
                        },
                        65,
                    )
                }
                m.addOnCameraMoveStartedListener {
                    moving = true
                    points = null
                }
                m.addOnCameraIdleListener {
                    moving = false
                    snapshot()
                    renderLabels()
                }
                view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                    snapshot()
                    renderLabels()
                }
                view.addOnSourceChangedListener {
                    if (it == PUMPS) {
                        changed = true
                        renderLabels()
                    }
                }
                view.addOnDidBecomeIdleListener { renderLabels() }
                view.addOnDidFinishRenderingFrameListener { _, _, _ ->
                    if (changed || SystemClock.elapsedRealtime() >= nextCheck) renderLabels()
                }
                m.addOnMapClickListener { coord ->
                    if (disposed || style == null) return@addOnMapClickListener false
                    mapPin?.let {
                        it(Pin(coord.latitude, coord.longitude))
                        return@addOnMapClickListener true
                    }
                    val p = m.projection.toScreenLocation(coord)
                    badges
                        .firstOrNull { it.mark.sid != null && it.rect.contains(p.x, p.y) }
                        ?.mark
                        ?.sid
                        ?.let {
                            select(it)
                            return@addOnMapClickListener true
                        }
                    val slop = density * 8f
                    val features =
                        m.queryRenderedFeatures(
                            RectF(p.x - slop, p.y - slop, p.x + slop, p.y + slop),
                            DOTS,
                            GROUPS,
                        )
                    val hit = features.firstOrNull() ?: return@addOnMapClickListener false
                    val pin = hit.geometry() as? Point ?: return@addOnMapClickListener false
                    if (hit.hasProperty("point_count")) {
                        val factor = runCatching {
                            style
                                ?.getSourceAs<GeoJsonSource>(PUMPS)
                                ?.getClusterExpansionZoom(hit)
                                ?.toDouble()
                        }
                            .getOrNull()
                        val zoom =
                            max(m.cameraPosition.zoom + 1.4, factor ?: 0.0).coerceAtMost(18.0)
                        m.animateCamera(
                            CameraUpdateFactory.newLatLngZoom(
                                LatLng(pin.latitude(), pin.longitude()),
                                zoom,
                            ),
                            380,
                        )
                    } else if (hit.hasProperty("sid")) select(hit.getStringProperty("sid"))
                    true
                }
                m.setStyle(Style.Builder().fromUri("asset://map.json")) { loaded ->
                    if (!disposed) {
                        runCatching { loaded.attachPumps() }
                            .onSuccess {
                                style = loaded
                                snapshot()
                            }
                            .onFailure { fail() }
                    }
                }
            }
        }
        onDispose {
            disposed = true
            owner.lifecycle.removeObserver(listener)
            if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onPause()
            if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) view.onStop()
            view.onDestroy()
        }
    }
    LaunchedEffect(style, track) {
        val s = style ?: return@LaunchedEffect
        if (track.isNotEmpty()) {
            val shape =
                withContext(Dispatchers.Default) {
                    val lines =
                        track.segments().joinToString(",") { segment ->
                            segment.joinToString(",", "[", "]") { p ->
                                "[" + p.lon + "," + p.lat + "]"
                            }
                        }
                    """{"type":"MultiLineString","coordinates":[$lines]}"""
                }
            if (s.getSource("ps-route") == null) {
                s.addSource(GeoJsonSource("ps-route"))
                s.addLayerBelow(
                    LineLayer("ps-track", "ps-route")
                        .withProperties(
                            lineColor(Mint.toArgb()),
                            lineWidth(4.5f),
                            lineJoin(Property.LINE_JOIN_ROUND),
                            lineCap(Property.LINE_CAP_ROUND),
                        ),
                    "ps-picked",
                )
            }
            s.getSourceAs<GeoJsonSource>("ps-route")?.setGeoJson(shape)
        }
    }
    LaunchedEffect(style, json) {
        points = null
        style?.getSourceAs<GeoJsonSource>(PUMPS)?.setGeoJson(json)
    }
    LaunchedEffect(style, selected) {
        style?.getSourceAs<GeoJsonSource>(SELECT)?.setGeoJson(selected.json())
    }
    LaunchedEffect(style, here) { style?.getSourceAs<GeoJsonSource>(HERE)?.setGeoJson(here.json()) }
    LaunchedEffect(map, target) {
        map?.animateCamera(CameraUpdateFactory.newLatLngZoom(target.pin.latLng(), target.zoom), 450)
    }
    LaunchedEffect(view) {
        delay(42_000)
        if (style == null) fail()
    }
    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
        // Semantics allow TalkBack selection. Pointer gestures pass through to the map.
        for (b in badges) {
            val m = b.mark
            val isGroup = m.sid == null
            val tone = if (isGroup) Ink else Mint
            val bg = if (isGroup) Mint else Ink
            val label =
                if (isGroup) b.label + " " + t(R.string.ps_stations) else b.label + " " + currency
            Box(
                Modifier.offset { IntOffset(b.rect.left.roundToInt(), b.rect.top.roundToInt()) }
                    .size(if (isGroup) 38.dp else 64.dp, if (isGroup) 38.dp else 29.dp)
                    .background(bg, Capsule)
                    .border(if (isGroup) 0.dp else 1.6.dp, if (isGroup) Mint else tone, Capsule)
                    .clearAndSetSemantics {
                        contentDescription = label
                        onClick {
                            if (m.sid != null) select(m.sid)
                            else
                                map?.let {
                                    it.animateCamera(
                                        CameraUpdateFactory.newLatLngZoom(
                                            m.pin.latLng(),
                                            min(18.0, it.cameraPosition.zoom + 1.6),
                                        ),
                                        350,
                                    )
                                }
                            true
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    b.label,
                    color = tone,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                )
            }
        }
        if (style == null) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Mint)
        Column(
            Modifier.align(Alignment.CenterEnd).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (plus in listOf(true, false)) {
                Box(
                    Modifier.size(42.dp)
                        .background(Ink.copy(.90f), androidx.compose.foundation.shape.CircleShape)
                ) {
                    Disc(
                        if (plus) Icons.Rounded.Add else Icons.Rounded.Remove,
                        White,
                        42,
                        if (plus) t(R.string.ps_zoom_in) else t(R.string.ps_zoom_out),
                    ) {
                        map?.animateCamera(
                            if (plus) CameraUpdateFactory.zoomIn()
                            else CameraUpdateFactory.zoomOut(),
                            210,
                        )
                    }
                }
            }
        }
    }
}
