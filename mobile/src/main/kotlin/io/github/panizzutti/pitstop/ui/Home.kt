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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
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
                Icon(Icons.Rounded.ExpandMore, t("Switch car", "Cambia auto"), tint = Muted)
            }
        }
        Disc(Icons.Rounded.Map, Mint, 46, t("Station map", "Mappa distributori")) { u.go(Page.MAP) }
        Spacer(Modifier.width(8.dp))
        Disc(Icons.Rounded.Garage, Muted, 46, t("Garage", "Garage")) { u.go(Page.GARAGE) }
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
    val on = u.link.phase == LinkPhase.READING && u.link.car == c.id && !u.demo
    val entries = remember(s) { timeline(s) }
    Screen {
        VehicleHeader(t("Overview", "Panoramica"))
        if (!u.demo)
            u.app.updates.release?.let { info ->
                Tile(padding = 12, gap = 0, click = { u.go(Page.UPDATES) }) {
                    ActionRow(
                        "PitStop " + info.versionName,
                        t("Update available", "Aggiornamento disponibile"),
                        Icons.Rounded.SystemUpdate,
                        Mint,
                    ) {
                        u.go(Page.UPDATES)
                    }
                }
            }
        Box(
            Modifier.fillMaxWidth()
                .clip(Radius)
                .background(Deep)
                .border(1.dp, Line, Radius)
                .clickable { u.switch(Page.OBD) }
        ) {
            Column {
                Row(
                    Modifier.fillMaxWidth().padding(start = 18.dp, end = 14.dp, top = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Caption(t("Odometer", "Contachilometri"))
                        Row(verticalAlignment = Alignment.Bottom) {
                            Txt(
                                (if (trip.extraKm > 0) "≈ " else "") +
                                    t.num((trip.odoKm ?: s.km)?.div(c.units.km), 0),
                                26,
                                White,
                                FontWeight.ExtraBold,
                                lines = 1,
                            )
                            Txt(
                                " " + c.units.distance,
                                14,
                                Muted,
                                modifier = Modifier.padding(bottom = 3.dp),
                            )
                        }
                    }
                    Tag(
                        if (on) "OBD · LIVE" else "OBD-II",
                        if (on) Mint else Blue,
                        Icons.Rounded.Sensors,
                    )
                }
                Image(
                    painterResource(R.drawable.exterior),
                    t("Vehicle overview", "Vista veicolo"),
                    Modifier.fillMaxWidth()
                        .heightIn(max = 206.dp)
                        .padding(horizontal = 14.dp, vertical = 5.dp)
                        .aspectRatio(1.63f),
                    contentScale = ContentScale.Fit,
                )
                Row(
                    Modifier.fillMaxWidth()
                        .background(Panel)
                        .clickable { u.go(Page.TRIP) }
                        .padding(horizontal = 17.dp, vertical = 15.dp)
                ) {
                    Metric(
                        t("Since last fill", "Dall’ultimo pieno"),
                        t.num(trip.distance?.div(c.units.km), 1),
                        c.units.distance,
                        Modifier.weight(1f),
                        Mint,
                        22,
                    )
                    Box(Modifier.height(64.dp).width(1.dp).background(Line))
                    Metric(
                        if (trip.estimated()) t("Estimated use", "Consumo stimato")
                        else t("Fuel used", "Consumato"),
                        t.num(trip.usedL?.div(c.units.liters), 2),
                        c.units.volume,
                        Modifier.weight(1f).padding(start = 16.dp),
                        White,
                        22,
                    )
                }
            }
        }
        if (trip.lastLevel != null) {
            Tile(padding = 14, gap = 2, click = { u.go(Page.TRIP) }) { TankBalance(trip) }
        }
        if (!u.demo && (u.inbox.pending.isNotEmpty() || u.inbox.active != null)) {
            val pending = u.inbox.pending
            fun manage() {
                if (u.inbox.active != null || pending.size != 1) u.go(Page.WATCH)
                else u.reviewStop(pending.first())
            }
            Tile(padding = 12, gap = 0, click = { manage() }) {
                ActionRow(
                    if (u.inbox.active != null) t("Fuel stop detected", "Sosta rilevata")
                    else t("Check scanned photos", "Verifica le scansioni"),
                    if (pending.isNotEmpty())
                        t("Stops to review · ", "Soste da verificare · ") + pending.size
                    else t("Manage automatic entries", "Gestisci le registrazioni automatiche"),
                    Icons.Rounded.PhotoCamera,
                    Coral,
                ) {
                    manage()
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Primary(
                t("Fill-up", "Rifornisci"),
                Icons.Rounded.LocalGasStation,
                Modifier.weight(1.15f),
            ) {
                u.go(Page.FILL)
            }
            Secondary(
                t("Cost", "Spesa"),
                Icons.Rounded.AddCard,
                Modifier.weight(.85f).heightIn(min = 54.dp),
            ) {
                u.go(Page.COST)
            }
        }
        Tile(padding = 12, gap = 2) {
            ActionRow(
                t("Update mileage", "Aggiorna km"),
                when {
                    !u.demo && u.gps.car == c.id ->
                        "GPS · " + t.num(u.gps.km / c.units.km, 1) + " " + c.units.distance
                    trip.full == null -> t("Odometer, photo or GPS", "Contachilometri, foto o GPS")
                    else -> trip.explain(t)
                },
                Icons.Rounded.Route,
                Blue,
            ) {
                u.go(Page.TRIP)
            }
            HorizontalDivider(color = Line)
            ActionRow(
                t("HVO & diesel", "HVO e gasolio"),
                trip.neededL
                    ?.takeIf { it > 0 }
                    ?.let {
                        t("Refill", "Da reintegrare") +
                            " · " +
                            t.num(it / c.units.liters, 2) +
                            " " +
                            c.units.volume
                    } ?: t("Blend calculator", "Calcolatore miscela"),
                Icons.Rounded.WaterDrop,
                Coral,
            ) {
                u.go(Page.BLEND, tank.toString())
            }
        }
        Tile(padding = 15, click = { u.go(Page.STATS) }) {
            Row {
                Metric(
                    t("Average", "Consumo medio"),
                    t.num(s.average(c.units), 2, true),
                    c.units.efficiency,
                    Modifier.weight(1f),
                    Mint,
                    20,
                )
                Metric(
                    t("This month", "Questo mese"),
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
                    t("Ready for your first fill-up", "Pronto per il primo pieno"),
                    17,
                    White,
                    FontWeight.Bold,
                )
                Hint(
                    t(
                        "Add two full tanks to start measuring fuel consumption. You can also import your old log.",
                        "Dopo due pieni potrai vedere il consumo medio. Puoi anche importare il registro precedente.",
                    )
                )
                Secondary(t("Import log", "Importa registro"), Icons.Rounded.FileUpload) {
                    u.go(Page.TRANSFER)
                }
            }
            if (!u.demo)
                ActionRow(
                    t("Detect fuel stops", "Rileva le soste"),
                    t("Photo logging in the background", "Registra dalle foto in background"),
                    Icons.Rounded.AutoAwesome,
                    Coral,
                ) {
                    u.go(Page.WATCH)
                }
        } else {
            TitleAction(t("Recent activity", "Ultime attività"), t("See all", "Tutte")) {
                u.switch(Page.LOG)
            }
            Tile(padding = 14, gap = 3) {
                entries.take(3).forEachIndexed { index, item ->
                    if (index > 0) HorizontalDivider(color = Line)
                    LogRow(item)
                }
            }
            ActionRow(
                t("Statistics", "Statistiche"),
                t("Consumption and monthly spending", "Consumi e spese mensili"),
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
)

private fun timeline(s: Summary): List<Event> =
    (s.fills.map {
            Event(
                it,
                it.date,
                it.km,
                it.cents,
                listOf(it.station, it.stationId, it.fuel, it.note, it.date, it.km.toString())
                    .joinToString(" "),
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
    val label =
        fill?.fuel?.ifBlank { c.fuel.ifBlank { t("Fuel", "Carburante") } }
            ?: expense?.title.orEmpty()
    val secondary =
        if (fill != null) {
            t.num(fill.liters / fill.volumeFactor(c.units), 2) +
                " " +
                fill.volumeLabel(c.units) +
                " · " +
                if (fill.missed) t("Gap", "Incompleto")
                else if (fill.full) t("Full", "Pieno") else t("Partial", "Parziale")
        } else expense?.category.orEmpty()
    Row(
        Modifier.fillMaxWidth()
            .clip(SmallRadius)
            .clickable { u.go(if (fill != null) Page.FILL else Page.COST, item.row.id) }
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
            Txt(label, 15, White, FontWeight.ExtraBold, lines = 1)
            Txt(secondary, 12, Muted, lines = 1)
            if (fill?.tankAfterL != null)
                Txt(
                    t("After", "Dopo") +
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
                        if (fill.stationId.startsWith("local-")) t("My station", "Il mio impianto")
                        else "MIMIT · " + fill.stationId,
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
        remember(s, query, mode) {
            timeline(s).filter { event ->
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
                    Head(t("Logbook", "Registro"))
                }
                IconButton({
                    searching = !searching
                    if (!searching) query = ""
                }) {
                    Icon(Icons.Rounded.Search, t("Search", "Cerca"))
                }
                Disc(Icons.Rounded.Insights, Mint, 46, t("Statistics", "Statistiche")) {
                    u.go(Page.STATS)
                }
            }
            if (searching) Input(query, { query = it }, t("Search logbook", "Cerca nel registro"))
            Spacer(Modifier.height(16.dp))
            Choose(
                listOf(
                    t("All", "Tutto"),
                    t("Fuel", "Pieni"),
                    t("Costs", "Spese"),
                    t("Due", "Scadenze"),
                ),
                mode,
            ) {
                mode = it
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Secondary(t("Add cost", "Nuova spesa"), Icons.Rounded.Add, Modifier.weight(1f)) {
                    u.go(Page.COST)
                }
                Secondary(t("Charts", "Grafici"), Icons.Rounded.BarChart, Modifier.weight(1f)) {
                    u.go(Page.STATS)
                }
            }
        }
        if (rows.isEmpty())
            item {
                Hint(
                    t("No matching records", "Nessuna registrazione trovata"),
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
            Caption(t("Total spending", "Spesa totale"))
            Txt(t.money(s.fuelSpent + s.otherSpent, c.currency), 30, White, FontWeight.ExtraBold)
            Row(Modifier.fillMaxWidth()) {
                Metric(
                    t("Fuel", "Carburante"),
                    t.money(s.fuelSpent, c.currency),
                    modifier = Modifier.weight(1f),
                    size = 17,
                    tint = Mint,
                )
                Metric(
                    t("Other costs", "Altre spese"),
                    t.money(s.otherSpent, c.currency),
                    modifier = Modifier.weight(1f),
                    size = 17,
                    tint = Coral,
                )
            }
            if (s.fills.any { it.cents == null })
                Hint(t("Excludes missing prices.", "Sono esclusi gli importi mancanti."), Coral)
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
            Choose(listOf(t("Consumption", "Consumo"), t("Fuel price", "Prezzo")), filter) {
                filter = it
            }
            if (filter == 1 && series.size > 1)
                Choose(
                    series.map { key ->
                        if (key == null) t("All liquids", "Tutti i liquidi")
                        else
                            key.first.ifBlank { t("Other", "Altro") } +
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
                    if (filter == 1)
                        t(
                            "Enter a price to see a trend.",
                            "Inserisci un prezzo per vedere il grafico.",
                        )
                    else if (s.multiTank)
                        t(
                            "Consumption is kept separate for multiple tanks.",
                            "Il consumo è separato per serbatoio.",
                        )
                    else
                        t(
                            "Complete a full-to-full interval to see a trend.",
                            "Servono due pieni completi per calcolare il consumo.",
                        )
                )
            else {
                Metric(
                    t("Weighted average", "Media ponderata"),
                    t.num(avg, if (filter == 0) 2 else 3, true) + " " + unit,
                    tint = Mint,
                )
                LineChart(points.takeLast(30))
                Hint(t("Last", "Ultimi") + " " + min(30, points.size) + " " + t("values", "valori"))
            }
            if (s.multiTank && filter == 0)
                s.cycles
                    .groupBy { it.end.tank }
                    .forEach { (tank, v) ->
                        Txt(
                            t("Tank", "Serbatoio") +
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
                    t("Distance logged", "Percorrenza"),
                    t.num(s.distance / c.units.km, 0),
                    c.units.distance,
                    Modifier.weight(1f),
                    size = 20,
                )
                Metric(
                    t("Fuel cost", "Costo carburante"),
                    t.num(s.fuelPerKm()?.times(c.units.km), 3, true),
                    "$symbol/" + c.units.distance,
                    Modifier.weight(1f),
                    size = 20,
                )
            }
        }
        if (byFuel.isNotEmpty())
            Tile {
                Caption(t("By fuel type", "Per carburante"))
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
                                    entry.key.first.ifBlank { t("Other", "Altro") },
                                    16,
                                    White,
                                    FontWeight.Bold,
                                )
                                Hint(
                                    t.num(row.sumOf { it.liters } / f.volumeFactor(c.units), 2) +
                                        " " +
                                        f.volumeLabel(c.units) +
                                        " · " +
                                        row.size +
                                        " " +
                                        t("entries", "voci")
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
        Hint(
            t(
                "Consumption uses the distance between full tanks, including partial fills. Missing stops break the calculation. Fuel cost per distance uses intervals with known prices.",
                "Il consumo considera la distanza tra due pieni e include i rabbocchi. Le soste mancanti interrompono il calcolo. Il costo per distanza usa gli intervalli con tutti i prezzi.",
            )
        )
    }
}
