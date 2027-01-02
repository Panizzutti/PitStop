package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.stops.GpsStatus
import io.github.panizzutti.pitstop.stops.TripService

@Composable
fun DrivingScreen() {
    val progress = rememberProgress(LocalSummary.current.preferredTank())
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 10.dp)
    ) {
        Dashboard(progress, expanded = true)
    }
}

@Composable
private fun Status(
    name: String,
    symbol: ImageVector,
    color: Color,
    modifier: Modifier,
    onClick: (() -> Unit)? = null,
) {
    BoxWithConstraints(
        modifier
            .heightIn(min = 40.dp)
            .clip(SmallRadius)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.CenterStart,
    ) {
        // Four driving controls share this row. Keep the two status labels readable even
        // on a 320 dp phone while exposing their original, complete text to TalkBack.
        if (maxWidth < 116.dp * LocalDensity.current.fontScale) {
            Column(
                Modifier.fillMaxWidth().clearAndSetSemantics { text = AnnotatedString(name) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(symbol, null, Modifier.size(15.dp), tint = color)
                    InstrumentText(name.substringBefore(" · "), 11, color, weight = FontWeight.Bold)
                }
                BasicText(
                    text = name.substringAfter(" · "),
                    style =
                        MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.ExtraBold,
                            color = color,
                            textAlign = TextAlign.Center,
                            lineHeight = TextUnit.Unspecified,
                            letterSpacing = (-.15).sp,
                        ),
                    maxLines = 2,
                    autoSize = TextAutoSize.StepBased(10.sp, 13.sp, 1.sp),
                )
            }
        } else {
            Row(
                Modifier.padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(symbol, null, Modifier.size(19.dp), tint = color)
                InstrumentText(name, 13, color, weight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun DictateUN(withMoment: Boolean, wide: Boolean = false) {
    val s = LocalUi.current.spotter
    val t = LocalLang.current
    val label = t(if (withMoment) R.string.j_voice else R.string.ps_dictate_un_number)
    Row(
        Modifier.heightIn(min = 48.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(Orange)
            .clickable(enabled = !s.writing, role = Role.Button, onClickLabel = label) {
                if (!s.quick) s.enter(quickVoice = true) else if (s.canDictate) s.listen = true
            }
            .semantics { contentDescription = label }
            .padding(horizontal = if (wide) 14.dp else 9.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Mic, null, Modifier.size(20.dp), Ink)
        InstrumentText(
            t(R.string.voice_plate),
            15,
            Ink,
            Modifier.widthIn(max = if (wide) 82.dp else 46.dp),
        )
    }
}

@Composable
private fun Indicators(
    link: Link,
    gps: GpsStatus,
    now: Long,
    expanded: Boolean,
    driving: Boolean,
) {
    val t = LocalLang.current
    val u = LocalUi.current
    val c = LocalCar.current
    val active = link.active && link.car == c.id
    val live = active && link.fresh(now) != null
    val tracking = gps.car == c.id
    val fix = tracking && gps.fresh(now)
    val obd =
        when {
            u.demo -> "OBD · DEMO"
            active && link.phase == LinkPhase.CONNECTING -> "OBD · " + t(R.string.ps_starting)
            active && link.phase == LinkPhase.STOPPING -> "OBD · " + t(R.string.ps_stopping)
            live -> "OBD · LIVE"
            active -> "OBD · " + t(R.string.ps_waiting)
            link.active -> "OBD · " + t(R.string.ps_other_car)
            else -> inactiveObdLabel()
        }
    val gpsName =
        when {
            u.demo -> "GPS · DEMO"
            gps.error -> "GPS · " + t(R.string.ps_error)
            tracking && !fix -> "GPS · " + t(R.string.ps_waiting)
            fix && gps.linked -> "GPS · REC auto"
            fix -> "GPS · REC"
            gps.car.isNotEmpty() -> "GPS · " + t(R.string.ps_other_car)
            else -> "GPS · OFF"
        }
    val states: @Composable RowScope.() -> Unit = {
        Status(
            obd,
            InstrumentSymbols.Connector,
            when {
                u.demo -> Mint
                live -> Mint
                active -> Coral
                else -> Muted
            },
            Modifier.weight(1f),
        ) {
            if (!link.active && !u.demo) u.go(Page.CONNECT) else if (!expanded) u.switch(Page.OBD)
        }
        Status(
            gpsName,
            when {
                u.demo || fix -> Icons.Rounded.GpsFixed
                tracking && !gps.error -> Icons.Rounded.GpsNotFixed
                else -> Icons.Rounded.GpsOff
            },
            when {
                gps.error -> Danger
                u.demo || fix -> Blue
                tracking -> Coral
                else -> Muted
            },
            Modifier.weight(1f),
        ) {
            u.go(Page.TRIP)
        }
    }
    val controls: @Composable RowScope.(Boolean) -> Unit = { wide ->
        DictateUN(active && !u.demo, wide)
        if (active && !u.demo) {
            Disc(Icons.Rounded.BookmarkAdd, if (live) Mint else Muted, 42, t(R.string.j_mark)) {
                u.markMoment()
            }
        }
        if (active) {
            Disc(Icons.Rounded.StopCircle, Coral, 40, t(R.string.ps_end_recording)) {
                if (link.phase != LinkPhase.STOPPING) ObdService.stop(u.app)
            }
        }
        if (expanded || driving)
            Disc(
                if (expanded) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                White,
                40,
                if (expanded) t(R.string.ps_exit_driving_view) else t(R.string.ps_driving_view),
            ) {
                if (expanded) u.back() else u.go(Page.COCKPIT)
            }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val split =
            active &&
                !u.demo &&
                maxWidth < 322.dp + 90.dp * (LocalDensity.current.fontScale - 1f).coerceIn(0f, 1f)
        Column {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                states()
                if (!split) controls(this@BoxWithConstraints.maxWidth >= 440.dp)
            }
            if (split)
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    controls(true)
                }
        }
    }
}

@Composable
private fun GearBadge(hint: GearHint, compact: Boolean) {
    val t = LocalLang.current
    val current = hint.current
    val target = hint.target?.takeIf { current != null && it != current }
    val up = current != null && target != null && target > current
    val hold = current != null && target == null && hint.hold
    val label =
        when {
            hold -> R.string.gear_keep
            target == null -> R.string.gear_label
            up -> R.string.gear_raise
            else -> R.string.gear_lower
        }
    val accent = if (target == null) Muted else if (up) Mint else Orange
    val description =
        when {
            current == null -> t(R.string.gear_unavailable)
            hold -> t(R.string.gear_maintain, current)
            target == null -> t(R.string.gear_estimated, current)
            up -> t(R.string.gear_up, current, target)
            else -> t(R.string.gear_down, current, target)
        }
    // Reserve the same space during shifts so that neither dial moves.
    Column(
        Modifier.width(if (compact) 56.dp else 66.dp)
            .height(if (compact) 76.dp else 84.dp)
            .clearAndSetSemantics { contentDescription = description }
            .clip(SmallRadius)
            .background(if (target == null) Raised else accent.copy(.10f))
            .border(1.dp, if (target == null) Line else accent.copy(.45f), SmallRadius)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        InstrumentText(t(label), 12, accent, Modifier.heightIn(max = 18.dp))
        if (current != null && target != null) {
            Row(
                Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    if (up) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                    null,
                    Modifier.size(if (compact) 21.dp else 24.dp),
                    tint = accent,
                )
                InstrumentText(target.toString(), if (compact) 30 else 34, accent)
            }
            InstrumentText(t(R.string.gear_now, current), 13, White, Modifier.heightIn(max = 18.dp))
        } else {
            InstrumentText(
                if (current == null) "—" else if (hold) "$current" else "≈ $current",
                if (compact) 25 else 30,
                if (current == null) Muted else White,
                Modifier.heightIn(max = 40.dp),
            )
        }
    }
}

@Composable
private fun Instruments(
    speed: Double?,
    fromGps: Boolean,
    rpm: Double?,
    compact: Boolean,
    gear: GearHint?,
) {
    val c = LocalCar.current
    val t = LocalLang.current
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        Dial(
            t.plain(speed?.div(c.units.km), 0).ifBlank { "—" },
            c.units.distance + "/h" + if (fromGps) " · GPS" else "",
            speed?.div(240)?.toFloat(),
            Mint,
            false,
            compact,
        )
        if (gear != null) GearBadge(gear, compact)
        Dial(
            t.plain(rpm, 0).ifBlank { "—" },
            t(R.string.ps_rpm),
            rpm?.div(6000)?.toFloat(),
            Blue,
            true,
            compact,
        )
    }
}

@Composable
private fun FlowCard(fuel: LiveFuel?, rangeKm: Double?, compact: Boolean, totals: TripTotals) {
    val t = LocalLang.current
    val units = LocalCar.current.units
    val source =
        when {
            fuel == null -> t(R.string.ps_fuel_flow)
            fuel.estimated -> t(R.string.ps_estimate)
            else -> t(R.string.ps_ecu_flow)
        }
    Column(
        Modifier.fillMaxWidth()
            .clip(SmallRadius)
            .background(Brush.horizontalGradient(listOf(Color(0xFF103335), Color(0xFF112734)))),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        InstrumentRow(
            Modifier.padding(horizontal = 4.dp, vertical = if (compact) 6.dp else 10.dp)
        ) {
            val size = if (compact) 26 else 29
            Readout(
                source,
                t.num(fuel?.litersPerHour?.div(units.liters), 2, true),
                units.volume + "/h",
                Mint,
                size,
                1.15f,
                symbol = Sensor.RATE.icon,
                tint = Mint,
            )
            Readout(
                (if (fuel?.estimated == true) "≈ " else "") + units.efficiency,
                t.num(fuel?.efficiency(units), 1, true),
                size = size,
                weight = .9f,
                symbol = InstrumentSymbols.Road,
            )
            Readout(
                t(R.string.ps_range),
                t.num(rangeKm?.div(units.km), 0),
                units.distance,
                White,
                size,
                weight = 1.1f,
                symbol = Icons.Rounded.Flag,
                tint = Blue,
            )
        }
        HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = Line)
        UsageLine(totals, compact)
    }
}

// Range and the fuel bar must refer to the same tank. A single level PID
// cannot tell us which tank it represents on a dual-fuel vehicle.
internal data class DashboardTank(
    val capacity: Double?,
    val measured: Double?,
    val left: Double?,
    val rangeKm: Double?,
)

internal fun FuelProgress.dashboardTank(capacityL: Double?, percent: Double?): DashboardTank {
    val capacity = (tankCapacityL ?: capacityL)?.takeIf { it > 0 && it.isFinite() }
    val measured = percent?.takeIf { it in 0.0..100.0 }
    val left = if (measured == null) remainingL else capacity?.let { it * measured / 100 }
    val rate = forecastL100?.takeIf { it > 0 }
    return DashboardTank(
        capacity,
        measured,
        left,
        if (rate == null) null else left?.times(100)?.div(rate),
    )
}

@Composable
private fun TankReadings(
    p: FuelProgress,
    tank: DashboardTank,
    compact: Boolean,
    parked: Boolean = false,
) {
    val t = LocalLang.current
    val u = LocalUi.current
    val c = LocalCar.current
    val units = c.units
    val (capacity, measured, left) = tank
    if (p.full == null && p.lastLevel == null && measured == null) return
    val fraction =
        measured?.div(100) ?: left?.let { l -> capacity?.takeIf { it > 0 }?.let { l / it } }
    val value =
        when {
            left != null -> t.num(left / units.liters, 1)
            measured != null -> t.num(measured, 0)
            else -> "—"
        }
    val suffix = if (left == null && measured != null) "%" else units.volume
    Column(
        Modifier.fillMaxWidth()
            .clip(SmallRadius)
            .background(Panel)
            .clickable { u.go(Page.TRIP) }
            .padding(horizontal = 7.dp, vertical = if (compact) 6.dp else 10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        InstrumentRow {
            Readout(
                t(R.string.ps_since_full),
                t.num(p.distance?.div(units.km), 1),
                units.distance,
                symbol = Icons.Rounded.Route,
            )
            Readout(
                if (p.estimated()) t(R.string.ps_used_1) else t(R.string.ps_used_2),
                t.num(p.usedL?.div(units.liters), 2),
                units.volume,
                symbol = Icons.Rounded.WaterDrop,
            )
            val label =
                when {
                    measured != null && left != null ->
                        t(R.string.ps_tank) + " " + t.num(measured, 0) + "%"
                    measured != null -> t(R.string.ps_level)
                    else -> t(R.string.ps_left)
                }
            Readout(
                label,
                value,
                suffix,
                Mint,
                if (parked) 21 else 24,
                symbol = Icons.Rounded.LocalGasStation,
                tint = Mint,
            )
        }
        if (parked && p.lastLevel != null) {
            Box(Modifier.padding(horizontal = 7.dp)) { TankBalance(p) }
        } else if (fraction != null) TankScale(fraction, Modifier.padding(horizontal = 7.dp))
    }
}

@Composable
internal fun EngineReadings(r: Reading?, compact: Boolean) {
    val t = LocalLang.current
    InstrumentRow(Modifier.padding(vertical = if (compact) 3.dp else 5.dp)) {
        Readout(
            t(R.string.ps_coolant),
            t.num(r?.coolant, 0),
            "°C",
            Blue,
            symbol = Sensor.TEMP.icon,
            tint = Blue,
        )
        Readout(t(R.string.ps_oil), t.num(r?.oil, 0), "°C", symbol = Sensor.OIL.icon)
        Readout(
            t(R.string.ps_battery),
            t.num(r?.volts, 1, true),
            "V",
            symbol = Sensor.VOLT.icon,
        )
        Readout(t(R.string.ps_load), t.num(r?.load, 0), "%", symbol = Sensor.LOAD.icon)
    }
}

@Composable
private fun FilterReadings(point: Reading?, compact: Boolean) {
    val t = LocalLang.current
    val u = LocalUi.current
    val units = LocalCar.current.units
    val f = point?.filter
    val regenerating = f?.running == true || f?.requested == true
    val state =
        when {
            f?.running == true -> t(R.string.ps_regenerating)
            f?.requested == true -> t(R.string.ps_requested)
            f?.running == false -> t(R.string.ps_regen_off)
            f == null -> t(R.string.ps_no_data)
            else -> t(R.string.ps_details)
        }
    Column(
        Modifier.fillMaxWidth()
            .clip(SmallRadius)
            .background(if (regenerating) Coral.copy(alpha = .12f) else Panel)
            .then(
                if (regenerating) Modifier.border(1.dp, Coral.copy(.65f), SmallRadius) else Modifier
            )
            .clickable { u.go(Page.FILTER) }
            .heightIn(min = 44.dp)
            .padding(horizontal = 8.dp, vertical = if (compact) 5.dp else 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(
                InstrumentSymbols.Filter,
                null,
                Modifier.size(21.dp),
                tint = if (regenerating) Coral else Muted,
            )
            BoxWithConstraints(Modifier.weight(1f)) {
                val narrow = maxWidth < 218.dp * LocalDensity.current.fontScale
                val title =
                    @Composable { modifier: Modifier ->
                        InstrumentText(
                            t(R.string.ps_dpf_soot),
                            14,
                            White,
                            modifier,
                            align = TextAlign.Start,
                        )
                    }
                val status =
                    @Composable { modifier: Modifier ->
                        InstrumentText(
                            state,
                            if (regenerating) 14 else 12,
                            if (regenerating) Coral else Muted,
                            modifier,
                            FontWeight.Bold,
                            if (narrow) TextAlign.Start else TextAlign.End,
                        )
                    }
                if (narrow)
                    Column {
                        title(Modifier)
                        status(Modifier)
                    }
                else
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        title(Modifier.weight(1f))
                        status(Modifier.weight(1.13f))
                    }
            }
            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(17.dp), tint = Muted)
        }
        if (f != null)
            InstrumentRow {
                val density = f.closedGL ?: f.openGL
                Readout(
                    t(R.string.ps_soot),
                    t.num(f.sootG ?: density, 1),
                    if (f.sootG == null && density != null) "g/L" else "g",
                    if (regenerating) Coral else White,
                    20,
                )
                Readout(t(R.string.ps_pressure), t.num(f.pressureMbar, 1), "mbar", size = 20)
                Readout(
                    t(R.string.ps_last_regen),
                    t.num(f.sinceKm?.div(units.km), 0),
                    units.distance,
                    size = 20,
                )
            }
    }
}

@Composable
private fun Mileage(p: FuelProgress, r: Reading?, drive: Drive?) {
    val t = LocalLang.current
    val c = LocalCar.current
    val u = LocalUi.current
    val km = r?.odometer ?: p.odoKm ?: LocalSummary.current.km
    val codes = drive?.codes
    Row(
        Modifier.fillMaxWidth()
            .clip(SmallRadius)
            .clickable { u.go(Page.TRIP) }
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Icons.Rounded.Route, null, Modifier.size(18.dp), tint = Muted)
        InstrumentText(
            (if (r?.odometer == null && p.extraKm > 0) "≈ " else "") +
                t.num(km?.div(c.units.km), 0) +
                " " +
                c.units.distance,
            15,
            White,
            Modifier.weight(1f),
            align = TextAlign.Start,
        )
        if (r?.mil == true) InstrumentText("MIL", 13, Coral)
        if (codes != null)
            InstrumentText(
                codes.size.toString() + " DTC",
                13,
                if (codes.isEmpty()) Muted else Coral,
            )
    }
}

@Composable
private fun TripStats(
    point: Reading?,
    km: Double?,
    trip: Burn,
    completeDistance: Boolean,
    compact: Boolean,
) {
    val t = LocalLang.current
    val c = LocalCar.current
    val u = c.units
    val heat = point.exhaustPair()
    val mean =
        if (
            completeDistance &&
                !trip.partial &&
                trip.liters != null &&
                trip.liters > 0 &&
                km != null &&
                km >= .1
        )
            u.efficiency(km, trip.liters)
        else null
    InstrumentRow(
        Modifier.clip(SmallRadius)
            .background(Panel)
            .padding(vertical = if (compact) 5.dp else 9.dp, horizontal = 4.dp),
        minWidth = if (compact) 510.dp else 276.dp,
    ) {
        Readout(t(R.string.ps_trip_1), t.num(km?.div(u.km), 1), u.distance)
        Readout(t(R.string.ps_trip_avg), t.num(mean, 1), u.efficiency, weight = 1.3f)
        if (compact) {
            Readout(t(R.string.ps_intake), t.num(point?.intake, 0), "°C")
            Readout(heat.input.name(t), heat.input.display(t, point, u), "°C")
            Readout(heat.output.name(t), heat.output.display(t, point, u), "°C")
        }
    }
    if (!compact) {
        InstrumentRow(Modifier.padding(vertical = 4.dp)) {
            Readout(t(R.string.ps_intake), t.num(point?.intake, 0), "°C")
            Readout(t(R.string.ps_throttle), t.num(point?.throttle, 0), "%")
            Readout(heat.input.name(t), heat.input.display(t, point, u), "°C")
            Readout(heat.output.name(t), heat.output.display(t, point, u), "°C")
        }
    }
}

@Composable
private fun Parked(p: FuelProgress, totals: TripTotals) {
    val u = LocalUi.current
    val c = LocalCar.current
    val s = LocalSummary.current
    val t = LocalLang.current
    val v = c.units
    val forecast = p.forecastL100
    val tank = p.dashboardTank(c.capacityFor(s.preferredTank()), null)
    val range = tank.rangeKm
    Column(
        Modifier.fillMaxWidth()
            .clip(SmallRadius)
            .background(Brush.horizontalGradient(listOf(Color(0xFF103335), Panel)))
            .clickable { u.go(Page.TRIP) }
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1.35f)) {
                InstrumentLabel(t(R.string.ps_odometer), Icons.Rounded.Route, Muted, 13)
                InstrumentText(
                    (if (p.extraKm > 0) "≈ " else "") +
                        t.num((p.odoKm ?: s.km)?.div(v.km), 0) +
                        " " +
                        v.distance,
                    27,
                    White,
                )
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                if (range != null) {
                    val short = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.1f
                    InstrumentLabel(
                        t(if (short) R.string.ps_range else R.string.ps_est_range),
                        Icons.Rounded.Flag,
                        Blue,
                        13,
                    )
                    InstrumentText(t.num(range / v.km, 0) + " " + v.distance, 27, Mint)
                } else {
                    InstrumentLabel(t(R.string.ps_average), InstrumentSymbols.Road, Muted, 13)
                    InstrumentText(
                        t.num(forecast?.let { v.efficiency(100.0, it) }, 1) + " " + v.efficiency,
                        23,
                        Mint,
                    )
                }
            }
        }
        if (p.full == null && p.lastLevel == null)
            Hint(t(R.string.ps_record_a_full_tank_or_the_level))
        else if (p.gap || p.usedL == null) Hint(p.explain(t))
    }
    if (
        totals.trip.liters != null ||
            totals.today.liters != null ||
            s.records.any { it.source != "ODO" }
    )
        UsageLine(totals, compact = false, driving = false)
    if (p.full != null || p.lastLevel != null) TankReadings(p, tank, false, parked = true)
}

@Composable
internal fun Dashboard(progress: FuelProgress, expanded: Boolean = false) {
    val t = LocalLang.current
    val c = LocalCar.current
    val u = LocalUi.current
    val s = LocalSummary.current
    val link = if (u.demo) Link() else u.link
    val gps = if (u.demo) GpsStatus() else u.gps
    val drive = s.drives.firstOrNull()
    val ours = link.car == c.id
    val tracking = gps.car == c.id
    val driving = u.demo || (ours && link.active) || tracking
    val gpsOnly = tracking && !(ours && link.active) && !u.demo
    val now = dashboardClock().now
    val point =
        when {
            u.demo -> drive?.samples?.getOrNull(38)?.copy(motion = Motion(8.7, 8.7, .54))
            ours -> link.fresh(now)
            else -> null
        }
    val fallback = gps.speed?.takeIf { tracking && gps.fresh(now) }
    val speed = point?.speed ?: fallback
    val gear =
        when {
            u.demo -> GearHint(current = 4, target = 5)
            !ours || link.phase != LinkPhase.READING -> null
            point?.speed == null || point.rpm == null -> link.gear?.let { GearHint() }
            else -> link.gear?.fresh(now)
        }
    val fuel = liveFuel(point?.rate, speed, progress.forecastL100)
    val tank =
        progress.dashboardTank(
            c.capacityFor(s.preferredTank()),
            point?.tank?.takeUnless { s.multiTank },
        )
    val motion = point?.motion ?: if (tracking) Motion(gps.km) else null
    val extra = if (point == null) 0.0 else link.litersWithoutDistance
    val totals =
        rememberTotals(s, link, gps, point, motion, extra, progress.forecastL100, now, driving)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wide = maxWidth >= 540.dp && driving
        val compact = wide || maxWidth <= 302.dp
        val gap = if (compact) 5.dp else 8.dp
        Column(
            Modifier.fillMaxWidth()
                .then(
                    if (expanded) Modifier
                    else Modifier.clip(Radius).background(Deep).border(1.dp, Line, Radius)
                )
                .padding(
                    horizontal = if (expanded) 0.dp else 9.dp,
                    vertical = if (compact) 4.dp else 8.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            Indicators(link, gps, now, expanded, driving)
            if (point?.filter?.running == true) {
                Row(
                    Modifier.fillMaxWidth()
                        .clip(SmallRadius)
                        .background(Coral.copy(alpha = .14f))
                        .clickable { u.go(Page.FILTER) }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(InstrumentSymbols.Filter, null, Modifier.size(22.dp), Coral)
                    InstrumentText(
                        t(R.string.dpf_running),
                        16,
                        Coral,
                        Modifier.weight(1f),
                        align = TextAlign.Start,
                    )
                    Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), Coral)
                }
            }
            if (!link.active && !u.demo) AdapterShortcut()
            if (ours && link.phase !in listOf(LinkPhase.IDLE, LinkPhase.READING, LinkPhase.DONE))
                Hint(phaseText(link.phase, t), if (link.active) Muted else Coral)
            if (link.active && !ours)
                Hint(
                    t(R.string.ps_recording_another_vehicle),
                    Coral,
                )
            if (gps.error)
                Hint(
                    t(R.string.ps_gps_did_not_start_or_lost_access),
                    Coral,
                    Modifier.clickable { u.go(Page.TRIP) },
                )
            if (gpsOnly) {
                val units = c.units
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Dial(
                        t.plain(fallback?.div(units.km), 0).ifBlank { "—" },
                        units.distance + "/h · GPS",
                        fallback?.div(240)?.toFloat(),
                        Mint,
                        false,
                        compact,
                    )
                    Column(
                        Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        InstrumentLabel(t(R.string.ps_gps_trip), Icons.Rounded.Route, Blue, 14)
                        InstrumentText(
                            t.num(gps.km / units.km, 2, true) + " " + units.distance,
                            29,
                            White,
                        )
                        InstrumentText(
                            if (gps.fresh(now)) t(R.string.ps_recording)
                            else t(R.string.ps_waiting_for_gps_1),
                            13,
                            Muted,
                        )
                    }
                }
                FlowCard(fuel, tank.rangeKm, compact, totals)
                if (progress.full != null || progress.lastLevel != null)
                    TankReadings(progress, tank, compact)
                Mileage(progress, null, null)
                Secondary(
                    t(R.string.ps_stop_gps),
                    Icons.Rounded.StopCircle,
                    Modifier.fillMaxWidth(),
                    Coral,
                ) {
                    TripService.stop(u.app)
                }
            } else if (driving) {
                val liveDrive = if (u.demo) drive else link.drive.takeIf { ours && link.active }
                if (wide) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(gap),
                        ) {
                            Instruments(
                                speed,
                                point?.speed == null && fallback != null,
                                point?.rpm,
                                true,
                                gear,
                            )
                            FlowCard(fuel, tank.rangeKm, true, totals)
                            Mileage(progress, point, liveDrive)
                        }
                        Column(
                            Modifier.weight(1.05f),
                            verticalArrangement = Arrangement.spacedBy(gap),
                        ) {
                            TankReadings(progress, tank, true)
                            EngineReadings(point, true)
                            FilterReadings(point, true)
                        }
                    }
                } else {
                    Instruments(
                        speed,
                        point?.speed == null && fallback != null,
                        point?.rpm,
                        compact,
                        gear,
                    )
                    FlowCard(fuel, tank.rangeKm, compact, totals)
                    TankReadings(progress, tank, compact)
                    FilterReadings(point, compact)
                    EngineReadings(point, compact)
                    Mileage(progress, point, liveDrive)
                }
                if (expanded)
                    TripStats(
                        point,
                        totals.trip.km.takeIf { it > 0 } ?: motion?.km,
                        totals.trip,
                        extra == 0.0,
                        wide,
                    )
            } else Parked(progress, totals)
            if (driving && speed != null && speed >= 5 && fuel == null)
                Hint(
                    t(R.string.ps_set_your_average_consumption_in_the_garage),
                    Muted,
                    Modifier.clickable { u.go(Page.GARAGE) },
                )
        }
    }
}
