package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.insights.*
import io.github.panizzutti.pitstop.journal.*
import io.github.panizzutti.pitstop.stops.Pin
import kotlin.math.*
import kotlinx.coroutines.*

/** Mercator in world units. The same padding and bounds work on the street layer and offline. */
private class Projector(private val trace: List<TracePoint>) {
    private fun lat(y: Double) =
        (1.0 - asinh(tan(Math.toRadians(y.coerceIn(-85.0, 85.0)))) / PI) / 2

    private fun lon(x: Double) = (180 + x) / 360

    private val west = trace.minOf { lon(it.lon) }
    private val east = trace.maxOf { lon(it.lon) }
    private val north = trace.minOf { lat(it.lat) }
    private val south = trace.maxOf { lat(it.lat) }
    private val cx = (east + west) * .5
    private val cy = (south + north) * .5
    val center = Pin(Math.toDegrees(atan(sinh(PI * (1 - 2 * cy)))), cx * 360 - 180)

    fun scale(w: Float, h: Float) =
        min(w / max(east - west, .00001), h / max(south - north, .00001)) * .78

    fun project(p: TracePoint, size: Size): Offset {
        val f = scale(size.width, size.height)
        return Offset(
            (size.width * .5 + (lon(p.lon) - cx) * f).toFloat(),
            (size.height * .5 + (lat(p.lat) - cy) * f).toFloat(),
        )
    }

    val lines = trace.segments()
}

@Composable
internal fun RouteDrawing(trace: List<TracePoint>, at: Long) {
    val t = LocalLang.current
    val cursor = trace.position(at)
    var online by remember(trace) { mutableStateOf(false) }
    var failed by remember(trace) { mutableStateOf(false) }
    val geo = remember(trace) { Projector(trace) }
    BoxWithConstraints(Modifier.fillMaxWidth().height(212.dp).clip(SmallRadius).background(Panel)) {
        if (online) {
            val target =
                remember(trace, maxWidth, maxHeight) {
                    MapTarget(
                        geo.center,
                        log2(geo.scale(maxWidth.value, maxHeight.value) / 512).coerceIn(3.0, 18.0),
                        0,
                    )
                }
            StationTiles(
                """{"type":"FeatureCollection","features":[]}""",
                emptyMap(),
                target,
                null,
                cursor?.let { Pin(it.lat, it.lon) },
                {},
                {},
                {
                    online = false
                    failed = true
                },
                track = trace,
            )
        } else {
            Box(
                Modifier.fillMaxSize().drawWithCache {
                    val path = Path()
                    for (segment in geo.lines) segment.forEachIndexed { i, p ->
                        val xy = geo.project(p, size)
                        if (i == 0) path.moveTo(xy.x, xy.y) else path.lineTo(xy.x, xy.y)
                    }
                    val start = geo.project(trace.first(), size)
                    val end = geo.project(trace.last(), size)
                    val grid = 26.dp.toPx()
                    onDrawBehind {
                        for (i in 0..(size.width / grid).toInt()) drawLine(
                            Line.copy(.44f),
                            Offset(grid * i, 0f),
                            Offset(grid * i, size.height),
                        )
                        for (i in 0..(size.height / grid).toInt()) drawLine(
                            Line.copy(.44f),
                            Offset(0f, grid * i),
                            Offset(size.width, grid * i),
                        )
                        drawPath(
                            path,
                            Ink,
                            style =
                                Stroke(9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                        drawPath(
                            path,
                            Mint,
                            style =
                                Stroke(
                                    3.75.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round,
                                ),
                        )
                        drawCircle(Ink, 7.dp.toPx(), start)
                        drawCircle(Mint, 4.dp.toPx(), start)
                        drawCircle(Ink, 7.dp.toPx(), end)
                        drawCircle(Coral, 4.dp.toPx(), end)
                    }
                }
            )
            Canvas(Modifier.fillMaxSize()) {
                if (cursor != null) {
                    val p = geo.project(cursor, size)
                    drawCircle(Blue.copy(.24f), 18.dp.toPx(), p)
                    drawCircle(White, 9.dp.toPx(), p)
                    drawCircle(Color(0xFF3586EF), 6.dp.toPx(), p)
                }
            }
        }
        Tag(
            if (online) t(R.string.j_outline) else t(R.string.j_map),
            Blue,
            if (online) Icons.Rounded.Route else Icons.Rounded.Map,
        ) {
            online = !online
            failed = false
        }
    }
    if (failed) Hint(t(R.string.j_map_unavailable), Coral)
    else Hint(if (online) "© OpenStreetMap · OpenFreeMap" else t(R.string.j_map_note))
}
