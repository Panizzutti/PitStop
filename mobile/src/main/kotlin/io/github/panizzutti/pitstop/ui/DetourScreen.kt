package io.github.panizzutti.pitstop.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.retain.RetainedEffect
import androidx.compose.runtime.retain.retain
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.europe.*
import io.github.panizzutti.pitstop.stops.*
import kotlin.math.*
import kotlinx.coroutines.*

@Composable
internal fun DetourScreen() {
    val u = LocalUi.current
    val c = LocalCar.current
    val t = LocalLang.current
    val s = LocalSummary.current
    // Keep an in-progress quote and its lookup together across rotation. No
    // coordinates, API credentials or map results go into the saved-state bundle.
    val scope =
        retain(c.id, u.demo, t) { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }
    RetainedEffect(scope) { onRetire { scope.cancel() } }
    val d = retain(scope) { DetourState(u, c, s, scope) }
    var locating by retain { mutableStateOf(Waypoint.AREA) }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (it.values.any { granted -> granted }) d.locate(locating)
            else d.error = t(R.string.ps_location_denied_search_by_town)
        }
    val gps: (Waypoint) -> Unit = { point ->
        if (
            u.demo ||
                u.app.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
        )
            d.locate(point)
        else {
            locating = point
            permission.launch(
                arrayOf(
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                )
            )
        }
    }
    BackHandler(d.pinEditor != null || d.focus != null || d.find && u.current.id != "find") {
        if (d.pinEditor != null) d.pinEditor = null
        else if (d.focus != null) d.focus = null
        else {
            d.cancel()
            d.find = false
        }
    }
    Column(
        Modifier.fillMaxSize().padding(horizontal = 17.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        AdaptiveSegments(listOf(t(R.string.d_short), t(R.string.d_link)), if (d.find) 1 else 0) {
            d.cancel()
            d.find = it == 1
            d.aimReference = false
            d.focus = null
        }
        if (d.busy)
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = Mint, trackColor = Line)
        if (d.error.isNotEmpty()) Hint(d.error, Coral, Modifier.clickable { d.error = "" })
        if (d.find) EuropeanSearch(d, gps) else Calculator(d, gps)
    }
    d.pinEditor?.let { PointDialog(d, it) }
    d.focus?.let { OfferDialog(d, it) }
}

@Composable
internal fun LinkButton(
    text: String,
    icon: ImageVector = Icons.AutoMirrored.Rounded.OpenInNew,
    action: () -> Unit,
) {
    Row(
        Modifier.clip(SmallRadius)
            .clickable(onClick = action)
            .heightIn(min = 40.dp)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(17.dp), tint = Blue)
        Txt(text, 14, Blue, FontWeight.Bold)
    }
}

@Composable
internal fun ProductChoice(d: DetourState) {
    val t = d.t
    Choose(d.fuels.map { t.fuelTitle(it, d.ratio) }, d.fuels.indexOf(d.fuel)) {
        d.product(d.fuels[it])
    }
}

@Composable
private fun Calculator(d: DetourState, gps: (Waypoint) -> Unit) {
    val t = d.t
    val units = d.units
    val result = d.savings()
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    fun lookUp(ref: Boolean) {
        d.cancel()
        d.find = true
        d.aimReference = ref
        d.focus = null
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(scroll).padding(top = 3.dp, bottom = 30.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (result != null) SavingsTile(d, result)
        else
            Tile(padding = 14, modifier = Modifier.border(1.dp, Line, Radius), tone = Deep) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Disc(Icons.AutoMirrored.Rounded.AltRoute, Mint, 46)
                    Column(Modifier.weight(1f)) {
                        Txt(t(R.string.d_sub), 16, White, FontWeight.Bold)
                        Hint(t(R.string.d_fields))
                    }
                }
            }
        Tile(padding = 14, gap = 10) {
            ProductChoice(d)
            Hint(t(R.string.d_route_note))
            EditablePrice(d, true) { lookUp(true) }
            HorizontalDivider(color = Line)
            EditablePrice(d, false) { lookUp(false) }
            if (d.base != d.foreign) {
                Caption(t(R.string.d_fx), Mint)
                Input(
                    d.fx,
                    {
                        d.cancel()
                        d.fx = it
                        d.fxDate = ""
                    },
                    "1 " + d.base + " =",
                    numeric = true,
                    suffix = d.foreign,
                )
                if (d.fxDate.isNotEmpty()) Hint(t(R.string.d_fx_date, t.date(d.fxDate)), Blue)
                Secondary(t(R.string.d_fx_get), Icons.Rounded.CurrencyExchange, enabled = !d.busy) {
                    d.getRates()
                }
                Hint(t(R.string.d_fx_hint))
                LinkButton(t(R.string.d_source) + " · ECB") { d.open(ECB_SITE) }
            }
        }
        Tile(padding = 14, gap = 10) {
            Input(
                d.volume,
                { d.volume = it },
                t(R.string.d_volume),
                numeric = true,
                suffix = units.volume,
            )
            Input(
                d.use,
                { d.use = it },
                t(R.string.d_consumption),
                numeric = true,
                suffix = "L/100 km",
            )
            if (d.use.isNotEmpty() && d.use == d.initialUse) Hint(t(R.string.d_from_car))
            Input(
                d.distance,
                {
                    d.cancel()
                    d.distance = it
                    d.road = null
                },
                t(R.string.d_extra),
                numeric = true,
                suffix = units.distance,
            )
            Hint(t(R.string.d_extra_hint))
            Secondary(
                t(R.string.d_road),
                if (d.adjustRoad) Icons.Rounded.ExpandLess else Icons.Rounded.Route,
                tint = Blue,
            ) {
                d.adjustRoad = !d.adjustRoad
            }
            if (d.adjustRoad) RoadFields(d, gps)
            if (
                result == null &&
                    listOf(d.distance, d.ref, d.other, d.volume, d.use).none { it.isBlank() }
            )
                Hint(t(R.string.d_invalid), Coral)
            Primary(t(R.string.d_calculate), Icons.Rounded.Calculate, enabled = result != null) {
                focus.clearFocus()
                scope.launch { scroll.animateScrollTo(0) }
            }
        }
        Hint(t(R.string.d_result_info))
    }
}

@Composable
private fun EditablePrice(d: DetourState, reference: Boolean, choose: () -> Unit) {
    val t = d.t
    val currency = if (reference) d.base else d.foreign
    val value = if (reference) d.ref else d.other
    val site = if (reference) d.reference else d.candidate
    val price = if (reference) d.referencePrice else d.candidatePrice
    var chooseCurrency by remember { mutableStateOf(false) }
    val label = t(if (reference) R.string.d_on_route else R.string.d_other)
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Txt(label, 15, White, FontWeight.Bold)
            if (site != null) Hint(t.pumpTitle(site), Mint)
            if (price != null) Hint(price.product + " · " + price.source)
        }
        Box {
            Row(
                Modifier.clip(Capsule)
                    .background(Raised)
                    .clickable { chooseCurrency = true }
                    .padding(horizontal = 11.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Txt(currency, 14, Blue, FontWeight.Bold)
                Icon(
                    Icons.Rounded.UnfoldMore,
                    t(R.string.d_currency),
                    Modifier.size(17.dp),
                    tint = Blue,
                )
            }
            DropdownMenu(
                expanded = chooseCurrency,
                onDismissRequest = { chooseCurrency = false },
                modifier = Modifier.heightIn(max = 330.dp),
            ) {
                d.currencies.forEach { code ->
                    DropdownMenuItem(
                        text = { Text(code) },
                        onClick = {
                            chooseCurrency = false
                            if (currency != code) {
                                d.cancel()
                                d.resetFx()
                                if (reference) {
                                    d.base = code
                                    d.ref = ""
                                    d.referencePrice = null
                                    d.history = ""
                                } else {
                                    d.foreign = code
                                    d.other = ""
                                    d.candidatePrice = null
                                }
                            }
                        },
                    )
                }
            }
        }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val selectLabel = t(R.string.d_pick) + " · " + label
        Input(
            value,
            { next ->
                if (reference) {
                    d.ref = next
                    d.history = ""
                    d.referencePrice = null
                } else {
                    d.other = next
                    d.candidatePrice = null
                }
            },
            t(R.string.d_price_kind),
            Modifier.weight(1f).semantics { contentDescription = label },
            numeric = true,
            suffix = t.currency(currency) + "/L",
        )
        Disc(Icons.Rounded.Map, Blue, 49, selectLabel, choose)
    }
    if (reference && d.history.isNotBlank()) Hint(t(R.string.d_auto_price, t.date(d.history)))
    if (price != null) QuoteFooter(d, price, site?.country ?: "IT")
    if (!reference && site == null) LinkButton(t(R.string.d_find), Icons.Rounded.Place, choose)
}

@Composable
private fun SavingsTile(d: DetourState, result: Savings) {
    val t = d.t
    val units = d.units
    val shown = result.net.toDisplayAmount()
    val tone =
        when {
            shown < 0 -> Coral
            shown > 0 -> Mint
            else -> Blue
        }
    val heading =
        t(
            when {
                shown < 0 -> R.string.d_more
                shown > 0 -> R.string.d_balance
                else -> R.string.d_equal
            }
        )
    fun money(amount: Double) = t.num(amount.toDisplayAmount(), 2, true) + " " + t.currency(d.base)
    Tile(
        padding = 16,
        tone = Deep,
        gap = 12,
        modifier = Modifier.border(1.dp, tone.copy(.3f), Radius),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Caption(heading, tone)
                Txt(money(abs(result.net)), 33, tone, FontWeight.ExtraBold)
                if (d.demo) Hint(t(R.string.d_sample))
            }
            Disc(Icons.AutoMirrored.Rounded.AltRoute, tone, 49)
        }
        if (result.breakEvenKm != null && result.breakEvenKm > 0) {
            val value = d.distance.amount() ?: 0.0
            val limit = result.breakEvenKm / units.km
            val max = max(value, limit) * 1.13
            Canvas(Modifier.fillMaxWidth().height(17.dp)) {
                val y = center.y
                val x = (value / max).toFloat() * size.width
                val target = (limit / max).toFloat() * size.width
                drawRoundRect(
                    Raised,
                    Offset(0f, y - 3.dp.toPx()),
                    Size(size.width, 6.dp.toPx()),
                    androidx.compose.ui.geometry.CornerRadius(10f),
                )
                if (x > 0)
                    drawLine(
                        tone,
                        Offset(0f, y),
                        Offset(x, y),
                        6.dp.toPx(),
                        androidx.compose.ui.graphics.StrokeCap.Round,
                    )
                drawLine(White, Offset(target, 0f), Offset(target, size.height), 2.dp.toPx())
                drawCircle(tone, 6.dp.toPx(), Offset(x.coerceAtLeast(5.dp.toPx()), y))
            }
            Hint(t(R.string.d_break_even) + " · " + t.num(limit, 1) + " " + units.distance, White)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Hint(t(R.string.d_gross))
                Txt(money(result.gross), 19, White, FontWeight.Bold)
            }
            Column(Modifier.weight(1f)) {
                Hint(t(R.string.d_burn))
                Txt(money(result.roadCost), 19, White, FontWeight.Bold)
                Hint(
                    t.num(result.extraLiters / units.liters, 2) +
                        " " +
                        units.volume +
                        " · " +
                        d.distance +
                        " " +
                        units.distance
                )
            }
        }
    }
}

@Composable
private fun RoadFields(d: DetourState, gps: (Waypoint) -> Unit) {
    val t = d.t
    val units = d.units
    HorizontalDivider(color = Line)
    Hint(t(R.string.d_via_help), White)
    listOf(Waypoint.START, Waypoint.STOP, Waypoint.END).forEach { point ->
        val p = d.pin(point)
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(
                Modifier.weight(1f)
                    .clip(SmallRadius)
                    .clickable { d.pinEditor = point }
                    .padding(vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    when (point) {
                        Waypoint.START -> Icons.Rounded.TripOrigin
                        Waypoint.STOP -> Icons.Rounded.LocalGasStation
                        else -> Icons.Rounded.Flag
                    },
                    t(R.string.d_map_select),
                    tint = if (point == Waypoint.STOP) Mint else Blue,
                )
                Column(Modifier.weight(1f)) {
                    Txt(t(point.label), 14, White, FontWeight.Bold)
                    Hint(
                        if (p == null)
                            t(
                                if (point == Waypoint.END) R.string.d_round
                                else R.string.d_map_select
                            )
                        else if (point == Waypoint.STOP && d.candidate != null)
                            t.pumpTitle(d.candidate!!)
                        else t.pin(p)
                    )
                }
            }
            if (point == Waypoint.START)
                Disc(Icons.Rounded.MyLocation, Blue, 42, t(R.string.d_location)) { gps(point) }
            if (p != null && point == Waypoint.END)
                Disc(Icons.Rounded.Close, Muted, 40, t(R.string.d_reset)) {
                    d.waypoint(point, null)
                }
        }
    }
    Hint(t(R.string.d_disclose))
    Secondary(
        t(R.string.d_road),
        Icons.Rounded.DirectionsCar,
        enabled = !d.busy && d.start != null && d.stop != null,
    ) {
        d.route()
    }
    d.road?.let { route ->
        fun distance(x: Double) = t.num(x / units.km, 2) + " " + units.distance
        Tile(tone = Raised, padding = 13, gap = 6) {
            Caption(t(R.string.d_estimate), Mint)
            if (d.end != null) Hint(t(R.string.d_direct) + " · " + distance(route.directKm))
            Hint(
                t(if (d.end == null) R.string.d_round else R.string.d_via) +
                    " · " +
                    distance(route.km)
            )
            Txt(
                "+ " +
                    distance(route.extraKm) +
                    " · " +
                    t.num(route.extraSeconds / 60, 0) +
                    " " +
                    t(R.string.d_minutes),
                18,
                Mint,
                FontWeight.Bold,
            )
        }
    }
    MapLinks(d)
}

@Composable
internal fun MapLinks(d: DetourState) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        LinkButton("© OpenStreetMap") { d.open(OSM_SITE) }
        LinkButton("OSRM") { d.open(ROAD_SITE) }
        LinkButton(d.t(R.string.d_correct)) { d.open("https://www.openstreetmap.org/fixthemap") }
    }
}
