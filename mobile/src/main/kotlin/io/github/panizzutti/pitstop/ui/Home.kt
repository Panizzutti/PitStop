package io.github.panizzutti.pitstop.ui

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.*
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
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.stops.*
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.math.*
import kotlinx.coroutines.*

@Composable
fun VehicleHeader(sub: String) {
    val c = LocalCar.current
    val t = LocalLang.current
    val u = LocalUi.current
    Row(
        Modifier.fillMaxWidth().padding(top = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).clickable { u.go(Page.GARAGE) }) {
            Caption(sub, Mint)
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(
                    c.name,
                    26,
                    White,
                    FontWeight.ExtraBold,
                    Modifier.weight(1f, fill = false),
                    lines = 1,
                )
                Icon(Icons.Rounded.ExpandMore, t(R.string.ps_switch_car), tint = Muted)
            }
        }
        Disc(Icons.Rounded.Map, Mint, 46, t(R.string.ps_station_map)) { u.go(Page.MAP) }
        Spacer(Modifier.width(8.dp))
        Disc(Icons.Rounded.Garage, Muted, 46, t(R.string.ps_garage)) { u.go(Page.GARAGE) }
    }
}

@Composable
fun Home() {
    val t = LocalLang.current
    val u = LocalUi.current
    val c = LocalCar.current
    val s = LocalSummary.current
    val current = s.months(1).first()
    val tank = s.preferredTank()
    val trip = rememberProgress(tank)
    val entries = remember(s, t) { timeline(s, t) }
    Screen {
        VehicleHeader(t(R.string.ps_dashboard))
        UpdateNotice()
        SetupSuggestions()
        Dashboard(trip)
        StopSetup()
        SetupShortcut()
        if (!u.demo && (u.inbox.pending.isNotEmpty() || u.inbox.active != null)) {
            val pending = u.inbox.pending
            fun manage() {
                if (u.inbox.active != null || pending.size != 1) u.go(Page.WATCH)
                else u.presentStop(pending.first())
            }
            Tile(padding = 12, gap = 0, click = { manage() }) {
                ActionRow(
                    if (u.inbox.active != null) t(R.string.ps_fuel_stop_detected)
                    else t(R.string.ps_check_scanned_photos),
                    if (pending.isNotEmpty()) t(R.string.ps_stops_to_review) + pending.size
                    else t(R.string.ps_manage_automatic_entries),
                    Icons.Rounded.PhotoCamera,
                    Coral,
                ) {
                    manage()
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Primary(
                t(R.string.ps_fill_up),
                Icons.Rounded.LocalGasStation,
                Modifier.weight(1.15f),
            ) {
                u.go(Page.FILL)
            }
            Secondary(
                t(R.string.ps_cost),
                Icons.Rounded.AddCard,
                Modifier.weight(.85f).heightIn(min = 54.dp),
            ) {
                u.go(Page.COST)
            }
        }
        RecentPhotoButton()
        JourneyShortcut()
        PlateShortcut()
        Tile(padding = 12, gap = 2) {
            ActionRow(
                t(R.string.ps_update_mileage),
                when {
                    !u.demo && u.gps.car == c.id ->
                        "GPS · " + t.num(u.gps.km / c.units.km, 1) + " " + c.units.distance
                    trip.full == null -> t(R.string.ps_odometer_photo_or_gps)
                    else -> trip.explain(t)
                },
                Icons.Rounded.Route,
                Blue,
            ) {
                u.go(Page.TRIP)
            }
            HorizontalDivider(color = Line)
            ActionRow(
                t(R.string.ps_hvo_diesel),
                trip.neededL
                    ?.takeIf { it > 0 }
                    ?.let {
                        t(R.string.ps_refill_1) +
                            " · " +
                            t.num(it / c.units.liters, 2) +
                            " " +
                            c.units.volume
                    } ?: t(R.string.ps_blend_calculator),
                Icons.Rounded.WaterDrop,
                Coral,
            ) {
                u.go(Page.BLEND, tank.toString())
            }
        }
        Tile(padding = 15, click = { u.go(Page.STATS) }) {
            Row {
                Metric(
                    t(R.string.ps_average),
                    t.num(s.average(c.units), 2, true),
                    c.units.efficiency,
                    Modifier.weight(1f),
                    Mint,
                    20,
                )
                Metric(
                    t(R.string.ps_this_month),
                    t.num((current.fuel + current.other) / 100.0, 2, true),
                    c.currency,
                    Modifier.weight(1f),
                    White,
                    20,
                )
            }
        }
        if (s.due.isNotEmpty()) {
            val due = s.due.first()
            val past =
                (due.dueOn.isNotEmpty() && due.dueOn <= LocalDate.now().toString()) ||
                    (due.dueKm != null && (s.km ?: 0.0) >= due.dueKm)
            Tile(padding = 12, gap = 0) {
                ActionRow(
                    due.title,
                    listOfNotNull(
                            due.dueOn.takeIf { it.isNotBlank() }?.let { t.date(it) },
                            due.dueKm?.let { t.num(it / c.units.km, 0) + " " + c.units.distance },
                        )
                        .joinToString(" · "),
                    Icons.Rounded.EventRepeat,
                    if (past) Coral else Blue,
                ) {
                    u.go(Page.COST, due.id)
                }
            }
        }
        if (entries.isEmpty()) {
            Tile {
                Txt(
                    t(R.string.ps_ready_for_your_first_fill_up),
                    17,
                    White,
                    FontWeight.Bold,
                )
                Hint(t(R.string.ps_add_two_full_tanks_to_start_measuring))
                Secondary(t(R.string.ps_import_log), Icons.Rounded.FileUpload) {
                    u.go(Page.TRANSFER)
                }
            }
            if (!u.demo)
                ActionRow(
                    t(R.string.ps_detect_fuel_stops),
                    t(R.string.ps_photo_logging_in_the_background),
                    Icons.Rounded.AutoAwesome,
                    Coral,
                ) {
                    u.go(Page.WATCH)
                }
        } else {
            TitleAction(t(R.string.ps_recent_activity), t(R.string.ps_see_all)) {
                u.switch(Page.LOG)
            }
            Tile(padding = 14, gap = 3) {
                entries.take(3).forEachIndexed { index, item ->
                    if (index > 0) HorizontalDivider(color = Line)
                    LogRow(item)
                }
            }
            ActionRow(
                t(R.string.ps_statistics),
                t(R.string.ps_consumption_and_monthly_spending),
                Icons.Rounded.Insights,
                Mint,
            ) {
                u.go(Page.STATS)
            }
        }
    }
}

@Composable
fun TitleAction(title: String, action: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Txt(title, 19, White, FontWeight.ExtraBold, Modifier.weight(1f))
        Txt(
            action,
            14,
            Mint,
            FontWeight.Bold,
            Modifier.clip(Capsule)
                .clickable(onClick = onClick)
                .padding(horizontal = 6.dp, vertical = 8.dp),
        )
    }
}

private data class Event(
    val row: Owned,
    val date: String,
    val odo: Double,
    val cost: Long?,
    val query: String,
    val payments: List<Fill> = emptyList(),
)

// Group only an explicit visit. Identical dates or odometer values alone never merge records.
internal fun List<Fill>.visits(): List<List<Fill>> = groupBy { f ->
    if (f.stop.isBlank()) listOf(f.id)
    else listOf(f.car, f.stop, f.date, f.km, f.measure, f.tank, f.stationId, f.station)
}
    .values
    .toList()

private fun timeline(s: Summary, t: Lang): List<Event> =
    (s.fills.visits().map { lines ->
            val closing = lines.last()
            Event(
                closing,
                closing.date,
                closing.km,
                lines.sumOf { it.cents ?: 0L }.takeIf { lines.any { p -> p.cents != null } },
                lines.joinToString(" ") {
                    listOf(
                            it.station,
                            it.stationId,
                            it.fuel,
                            t.fuel(it.fuel),
                            it.note,
                            it.date,
                            it.km.toString(),
                        )
                        .joinToString(" ")
                },
                lines,
            )
        } +
            s.costs.map {
                Event(
                    it,
                    it.date,
                    it.km ?: 0.0,
                    it.cents,
                    listOf(it.title, it.category, it.note, it.date).joinToString(" "),
                )
            })
        .sortedWith(compareByDescending<Event> { it.date }.thenByDescending { it.odo })

@Composable
private fun LogRow(item: Event) {
    val t = LocalLang.current
    val u = LocalUi.current
    val c = LocalCar.current
    val fill = item.row as? Fill
    val expense = item.row as? Cost
    val pair = item.payments.size > 1
    var expanded by rememberSaveable(item.row.id) { mutableStateOf(false) }
    val products = item.payments.sortedBy { fuelKind(it.fuel) == "HVO" }
    val label =
        if (pair) products.joinToString(" + ") { t.fuel(it.fuel.ifBlank { c.fuel }) }
        else
            fill?.fuel?.ifBlank { c.fuel.ifBlank { t(R.string.ps_fuel) } }?.let(t::fuel)
                ?: expense?.title.orEmpty()
    val secondary =
        if (fill != null) {
            t.num(item.payments.sumOf { it.liters } / fill.volumeFactor(c.units), 2) +
                " " +
                fill.volumeLabel(c.units) +
                " · " +
                if (fill.missed) t(R.string.ps_gap)
                else if (fill.full) t(R.string.ps_full) else t(R.string.ps_partial)
        } else expense?.category.orEmpty()
    Row(
        Modifier.fillMaxWidth()
            .clip(SmallRadius)
            .clickable {
                if (pair) expanded = !expanded
                else u.go(if (fill != null) Page.FILL else Page.COST, item.row.id)
            }
            .padding(vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Disc(
            if (fill != null) Icons.Rounded.LocalGasStation else Icons.Rounded.Build,
            if (fill != null) Mint else Coral,
            39,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Txt(label, 15, White, FontWeight.ExtraBold, lines = if (pair) 2 else 1)
            if (pair)
                Txt(
                    products.joinToString("  +  ") {
                        t.num(it.liters / it.volumeFactor(c.units), 3) +
                            " " +
                            it.volumeLabel(c.units)
                    },
                    12,
                    Mint,
                    FontWeight.Bold,
                )
            Txt(secondary, 12, Muted, lines = 1)
            if (fill?.tankAfterL != null)
                Txt(
                    t(R.string.ps_after) +
                        " · " +
                        t.num(fill.tankAfterL / c.units.liters, 2) +
                        " " +
                        c.units.volume,
                    12,
                    Mint,
                    lines = 1,
                )
            if (fill != null && fill.station.isNotBlank()) {
                Txt(fill.station, 12, Muted, lines = 1)
                if (fill.stationId.isNotBlank())
                    Txt(
                        t.stationLabel(fill.stationId),
                        11,
                        Blue,
                        FontWeight.Bold,
                        lines = 1,
                    )
            }
        }
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Txt(t.money(item.cost, c.currency), 15, White, FontWeight.Bold, lines = 1)
            Txt(t.date(item.date, false), 12, Muted)
            if (item.odo > 0)
                Txt(t.num(item.odo / c.units.km, 0) + " " + c.units.distance, 11, Muted)
            if (pair)
                Icon(
                    if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    t(R.string.photo_stop_details),
                    Modifier.size(19.dp),
                    tint = Muted,
                )
        }
    }
    if (pair && expanded) {
        Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
            for (p in products) {
                val factor = p.volumeFactor(c.units)
                Row(
                    Modifier.fillMaxWidth()
                        .clip(SmallRadius)
                        .clickable { u.go(Page.FILL, p.id) }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Txt(
                            t.fuel(p.fuel),
                            14,
                            if (fuelKind(p.fuel) == "HVO") Mint else Blue,
                            FontWeight.Bold,
                        )
                        Txt(
                            t.num(p.liters / factor, 3) +
                                " " +
                                p.volumeLabel(c.units) +
                                (p.price?.let { " × " + t.num(it * factor, 3, true) } ?: ""),
                            13,
                            Muted,
                        )
                    }
                    Txt(t.money(p.cents, c.currency), 14, White, FontWeight.Bold)
                    Icon(
                        Icons.Rounded.Edit,
                        t(R.string.ps_edit_details),
                        Modifier.size(18.dp),
                        tint = Muted,
                    )
                }
            }
        }
    }
}

@Composable
private fun UndoFillEdit() {
    val u = LocalUi.current
    if (u.demo) return
    val current by u.app.store.correction.collectAsStateWithLifecycle()
    val car = LocalCar.current
    val t = u.t
    val correction = current?.takeIf { it.car == car.id } ?: return
    val title = t(if (correction.day != null) R.string.day_undo else R.string.undo_refuel)
    var show by remember(correction) { mutableStateOf(false) }
    TextButton(onClick = { show = true }, enabled = !u.busy) {
        Icon(Icons.Rounded.History, null, Modifier.size(18.dp), tint = Mint)
        Spacer(Modifier.width(6.dp))
        Txt(title, 13, Mint, FontWeight.Bold)
    }
    if (show) {
        fun describe(lines: List<Fill>): String {
            val row = lines.first()
            val heading =
                listOf(
                        t.date(row.date),
                        t.num(row.km / car.units.km, 1) + " " + car.units.distance,
                        row.station,
                    )
                    .filter(String::isNotBlank)
                    .joinToString(" · ")
            return heading +
                "\n" +
                lines.joinToString("\n") { p ->
                    t.fuel(p.fuel) +
                        " · " +
                        t.num(p.liters / p.volumeFactor(car.units), 3) +
                        " " +
                        p.volumeLabel(car.units) +
                        " · " +
                        t.money(p.cents, car.currency)
                } +
                " · " +
                t(if (lines.any { it.full }) R.string.ps_full else R.string.ps_partial)
        }
        fun details(lines: List<Fill>): String =
            lines
                .sortedWith(fillOrder)
                .visits()
                .joinToString("\n\n") { describe(it) }
                .ifBlank { t(R.string.day_empty) }
        Confirm(
            title,
            t(R.string.undo_saved) +
                "\n" +
                details(correction.after) +
                "\n\n" +
                t(R.string.undo_previous) +
                "\n" +
                details(correction.before),
            t(if (correction.day != null) R.string.day_undo_accept else R.string.undo_restore),
            { show = false },
        ) {
            u.task {
                u.app.store.undoCorrection(correction)
                u.message(
                    t(if (correction.day != null) R.string.day_undo_done else R.string.undo_done)
                )
            }
        }
    }
}

@Composable
fun Logbook() {
    val t = LocalLang.current
    val u = LocalUi.current
    val s = LocalSummary.current
    val c = LocalCar.current
    var query by rememberSaveable { mutableStateOf("") }
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var searching by rememberSaveable { mutableStateOf(false) }
    val rows =
        remember(s, query, mode, t) {
            timeline(s, t).filter { event ->
                (mode == 0 ||
                    mode == 1 && event.row is Fill ||
                    mode == 2 && event.row is Cost ||
                    mode == 3 && event.row is Cost && event.row in s.due) &&
                    (query.isBlank() || event.query.contains(query.trim(), true))
            }
        }
    val sections = remember(rows) { rows.groupBy { it.date.take(7) } }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 28.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Caption(c.name, Mint)
                    Head(t(R.string.ps_logbook))
                }
                IconButton({
                    searching = !searching
                    if (!searching) query = ""
                }) {
                    Icon(Icons.Rounded.Search, t(R.string.ps_search))
                }
                Disc(Icons.Rounded.Insights, Mint, 46, t(R.string.ps_statistics)) {
                    u.go(Page.STATS)
                }
            }
            DayButton()
            UndoFillEdit()
            if (searching) Input(query, { query = it }, t(R.string.ps_search_logbook))
            Spacer(Modifier.height(16.dp))
            Choose(
                listOf(
                    t(R.string.ps_all),
                    t(R.string.ps_fuel_1),
                    t(R.string.ps_costs),
                    t(R.string.ps_due),
                ),
                mode,
            ) {
                mode = it
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Secondary(t(R.string.ps_add_cost), Icons.Rounded.Add, Modifier.weight(1f)) {
                    u.go(Page.COST)
                }
                Secondary(t(R.string.ps_charts), Icons.Rounded.BarChart, Modifier.weight(1f)) {
                    u.go(Page.STATS)
                }
            }
        }
        if (rows.isEmpty())
            item {
                Hint(
                    t(R.string.ps_no_matching_records),
                    modifier = Modifier.padding(top = 28.dp),
                )
            }
        sections.forEach { (key, events) ->
            item(key) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 26.dp, bottom = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Caption(
                        YearMonth.parse(key)
                            .format(DateTimeFormatter.ofPattern("MMMM yyyy", t.locale)),
                        Muted,
                        Modifier.weight(1f),
                    )
                    Txt(
                        t.money(events.sumOf { it.cost ?: 0L }, c.currency),
                        13,
                        Mint,
                        FontWeight.Bold,
                    )
                }
            }
            items(events, key = { it.row.id }) { ev ->
                LogRow(ev)
                HorizontalDivider(color = Line)
            }
        }
    }
}

@Composable
fun Statistics() {
    val t = LocalLang.current
    val c = LocalCar.current
    val s = LocalSummary.current
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val months = s.months()
    val high = months.maxOf { it.fuel + it.other }.coerceAtLeast(1)
    val symbol = t.currency(c.currency)
    val byFuel =
        remember(s, c) { s.fills.groupBy { fuelKind(it.fuel.ifBlank { c.fuel }) to it.measure } }
    val series =
        remember(byFuel) {
            buildList {
                val groups = byFuel.filterValues { entries -> entries.any { it.price != null } }
                if (groups.keys.count { it.second == "L" } > 1) add(null)
                addAll(groups.keys)
            }
        }
    var product by rememberSaveable { mutableIntStateOf(0) }
    val chosen = series.getOrNull(product)
    val pricePoints =
        remember(s, chosen) {
            (if (chosen == null) s.fills.filter { it.measure == "L" } else byFuel[chosen].orEmpty())
                .filter { it.price != null }
        }
    val priceFactor = pricePoints.firstOrNull()?.volumeFactor(c.units) ?: 1.0
    val priceUnit = pricePoints.firstOrNull()?.volumeLabel(c.units) ?: c.units.volume
    Screen {
        Caption(c.name, Mint)
        Tile {
            Caption(t(R.string.ps_total_spending))
            Txt(t.money(s.fuelSpent + s.otherSpent, c.currency), 30, White, FontWeight.ExtraBold)
            Row(Modifier.fillMaxWidth()) {
                Metric(
                    t(R.string.ps_fuel),
                    t.money(s.fuelSpent, c.currency),
                    modifier = Modifier.weight(1f),
                    size = 17,
                    tint = Mint,
                )
                Metric(
                    t(R.string.ps_other_costs),
                    t.money(s.otherSpent, c.currency),
                    modifier = Modifier.weight(1f),
                    size = 17,
                    tint = Coral,
                )
            }
            if (s.fills.any { it.cents == null })
                Hint(t(R.string.ps_excludes_missing_prices), Coral)
            Row(
                Modifier.fillMaxWidth().height(162.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                months.forEach { m ->
                    Column(
                        Modifier.weight(1f).fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom,
                    ) {
                        val total = m.other + m.fuel
                        if (total > 0) Txt(t.num(total / 100.0, 0), 10, Muted, lines = 1)
                        Column(
                            Modifier.padding(vertical = 6.dp)
                                .width(22.dp)
                                .clip(RoundedCornerShape(6.dp))
                        ) {
                            Box(
                                Modifier.fillMaxWidth()
                                    .height((102f * m.other / high).dp)
                                    .background(Coral)
                            )
                            Box(
                                Modifier.fillMaxWidth()
                                    .height((102f * m.fuel / high).coerceAtLeast(2f).dp)
                                    .background(if (m.fuel > 0) Mint else Line)
                            )
                        }
                        Txt(m.month.format(DateTimeFormatter.ofPattern("MMM", t.locale)), 11, Muted)
                    }
                }
            }
        }
        Tile {
            Choose(listOf(t(R.string.ps_consumption), t(R.string.ps_fuel_price)), filter) {
                filter = it
            }
            if (filter == 1 && series.size > 1)
                Choose(
                    series.map { key ->
                        if (key == null) t(R.string.ps_all_liquids)
                        else
                            key.first.ifBlank { t(R.string.ps_other) } +
                                if (key.second == "L") "" else " · " + key.second
                    },
                    product,
                ) {
                    product = it
                }
            val points =
                if (filter == 0 && !s.multiTank) s.cycles.map { it.efficiency(c.units) }
                else if (filter == 1) pricePoints.map { it.price!! * priceFactor } else emptyList()
            val avg =
                if (filter == 0) s.average(c.units)
                else if (pricePoints.isEmpty()) null
                else
                    pricePoints.sumOf { it.liters * it.price!! } / pricePoints.sumOf { it.liters } *
                        priceFactor
            val unit = if (filter == 0) c.units.efficiency else "$symbol/" + priceUnit
            if (points.isEmpty())
                Hint(
                    if (filter == 1) t(R.string.ps_enter_a_price_to_see_a_trend)
                    else if (s.multiTank)
                        t(R.string.ps_consumption_is_kept_separate_for_multiple_tanks)
                    else t(R.string.ps_complete_a_full_to_full_interval_to)
                )
            else {
                Metric(
                    t(R.string.ps_weighted_average),
                    t.num(avg, if (filter == 0) 2 else 3, true) + " " + unit,
                    tint = Mint,
                )
                LineChart(points.takeLast(30))
                Hint(t(R.string.ps_last) + " " + min(30, points.size) + " " + t(R.string.ps_values))
            }
            if (s.multiTank && filter == 0)
                s.cycles
                    .groupBy { it.end.tank }
                    .forEach { (tank, v) ->
                        Txt(
                            t(R.string.ps_tank_1) +
                                " $tank · " +
                                t.num(
                                    c.units.efficiency(
                                        v.sumOf { it.distance },
                                        v.sumOf { it.volume },
                                    ),
                                    2,
                                ) +
                                " " +
                                unit
                        )
                    }
            HorizontalDivider(color = Line)
            Row(Modifier.fillMaxWidth()) {
                Metric(
                    t(R.string.ps_distance_logged),
                    t.num(s.distance / c.units.km, 0),
                    c.units.distance,
                    Modifier.weight(1f),
                    size = 20,
                )
                Metric(
                    t(R.string.ps_fuel_cost),
                    t.num(s.fuelPerKm()?.times(c.units.km), 3, true),
                    "$symbol/" + c.units.distance,
                    Modifier.weight(1f),
                    size = 20,
                )
            }
        }
        if (byFuel.isNotEmpty())
            Tile {
                Caption(t(R.string.ps_by_fuel_type))
                byFuel.entries
                    .sortedByDescending { it.value.size }
                    .forEach { entry ->
                        val row = entry.value
                        val f = row.first()
                        val priced = row.filter { it.price != null }
                        val unitPrice =
                            if (priced.isEmpty()) null
                            else
                                priced.sumOf { it.liters * it.price!! } /
                                    priced.sumOf { it.liters } * f.volumeFactor(c.units)
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Txt(
                                    t.fuel(entry.key.first.ifBlank { t(R.string.ps_other) }),
                                    16,
                                    White,
                                    FontWeight.Bold,
                                )
                                Hint(
                                    t.num(row.sumOf { it.liters } / f.volumeFactor(c.units), 2) +
                                        " " +
                                        f.volumeLabel(c.units) +
                                        " · " +
                                        t.count(R.plurals.entries, row.size)
                                )
                                if (unitPrice != null)
                                    Hint(
                                        t.num(unitPrice, 3, true) +
                                            " " +
                                            symbol +
                                            "/" +
                                            f.volumeLabel(c.units)
                                    )
                            }
                            Txt(
                                t.money(row.sumOf { it.cents ?: 0 }, c.currency),
                                15,
                                Mint,
                                FontWeight.Bold,
                            )
                        }
                    }
            }
        Hint(t(R.string.ps_consumption_uses_the_distance_between_full_tanks))
    }
}
