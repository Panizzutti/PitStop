package io.github.panizzutti.pitstop.ui

import android.os.SystemClock
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.insights.*
import io.github.panizzutti.pitstop.journal.*
import kotlin.math.*
import kotlinx.coroutines.*

@Composable
internal fun SpeedLine(
    points: List<Reading>,
    sensor: Sensor,
    tone: Color,
    modifier: Modifier,
    at: Long? = null,
    mark: Long? = null,
    gap: Long = 30_000L,
) {
    val units = LocalCar.current.units
    val values = remember(points, sensor, units) { points.map { sensor.value(it, units) } }
    val low = remember(values) { values.filterNotNull().minOrNull() ?: 0.0 }
    val high = remember(values) { values.filterNotNull().maxOrNull() ?: 1.0 }
    val start = points.first().at
    val duration = (points.last().at - start).coerceAtLeast(1)
    val color = tone.copy(.18f)
    Box(modifier) {
        Box(
            Modifier.fillMaxSize().drawWithCache {
                val inset = 4.dp.toPx()
                val path = Path()
                val wash = Path()
                val shade = Brush.verticalGradient(listOf(color, Color.Transparent))
                var begin: Offset? = null
                var end: Offset? = null
                var last: Long? = null
                fun close() {
                    val b = begin ?: return
                    val e = end ?: return
                    wash.lineTo(e.x, size.height)
                    wash.lineTo(b.x, size.height)
                    wash.close()
                    begin = null
                }
                val dots = mutableListOf<Offset>()
                for ((i, p) in points.withIndex()) {
                    val v = values[i]
                    if (v == null || last?.let { p.at - it > gap } == true) close()
                    if (v == null) continue
                    val x = inset + (size.width - 2 * inset) * (p.at - start) / duration
                    val f = if (high == low) .5f else ((v - low) / (high - low)).toFloat()
                    val y = inset + (1 - f) * (size.height - 2 * inset)
                    if (begin == null) {
                        begin = Offset(x, y)
                        path.moveTo(x, y)
                        wash.moveTo(x, y)
                    } else {
                        path.lineTo(x, y)
                        wash.lineTo(x, y)
                    }
                    end = Offset(x, y)
                    if (points.size < 100) dots.add(Offset(x, y))
                    last = p.at
                }
                close()
                onDrawBehind {
                    for (i in 0..2) drawLine(
                        Line.copy(.55f),
                        Offset(0f, size.height * i / 2),
                        Offset(size.width, size.height * i / 2),
                        1.dp.toPx(),
                    )
                    drawPath(wash, shade)
                    drawPath(
                        path,
                        tone,
                        style =
                            Stroke(2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                    dots.forEach { drawCircle(tone, 1.7.dp.toPx(), it) }
                }
            }
        )
        if (at != null)
            Canvas(Modifier.fillMaxSize()) {
                fun line(stamp: Long, c: Color) {
                    val x = 4.dp.toPx() + (size.width - 8.dp.toPx()) * (stamp - start) / duration
                    drawLine(c, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
                    drawCircle(c, 4.dp.toPx(), Offset(x, 4.dp.toPx()))
                }
                if (mark != null) line(mark, Coral)
                line(at, White)
            }
    }
}

private fun demoTrace(d: Drive): List<TracePoint> {
    // Synthetic example in demo mode only. No user coordinates.
    val route =
        listOf(
            45.0434 to 7.6247,
            45.0492 to 7.6297,
            45.0503 to 7.6302,
            45.0571 to 7.6235,
            45.0613 to 7.6306,
            45.0663 to 7.6503,
            45.0612 to 7.6555,
            45.0659 to 7.6724,
            45.0701 to 7.6785,
            45.0816 to 7.6684,
            45.0862 to 7.6762,
            45.0868 to 7.6827,
            45.0815 to 7.6915,
            45.0788 to 7.7017,
            45.0841 to 7.7042,
            45.0911 to 7.7178,
            45.0952 to 7.7154,
        )
    return (0..96).map { i ->
        val a = route[i / 6]
        val b = route[min(i / 6 + 1, route.lastIndex)]
        val f = (i % 6) / 6.0
        TracePoint(
            d.start + (d.end - d.start) * i / 96,
            a.first + (b.first - a.first) * f,
            a.second + (b.second - a.second) * f,
            i == 0,
        )
    }
}

@Composable
internal fun TripReplay(id: String) {
    val t = LocalLang.current
    val u = LocalUi.current
    val c = LocalCar.current
    val s = LocalSummary.current
    val result by reportState(s.preferredTank())
    val data = result?.getOrNull()
    if (data == null) {
        Waiting(result?.isFailure == true)
        return
    }
    val trip = data.trips.find { it.drive.id == id } ?: data.trips.find { it.linkedGps?.id == id }
    if (trip == null) {
        Hint(t(R.string.j_missing), modifier = Modifier.padding(20.dp))
        return
    }
    val d = trip.drive
    val gps = if (d.source == "GPS") d else trip.linkedGps
    val db = u.app.journal
    val version by db.version.collectAsStateWithLifecycle()
    val trace by
        produceState<List<TracePoint>?>(null, c.id, d.id, gps, version) {
            try {
                value =
                    when {
                        u.demo -> demoTrace(d)
                        gps == null -> emptyList()
                        else -> db.trace(c.id, gps.id, d.start, d.end)
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                db.failed.value = true
                value = emptyList()
            }
        }
    val samples = remember(d) { if (d.source == "GPS") gpsSpeeds(d.samples) else d.samples }
    var confirm by remember { mutableStateOf(false) }
    Screen(gap = 12) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Tag(if (d.source == "GPS") "GPS" else if (gps != null) "OBD + GPS" else "OBD", Mint)
            Hint(t.time(d.start), modifier = Modifier.weight(1f))
        }
        Player(samples, null, trace.orEmpty(), d.source == "GPS", trip.l100)
        if (trace != null && trace!!.size < 2) Hint(t(R.string.j_no_route))
        if (d.source == "GPS") Hint(t(R.string.j_gps_speed))
        Tile(padding = 14) {
            val units = c.units
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Metric(
                    t(R.string.j_used),
                    t.num(trip.liters?.div(units.liters), 2),
                    units.volume,
                    Modifier.weight(1f),
                    Mint,
                    20,
                )
                Metric(
                    t(R.string.j_average_fuel),
                    t.num(trip.l100?.let { units.efficiency(100.0, it) }, 1),
                    units.efficiency,
                    Modifier.weight(1f),
                    White,
                    20,
                )
                Metric(
                    t(R.string.j_average),
                    t.num(trip.averageKph?.div(units.km), 0),
                    units.distance + "/h",
                    Modifier.weight(1f),
                    Blue,
                    20,
                )
            }
            Hint(t.tripSource(trip.fuelSource))
            if (trip.dpfObserved) Hint(t(R.string.j_regen_events, trip.regenerations))
            if (trip.changePercent != null)
                Hint(
                    t.count(R.plurals.j_baseline, trip.comparisonCount) +
                        " · " +
                        (if (trip.changePercent > 0) "+" else "") +
                        t.num(trip.changePercent) +
                        "%"
                )
        }
        if (gps != null && !trace.isNullOrEmpty() && !u.demo && u.gps.car != c.id)
            Secondary(t(R.string.j_remove_route), Icons.Rounded.DeleteOutline, tint = Danger) {
                confirm = true
            }
    }
    if (confirm && gps != null)
        Confirm(
            t(R.string.j_remove_route),
            t(R.string.j_remove_one),
            t(R.string.j_delete),
            { confirm = false },
            true,
        ) {
            confirm = false
            u.task {
                db.eraseRoutes(c.id, gps.id)
                u.message(t(R.string.j_removed))
            }
        }
}

@Composable
internal fun Player(
    points: List<Reading>,
    mark: Long?,
    trace: List<TracePoint>,
    gps: Boolean = false,
    estimate: Double? = null,
) {
    val t = LocalLang.current
    val units = LocalCar.current.units
    val has = remember {
        (listOf(Sensor.SPEED, Sensor.ENGINE, Sensor.RATE) + Sensor.entries).distinct()
    }
    val sensors =
        remember(points) { has.filter { sensor -> points.any { sensor.read(it) != null } } }
    var selected by rememberSaveable {
        mutableStateOf(
            if (mark != null && Sensor.ENGINE in sensors) Sensor.ENGINE
            else sensors.firstOrNull() ?: Sensor.SPEED
        )
    }
    val start = points.first().at
    val end = points.last().at
    val duration = end - start
    val initial = ((mark ?: start) - start).coerceIn(0, duration)
    val timeline =
        rememberSliderState(initial.toFloat() / duration.coerceAtLeast(1), trackRange = 0f..1f)
    var previousDuration by rememberSaveable(start, mark) { mutableLongStateOf(duration) }
    var playing by remember { mutableStateOf(false) }
    var speed by rememberSaveable { mutableIntStateOf(if (mark == null) 8 else 1) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    LaunchedEffect(lifecycle) { if (lifecycle < Lifecycle.State.RESUMED) playing = false }
    LaunchedEffect(playing, speed, duration) {
        if (previousDuration != duration) {
            // A live moment grows while it is open. Keep the playhead at the same instant.
            val position =
                if (
                    mark != null &&
                        previousDuration <= mark - start &&
                        (timeline.value >= 1f || previousDuration == 0L)
                )
                    initial.toDouble()
                else previousDuration * timeline.value.toDouble()
            timeline.value = (position / duration.coerceAtLeast(1)).toFloat().coerceIn(0f, 1f)
            previousDuration = duration
        }
        if (!playing || duration <= 0) return@LaunchedEffect
        val base = SystemClock.elapsedRealtime()
        val f = timeline.value
        while (isActive) {
            delay(65)
            timeline.value =
                (f + (SystemClock.elapsedRealtime() - base).toFloat() * speed / duration)
                    .coerceAtMost(1f)
            if (timeline.value >= 1f) {
                playing = false
                break
            }
        }
    }
    val at = start + (duration * timeline.value.toDouble()).roundToLong().coerceIn(0, duration)
    val p = points.atTime(at, mark != null, gps)
    val fuel = liveFuel(p?.rate, p?.speed, estimate)
    val gap = if (mark == null) 30_000L else 4000L
    Tile(padding = 13, gap = 9, tone = Deep, modifier = Modifier.border(1.dp, Line, Radius)) {
        if (trace.size > 1) RouteDrawing(trace, at)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Disc(
                if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (duration > 0) Mint else Muted,
                48,
                t(if (playing) R.string.j_pause else R.string.j_play),
            ) {
                if (duration > 0) {
                    if (!playing && timeline.value >= 1f) timeline.value = 0f
                    playing = !playing
                }
            }
            Column(Modifier.weight(1f)) {
                val label =
                    if (mark != null) (if (at < mark) "−" else "+") + elapsed(abs(at - mark))
                    else elapsed(at - start) + " / " + elapsed(duration)
                Txt(label, 15, White, FontWeight.Bold)
                Hint(t.time(at, false))
            }
            val rates = if (mark == null) listOf(1, 4, 8, 16, 32, 64) else listOf(1, 2, 4, 8)
            val speedTitle = t(R.string.j_speed)
            Box(
                Modifier.clip(Capsule)
                    .background(Raised)
                    .semantics { contentDescription = speedTitle }
                    .clickable { speed = rates[(rates.indexOf(speed) + 1) % rates.size] }
                    .padding(horizontal = 14.dp, vertical = 11.dp)
            ) {
                Txt("$speed×", 15, Mint, FontWeight.Bold)
            }
        }
        if (sensors.isNotEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Hint(selected.name(t), modifier = Modifier.weight(1f))
                Txt(
                    selected.display(t, p, units) + " " + selected.unit(units),
                    19,
                    Mint,
                    FontWeight.Bold,
                )
            }
            SpeedLine(points, selected, Mint, Modifier.fillMaxWidth().height(62.dp), at, mark, gap)
        }
        if (duration > 0) {
            val scrub = t(R.string.j_scrub)
            Box(Modifier.semantics { contentDescription = scrub }) {
                Slider(
                    timeline,
                    {
                        playing = false
                        timeline.value = it
                    },
                )
            }
        }
        if (p == null) Hint(t(R.string.j_no_sample), Coral)
        InstrumentRow {
            Readout(
                Sensor.SPEED.name(t),
                Sensor.SPEED.display(t, p, units),
                Sensor.SPEED.unit(units),
                Blue,
                20,
                symbol = Sensor.SPEED.icon,
                tint = Blue,
            )
            if (!gps)
                Readout(
                    "RPM",
                    Sensor.ENGINE.display(t, p, units),
                    "",
                    White,
                    20,
                    symbol = Sensor.ENGINE.icon,
                )
            Readout(
                Sensor.RATE.name(t),
                (if (fuel?.estimated == true) "≈" else "") +
                    t.num(fuel?.litersPerHour?.div(units.liters), 1),
                Sensor.RATE.unit(units),
                Mint,
                20,
                symbol = Sensor.RATE.icon,
                tint = Mint,
            )
        }
        if (fuel?.estimated == true) Hint(t(R.string.j_from_model))
        if (!gps) {
            InstrumentRow {
                Readout(
                    t(R.string.j_coolant),
                    Sensor.TEMP.display(t, p, units),
                    "°C",
                    Blue,
                    19,
                    symbol = Sensor.TEMP.icon,
                    tint = Blue,
                )
                Readout(
                    Sensor.VOLT.name(t),
                    Sensor.VOLT.display(t, p, units),
                    "V",
                    White,
                    19,
                    symbol = Sensor.VOLT.icon,
                )
                Readout(
                    p.exhaustPair().input.name(t),
                    p.exhaustPair().input.display(t, p, units),
                    "°C",
                    Coral,
                    19,
                    symbol = InstrumentSymbols.Filter,
                    tint = Coral,
                )
            }
            if (p?.filter != null) {
                val f = p.filter
                val output = p.exhaustPair().output
                if (output.read(p) != null)
                    Hint(output.name(t) + " · " + output.display(t, p, units) + " °C", Coral)
                val hint =
                    listOfNotNull(
                        f.sootG?.let { t.num(it, 1) + " g" },
                        f.pressureMbar?.let { t.num(it, 0) + " mbar" },
                        f.sinceKm?.let { t.num(it / units.km, 0) + " " + units.distance },
                        t(R.string.ps_regeneration).takeIf { f.running == true },
                    )
                if (hint.isNotEmpty())
                    Hint(
                        "DPF · " + hint.joinToString(" · "),
                        if (f.running == true) Coral else Blue,
                    )
            }
        }
    }
    if (!gps) {
        Caption(t(R.string.j_sensors), Blue)
        CarMap(p, selected) { selected = it }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (sensor in sensors) SectionTab(sensor.name(t), selected == sensor) {
                selected = sensor
            }
        }
    }
}
