package io.github.panizzutti.pitstop.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.core.net.toUri
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.stops.*
import java.time.*
import kotlin.math.*
import kotlinx.coroutines.*

internal fun sampleStations(): Stations {
    val center = Pin(45.073, 7.684)
    val day = LocalDate.now().toString()
    val positions =
        listOf(
            0 to 0,
            7 to 12,
            -7 to -17,
            -10 to 6,
            5 to -14,
            12 to 1,
            -19 to -7,
            17 to 19,
            19 to -14,
            -16 to 16,
            0 to -32,
            7 to 31,
        )
    return Stations(
        day,
        positions.mapIndexed { i, (y, x) ->
            Station(
                "demo-$i",
                listOf("Nord", "Centrale", "Est", "Sud", "Ovest")[i % 5] + " · Torino",
                "Demo " + (i + 1),
                center.lat + y * .001,
                center.lon + x * .001,
                listOf(
                    Price("Gasolio", 1689 + 13 * (i % 9), true),
                    Price("HVO", 1779 + 12 * (i % 7), true),
                    Price("Benzina", 1819 + 7 * i, true),
                    Price("Gasolio", 1860 + 7 * i, false),
                ),
                day,
            )
        },
    )
}

private fun Station.pin() = Pin(lat, lon)

private fun Lang.offer(o: Offer): String {
    val price = o.displayMills?.div(1000.0) ?: return "—"
    return num(price, 3, true) + " €/" + (o.main?.unit ?: "L")
}

private fun Lang.fuelName(kind: String, ratio: Int) =
    when (kind) {
        BOTH -> "Mix " + ratio + "/" + (100 - ratio)
        ALL -> this(R.string.ps_all)
        "Diesel" -> this(R.string.ps_diesel)
        "Benzina" -> this(R.string.ps_petrol)
        "Metano" -> this(R.string.ps_cng)
        "GPL" -> this(R.string.ps_lpg)
        else -> kind
    }

private fun Lang.distanceTo(s: Station, here: Pin?): String {
    if (here == null) return ""
    val meters = s.distance(here.lat, here.lon)
    return if (meters < 1000) num(meters, 0) + " m" else num(meters / 1000, 1) + " km"
}

private class BoardResults(val rows: List<Offer>) {
    val json = offerGeoJson(rows)
    val offers = rows.associateBy { it.station.id }
}

private val noRows = BoardResults(emptyList())

@Composable
fun StationMap(
    onPick: ((Station, Price?) -> Unit)? = null,
    matching: Double? = null,
    initial: String = "",
    blendRatio: Int? = null,
    onBlend: ((Offer) -> Unit)? = null,
) {
    val t = LocalLang.current
    val u = LocalUi.current
    val c = LocalCar.current
    val s = LocalSummary.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val directory = u.app.watch.directory
    var index by remember { mutableStateOf<Stations?>(null) }
    var board by remember { mutableStateOf<StationBoard?>(null) }
    var result by remember { mutableStateOf(noRows) }
    val ratio =
        blendRatio
            ?: remember(c.id) {
                if (u.demo) 30
                else
                    u.app.settings
                        .getInt("ratio." + c.id + "." + s.preferredTank(), 30)
                        .coerceIn(0, 100)
            }
    val preset = initial.ifBlank { u.current.id.takeIf { u.current.page == Page.MAP }.orEmpty() }
    val linkedId = preset.takeIf { it.isNotBlank() && it.all(Char::isDigit) }.orEmpty()
    var filter by rememberSaveable {
        mutableStateOf(
            when {
                preset == BOTH -> BOTH
                matching != null || linkedId.isNotBlank() -> ALL
                else ->
                    fuelKind(c.fuel).takeIf {
                        it in listOf("HVO", "Diesel", "Benzina", "GPL", "Metano")
                    } ?: ALL
            }
        )
    }
    var query by rememberSaveable { mutableStateOf(linkedId) }
    var self by rememberSaveable { mutableStateOf(false) }
    var cheap by rememberSaveable { mutableStateOf(false) }
    var showList by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var locating by remember { mutableStateOf(false) }
    var updating by remember { mutableStateOf(false) }
    var issue by remember { mutableStateOf("") }
    var failedMap by rememberSaveable { mutableStateOf(false) }
    var target by remember {
        mutableStateOf(
            if (u.demo) MapTarget(Pin(45.073, 7.684), 12.4, 0)
            else MapTarget(Pin(42.32, 12.45), 4.15, 0)
        )
    }
    var area by remember { mutableStateOf<Viewport?>(null) }
    var here by remember { mutableStateOf<Pin?>(null) }
    var selected by rememberSaveable { mutableStateOf("") }
    var details by rememberSaveable { mutableStateOf(false) }
    var live by remember { mutableStateOf(mapOf<String, Station>()) }
    var confirm by remember { mutableStateOf<Station?>(null) }
    var foundHome by remember { mutableStateOf(false) }
    var lastQuery by remember { mutableStateOf("") }
    val choice = result.offers[selected]
    fun center(point: Pin, z: Double) {
        target = MapTarget(point, z, target.request + 1)
    }
    fun reload(force: Boolean) {
        scope.launch {
            busy = true
            issue = ""
            try {
                suspend fun show(data: Stations) {
                    if (data === index) return
                    val stations = withContext(Dispatchers.Default) { data.board }
                    index = data
                    board = stations
                    if (!foundHome && target.request == 0 && !u.demo && query.isBlank()) {
                        foundHome = true
                        val last = s.fills.lastOrNull { it.stationId.isNotBlank() }?.stationId
                        data.all.firstOrNull { it.id == last }?.let { center(it.pin(), 12.0) }
                    }
                }
                if (u.demo) show(sampleStations())
                else {
                    if (!force) directory.snapshot()?.let { show(it) }
                    show(directory.index(force))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                issue = t(R.string.ps_mimit_data_unavailable_retry_online)
            } finally {
                busy = false
            }
        }
    }
    fun locate() {
        if (locating) return
        focus.clearFocus()
        scope.launch {
            locating = true
            val l = runCatching { position(u.app, allowApproximate = true) }.getOrNull()
            if (l == null) issue = t(R.string.ps_gps_unavailable_enter_a_town)
            else {
                val p = Pin(l.latitude, l.longitude)
                here = p
                selected = ""
                query = ""
                issue =
                    if (l.accuracy > 125f) t(R.string.ps_approximate_location_check_the_station)
                    else ""
                area = null
                showList = failedMap
                center(p, if (l.accuracy > 1000f) 10.6 else 12.0)
            }
            locating = false
        }
    }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (it.values.any { ok -> ok }) locate()
            else issue = t(R.string.ps_location_denied_search_by_town)
        }
    fun near() {
        if (u.demo) {
            here = Pin(45.073, 7.684)
            center(here!!, 12.35)
            showList = false
            return
        }
        if (
            u.app.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        )
            locate()
        else
            permission.launch(
                arrayOf(
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                )
            )
    }
    fun openLink(url: String) {
        runCatching {
            u.app.startActivity(
                Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
            .onFailure {
                issue = t(R.string.ps_no_application_can_open_this_link)
            }
    }
    fun directions(station: Station) {
        openLink(
            "https://www.google.com/maps/dir/?api=1&destination=" +
                station.lat +
                "%2C" +
                station.lon +
                "&travelmode=driving"
        )
    }
    fun choose(o: Offer, open: Boolean) {
        focus.clearFocus()
        selected = o.station.id
        details = open
        if (!open) {
            showList = false
            center(o.station.pin(), max(14.55, area?.zoom ?: 0.0))
        }
    }
    fun pick(st: Station, price: Price?) {
        val valid = price.takeIf { c.currency == "EUR" }
        if (onPick != null) onPick(st, price)
        else u.startFill(FillPreset(st, price?.label, valid?.amount, price?.unit ?: "L"))
    }
    LaunchedEffect(Unit) { reload(false) }
    LaunchedEffect(board, query, filter, self, ratio, live, t.decimalComma) {
        val b = board ?: return@LaunchedEffect
        updating = true
        val term = query.trim()
        if (term.isNotEmpty() && term != lastQuery) delay(225)
        val current = live
        val kind = filter
        val selfOnly = self
        val next =
            withContext(Dispatchers.Default) {
                val rows = b.filter(term, kind, selfOnly, ratio, current, matching)
                BoardResults(rows)
            }
        result = next
        if (term.isBlank()) lastQuery = ""
        if (linkedId.isNotBlank() && term == linkedId && term != lastQuery) {
            next.offers[linkedId]?.let {
                lastQuery = term
                choose(it, false)
            }
        } else if (term.length >= 2 && next.rows.isNotEmpty() && !details && term != lastQuery) {
            lastQuery = term
            val top = next.rows.first().station
            val town = top.name.substringAfterLast(" · ", "")
            val local =
                next.rows.takeIf {
                    town.isNotBlank() && it.all { o -> o.station.name.endsWith(" · " + town) }
                }
            val pin =
                if (local == null) top.pin()
                else
                    Pin(
                        local.sumOf { it.station.lat } / local.size,
                        local.sumOf { it.station.lon } / local.size,
                    )
            area = null
            center(
                pin,
                when {
                    next.rows.size == 1 -> 14.6
                    next.rows.size <= 8 -> 12.25
                    else -> 11.85
                },
            )
        }
        updating = false
    }
    val best by
        produceState<List<Offer>>(emptyList(), result, area, here, cheap, query, showList) {
            val scopeArea = area
            val loc = here
            val byPrice = cheap
            val results = result.rows
            val term = query.trim()
            val listMode = showList
            val origin = loc ?: scopeArea?.center?.takeIf { term.isBlank() || !listMode }
            value =
                withContext(Dispatchers.Default) {
                    val options =
                        if (scopeArea != null && (!listMode || term.isBlank()))
                            results.filter { scopeArea.contains(it.station) }
                        else results
                    val display = options
                    fun price(o: Offer) = o.cost ?: Double.MAX_VALUE
                    fun distance(o: Offer) =
                        origin?.let { o.station.distance(it.lat, it.lon) } ?: 0.0
                    val comparator =
                        if (byPrice) compareBy<Offer>({ price(it) }, { distance(it) })
                        else compareBy<Offer>({ distance(it) }, { price(it) })
                    val order =
                        if (matching == null) comparator
                        else compareByDescending<Offer> { it.matches(matching) }.then(comparator)
                    if (listMode) display.sortedWith(order)
                    else listOfNotNull(display.minWithOrNull(order))
                }
        }
    BackHandler(!details && (selected.isNotEmpty() || showList && !failedMap)) {
        if (selected.isNotBlank()) selected = "" else showList = false
    }
    Column(
        Modifier.fillMaxSize().padding(horizontal = 14.dp).padding(bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                query,
                { value ->
                    query = value.take(100)
                    selected = ""
                    issue = ""
                },
                Modifier.weight(1f),
                singleLine = true,
                shape = SmallRadius,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = White),
                placeholder = {
                    Txt(t(R.string.ps_town_address_or_id), 14, Muted, lines = 1)
                },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = Muted) },
                trailingIcon =
                    if (query.isEmpty()) null
                    else
                        ({
                            IconButton({
                                query = ""
                                focus.clearFocus()
                            }) {
                                Icon(Icons.Rounded.Close, t(R.string.ps_clear), tint = Muted)
                            }
                        }),
                keyboardOptions =
                    androidx.compose.foundation.text.KeyboardOptions(
                        imeAction = androidx.compose.ui.text.input.ImeAction.Search
                    ),
                keyboardActions =
                    androidx.compose.foundation.text.KeyboardActions(
                        onSearch = { focus.clearFocus() }
                    ),
            )
            Disc(Icons.Rounded.MyLocation, Mint, 48, t(R.string.ps_near_me)) { near() }
            Disc(
                if (showList) Icons.Rounded.Map else Icons.AutoMirrored.Rounded.ViewList,
                Blue,
                48,
                if (showList) t(R.string.ps_map) else t(R.string.ps_list),
            ) {
                focus.clearFocus()
                if (showList) {
                    failedMap = false
                    area?.let { center(it.center, it.zoom) }
                }
                showList = !showList
                selected = ""
            }
        }
        val fuels = board?.fuels ?: listOf("Diesel", "HVO", BOTH, "Benzina", "GPL", "Metano", ALL)
        val ordered =
            remember(fuels, preset, matching) {
                val first =
                    if (preset == BOTH) BOTH
                    else if (matching != null || linkedId.isNotBlank()) ALL else fuelKind(c.fuel)
                if (first in fuels) listOf(first) + (fuels - first) else fuels
            }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            for ((name, active) in
                listOf(t(R.string.service_self) to self) +
                    ordered.map { t.fuelName(it, ratio) to (it == filter) }) {
                Row(
                    Modifier.clip(Capsule)
                        .background(if (active) Mint else Raised)
                        .clickable {
                            if (name == t(R.string.service_self)) self = !self
                            else filter = ordered.first { t.fuelName(it, ratio) == name }
                            selected = ""
                            focus.clearFocus()
                        }
                        .padding(horizontal = 13.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (name == t(R.string.service_self)) {
                        Icon(
                            if (active) Icons.Rounded.CheckCircle
                            else Icons.Rounded.RadioButtonUnchecked,
                            null,
                            Modifier.size(15.dp),
                            tint = if (active) Ink else Muted,
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Txt(name, 13, if (active) Ink else White, FontWeight.Bold)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val stamp = index?.day
            val stale =
                stamp != null && LocalDate.parse(stamp).isBefore(LocalDate.now().minusDays(1))
            Txt(
                (if (u.demo) "DEMO" else "MIMIT") +
                    " · " +
                    (stamp?.let { t.date(it) } ?: "…") +
                    (if (matching != null) "  ·  " + t.num(matching, 3, true) + " €"
                    else if (filter != ALL && !showList)
                        "  ·  €/" + (result.rows.firstOrNull()?.main?.unit ?: "L")
                    else ""),
                12,
                if (stale) Coral else Muted,
                FontWeight.Bold,
                Modifier.weight(1f),
                lines = 1,
            )
            if (showList && filter != ALL) {
                val canRank = here != null || (area != null && query.isBlank())
                if (canRank)
                    Tag(
                        if (cheap) t(R.string.ps_price) else t(R.string.ps_distance),
                        Blue,
                        Icons.Rounded.SwapVert,
                    ) {
                        cheap = !cheap
                    }
                else Tag(t(R.string.ps_lowest_price), Mint)
            }
            if (!u.demo)
                Disc(Icons.Rounded.Refresh, Muted, 34, t(R.string.ps_refresh)) {
                    if (!busy) reload(true)
                }
        }
        if (busy || locating || updating) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (issue.isNotBlank()) Hint(issue, Coral, Modifier.clickable { issue = "" })
        if (failedMap)
            Hint(
                t(R.string.ps_map_unavailable_tap_the_map_button_to),
                Coral,
            )
        if (result.rows.isEmpty() && board != null && !updating)
            Hint(t(R.string.ps_no_stations_with_these_filters), Coral)
        if (showList) {
            if (query.isBlank() && area != null)
                Hint(
                    if (best.isEmpty()) t(R.string.ps_no_stations_here_zoom_out_or_search)
                    else if (here == null && !cheap && filter != ALL)
                        t(R.string.ps_distance_from_map_centre)
                    else t(R.string.ps_in_view_search_by_town_for_other)
                )
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(best, key = { it.station.id }) { o ->
                    PricePreview(
                        o,
                        here ?: area?.center?.takeIf { query.isBlank() },
                        ratio,
                        matching,
                        click = { choose(o, true) },
                        map = { choose(o, false) },
                    )
                }
            }
        } else {
            Box(
                Modifier.fillMaxWidth()
                    .weight(1f)
                    .clip(Radius)
                    .background(Panel)
                    .border(1.dp, Line, Radius)
            ) {
                StationTiles(
                    result.json,
                    if (updating) emptyMap() else result.offers,
                    target,
                    choice?.station?.pin(),
                    here,
                    onStation = { sid ->
                        if (!updating) result.offers[sid]?.let { choose(it, false) }
                    },
                    onMove = { area = it },
                    onFailure = {
                        failedMap = true
                        showList = true
                    },
                )
                Row(
                    Modifier.align(Alignment.BottomEnd)
                        .clip(SmallRadius)
                        .background(Ink.copy(.86f))
                        .clickable { openLink("https://openfreemap.org/") }
                        .padding(6.dp)
                ) {
                    Txt("OpenFreeMap · OpenMapTiles · © OpenStreetMap", 10, White, lines = 1)
                }
            }
            val o = choice ?: best.firstOrNull()?.let { result.offers[it.station.id] }
            if (o != null && !updating) {
                PricePreview(
                    o,
                    here,
                    ratio,
                    matching,
                    click = { choose(o, true) },
                    map = { choose(o, false) },
                    clear = if (choice == null) null else ({ selected = "" }),
                )
            } else if (board != null && result.rows.isNotEmpty()) {
                Hint(t(R.string.ps_move_the_map_or_search_by_town))
            }
        }
    }
    if (details && choice != null) {
        val st = choice.station
        FullDialog(t(R.string.ps_station), { details = false }) {
            Screen {
                Head(st.name)
                Hint(st.address)
                if (!u.demo)
                    Primary(
                        t(R.string.ps_directions_google_maps),
                        Icons.Rounded.Directions,
                    ) {
                        directions(st)
                    }
                if (choice.diesel != null) {
                    Tile {
                        Caption(
                            "HVO " +
                                ratio +
                                "%  ·  " +
                                t(R.string.ps_diesel) +
                                " " +
                                (100 - ratio) +
                                "%",
                            Mint,
                        )
                        Txt(t.offer(choice), 25, Mint, FontWeight.ExtraBold)
                        Hint(t(R.string.ps_weighted_average_of_the_lowest_listed_prices))
                        Hint(
                            "HVO  " +
                                t.num(choice.main?.amount, 3, true) +
                                "   ·   " +
                                t(R.string.ps_diesel) +
                                "  " +
                                t.num(choice.diesel.amount, 3, true) +
                                "  €/L",
                            Blue,
                        )
                        if (c.currency == "EUR") {
                            if (onBlend != null)
                                Primary(
                                    t(R.string.ps_use_both_prices),
                                    Icons.Rounded.Check,
                                ) {
                                    onBlend(choice)
                                }
                            else if (onPick == null)
                                Primary(
                                    t(R.string.ps_calculate_blend),
                                    Icons.Rounded.WaterDrop,
                                ) {
                                    u.go(Page.BLEND, s.preferredTank().toString())
                                    u.pickedBlend = choice
                                }
                        }
                    }
                }
                if (onPick == null && onBlend == null && choice.main?.unit == "L") {
                    Secondary(
                        t(R.string.d_title),
                        Icons.AutoMirrored.Rounded.AltRoute,
                        tint = Mint,
                    ) {
                        u.compare(choice, here)
                    }
                }
                val listed =
                    st.prices
                        .filter { !self || it.self }
                        .sortedWith(
                            compareByDescending<Price> { it == choice.main || it == choice.diesel }
                                .thenBy { it.mills }
                        )
                if (!u.demo) {
                    Caption(
                        (if (st.live) "Osservaprezzi" else "MIMIT") + "  ·  " + t.date(st.asOf),
                        Blue,
                    )
                    if (onBlend == null) Hint(t(R.string.ps_confirm_prices_at_the_pump_tap_a))
                    else Hint(t(R.string.ps_select_the_blend_filter_to_use_both))
                    if (c.currency != "EUR")
                        Hint(
                            t(R.string.ps_price_omitted_because_your_currency_is_not),
                            Coral,
                        )
                    if (matching != null)
                        Hint(
                            t(R.string.ps_matching_a_price_alone_cannot_confirm_the),
                            Coral,
                        )
                }
                if (listed.isEmpty()) Hint(t(R.string.ps_no_listed_offers))
                for (offer in listed) {
                    val matched = offer.matches(matching)
                    Tile(
                        padding = 14,
                        click = if (onBlend == null) ({ pick(st, offer) }) else null,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Txt(
                                    t.fuel(offer.label),
                                    15,
                                    if (matched) Mint else White,
                                    FontWeight.Bold,
                                )
                                Hint(
                                    (if (offer.self) t(R.string.service_self)
                                    else t(R.string.ps_attended)) +
                                        (offer.reported
                                            ?.takeIf { it.isNotBlank() }
                                            ?.let { " · " + t.date(it) } ?: "")
                                )
                            }
                            Txt(
                                t.num(offer.amount, 3, true) + " €/" + offer.unit,
                                16,
                                Mint,
                                FontWeight.ExtraBold,
                            )
                            if (onBlend == null)
                                Icon(Icons.Rounded.ChevronRight, null, tint = Muted)
                        }
                    }
                }
                if (!u.demo)
                    Secondary(
                        t(R.string.ps_check_live_prices),
                        Icons.Rounded.CloudSync,
                        Modifier.fillMaxWidth(),
                        Blue,
                        !busy,
                    ) {
                        confirm = st
                    }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (issue.isNotBlank()) Hint(issue, Coral)
                Secondary(
                    t(R.string.ps_use_station_name_only),
                    Icons.Rounded.LocalGasStation,
                    Modifier.fillMaxWidth(),
                ) {
                    pick(st, null)
                }
            }
        }
    }
    confirm?.let { st ->
        Confirm(
            t(R.string.ps_query_osservaprezzi),
            t(R.string.ps_send_this_stations_public_id_to_mimit),
            t(R.string.ps_check),
            { confirm = null },
        ) {
            scope.launch {
                busy = true
                runCatching { directory.live(st) }
                    .onSuccess {
                        live = live + (st.id to it)
                        issue = ""
                        if (StationBoard(listOf(it)).filter("", filter, self, ratio).isEmpty()) {
                            filter = ALL
                            self = false
                        }
                    }
                    .onFailure {
                        issue = t(R.string.ps_live_prices_unavailable)
                    }
                busy = false
            }
        }
    }
}

@Composable
private fun PricePreview(
    o: Offer,
    here: Pin?,
    ratio: Int,
    matching: Double?,
    click: () -> Unit,
    map: () -> Unit,
    clear: (() -> Unit)? = null,
) {
    val t = LocalLang.current
    val st = o.station
    val match = o.matches(matching)
    Tile(padding = 12, gap = 5, click = click) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Txt(st.name, 15, White, FontWeight.ExtraBold, lines = 1)
                val info =
                    listOf(t.distanceTo(st, here), st.address)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                Txt(info, 12, Muted, lines = 1)
            }
            if (o.main != null) {
                Column(horizontalAlignment = Alignment.End) {
                    Txt(t.offer(o), 16, Mint, FontWeight.ExtraBold)
                    Txt(
                        if (o.diesel != null) "Mix " + ratio + "/" + (100 - ratio)
                        else if (o.main.self) t(R.string.service_self) else t(R.string.ps_attended),
                        12,
                        Muted,
                    )
                }
            }
            if (clear == null)
                Disc(Icons.Rounded.LocationOn, Blue, 34, t(R.string.ps_show_on_map), map)
            else Disc(Icons.Rounded.Close, Muted, 34, t(R.string.ps_deselect), clear)
        }
        if (o.diesel != null)
            Hint(
                "HVO  " +
                    t.num(o.main?.amount, 3, true) +
                    "   ·   " +
                    t(R.string.ps_diesel) +
                    "  " +
                    t.num(o.diesel.amount, 3, true) +
                    "  €/L",
                Blue,
            )
        if (match)
            Hint(
                t(R.string.ps_price_match_verify_fuel),
                Coral,
            )
    }
}
