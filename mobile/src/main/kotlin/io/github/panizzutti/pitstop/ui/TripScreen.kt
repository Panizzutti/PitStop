package io.github.panizzutti.pitstop.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.core.content.edit
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.stops.*
import java.time.*
import kotlin.math.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.conflate

fun Summary.preferredTank(): Int = fills.lastOrNull { it.measure == "L" && it.full }?.tank ?: 1

fun Summary.tanks(): List<Int> =
    (fills.filter { it.measure == "L" }.map { it.tank } + 1).distinct().sorted()

@Composable
fun rememberProgress(tank: Int): FuelProgress {
    val u = LocalUi.current
    val c = LocalCar.current
    val s = LocalSummary.current
    // The full-tank reconciliation may cover years of history. Keep it independent of the
    // tachometer refresh rate and do incremental live recalculations off the UI thread.
    var result by remember(s, c, tank) { mutableStateOf(s.progress(c, tank)) }
    LaunchedEffect(s, c, tank, u.demo) {
        if (u.demo) return@LaunchedEffect
        snapshotFlow { u.link.takeIf { it.car == c.id } }
            .conflate()
            .collect { link ->
                val current = link?.fresh(System.currentTimeMillis())
                result =
                    withContext(Dispatchers.Default) {
                        s.progress(c, tank, current, link?.drive?.id)
                    }
                delay(1_000)
            }
    }
    return result
}

fun FuelProgress.estimated() =
    source in
        listOf(
            FuelSource.TOP_UP,
            FuelSource.LEVEL,
            FuelSource.MODEL,
            FuelSource.HYBRID,
            FuelSource.FLOW,
        )

fun FuelProgress.explain(t: Lang): String =
    when {
        lastLevel != null && remainingL != null && (gap || full == null) ->
            t(R.string.ps_level_from_a_top_up)
        gap -> t(R.string.ps_a_missed_stop_interrupted_this_tank)
        full == null -> t(R.string.ps_start_with_a_full_tank)
        else ->
            when (source) {
                FuelSource.METER -> t(R.string.ps_trip_computer)
                FuelSource.COUNTER -> t(R.string.ps_ecu_fuel_counter)
                FuelSource.TOP_UP -> t(R.string.ps_entered_tank_level)
                FuelSource.LEVEL -> t(R.string.ps_tank_level_estimate)
                FuelSource.FLOW -> t(R.string.ps_integrated_obd_flow)
                FuelSource.MODEL ->
                    if (history.isEmpty()) t(R.string.ps_initial_consumption)
                    else t(R.string.ps_learned_from_full_tanks)
                FuelSource.HYBRID -> t(R.string.ps_observed_and_estimated)
                FuelSource.EMPTY -> t(R.string.ps_waiting_for_mileage)
                FuelSource.UNKNOWN -> t(R.string.ps_add_a_consumption_rate_or_litres_used)
            }
    }

@Composable
fun Tanks(tank: Int, select: (Int) -> Unit) {
    val t = LocalLang.current
    val tanks = LocalSummary.current.tanks()
    if (tanks.size > 1)
        Choose(tanks.map { t(R.string.ps_tank_2) + it }, tanks.indexOf(tank)) {
            select(tanks[it])
        }
}

@Composable
fun AutoGpsSetting(includeRoutes: Boolean = true) {
    val u = LocalUi.current
    if (u.demo) return
    val c = LocalCar.current
    val t = LocalLang.current
    val key = TripService.key(c.id)
    var enabled by remember(key) { mutableStateOf(u.app.settings.getBoolean(key, false)) }
    var denied by rememberSaveable(key) { mutableStateOf(false) }
    fun set(value: Boolean) {
        enabled = value
        u.app.settings.edit { putBoolean(key, value) }
    }
    val grant =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            denied = !TripService.allowed(u.app)
            set(!denied)
        }
    Setting(
        t(R.string.ps_start_gps_with_obd),
        t(R.string.ps_for_this_car_start_gps_when_you),
        enabled,
    ) { value ->
        denied = false
        if (!value || TripService.allowed(u.app)) set(value)
        else grant.launch(TripService.permissions())
    }
    if (denied || (enabled && !TripService.allowed(u.app))) {
        Hint(
            t(R.string.ps_gps_needs_precise_location_and_notifications_you),
            Coral,
        )
        if (enabled)
            TextButton({ grant.launch(TripService.permissions()) }) {
                Text(t(R.string.ps_grant_access))
            }
    }
    val adapters by u.app.adapters.saved.collectAsState()
    if (
        enabled &&
            TripService.allowed(u.app) &&
            adapters[c.id]?.let { it.canResume && it.radio != null } == true
    )
        RadioGps()
    if (includeRoutes) RouteOptions()
}

@Composable
private fun GpsControl() {
    val t = LocalLang.current
    val u = LocalUi.current
    val c = LocalCar.current
    if (u.demo) return
    val gps = u.gps
    val ours = gps.car == c.id
    val active = gps.car.isNotEmpty()
    val perms = remember { TripService.permissions() }
    val now = dashboardClock().now
    var denied by rememberSaveable { mutableStateOf(false) }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            denied = !TripService.allowed(u.app)
            if (!denied) TripService.start(u.app, c.id)
        }
    Tile {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Disc(Icons.Rounded.GpsFixed, if (ours) Mint else Blue)
            Column(Modifier.weight(1f)) {
                Txt(t(R.string.ps_gps_trip), 17, White, FontWeight.Bold)
                Hint(
                    when {
                        ours && gps.fresh(now) ->
                            t.num(gps.km / c.units.km, 2) +
                                " " +
                                c.units.distance +
                                " · " +
                                if (gps.linked) t(R.string.ps_linked_to_obd)
                                else t(R.string.ps_recording_2)
                        ours -> t(R.string.ps_waiting_for_gps_1)
                        active -> t(R.string.ps_recording_another_car)
                        else -> t(R.string.ps_not_recording)
                    }
                )
            }
        }
        Hint(t(R.string.ps_start_before_leaving_and_stop_when_parked))
        if (denied || gps.error)
            Hint(
                t(R.string.ps_check_gps_precise_location_and_notification_permissions),
                Coral,
            )
        if (active)
            Secondary(
                t(R.string.ps_stop_gps),
                Icons.Rounded.StopCircle,
                Modifier.fillMaxWidth(),
                Coral,
            ) {
                TripService.stop(u.app)
            }
        else
            Secondary(
                t(R.string.ps_start_gps),
                Icons.Rounded.PlayArrow,
                Modifier.fillMaxWidth(),
                Mint,
            ) {
                denied = false
                if (TripService.allowed(u.app)) TripService.start(u.app, c.id)
                else launcher.launch(perms)
            }
        AutoGpsSetting()
    }
}

@Composable
fun TripScreen() {
    val u = LocalUi.current
    val c = LocalCar.current
    val s = LocalSummary.current
    val t = LocalLang.current
    var tank by rememberSaveable { mutableIntStateOf(s.preferredTank()) }
    val p = rememberProgress(tank)
    val unit = c.units
    val dist = unit.distance
    val vol = unit.volume
    var odo by rememberSaveable { mutableStateOf("") }
    var amount by rememberSaveable(tank, p.full?.id) { mutableStateOf("") }
    var scan by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf("") }
    var remove by remember { mutableStateOf<Drive?>(null) }
    fun km(value: Double?) = t.num(value?.div(unit.km), 1) + " " + dist
    fun volume(value: Double?) = t.num(value?.div(unit.liters), 2) + " " + vol
    Screen {
        Tanks(tank) { tank = it }
        Tile(tone = Deep) {
            Caption(p.full?.let { t.date(it.date) + "  ·  " + km(it.km) } ?: c.name, Mint)
            Row {
                Metric(
                    t(R.string.ps_travelled),
                    t.num(p.distance?.div(unit.km), 1),
                    dist,
                    Modifier.weight(1f),
                    Mint,
                    27,
                )
                Metric(
                    if (p.estimated()) t(R.string.ps_estimated_use) else t(R.string.ps_fuel_used),
                    t.num(p.usedL?.div(unit.liters), 2),
                    vol,
                    Modifier.weight(1f),
                    White,
                    27,
                )
            }
            Hint(p.explain(t), Blue)
            if (p.lastLevel != null) TankBalance(p)
            if (p.extraKm > 0)
                Hint(
                    t(R.string.ps_includes) +
                        km(p.extraKm) +
                        t(R.string.ps_from_recorded_motion_confirm_on_the_dash)
                )
            if (p.full == null || p.gap) {
                Hint(t(R.string.ps_the_next_full_tank_starts_a_fresh))
                Primary(
                    t(R.string.ps_add_a_fill_up),
                    Icons.Rounded.LocalGasStation,
                ) {
                    u.go(Page.FILL)
                }
            }
            if (p.full != null && !p.gap || p.neededL != null) {
                HorizontalDivider(color = Line)
                if (p.topUps > 0 && !p.gap) Hint(t(R.string.ps_top_ups) + "   " + volume(p.topUps))
                ActionRow(
                    t(R.string.ps_hvo_diesel),
                    t(R.string.ps_to_refill) + "  ·  " + volume(p.neededL),
                    Icons.Rounded.WaterDrop,
                    Coral,
                ) {
                    u.go(Page.BLEND, tank.toString())
                }
            }
        }
        Tile {
            Txt(t(R.string.ps_update_mileage), 17, White, FontWeight.Bold)
            if (p.odoKm != null) Hint(t(R.string.ps_current_reading) + " · " + km(p.odoKm))
            Input(
                odo,
                {
                    odo = it
                    error = ""
                },
                t(R.string.ps_odometer_now),
                numeric = true,
                suffix = dist,
            )
            if (!u.demo)
                Secondary(
                    t(R.string.ps_scan_odometer),
                    Icons.Rounded.PhotoCamera,
                    Modifier.fillMaxWidth(),
                ) {
                    scan = true
                }
            if (p.full != null && !p.gap) {
                Input(
                    amount,
                    {
                        amount = it
                        error = ""
                    },
                    t(R.string.ps_fuel_used_optional),
                    numeric = true,
                    suffix = vol,
                )
                Hint(t(R.string.ps_enter_the_trip_computers_total_since_the))
            }
            if (error.isNotBlank()) Hint(error, Danger)
            Primary(t(R.string.ps_save_reading), Icons.Rounded.Check, enabled = !u.busy) {
                val km = odo.decimal()?.times(unit.km)
                val used = amount.decimal()?.times(unit.liters)
                val floor =
                    maxOf(p.full?.km ?: 0.0, s.fills.lastOrNull()?.km ?: 0.0, p.lastKm ?: 0.0)
                if (km == null || km !in floor..429496729.5) {
                    error =
                        t(R.string.ps_check_the_odometer_minimum) +
                            t.num(floor / unit.km, 2) +
                            " " +
                            dist
                } else if (
                    amount.isNotBlank() &&
                        (used == null || used !in 0.0..1e6 || p.full == null || p.gap)
                ) {
                    error = t(R.string.ps_check_the_fuel_total)
                } else {
                    val meter =
                        if (used != null && p.full != null) FuelMeter(p.full.id, tank, used)
                        else null
                    val entry =
                        Drive(
                            car = c.id,
                            source = "ODO",
                            samples =
                                listOf(
                                    Reading(
                                        System.currentTimeMillis(),
                                        odometer = km,
                                        measured = meter,
                                    )
                                ),
                        )
                    u.edit(
                        t(R.string.ps_mileage_updated),
                        after = {
                            odo = ""
                            amount = ""
                            error = ""
                        },
                    ) { b ->
                        check(
                            meter == null ||
                                b.summary(c.id)
                                    .fills
                                    .lastOrNull { it.full && it.measure == "L" && it.tank == tank }
                                    ?.id == meter.fullId
                        ) {
                            "stale"
                        }
                        b.copy(drives = b.drives + entry)
                    }
                }
            }
        }
        GpsControl()
        Tile {
            Caption(t(R.string.ps_learning_from_fills), Mint)
            val h = p.history
            if (p.rate != null) {
                Txt(
                    t.num(unit.efficiency(100.0, p.rate), 2, true) + " " + unit.efficiency,
                    24,
                    White,
                    FontWeight.ExtraBold,
                )
            }
            if (h.isEmpty()) {
                Hint(t(R.string.ps_after_two_consecutive_full_tanks_the_measured))
                Secondary(
                    t(R.string.ps_set_starting_consumption),
                    Icons.Rounded.Tune,
                    Modifier.fillMaxWidth(),
                ) {
                    u.go(Page.CAR, c.id)
                }
            } else {
                Hint(t(R.string.ps_each_full_tank_updates_the_estimate_longer))
                if (h.size >= 2)
                    LineChart(h.takeLast(16).map { unit.efficiency(100.0, it.updatedL100) })
                Caption(t(R.string.ps_forecast_vs_actual), Blue)
                h.takeLast(6).asReversed().forEach { x ->
                    HorizontalDivider(color = Line)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Txt(
                                t.date(x.cycle.end.date) + "  ·  " + km(x.cycle.distance),
                                14,
                                White,
                                FontWeight.Bold,
                            )
                            Hint(
                                (x.predictedL?.let { volume(it) + "  →  " } ?: "") +
                                    volume(x.cycle.volume)
                            )
                        }
                        x.errorL?.let {
                            Tag((if (it > 0) "+" else "") + volume(it), if (it > 0) Coral else Mint)
                        }
                    }
                }
                Hint(t(R.string.ps_difference_actual_amount_including_top_ups_minus))
            }
        }
        val estimates = remember(s, c, tank) { s.levelIntervals(c, tank) }
        if (estimates.isNotEmpty())
            Tile {
                Caption(t(R.string.ps_from_tank_readings), Mint)
                Hint(t(R.string.ps_based_on_the_fuel_added_and_the))
                estimates.takeLast(6).asReversed().forEach { cycle ->
                    HorizontalDivider(color = Line)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Txt(t.date(cycle.end.date), 14, White, FontWeight.Bold)
                            Hint(km(cycle.distance) + "  ·  " + volume(cycle.volume))
                        }
                        Txt(
                            "≈ " + t.num(cycle.efficiency(unit), 2) + " " + unit.efficiency,
                            14,
                            Mint,
                            FontWeight.Bold,
                        )
                    }
                }
            }
        if (s.checkpoints.isNotEmpty()) {
            Caption(t(R.string.ps_mileage_history))
            Tile(gap = 4) {
                s.checkpoints.take(40).forEachIndexed { i, d ->
                    if (i > 0) HorizontalDivider(color = Line)
                    val point = d.samples.last()
                    val label =
                        if (d.source == "GPS")
                            "GPS · " +
                                km(
                                    (point.motion?.km ?: 0.0) -
                                        (d.samples.first().motion?.km ?: 0.0)
                                )
                        else
                            km(point.odometer) +
                                (point.measured?.let { " · " + volume(it.liters) } ?: "")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Txt(label, 15, White, FontWeight.Bold)
                            Hint(t.time(d.end))
                        }
                        if (d.source != "GPS" || u.gps.car != c.id)
                            IconButton({ remove = d }) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    t(R.string.ps_remove_reading),
                                    tint = Muted,
                                )
                            }
                    }
                }
            }
        }
    }
    if (scan)
        ScanDialog(true, { scan = false }) { res ->
            res.forVehicle(c).odometer?.let { odo = t.plain(it) }
            scan = false
        }
    remove?.let { d ->
        Confirm(
            t(R.string.ps_remove_reading_1),
            t.time(d.end),
            t(R.string.ps_remove_1),
            { remove = null },
            true,
        ) {
            u.edit(t(R.string.ps_reading_removed), after = {}) { b ->
                b.copy(drives = b.drives.filterNot { it.id == d.id })
            }
        }
    }
}
