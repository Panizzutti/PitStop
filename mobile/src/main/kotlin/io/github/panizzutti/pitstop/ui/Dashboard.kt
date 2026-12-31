package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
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
    val spotter = LocalUi.current.spotter
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 10.dp)
        ) {
            Dashboard(progress, expanded = true)
        }
        if (spotter.quick) PlateQuick(spotter, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun Status(
    name: String,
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
        if (maxWidth < 104.dp * LocalDensity.current.fontScale) {
            Column(
                Modifier.fillMaxWidth().clearAndSetSemantics { text = AnnotatedString(name) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(6.dp).background(color, CircleShape))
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
                Box(Modifier.size(8.dp).background(color, CircleShape))
                InstrumentText(name, 13, color, weight = FontWeight.Bold)
            }
        }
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
            else -> "OBD · OFF"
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
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Status(
            obd,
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
                gps.error -> Danger
                u.demo || fix -> Blue
                tracking -> Coral
                else -> Muted
            },
            Modifier.weight(1f),
        ) {
            u.go(Page.TRIP)
        }
        if (active && !u.demo) {
            Disc(Icons.Rounded.BookmarkAdd, if (live) Mint else Muted, 42, t(R.string.j_mark)) {
                u.markMoment()
            }
        }
        if (expanded) {
            Disc(
                Icons.Rounded.Mic,
                Mint,
                42,
                t(if (active && !u.demo) R.string.j_voice else R.string.ps_dictate_un_number),
            ) {
                if (!u.spotter.quick) u.spotter.enter(quickVoice = true)
                else if (u.spotter.canDictate) u.spotter.listen = true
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
}

@Composable
private fun Instruments(speed: Double?, fromGps: Boolean, rpm: Double?, compact: Boolean) {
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
private fun FlowCard(fuel: LiveFuel?, trip: TripFuel?, compact: Boolean) {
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
        Row(
            Modifier.fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = if (compact) 6.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val size = if (compact) 23 else 26
            Readout(
                source,
                t.num(fuel?.litersPerHour?.div(units.liters), 2, true),
                units.volume + "/h",
                Mint,
                size,
                1.15f,
            )
            Readout(units.efficiency, t.num(fuel?.efficiency(units), 1, true), size = size)
            Readout(
                if (trip?.estimated == true) t(R.string.ps_trip_est) else t(R.string.ps_trip),
                t.num(trip?.liters?.div(units.liters), 2, true),
                units.volume,
                White,
                size,
            )
        }
    }
}

@Composable
private fun TankReadings(
    p: FuelProgress,
    point: Reading?,
    compact: Boolean,
    parked: Boolean = false,
) {
    val t = LocalLang.current
    val u = LocalUi.current
    val c = LocalCar.current
    val summary = LocalSummary.current
    val units = c.units
    val capacity = p.tankCapacityL ?: c.capacityFor(summary.preferredTank())
    val measured = point?.tank?.takeUnless { summary.multiTank }
    val left = if (capacity != null && measured != null) capacity * measured / 100 else p.remainingL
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
        Row(Modifier.fillMaxWidth()) {
            Readout(
                t(R.string.ps_since_full),
                t.num(p.distance?.div(units.km), 1),
                units.distance,
            )
            Readout(
                if (p.estimated()) t(R.string.ps_used_1) else t(R.string.ps_used_2),
                t.num(p.usedL?.div(units.liters), 2),
                units.volume,
            )
            val label =
                when {
                    measured != null && left != null ->
                        t(R.string.ps_tank) + " " + t.num(measured, 0) + "%"
                    measured != null -> t(R.string.ps_level)
                    else -> t(R.string.ps_left)
                }
            Readout(label, value, suffix, Mint)
        }
        if (parked && p.lastLevel != null) {
            Box(Modifier.padding(horizontal = 7.dp)) { TankBalance(p) }
        } else if (fraction != null) TankScale(fraction, Modifier.padding(horizontal = 7.dp))
    }
}

@Composable
internal fun EngineReadings(r: Reading?, compact: Boolean) {
    val t = LocalLang.current
    Row(Modifier.fillMaxWidth().padding(vertical = if (compact) 3.dp else 5.dp)) {
        Readout(t(R.string.ps_coolant), t.num(r?.coolant, 0), "°C", Blue)
        Readout(t(R.string.ps_oil), t.num(r?.oil, 0), "°C")
        Readout(t(R.string.ps_battery), t.num(r?.volts, 1, true), "V")
        Readout(t(R.string.ps_load), t.num(r?.load, 0), "%")
    }
}

@Composable
private fun FilterReadings(point: Reading?, compact: Boolean) {
    val t = LocalLang.current
    val u = LocalUi.current
    val units = LocalCar.current.units
    val f = point?.filter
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
            .background(Panel)
            .clickable { u.go(Page.FILTER) }
            .padding(horizontal = 8.dp, vertical = if (compact) 5.dp else 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(Icons.Rounded.Grain, null, Modifier.size(18.dp), tint = Coral)
            InstrumentText(
                t(R.string.ps_dpf_soot),
                14,
                White,
                Modifier.weight(1f),
                align = TextAlign.Start,
            )
            InstrumentText(
                state,
                12,
                if (f?.running == true || f?.requested == true) Coral else Muted,
                Modifier.weight(1f),
                FontWeight.Bold,
                TextAlign.End,
            )
            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(17.dp), tint = Muted)
        }
        Row(Modifier.fillMaxWidth()) {
            val density = f?.closedGL ?: f?.openGL
            Readout(
                t(R.string.ps_soot),
                t.num(f?.sootG ?: density, 1),
                if (f?.sootG == null && density != null) "g/L" else "g",
                Coral,
                20,
            )
            Readout(t(R.string.ps_pressure), t.num(f?.pressureMbar, 1), "mbar", size = 20)
            Readout(
                t(R.string.ps_last_regen),
                t.num(f?.sinceKm?.div(units.km), 0),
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
    p: FuelProgress,
    point: Reading?,
    km: Double?,
    trip: TripFuel?,
    compact: Boolean,
) {
    val t = LocalLang.current
    val c = LocalCar.current
    val u = c.units
    val rate = p.forecastL100
    val tank = if (LocalSummary.current.multiTank) null else point?.tank
    val left = if (tank != null && c.capacityL != null) c.capacityL * tank / 100 else p.remainingL
    val range = if (rate != null && rate > 0) left?.times(100)?.div(rate) else null
    val mean =
        if (trip != null && trip.liters > 0 && km != null && km >= .1) u.efficiency(km, trip.liters)
        else null
    Row(
        Modifier.fillMaxWidth()
            .clip(SmallRadius)
            .background(Panel)
            .padding(vertical = if (compact) 5.dp else 9.dp, horizontal = 4.dp)
    ) {
        Readout(t(R.string.ps_trip_1), t.num(km?.div(u.km), 1), u.distance)
        Readout(t(R.string.ps_trip_avg), t.num(mean, 1), u.efficiency, weight = 1.3f)
        Readout(t(R.string.ps_range), t.num(range?.div(u.km), 0), u.distance)
        if (compact) {
            Readout(t(R.string.ps_intake), t.num(point?.intake, 0), "°C")
            Readout(t(R.string.filter_in), t.num(point?.filter?.inletC, 0), "°C")
            Readout(t(R.string.filter_out), t.num(point?.filter?.outletC, 0), "°C")
        }
    }
    if (!compact) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Readout(t(R.string.ps_intake), t.num(point?.intake, 0), "°C")
            Readout(t(R.string.ps_throttle), t.num(point?.throttle, 0), "%")
            Readout(t(R.string.filter_in), t.num(point?.filter?.inletC, 0), "°C")
            Readout(t(R.string.filter_out), t.num(point?.filter?.outletC, 0), "°C")
        }
    }
}

@Composable
private fun Parked(p: FuelProgress) {
    val u = LocalUi.current
    val c = LocalCar.current
    val s = LocalSummary.current
    val t = LocalLang.current
    val v = c.units
    val forecast = p.forecastL100
    val range =
        if (forecast != null && forecast > 0) p.remainingL?.times(100)?.div(forecast) else null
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
                InstrumentText(
                    t(R.string.ps_odometer),
                    13,
                    Muted,
                    weight = FontWeight.Bold,
                )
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
                    InstrumentText(
                        t(R.string.ps_est_range),
                        13,
                        Muted,
                        weight = FontWeight.Bold,
                    )
                    InstrumentText(t.num(range / v.km, 0) + " " + v.distance, 27, Mint)
                } else {
                    InstrumentText(
                        t(R.string.ps_average),
                        13,
                        Muted,
                        weight = FontWeight.Bold,
                    )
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
    if (p.full != null || p.lastLevel != null) TankReadings(p, null, false, parked = true)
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
    val fuel = liveFuel(point?.rate, speed, progress.forecastL100)
    val motion = point?.motion ?: if (tracking) Motion(gps.km) else null
    val extra = if (point == null) 0.0 else link.litersWithoutDistance
    val trip =
        motion?.used(progress.forecastL100, extra)
            ?: if (motion == Motion() && point?.rate != null) TripFuel(0.0, false) else null
    val view = LocalView.current
    val keepAwake = !u.demo && driving
    DisposableEffect(view, keepAwake) {
        val old = view.keepScreenOn
        if (keepAwake) view.keepScreenOn = true
        onDispose { if (keepAwake) view.keepScreenOn = old }
    }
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
                        InstrumentText(t(R.string.ps_gps_trip), 14, Blue)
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
                FlowCard(fuel, trip, compact)
                if (progress.full != null || progress.lastLevel != null)
                    TankReadings(progress, null, compact)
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
                            )
                            FlowCard(fuel, trip, true)
                            Mileage(progress, point, liveDrive)
                        }
                        Column(
                            Modifier.weight(1.05f),
                            verticalArrangement = Arrangement.spacedBy(gap),
                        ) {
                            TankReadings(progress, point, true)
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
                    )
                    FlowCard(fuel, trip, compact)
                    TankReadings(progress, point, compact)
                    EngineReadings(point, compact)
                    FilterReadings(point, compact)
                    Mileage(progress, point, liveDrive)
                }
                if (expanded)
                    TripStats(progress, point, motion?.km, trip.takeIf { extra == 0.0 }, wide)
            } else Parked(progress)
            if (driving && speed != null && speed >= 5 && fuel == null)
                Hint(
                    t(R.string.ps_set_your_average_consumption_in_the_garage),
                    Muted,
                    Modifier.clickable { u.go(Page.GARAGE) },
                )
            if (!link.active && !u.demo)
                Primary(
                    t(R.string.ps_connect_adapter),
                    Icons.Rounded.BluetoothConnected,
                ) {
                    u.go(Page.CONNECT)
                }
        }
    }
}
