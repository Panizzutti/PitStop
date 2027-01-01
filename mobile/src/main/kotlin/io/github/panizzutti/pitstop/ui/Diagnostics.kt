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
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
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
import kotlin.math.*
import kotlinx.coroutines.*

internal enum class Sensor(
    @androidx.annotation.StringRes val titleId: Int,
    val label: String,
    val tone: Color,
    val icon: ImageVector,
    val digits: Int = 0,
    val x: Float = 0f,
    val y: Float = 0f,
    val read: (Reading) -> Double?,
) {
    ENGINE(
        R.string.ps_engine_speed,
        "rpm",
        Coral,
        Icons.AutoMirrored.Rounded.RotateRight,
        0,
        .265f,
        .52f,
        { it.rpm },
    ),
    TEMP(
        R.string.ps_coolant_1,
        "°C",
        Mint,
        InstrumentSymbols.Coolant,
        0,
        .138f,
        .763f,
        { it.coolant },
    ),
    VOLT(
        R.string.ps_ecu_voltage,
        "V",
        Blue,
        InstrumentSymbols.Battery,
        2,
        .365f,
        .642f,
        { it.volts },
    ),
    FUEL(
        R.string.ps_fuel_level,
        "%",
        Color(0xFFFFCC70),
        Icons.Rounded.LocalGasStation,
        1,
        .715f,
        .5f,
        { it.tank },
    ),
    SPEED(
        R.string.ps_speed,
        "km/h",
        White,
        Icons.Rounded.Speed,
        0,
        .466f,
        .831f,
        { it.speed },
    ),
    INTAKE(
        R.string.ps_intake_air,
        "°C",
        Color(0xFF81E4FF),
        Icons.Rounded.Air,
        0,
        .139f,
        .515f,
        { it.intake },
    ),
    ODOMETER(
        R.string.ps_odometer,
        "km",
        Mint,
        Icons.Rounded.Route,
        1,
        .49f,
        .335f,
        { it.odometer },
    ),
    LOAD(R.string.ps_engine_load, "%", Coral, Icons.Rounded.Equalizer, 1, read = { it.load }),
    THROTTLE(
        R.string.ps_throttle,
        "%",
        Blue,
        Icons.Rounded.LinearScale,
        1,
        read = { it.throttle },
    ),
    OIL(
        R.string.ps_oil_temperature,
        "°C",
        Color(0xFFFFCC70),
        InstrumentSymbols.Oil,
        read = { it.oil },
    ),
    RATE(
        R.string.ps_fuel_rate,
        "L/h",
        Mint,
        InstrumentSymbols.Flow,
        2,
        read = { it.rate },
    ),
    DPF_IN(R.string.filter_in, "°C", Coral, InstrumentSymbols.Filter, read = { it.filter?.inletC }),
    DPF_OUT(
        R.string.filter_out,
        "°C",
        Coral,
        InstrumentSymbols.Filter,
        read = { it.filter?.outletC },
    ),
    CAT_IN(
        R.string.exhaust_in,
        "°C",
        Coral,
        InstrumentSymbols.Filter,
        read = { it.filter?.preCatInC },
    ),
    CAT_OUT(
        R.string.exhaust_out,
        "°C",
        Coral,
        InstrumentSymbols.Filter,
        read = { it.filter?.preCatOutC },
    ),
    DENOX(
        R.string.exhaust_catalyst,
        "°C",
        Coral,
        InstrumentSymbols.Filter,
        read = { it.filter?.deNoxC },
    ),
    EGT1(
        R.string.exhaust_egt_1,
        "°C",
        Coral,
        InstrumentSymbols.Filter,
        read = { it.filter?.egt1C },
    ),
    EGT2(
        R.string.exhaust_egt_2,
        "°C",
        Coral,
        InstrumentSymbols.Filter,
        read = { it.filter?.egt2C },
    ),
    EGT3(
        R.string.exhaust_egt_3,
        "°C",
        Coral,
        InstrumentSymbols.Filter,
        read = { it.filter?.egt3C },
    ),
    EGT4(
        R.string.exhaust_egt_4,
        "°C",
        Coral,
        InstrumentSymbols.Filter,
        read = { it.filter?.egt4C },
    );

    fun name(t: Lang) = t(titleId)

    fun unit(u: Units) =
        when (this) {
            SPEED -> u.distance + "/h"
            ODOMETER -> u.distance
            RATE -> u.volume + "/h"
            else -> label
        }

    fun value(r: Reading?, u: Units): Double? {
        val n = r?.let(read) ?: return null
        return when (this) {
            SPEED,
            ODOMETER -> n / u.km
            RATE -> n / u.liters
            else -> n
        }
    }

    fun display(t: Lang, r: Reading?, u: Units) = t.num(value(r, u), digits, true)
}

internal fun phaseText(phase: LinkPhase, t: Lang) =
    when (phase) {
        LinkPhase.IDLE -> t(R.string.ps_disconnected)
        LinkPhase.CONNECTING -> t(R.string.ps_connecting_to_the_adapter)
        LinkPhase.READING -> t(R.string.ps_recording_1)
        LinkPhase.STOPPING -> t(R.string.ps_disconnecting)
        LinkPhase.DONE -> t(R.string.ps_session_ended)
        LinkPhase.NO_CAR -> t(R.string.ps_no_ecu_data_check_ignition_and_vehicle)
        LinkPhase.UNSUPPORTED -> t(R.string.ps_unsupported_serial_service_or_adapter)
        LinkPhase.TIMEOUT -> t(R.string.ps_no_response_check_the_adapter_and_ignition)
        LinkPhase.STORAGE -> t(R.string.ps_recording_stopped_check_storage_space)
        LinkPhase.FAILED -> t(R.string.ps_connection_lost_or_unavailable_check_the_adapter)
    }

@Composable
internal fun CarMap(point: Reading?, sensor: Sensor, pick: (Sensor) -> Unit) {
    val t = LocalLang.current
    val c = LocalCar.current
    var shell by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(Radius).background(Deep).border(1.dp, Line, Radius)) {
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1.5f)) {
            Image(
                painterResource(if (shell) R.drawable.exterior else R.drawable.cutaway),
                t(R.string.ps_illustrative_component_map),
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
            if (!shell)
                Sensor.entries
                    .filter { it.x > 0 }
                    .forEach { s ->
                        val selected = s == sensor
                        val color = s.tone
                        val label =
                            s.name(t) + " " + s.display(t, point, c.units) + " " + s.unit(c.units)
                        Box(
                            Modifier.offset(x = maxWidth * s.x - 21.dp, y = maxHeight * s.y - 21.dp)
                                .size(42.dp)
                                .clip(CircleShape)
                                .clickable { pick(s) }
                                .semantics { contentDescription = label },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected)
                                Box(
                                    Modifier.size(31.dp)
                                        .clip(CircleShape)
                                        .background(color.copy(alpha = .32f))
                                        .border(1.dp, color, CircleShape)
                                )
                            Box(
                                Modifier.size(if (selected) 19.dp else 15.dp)
                                    .clip(CircleShape)
                                    .background(Ink.copy(.93f))
                                    .border(1.5.dp, White, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    Modifier.size(if (selected) 11.dp else 7.dp)
                                        .clip(CircleShape)
                                        .background(color)
                                )
                            }
                        }
                    }
            Box(Modifier.align(Alignment.TopStart).padding(8.dp)) {
                Disc(
                    if (shell) Icons.Rounded.Layers else Icons.Rounded.LayersClear,
                    Mint,
                    40,
                    t(R.string.ps_show_or_hide_parts),
                ) {
                    shell = !shell
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().background(Panel).padding(horizontal = 15.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Disc(sensor.icon, sensor.tone, 43)
            Column(Modifier.weight(1f)) {
                Txt(sensor.name(t), 15, White, FontWeight.Bold)
                Hint(
                    if (point == null) t(R.string.ps_no_readings)
                    else if (sensor.read(point) == null) t(R.string.ps_unavailable)
                    else t.time(point.at, false)
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Txt(sensor.display(t, point, c.units), 23, sensor.tone, FontWeight.ExtraBold)
                Txt(sensor.unit(c.units), 12, Muted)
            }
        }
    }
}

@Composable
private fun SensorList(point: Reading?, sensor: Sensor, pick: (Sensor) -> Unit) {
    val t = LocalLang.current
    val c = LocalCar.current
    Tile(gap = 1, padding = 13) {
        Sensor.entries
            .filter {
                it.ordinal < Sensor.DPF_IN.ordinal || it == sensor || point?.let(it.read) != null
            }
            .forEach { s ->
                val selected = s == sensor
                Row(
                    Modifier.fillMaxWidth()
                        .clip(SmallRadius)
                        .background(if (selected) Raised else Color.Transparent)
                        .clickable { pick(s) }
                        .padding(horizontal = 9.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    Icon(s.icon, null, Modifier.size(20.dp), tint = s.tone)
                    Txt(
                        s.name(t),
                        14,
                        if (selected) s.tone else White,
                        FontWeight.SemiBold,
                        Modifier.weight(1f),
                    )
                    Txt(
                        s.display(t, point, c.units) + " " + s.unit(c.units),
                        14,
                        if (point?.let(s.read) == null) Muted else White,
                        FontWeight.Bold,
                    )
                }
            }
    }
}

@Composable
private fun Faults(drive: Drive) {
    val t = LocalLang.current
    val codes = drive.codes
    Tile {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Disc(Icons.Rounded.CarRepair, if (codes.isNullOrEmpty()) Blue else Coral)
            Column(Modifier.weight(1f)) {
                Txt(t(R.string.ps_stored_fault_codes), 16, White, FontWeight.Bold)
                Hint(
                    when {
                        codes == null -> t(R.string.ps_service_03_did_not_return_data)
                        codes.isEmpty() -> t(R.string.ps_no_codes_reported_at_start)
                        else -> t(R.string.ps_read_at_session_start)
                    }
                )
            }
        }
        if (!codes.isNullOrEmpty()) Txt(codes.joinToString("   "), 19, Coral, FontWeight.ExtraBold)
        val mil = drive.samples.last().mil
        if (mil != null)
            Hint(
                t(R.string.ps_engine_warning_light) +
                    " · " +
                    if (mil) t(R.string.ps_on) else t(R.string.ps_off),
                if (mil) Coral else Muted,
            )
    }
}

@Composable
fun Diagnostics() {
    val t = LocalLang.current
    val u = LocalUi.current
    val c = LocalCar.current
    val data = LocalSummary.current
    val link = if (u.demo) Link() else u.link
    val ours = link.car == c.id
    val now = dashboardClock().now
    val current = if (ours) link.fresh(now) else null
    val drive = data.drives.firstOrNull()
    val point = if (ours && link.active) current else drive?.samples?.lastOrNull()
    val trip = rememberProgress(data.preferredTank())
    var diagram by rememberSaveable { mutableStateOf(false) }
    var sensor by rememberSaveable { mutableStateOf(Sensor.ENGINE) }
    var showSensors by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(15.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                VehicleHeader(t(R.string.ps_diagnostics_obd_ii))
                Choose(
                    listOf(t(R.string.ps_dashboard), t(R.string.ps_car_diagram)),
                    if (diagram) 1 else 0,
                ) {
                    diagram = it == 1
                }
            }
        }
        if (!diagram) item { Dashboard(trip) }
        else
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        if (current != null) Tag("LIVE", Mint, Icons.Rounded.Sensors)
                        else if (drive != null && point != null)
                            Tag(t(R.string.ps_last_session), Blue, Icons.Rounded.History)
                        else Tag(t(R.string.ps_offline), Muted, Icons.Rounded.SensorsOff)
                        if (point != null) Txt(t.time(point.at).substringBefore('·'), 12, Muted)
                    }
                    CarMap(point, sensor) { sensor = it }
                    Hint(t(R.string.ps_tap_a_point_or_select_a_sensor))
                    if (ours && link.phase !in listOf(LinkPhase.IDLE, LinkPhase.READING))
                        Hint(phaseText(link.phase, t), Coral)
                    if (link.active && !ours)
                        Hint(
                            t(R.string.ps_recording_another_vehicle_1),
                            Coral,
                        )
                    if (!u.demo) {
                        if (link.active)
                            Secondary(
                                t(R.string.ps_end_recording),
                                Icons.Rounded.StopCircle,
                                Modifier.fillMaxWidth(),
                                Coral,
                                link.phase != LinkPhase.STOPPING,
                            ) {
                                ObdService.stop(u.app)
                            }
                        else
                            Primary(
                                t(R.string.ps_connect_adapter),
                                Icons.Rounded.BluetoothConnected,
                            ) {
                                u.go(Page.CONNECT)
                            }
                    }
                }
            }
        if (diagram || (!u.demo && !(link.active && ours))) {
            item {
                if (!diagram && point != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Caption(
                            t(R.string.ps_last_session) + " · " + t.time(point.at),
                            Blue,
                        )
                        EngineReadings(point, false)
                    }
                }
                FilterCard(point)
            }
        }
        if (drive != null) {
            item {
                val last =
                    data.drives.take(30).asReversed().mapNotNull { d ->
                        d.samples
                            .mapNotNull { sensor.value(it, c.units) }
                            .takeIf { it.isNotEmpty() }
                            ?.average()
                    }
                Tile {
                    Caption(sensor.name(t), sensor.tone)
                    if (last.size >= 2) {
                        Txt(
                            t(R.string.ps_session_averages),
                            16,
                            White,
                            FontWeight.ExtraBold,
                        )
                        LineChart(last, tone = sensor.tone)
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Hint(t(R.string.ps_min) + " " + t.num(last.min(), sensor.digits))
                            Hint(
                                t(R.string.ps_max) +
                                    " " +
                                    t.num(last.max(), sensor.digits) +
                                    " " +
                                    sensor.unit(c.units)
                            )
                        }
                    } else Hint(t(R.string.ps_compare_this_sensor_across_two_or_more))
                }
            }
            item { Faults(drive) }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TitleAction(
                    t(R.string.ps_all_sensors),
                    if (showSensors) t(R.string.ps_hide) else t(R.string.ps_show),
                ) {
                    showSensors = !showSensors
                }
                if (showSensors)
                    SensorList(point, sensor) {
                        sensor = it
                        diagram = true
                        scope.launch { listState.animateScrollToItem(1) }
                    }
            }
        }
        item { Head(t(R.string.ps_session_history)) }
        if (data.drives.isEmpty())
            item {
                Hint(t(R.string.ps_readings_are_saved_every_15_seconds_while))
            }
        items(data.drives, key = { it.id }) { d ->
            val n = d.codes?.size
            Tile(padding = 14, click = { u.go(Page.DRIVE, d.id) }) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Disc(Icons.Rounded.Timeline, if (n != null && n > 0) Coral else Mint)
                    Column(Modifier.weight(1f)) {
                        Txt(t.time(d.start), 15, White, FontWeight.Bold)
                        Hint(
                            d.source +
                                " · " +
                                duration(d) +
                                " · " +
                                t.count(R.plurals.readings, d.samples.size)
                        )
                        if (n != null && n > 0) Hint(d.codes.joinToString("  "), Coral)
                    }
                    Icon(Icons.Rounded.ChevronRight, null, tint = Muted)
                }
            }
        }
    }
}

private fun duration(d: Drive): String {
    val sec = (d.end - d.start) / 1000
    return if (sec < 60) "$sec s" else "%d:%02d min".format(sec / 60, sec % 60)
}

@Composable
fun DriveDetail(id: String) {
    val t = LocalLang.current
    val u = LocalUi.current
    val c = LocalCar.current
    val drive = LocalSummary.current.drives.find { it.id == id } ?: return
    val last = drive.samples.lastIndex.toFloat()
    val timeline = rememberSliderState(last, trackRange = 0f..last.coerceAtLeast(1f))
    val i = timeline.value.roundToInt()
    var sensor by rememberSaveable { mutableStateOf(Sensor.ENGINE) }
    var confirm by remember { mutableStateOf(false) }
    val point = drive.samples[i.coerceIn(drive.samples.indices)]
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    Column(
        Modifier.fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 20.dp)
            .padding(bottom = 34.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Caption(t.time(drive.start) + " · " + duration(drive), Mint)
        Secondary(t(R.string.j_replay), Icons.Rounded.PlayCircle, tint = Mint) {
            u.go(Page.REPLAY, drive.id)
        }
        CarMap(point, sensor) { sensor = it }
        Tile {
            val pairs =
                drive.samples.mapIndexedNotNull { j, r ->
                    sensor.value(r, c.units)?.let { j to it }
                }
            if (pairs.isNotEmpty())
                LineChart(
                    pairs.map { it.second },
                    tone = sensor.tone,
                    selected = pairs.indexOfLast { it.first <= i }.coerceAtLeast(0),
                )
            else Hint(t(R.string.ps_no_data_for_this_sensor))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Txt(t.time(point.at, false), 15, Mint, FontWeight.Bold)
                Hint((i + 1).toString() + " / " + drive.samples.size)
            }
            if (drive.samples.size > 1) Slider(timeline, { timeline.value = it })
        }
        FilterCard(point, drive.id)
        Faults(drive)
        SensorList(point, sensor) {
            sensor = it
            scope.launch { scroll.animateScrollTo(0) }
        }
        if (!u.link.active)
            Secondary(
                t(R.string.ps_delete_session),
                Icons.Rounded.Delete,
                Modifier.fillMaxWidth(),
                Danger,
            ) {
                confirm = true
            }
    }
    if (confirm)
        Confirm(
            t(R.string.ps_delete_session_1),
            t.time(drive.start),
            t(R.string.ps_delete),
            { confirm = false },
            true,
        ) {
            u.edit(t(R.string.ps_session_deleted)) { b ->
                b.copy(drives = b.drives.filterNot { it.id == id })
            }
        }
}
