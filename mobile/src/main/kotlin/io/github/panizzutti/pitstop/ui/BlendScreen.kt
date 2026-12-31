package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.core.content.edit
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.stops.*
import java.time.*
import kotlin.math.*

@Composable
private fun SplitArc(plan: Blend?, pct: Int, unit: String) {
    val t = LocalLang.current
    val part = plan?.let { it.hvo / it.amount } ?: pct * .01
    Box(Modifier.fillMaxWidth().height(166.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(158.dp)) {
            val inset = 10.dp.toPx()
            val d = size.minDimension - 2 * inset
            val top = Offset(inset, inset)
            val bounds = Size(d, d)
            val brush = Stroke(12.dp.toPx(), cap = StrokeCap.Round)
            drawArc(Line, -230f, 280f, false, top, bounds, style = brush)
            val sep = min(6f, (min(part, 1 - part) * 140).toFloat())
            val split = 280 * part.toFloat()
            if (part > 0) drawArc(Mint, -230f, split - sep, false, top, bounds, style = brush)
            if (part < 1)
                drawArc(
                    Coral,
                    -230f + split + sep,
                    280 - split - sep,
                    false,
                    top,
                    bounds,
                    style = brush,
                )
            for (i in 0..20) {
                val angle = Math.toRadians(-230.0 + i * 14)
                val dir = Offset(cos(angle).toFloat(), sin(angle).toFloat())
                drawLine(
                    if (i % 5 == 0) Muted else Line,
                    center + dir * (d * .5f - 13.dp.toPx()),
                    center + dir * (d * .5f - 10.dp.toPx()),
                    1.2.dp.toPx(),
                )
            }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Caption(t(R.string.ps_refill))
            Txt(t.num(plan?.amount, 2), 26, White, FontWeight.ExtraBold)
            Hint(unit)
        }
        Icon(
            Icons.Rounded.WaterDrop,
            null,
            Modifier.align(Alignment.BottomCenter).size(28.dp),
            tint = Mint,
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(Triple("HVO", Mint, plan?.hvo), Triple(t(R.string.ps_diesel), Coral, plan?.diesel))
            .forEach { (label, tone, value) ->
                Column(
                    Modifier.weight(1f)
                        .clip(SmallRadius)
                        .background(tone.copy(alpha = .09f))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Caption(label, tone)
                    Txt(t.num(value, 2, true) + " " + unit, 19, White, FontWeight.ExtraBold)
                }
            }
    }
}

@Composable
fun BlendScreen(id: String) {
    val c = LocalCar.current
    val u = LocalUi.current
    val t = LocalLang.current
    val s = LocalSummary.current
    val units = c.units
    val unit = units.volume
    var tank by rememberSaveable {
        mutableIntStateOf(id.toIntOrNull()?.takeIf { it in s.tanks() } ?: s.preferredTank())
    }
    val p = rememberProgress(tank)
    val ratioKey = "ratio." + c.id + "." + tank
    var pct by
        rememberSaveable(ratioKey) {
            mutableIntStateOf(
                if (u.demo) 30 else u.app.settings.getInt(ratioKey, 30).coerceIn(0, 100)
            )
        }
    var amount by rememberSaveable(tank) { mutableStateOf("") }
    var manual by rememberSaveable(tank) { mutableStateOf(false) }
    var compensate by rememberSaveable(tank) { mutableStateOf(false) }
    var left by rememberSaveable(tank) { mutableStateOf("") }
    var concentration by rememberSaveable(tank) { mutableStateOf("") }
    val calculated = p.neededL?.div(units.liters)?.takeIf { it > .0049 }
    val n = if (manual) amount.decimal() else calculated
    val plan = n?.let {
        blend(
            it,
            pct.toDouble(),
            if (compensate) left.decimal() ?: -1.0 else 0.0,
            if (compensate) concentration.decimal() ?: -1.0 else 0.0,
        )
    }
    val tooMuch =
        c.capacityL != null &&
            n != null &&
            (n + (if (compensate) left.decimal() ?: 0.0 else 0.0)) * units.liters >
                c.capacityL + .02
    var editing by rememberSaveable { mutableStateOf(false) }
    var day by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var odo by rememberSaveable { mutableStateOf("") }
    var h by rememberSaveable { mutableStateOf("") }
    var d by rememberSaveable { mutableStateOf("") }
    val preset = u.pickedBlend
    var priceH by rememberSaveable {
        mutableStateOf(t.plain(preset?.main?.amount?.times(units.liters), 4))
    }
    var priceD by rememberSaveable {
        mutableStateOf(t.plain(preset?.diesel?.amount?.times(units.liters), 4))
    }
    var station by rememberSaveable { mutableStateOf(preset?.station?.name.orEmpty()) }
    var stationId by rememberSaveable { mutableStateOf(preset?.station?.id.orEmpty()) }
    var picker by rememberSaveable { mutableStateOf(false) }
    var full by rememberSaveable { mutableStateOf(true) }
    val level =
        rememberTankEntry(!full, ((h.decimal() ?: 0.0) + (d.decimal() ?: 0.0)) * units.liters, tank)
    var error by rememberSaveable { mutableStateOf("") }
    var confirm by remember { mutableStateOf<List<Fill>?>(null) }
    var scan by remember { mutableStateOf(false) }
    fun saveRatio() {
        if (!u.demo) u.app.settings.edit { putInt(ratioKey, pct) }
    }
    androidx.activity.compose.BackHandler(editing && !picker) { editing = false }
    if (picker)
        FullDialog(t(R.string.ps_station_map), { picker = false }) {
            fun select(st: Station, offer: Offer?) {
                if (offer == null && stationId.isNotBlank() && stationId != st.id) {
                    priceH = ""
                    priceD = ""
                }
                station = st.name
                stationId = st.id
                if (c.currency == "EUR" && offer?.main != null && offer.diesel != null) {
                    priceH = t.plain(offer.main.amount * units.liters, 4)
                    priceD = t.plain(offer.diesel.amount * units.liters, 4)
                }
                picker = false
            }
            StationMap(
                initial = BOTH,
                blendRatio = pct,
                onPick = { st, _ -> select(st, null) },
                onBlend = { select(it.station, it) },
            )
        }
    if (!editing) {
        Screen(gap = 14) {
            Tanks(tank) { tank = it }
            Tile(tone = Deep) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Caption(t(R.string.ps_blend), Mint)
                    Tag(
                        if (manual) t(R.string.ps_manual) else t(R.string.ps_since_last_fill),
                        Blue,
                    )
                }
                SplitArc(plan, pct, unit)
                if (plan != null && compensate) {
                    Hint(
                        t(R.string.ps_after_refuelling) + " · " + t.num(plan.achieved, 1) + "% HVO",
                        if (plan.limited) Coral else Mint,
                    )
                    if (plan.limited)
                        Hint(
                            t(R.string.ps_this_volume_cannot_reach_the_target_the),
                            Coral,
                        )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Txt("HVO  " + pct + "%", 16, Mint, FontWeight.ExtraBold)
                    Txt(
                        t(R.string.ps_diesel) + "  " + (100 - pct) + "%",
                        16,
                        Coral,
                        FontWeight.ExtraBold,
                    )
                }
                val slider = rememberSliderState(pct.toFloat(), trackRange = 0f..100f)
                SideEffect { if (slider.value.roundToInt() != pct) slider.value = pct.toFloat() }
                Slider(
                    slider,
                    {
                        slider.value = it
                        pct = it.roundToInt()
                    },
                    onValueChangeFinished = { saveRatio() },
                    colors =
                        SliderDefaults.colors(
                            activeTrackColor = Mint,
                            inactiveTrackColor = Coral,
                            thumbColor = White,
                        ),
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton({
                        pct = max(0, pct - 1)
                        saveRatio()
                    }) {
                        Icon(Icons.Rounded.Remove, t(R.string.ps_less_hvo), tint = White)
                    }
                    Tag(
                        t(R.string.ps_reset_to_30_70),
                        Blue,
                        Icons.Rounded.RestartAlt,
                    ) {
                        pct = 30
                        saveRatio()
                    }
                    IconButton({
                        pct = min(100, pct + 1)
                        saveRatio()
                    }) {
                        Icon(Icons.Rounded.Add, t(R.string.ps_more_hvo), tint = White)
                    }
                }
            }
            Tile {
                if (p.lastLevel != null) TankBalance(p)
                if (calculated != null) {
                    Hint(p.explain(t))
                    if (p.usedL != null)
                        Hint(
                            t(R.string.ps_used) +
                                " " +
                                t.num(p.usedL.div(units.liters), 2) +
                                " " +
                                unit +
                                "  −  " +
                                t.num(p.topUps / units.liters, 2) +
                                " " +
                                unit +
                                " " +
                                t(R.string.ps_added)
                        )
                } else if (!manual) {
                    Hint(p.explain(t), Blue)
                    Hint(t(R.string.ps_enter_how_much_you_need_or_update))
                }
                Input(
                    if (manual) amount else t.plain(calculated, 2),
                    {
                        amount = it
                        manual = true
                    },
                    t(R.string.ps_volume_to_refill),
                    numeric = true,
                    suffix = unit,
                )
                if (manual && calculated != null)
                    TextButton({ manual = false }) {
                        Text(t(R.string.ps_use_calculated_volume))
                    }
                if (p.levelEstimateL != null && p.levelEstimateL > p.topUps) {
                    val v = (p.levelEstimateL - p.topUps) / units.liters
                    TextButton({
                        amount = t.plain(v, 2)
                        manual = true
                    }) {
                        Text(t(R.string.ps_from_obd_level) + " · " + t.num(v, 2) + " " + unit)
                    }
                }
                if (u.current.id.isBlank())
                    Secondary(
                        t(R.string.ps_update_mileage),
                        Icons.Rounded.Speed,
                        Modifier.fillMaxWidth(),
                    ) {
                        u.go(Page.TRIP)
                    }
                Setting(
                    t(R.string.ps_account_for_fuel_left),
                    t(R.string.ps_target_the_whole_tank_after_topping_up),
                    compensate,
                ) { v ->
                    compensate = v
                    if (v && left.isBlank()) {
                        val residual =
                            p.remainingL?.div(units.liters)
                                ?: c.capacityFor(tank)?.let { capacity ->
                                    n?.let { (capacity / units.liters - it).coerceAtLeast(0.0) }
                                }
                        left = t.plain(residual, 2)
                    }
                }
                if (compensate) {
                    Input(
                        left,
                        { left = it },
                        t(R.string.ps_remaining_fuel),
                        numeric = true,
                        suffix = unit,
                    )
                    Input(
                        concentration,
                        { concentration = it },
                        t(R.string.ps_hvo_in_remaining_fuel),
                        numeric = true,
                        suffix = "%",
                    )
                }
                if (tooMuch)
                    Hint(
                        t(R.string.ps_the_amount_exceeds_the_tank_capacity_check),
                        Coral,
                    )
                else if (plan == null && (manual || compensate))
                    Hint(
                        t(R.string.ps_enter_a_positive_volume_and_percentages_from),
                        Coral,
                    )
            }
            Primary(
                t(R.string.ps_review_fill_up),
                Icons.Rounded.LocalGasStation,
                enabled = plan != null && !tooMuch,
            ) {
                if (plan != null) {
                    h = t.plain(plan.hvo, 2)
                    d = t.plain(plan.diesel, 2)
                    odo = t.plain(p.odoKm?.div(units.km), 2)
                    editing = true
                    error = ""
                }
            }
            Secondary(
                t(R.string.ps_find_a_station),
                Icons.Rounded.Map,
                Modifier.fillMaxWidth(),
            ) {
                picker = true
            }
            if (station.isNotBlank())
                Tile(gap = 5) {
                    Caption(station, Mint)
                    val ph = priceH.decimal()
                    val pd = priceD.decimal()
                    if (ph != null && pd != null && plan != null) {
                        Hint(
                            "HVO  " +
                                t.num(ph, 3, true) +
                                "   ·   " +
                                t(R.string.ps_diesel) +
                                "  " +
                                t.num(pd, 3, true) +
                                " " +
                                t.currency(c.currency) +
                                "/" +
                                unit
                        )
                        val cost =
                            totalCents(plan.hvo, ph)?.let { hvo ->
                                totalCents(plan.diesel, pd)?.plus(hvo)
                            }
                        Txt(
                            t(R.string.ps_estimated_cost) + "  " + t.money(cost, c.currency),
                            18,
                            White,
                            FontWeight.ExtraBold,
                        )
                    }
                }
            Hint(t(R.string.ps_30_70_is_a_preference_confirm_xtl))
            ActionRow(t(R.string.j_lab), t(R.string.j_lab_link), Icons.Rounded.Insights, Mint) {
                u.go(Page.JOURNEYS, "hvo")
            }
        }
        return
    }
    Screen {
        TextButton({ editing = false }) { Text(t(R.string.ps_back_to_calculator)) }
        Caption(t(R.string.ps_what_did_you_actually_pump), Mint)
        Hint(t(R.string.ps_check_both_quantities_against_the_pump_before))
        DayField(day, t(R.string.ps_date)) { day = it }
        Input(
            odo,
            { odo = it },
            t(R.string.ps_odometer),
            numeric = true,
            suffix = units.distance,
        )
        if (!u.demo)
            Secondary(
                t(R.string.ps_scan_odometer),
                Icons.Rounded.PhotoCamera,
                Modifier.fillMaxWidth(),
            ) {
                scan = true
            }
        val curr = t.currency(c.currency)
        listOf(true, false).forEach { hv ->
            Tile {
                Caption(if (hv) "HVO" else t(R.string.ps_diesel), if (hv) Mint else Coral)
                Input(
                    if (hv) h else d,
                    { if (hv) h = it else d = it },
                    t(R.string.ps_quantity),
                    numeric = true,
                    suffix = unit,
                )
                Input(
                    if (hv) priceH else priceD,
                    { if (hv) priceH = it else priceD = it },
                    t(R.string.ps_unit_price_optional),
                    numeric = true,
                    suffix = curr + "/" + unit,
                )
            }
        }
        Input(
            station,
            {
                if (!it.trim().equals(station.trim(), true)) stationId = ""
                station = it.take(512)
            },
            t(R.string.ps_station),
        )
        LinkedStation(stationId) {
            station = it.name
            stationId = it.id
        }
        Secondary(
            t(R.string.ps_find_prices_on_map),
            Icons.Rounded.Map,
            Modifier.fillMaxWidth(),
        ) {
            picker = true
        }
        Setting(
            t(R.string.ps_full_tank),
            t(R.string.ps_close_the_interval_after_both_products),
            full,
        ) {
            full = it
        }
        if (error.isNotBlank()) Hint(error, Danger)
        TankField(level)
        Primary(
            t(R.string.ps_check_entries),
            Icons.Rounded.Check,
            enabled = !u.busy && !level.invalid,
        ) {
            val values = runCatching {
                val distance = requireNotNull(odo.decimal()) * units.km
                require(day <= LocalDate.now().toString())
                require(
                    s.fills.none {
                        (it.date < day && it.km > distance) || (it.date > day && it.km < distance)
                    }
                )
                fun number(text: String) =
                    if (text.isBlank()) null else requireNotNull(text.decimal())
                val first = number(h) ?: 0.0
                val second = number(d) ?: 0.0
                require(
                    c.capacityL == null || (first + second) * units.liters <= c.capacityL * 1.08
                )
                blendEntries(
                    c,
                    tank,
                    day,
                    distance,
                    first,
                    second,
                    number(priceH),
                    number(priceD),
                    station,
                    full,
                    stationId = stationId,
                    tankAfterL = level.afterL,
                )
            }
                .getOrNull()
            if (values == null) error = t(R.string.ps_check_date_mileage_quantities_and_prices)
            else if (
                s.fills.any { f ->
                    f.date == day &&
                        f.tank == tank &&
                        abs(f.km - values.first().km) < .01 &&
                        f.measure == "L"
                }
            )
                error = t(R.string.ps_this_stop_is_already_in_your_log)
            else confirm = values
        }
    }
    if (scan)
        ScanDialog(true, { scan = false }) { res ->
            res.forVehicle(c).odometer?.let { odo = t.plain(it) }
            scan = false
        }
    confirm?.let { entries ->
        val details =
            entries.joinToString("\n") {
                t.fuel(it.fuel) +
                    "  ·  " +
                    t.num(it.liters / units.liters, 3) +
                    " " +
                    unit +
                    (it.cents?.let { cents -> "  ·  " + t.money(cents, c.currency) } ?: "")
            }
        Confirm(
            t(R.string.ps_save_this_stop),
            details + "\n" + t.date(day) + "  ·  " + odo + " " + units.distance,
            t(R.string.ps_save),
            { confirm = null },
        ) {
            u.edit(t(R.string.ps_fill_up_saved), after = { u.switch(Page.HOME) }) { b ->
                check(
                    b.fills.none {
                        it.car == c.id &&
                            it.tank == tank &&
                            it.date == day &&
                            it.measure == "L" &&
                            abs(it.km - entries.first().km) < .01
                    }
                ) {
                    "stale"
                }
                b.copy(fills = b.fills + entries)
            }
        }
    }
}
