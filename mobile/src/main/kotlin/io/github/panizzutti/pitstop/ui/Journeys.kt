package io.github.panizzutti.pitstop.ui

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
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.insights.*
import io.github.panizzutti.pitstop.journal.*
import java.util.Locale
import kotlin.math.*
import kotlinx.coroutines.*

internal fun elapsed(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    else String.format(Locale.ROOT, "%02d:%02d", s / 60, s % 60)
}

@Composable
internal fun JourneyShortcut() {
    val t = LocalLang.current
    val u = LocalUi.current
    val last = LocalSummary.current.records.firstOrNull { it.source != "ODO" }
    Tile(padding = 13, gap = 0) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.weight(1f)
                    .clip(SmallRadius)
                    .clickable { u.go(Page.JOURNEYS) }
                    .padding(vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                Disc(Icons.Rounded.Route, Blue)
                Column(Modifier.weight(1f)) {
                    Txt(t(R.string.j_title), 16, White, FontWeight.Bold)
                    Hint(
                        if (last == null) t(R.string.j_tagline)
                        else t.time(last.start) + " · " + elapsed(last.end - last.start)
                    )
                }
            }
            Disc(Icons.Rounded.Bookmarks, Mint, 46, t(R.string.j_moments)) {
                u.go(Page.JOURNEYS, "moments")
            }
        }
    }
}

@Composable
internal fun RouteOptions() {
    val t = LocalLang.current
    val u = LocalUi.current
    val c = LocalCar.current
    if (u.demo) return
    val key = traceKey(c.id)
    var enabled by remember(key) { mutableStateOf(u.app.settings.getBoolean(key, false)) }
    val busy = u.gps.car == c.id || u.gps.awaitingForeground
    var confirm by remember { mutableStateOf(false) }
    Setting(t(R.string.j_gps_route), t(R.string.j_gps_explain), enabled, !busy) { value ->
        enabled = value
        u.app.settings.edit { putBoolean(key, value) }
    }
    if (busy) Hint(t(R.string.j_gps_busy), Blue)
    else TextButton({ confirm = true }) { Text(t(R.string.j_remove_routes), color = Muted) }
    if (confirm)
        Confirm(
            t(R.string.j_remove_routes),
            t(R.string.j_remove_message),
            t(R.string.j_delete),
            { confirm = false },
            true,
        ) {
            confirm = false
            u.task {
                u.app.journal.eraseRoutes(c.id)
                u.message(t(R.string.j_removed))
            }
        }
}

@Composable
internal fun reportState(tank: Int): State<Result<Insights>?> {
    val c = LocalCar.current
    val s = LocalSummary.current
    return produceState<Result<Insights>?>(null, c, s, tank) {
        try {
            value = Result.success(withContext(Dispatchers.Default) { insights(c, s, tank) })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            value = Result.failure(e)
        }
    }
}

@Composable
internal fun Waiting(failed: Boolean = false) {
    val t = LocalLang.current
    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        if (failed) Hint(t(R.string.j_storage), Coral)
        else CircularProgressIndicator(Modifier.size(26.dp), color = Mint, strokeWidth = 2.dp)
    }
}

@Composable
internal fun Journeys() {
    val u = LocalUi.current
    val t = LocalLang.current
    val s = LocalSummary.current
    val tab = u.journeyTab
    val failed by u.app.journal.failed.collectAsStateWithLifecycle()
    var tank by rememberSaveable { mutableIntStateOf(s.preferredTank()) }
    Column(
        Modifier.fillMaxSize().padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val labels =
            listOf(R.string.j_trips, R.string.j_moments, R.string.j_trends, R.string.j_lab).map {
                t(it)
            }
        AdaptiveSegments(labels, tab) { u.journeyTab = it }
        if (failed && !u.demo) Hint(t(R.string.j_storage), Danger)
        if (tab == 1) {
            MomentsGallery()
            return@Column
        }
        if (tab == 3) Tanks(tank) { tank = it }
        val result by reportState(tank)
        val data = result?.getOrNull()
        if (data == null) {
            Waiting(result?.isFailure == true)
            return@Column
        }
        key(tab) {
            when (tab) {
                0 -> TripShelf(data.trips)
                2 -> TrendShelf(data)
                3 -> LabShelf(data.hvo)
            }
        }
    }
}

@Composable
internal fun AdaptiveSegments(labels: List<String>, tab: Int, change: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns =
            if (maxWidth < 276.dp || LocalDensity.current.fontScale > 1.17f) min(2, labels.size)
            else labels.size
        Column(
            Modifier.fillMaxWidth().clip(Radius).background(Panel).padding(4.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            labels.indices.toList().chunked(columns).forEach { group ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    group.forEach { i ->
                        val label = labels[i]
                        val selected = i == tab
                        val weight =
                            if (columns == labels.size) (label.length.coerceIn(5, 10) + 3).toFloat()
                            else 1f
                        Box(
                            Modifier.weight(weight)
                                .clip(Capsule)
                                .background(if (selected) Mint else Raised)
                                .semantics { this.selected = selected }
                                .clickable(role = Role.Tab) { change(i) }
                                .padding(vertical = 13.dp, horizontal = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            InstrumentText(
                                label,
                                13,
                                if (selected) Ink else White,
                                Modifier.fillMaxWidth(),
                                FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SectionTab(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    choose: () -> Unit,
) {
    Box(
        modifier
            .clip(Capsule)
            .background(if (selected) Mint else Raised)
            .semantics { this.selected = selected }
            .clickable(role = Role.Tab, onClick = choose)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Txt(label, 13, if (selected) Ink else White, FontWeight.Bold)
    }
}

internal fun Lang.tripSource(s: FuelSource) =
    this(
        when (s) {
            FuelSource.COUNTER -> R.string.j_from_counter
            FuelSource.FLOW -> R.string.j_from_flow
            FuelSource.HYBRID -> R.string.j_from_hybrid
            FuelSource.MODEL -> R.string.j_from_model
            else -> R.string.j_no_fuel
        }
    )

@Composable
private fun TripShelf(rows: List<TripReport>) {
    val u = LocalUi.current
    val t = LocalLang.current
    val units = LocalCar.current.units
    val state = rememberLazyListState(u.journeyScroll)
    DisposableEffect(state) { onDispose { u.journeyScroll = state.firstVisibleItemIndex } }
    LazyColumn(
        state = state,
        contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (rows.isEmpty()) {
            item {
                Tile {
                    Disc(Icons.Rounded.Route, Mint, 50)
                    Head(t(R.string.j_trips))
                    Hint(t(R.string.j_no_trips))
                    Secondary(t(R.string.ps_since_last_fill), Icons.Rounded.MyLocation) {
                        u.go(Page.TRIP)
                    }
                    Secondary(t(R.string.ps_connect_obd_ii), Icons.Rounded.Bluetooth) {
                        u.go(Page.CONNECT)
                    }
                }
            }
        } else {
            item(key = "latest") { TripHero(rows.first()) }
            if (rows.size > 1) item { Caption(t(R.string.j_past), Blue) }
            items(rows.drop(1), key = { it.drive.id }) { trip ->
                val d = trip.drive
                Tile(padding = 14, gap = 8, click = { u.go(Page.REPLAY, d.id) }) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Disc(
                            if (d.source == "GPS") Icons.Rounded.NearMe
                            else Icons.Rounded.DirectionsCar,
                            Blue,
                            40,
                        )
                        Column(Modifier.weight(1f)) {
                            Txt(t.time(d.start), 15, White, FontWeight.Bold)
                            val used =
                                trip.liters?.let {
                                    (if (trip.estimated()) "≈ " else "") +
                                        t.num(it / units.liters, 2) +
                                        " " +
                                        units.volume
                                }
                            Hint(
                                listOfNotNull(
                                        elapsed(d.end - d.start),
                                        trip.km?.let {
                                            t.num(it / units.km) + " " + units.distance
                                        },
                                        used,
                                    )
                                    .joinToString(" · ")
                            )
                        }
                        Icon(Icons.Rounded.PlayCircle, t(R.string.j_replay), tint = Mint)
                    }
                }
            }
        }
        if (!u.demo)
            item {
                Tile(padding = 14, gap = 4) {
                    Caption(t(R.string.j_route_options), Blue)
                    RouteOptions()
                }
            }
    }
}

private fun TripReport.estimated() =
    fuelSource == FuelSource.MODEL || fuelSource == FuelSource.HYBRID

@Composable
private fun TripHero(r: TripReport) {
    val t = LocalLang.current
    val u = LocalUi.current
    val c = LocalCar.current
    val units = c.units
    val d = r.drive
    val gps = d.source == "GPS"
    val active =
        !u.demo &&
            ((u.link.active && u.link.drive?.id == d.id) ||
                gps && u.gps.car == c.id && u.gps.lastFix - d.end in 0L..30_000L)
    val color = if (gps) Blue else Mint
    val points = remember(d) { if (gps) gpsSpeeds(d.samples) else d.samples }
    Tile(tone = Deep, padding = 16, gap = 13, modifier = Modifier.border(1.dp, Line, Radius)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Caption(t(if (active) R.string.j_ongoing else R.string.j_latest), color)
                Hint(t.time(d.start))
            }
            Tag(if (gps) "GPS" else if (r.linkedGps != null) "OBD + GPS" else "OBD", color)
        }
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1.25f)) {
                Txt(t.num(r.km?.div(units.km), 1), 36, White, FontWeight.ExtraBold)
                Hint(
                    units.distance +
                        (if (r.gpsDistance) " · GPS" else "") +
                        if (r.partial) " · " + t(R.string.j_partial_distance) else ""
                )
            }
            Column(Modifier.weight(1f)) {
                Txt(elapsed(d.end - d.start), 23, color, FontWeight.Bold)
                Hint(t(R.string.j_time))
            }
        }
        if (points.any { it.speed != null }) {
            SpeedLine(points, Sensor.SPEED, color, Modifier.fillMaxWidth().height(62.dp))
            Hint(t(R.string.ps_speed) + " · " + units.distance + "/h")
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Metric(
                t(R.string.j_used_short),
                (if (r.estimated()) "≈" else "") + t.num(r.liters?.div(units.liters), 2),
                units.volume,
                Modifier.weight(1f),
                Mint,
                20,
            )
            Metric(
                t(R.string.j_average_fuel),
                t.num(r.l100?.let { units.efficiency(100.0, it) }, 1),
                units.efficiency,
                Modifier.weight(1f),
                White,
                20,
            )
            Metric(
                t(R.string.j_average),
                t.num(r.averageKph?.div(units.km), 0),
                units.distance + "/h",
                Modifier.weight(1f),
                Blue,
                20,
            )
        }
        Hint(t.tripSource(r.fuelSource), if (r.estimated()) Coral else Muted)
        if (r.dpfObserved) Hint(t(R.string.j_regen_events, r.regenerations))
        HorizontalDivider(color = Line)
        if (r.changePercent != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val n = r.changePercent
                Txt(
                    (if (n > 0) "+" else "") + t.num(n) + "%",
                    22,
                    if (n > 0) Coral else Mint,
                    FontWeight.Bold,
                )
                Hint(
                    t.count(R.plurals.j_baseline, r.comparisonCount),
                    modifier = Modifier.weight(1f),
                )
            }
        } else Hint(t(R.string.j_similar))
        Primary(t(R.string.j_replay), Icons.Rounded.PlayArrow) { u.go(Page.REPLAY, d.id) }
    }
}
