package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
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
fun EngineProfile() {
    val t = LocalLang.current
    val u = LocalUi.current
    val c = LocalCar.current
    if (u.demo) return
    val key = "grandland." + c.id
    var use by remember(c.id) { mutableStateOf(u.app.settings.getBoolean(key, false)) }
    var confirming by remember { mutableStateOf(false) }
    val sessionKey = "md1Session." + c.id
    var extended by remember(c.id) { mutableStateOf(u.app.settings.getBoolean(sessionKey, false)) }
    var confirmExtended by remember { mutableStateOf(false) }
    val sootKey = "reverseSoot." + c.id
    var reversed by remember(sootKey) { mutableStateOf(u.app.settings.getBoolean(sootKey, false)) }
    fun setSession(enabled: Boolean) {
        extended = enabled
        u.app.settings.edit { putBoolean(sessionKey, enabled) }
    }
    fun save(enabled: Boolean) {
        use = enabled
        if (!enabled) setSession(false)
        u.app.settings.edit { putBoolean(key, enabled) }
    }
    Tile(gap = 5) {
        Caption(t(R.string.ps_read_only_profile), Mint)
        Setting("Grandland X · 1.5 BlueHDi", t(R.string.md1_power), use, !u.link.active) {
            if (it) confirming = true else save(false)
        }
        Hint(
            when {
                u.link.active -> t(R.string.ps_end_recording_to_change_the_profile)
                use -> t(R.string.ps_can_6a8_688_standard_readings_stay_enabled)
                else -> t(R.string.ps_standard_obd_ii_enable_only_for_this)
            }
        )
        if (use) {
            HorizontalDivider(color = Line)
            Setting(
                t(R.string.ps_extended_dpf_session),
                t(R.string.ps_try_this_if_soot_is_missing_connect),
                extended,
                !u.link.active,
            ) {
                if (it) confirmExtended = true else setSession(false)
            }
            Setting(
                t(R.string.soot_reverse_title),
                t(R.string.soot_reverse_info),
                reversed,
                !u.link.active,
            ) {
                reversed = it
                u.app.settings.edit { putBoolean(sootKey, it) }
            }
        }
    }
    if (confirmExtended)
        Confirm(
            t(R.string.ps_request_diagnostic_mode),
            t(R.string.ps_for_a_confirmed_md1cs003_only_each_connection),
            t(R.string.ps_enable),
            { confirmExtended = false },
        ) {
            setSession(true)
        }
    if (confirming)
        Confirm(
            t(R.string.ps_use_this_ecu_profile),
            t(R.string.ps_only_for_a_grandland_x_1_5),
            t(R.string.ps_enable),
            { confirming = false },
        ) {
            save(true)
        }
}

/** Section through the pipe, ceramic honeycomb and differential pressure taps. */
@Composable
private fun FilterDrawing(tone: Color) {
    Canvas(Modifier.fillMaxWidth().height(132.dp)) {
        val scale = min(size.width / 316f, size.height / 134f)
        withTransform({
            translate((size.width - 316 * scale) / 2, (size.height - 134 * scale) / 2)
            scale(scale, scale, Offset.Zero)
        }) {
            val metal =
                Brush.verticalGradient(
                    listOf(
                        Color(0xff3a5469),
                        Color(0xff98aebd),
                        Color(0xff466179),
                        Color(0xff172d43),
                        Color(0xff4c697c),
                    ),
                    42f,
                    117f,
                )
            val pipe =
                Brush.verticalGradient(
                    listOf(Line, Color(0xff7792a5), Color(0xff1a3144), Blue.copy(.35f)),
                    62f,
                    98f,
                )
            drawOval(Color.Black.copy(.35f), Offset(42f, 111f), Size(225f, 17f))
            val tubes =
                Path().apply {
                    moveTo(48f, 64f)
                    lineTo(48f, 26f)
                    quadraticTo(48f, 16f, 60f, 16f)
                    lineTo(258f, 16f)
                    quadraticTo(269f, 16f, 269f, 27f)
                    lineTo(269f, 63f)
                }
            drawPath(tubes, Blue.copy(.65f), style = Stroke(2.2f))
            drawRoundRect(Raised, Offset(135f, 7f), Size(46f, 18f), CornerRadius(5f))
            drawRoundRect(
                Blue,
                Offset(135f, 7f),
                Size(46f, 18f),
                CornerRadius(5f),
                style = Stroke(1.3f),
            )
            for (i in 0..4) drawLine(
                Blue,
                Offset(146f + i * 6, 13f),
                Offset(146f + i * 6, 19f),
                1.6f,
            )
            drawRoundRect(pipe, Offset(8f, 62f), Size(300f, 36f), CornerRadius(3f))
            for (x in listOf(14f, 42f, 265f, 297f)) drawRoundRect(
                metal,
                Offset(x, 59f),
                Size(6f, 42f),
                CornerRadius(2f),
            )
            val shape =
                Path().apply {
                    moveTo(52f, 62f)
                    lineTo(81f, 44f)
                    quadraticTo(87f, 40f, 95f, 40f)
                    lineTo(219f, 40f)
                    quadraticTo(229f, 40f, 236f, 46f)
                    lineTo(263f, 62f)
                    lineTo(263f, 98f)
                    lineTo(236f, 114f)
                    quadraticTo(229f, 120f, 219f, 120f)
                    lineTo(95f, 120f)
                    quadraticTo(87f, 120f, 81f, 116f)
                    lineTo(52f, 98f)
                    close()
                }
            drawPath(shape, metal)
            drawPath(shape, White.copy(.37f), style = Stroke(1.2f))
            for (x in listOf(90f, 219f)) {
                drawRoundRect(metal, Offset(x, 37f), Size(8f, 86f), CornerRadius(3f))
                drawRoundRect(
                    White.copy(.45f),
                    Offset(x, 37f),
                    Size(8f, 86f),
                    CornerRadius(3f),
                    style = Stroke(1f),
                )
            }
            val inset =
                Path().apply {
                    addRoundRect(RoundRect(Rect(104f, 48f, 213f, 110f), CornerRadius(5f)))
                }
            drawPath(inset, Deep)
            clipPath(inset) {
                for (j in 0..8) for (i in 0..12) {
                    val cx = 105 + i * 9.1f + (j % 2) * 4.55f
                    val cy = 49 + j * 7.9f
                    val cell = Path()
                    for (k in 0..5) {
                        val a = Math.PI * (k / 3.0 + .5)
                        val x = cx + 4.6f * cos(a).toFloat()
                        val y = cy + 4.6f * sin(a).toFloat()
                        if (k == 0) cell.moveTo(x, y) else cell.lineTo(x, y)
                    }
                    cell.close()
                    drawPath(cell, tone.copy(alpha = .52f + (j % 3) * .10f), style = Stroke(1.2f))
                    if ((i * 3 + j) % 7 == 0) drawCircle(tone.copy(.55f), 1.75f, Offset(cx, cy))
                }
            }
            drawPath(inset, White.copy(.48f), style = Stroke(1.2f))
            for (x in listOf(30f, 75f, 240f, 285f)) {
                drawLine(Mint, Offset(x - 4, 75f), Offset(x + 1, 80f), 2f)
                drawLine(Mint, Offset(x + 1, 80f), Offset(x - 4, 85f), 2f)
            }
        }
    }
}

private fun FilterReading.sootSummary(t: Lang) =
    sootG?.let { t.num(it, 2) + " g" } ?: (closedGL ?: openGL)?.let { t.num(it, 2) + " g/L" }

@Composable
fun FilterCard(point: Reading?, driveId: String = "") {
    val t = LocalLang.current
    val u = LocalUi.current
    val f = point?.filter
    val quick =
        listOfNotNull(
                f?.sootSummary(t),
                f?.pressureMbar?.let { t.num(it, 1) + " mbar" },
                f?.running?.takeIf { it }?.let { t(R.string.ps_regenerating_1) },
            )
            .joinToString("  ·  ")
    Tile(padding = 11, gap = 0, click = { u.go(Page.FILTER, driveId) }) {
        ActionRow(
            t(R.string.ps_dpf_soot),
            quick.ifBlank { t(R.string.ps_filter_readings_and_profile) },
            InstrumentSymbols.Filter,
            Coral,
        ) {
            u.go(Page.FILTER, driveId)
        }
    }
}

@Composable
private fun FilterRow(label: String, value: String, tone: Color = White) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt(label, 14, Muted, modifier = Modifier.weight(1f))
        Txt(value, 15, if (value == "—") Muted else tone, FontWeight.Bold)
    }
}

internal enum class ExhaustPair(val input: Sensor, val output: Sensor) {
    DPF(Sensor.DPF_IN, Sensor.DPF_OUT),
    PRECAT(Sensor.CAT_IN, Sensor.CAT_OUT),
    PROBES(Sensor.EGT1, Sensor.EGT2),
}

/** The dash always shows two readings from the same labelled pair. */
internal fun Reading?.exhaustPair(): ExhaustPair {
    val f = this?.filter ?: return ExhaustPair.DPF
    return when {
        f.inletC != null && f.outletC != null -> ExhaustPair.DPF
        f.preCatInC != null && f.preCatOutC != null -> ExhaustPair.PRECAT
        f.inletC != null || f.outletC != null -> ExhaustPair.DPF
        f.preCatInC != null || f.preCatOutC != null -> ExhaustPair.PRECAT
        f.egt1C != null || f.egt2C != null -> ExhaustPair.PROBES
        else -> ExhaustPair.DPF
    }
}

@Composable
private fun HeatRow(name: String, cmd: String, input: Double?, output: Double?) {
    val t = LocalLang.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1.6f)) {
            Txt(name, 14, White, FontWeight.Bold)
            Txt(cmd, 11, Muted)
        }
        InstrumentText(
            t.num(input, 0) + "°",
            20,
            if (input != null) Coral else Muted,
            Modifier.weight(1f),
        )
        Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(16.dp), tint = Muted)
        InstrumentText(
            t.num(output, 0) + "°",
            20,
            if (output != null) White else Muted,
            Modifier.weight(1f),
        )
    }
}

@Composable
private fun ExhaustTemperatures(f: FilterReading?, md1: Boolean) {
    val t = LocalLang.current
    Tile(padding = 15, gap = 9) {
        Caption(t(R.string.exhaust_heat) + " · °C", Coral)
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(1.6f))
            InstrumentText(t(R.string.ps_inlet), 12, Muted, Modifier.weight(1f))
            Spacer(Modifier.width(16.dp))
            InstrumentText(t(R.string.ps_outlet), 12, Muted, Modifier.weight(1f))
        }
        HeatRow("DPF", "01 7C", f?.inletC, f?.outletC)
        if (md1 || f?.preCatInC != null || f?.preCatOutC != null || f?.deNoxC != null) {
            HorizontalDivider(color = Line)
            HeatRow(t(R.string.exhaust_precat), "D52E · D555", f?.preCatInC, f?.preCatOutC)
            if (f?.deNoxC != null)
                FilterRow(t(R.string.exhaust_catalyst) + " · D543", t.num(f.deNoxC, 0) + " °C")
        }
        val probes = listOf(f?.egt1C, f?.egt2C, f?.egt3C, f?.egt4C)
        if (probes.any { it != null }) {
            HorizontalDivider(color = Line)
            InstrumentRow {
                probes.forEachIndexed { index, value ->
                    if (value != null)
                        Readout("EGT " + (index + 1), t.num(value, 0), "°C", size = 19)
                }
            }
        }
        Hint(t(R.string.exhaust_locations))
    }
}

@Composable
fun FilterScreen(id: String) {
    val u = LocalUi.current
    val t = LocalLang.current
    val c = LocalCar.current
    val s = LocalSummary.current
    val now = dashboardClock().now
    val live = !u.demo && id.isEmpty() && u.link.car == c.id && u.link.active
    val current = if (live) u.link.fresh(now) else null
    val drive = if (id.isEmpty()) s.drives.firstOrNull() else s.drives.find { it.id == id }
    val sample =
        if (live) current
        else drive?.samples?.lastOrNull { it.filter != null } ?: drive?.samples?.lastOrNull()
    val f = sample?.filter
    val units = c.units
    val readings = drive?.samples.orEmpty()
    val color = if (f == null) Muted else if (f.running == true) Coral else Mint
    fun label(value: Double?, unit: String, digits: Int = 1) =
        value?.let { t.num(it, digits) + " " + unit } ?: "—"
    fun km(value: Double?) = label(value?.div(units.km), units.distance)
    fun flag(b: Boolean?) =
        when (b) {
            null -> "—"
            true -> t(R.string.ps_yes)
            false -> t(R.string.answer_no)
        }
    var picked by rememberSaveable { mutableIntStateOf(0) }
    Screen {
        Tile(tone = Deep, gap = 8) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Caption("DPF  /  FAP", Coral)
                Tag(
                    if (current != null) "LIVE"
                    else if (sample == null) t(R.string.ps_offline) else t(R.string.ps_saved),
                    if (current != null) Mint else Blue,
                )
            }
            FilterDrawing(color)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val density = if (f?.sootG == null) f?.closedGL ?: f?.openGL else null
                val sootTitle =
                    when {
                        density == null -> R.string.ps_soot_mass
                        f?.closedGL != null -> R.string.ps_closed_loop_soot
                        else -> R.string.ps_open_loop_soot
                    }
                Metric(
                    t(sootTitle),
                    t.num(f?.sootG ?: density, 2),
                    if (density == null) "g" else "g/L",
                    Modifier.weight(1f),
                    Mint,
                    24,
                )
                Metric(
                    t(R.string.ps_pressure_drop),
                    t.num(f?.pressureMbar, 1),
                    "mbar",
                    Modifier.weight(1f),
                    White,
                    24,
                )
            }
            if (sample != null) {
                val source =
                    when {
                        f?.pressureMbar == null -> ""
                        f.psaPressure == true -> " · ΔP · MD1 22 D5 20"
                        else -> " · ΔP · OBD-II 01 7A"
                    }
                Hint(t.time(sample.at) + source)
            }
            if (f == null)
                Hint(
                    t(R.string.ps_no_filter_values_in_this_reading_check),
                    Coral,
                )
        }
        ExhaustTemperatures(
            f,
            !u.demo && id.isEmpty() && u.app.settings.getBoolean("grandland." + c.id, false),
        )
        if (id.isBlank())
            ActionRow(t(R.string.j_dpf), t(R.string.j_trends), Icons.Rounded.Insights, Blue) {
                u.go(Page.JOURNEYS, "trends")
            }
        if (id.isBlank() && !u.demo && u.link.car == c.id) ProfileDiagnostics(u.link)
        if (id.isBlank() && f?.sootG == null) EngineProfile()
        if (id.isBlank() && !u.demo && !u.link.active)
            Primary(t(R.string.ps_connect_adapter), Icons.Rounded.BluetoothConnected) {
                u.go(Page.CONNECT)
            }
        Tile {
            Caption(t(R.string.ps_regeneration), Blue)
            FilterRow(
                t(R.string.ps_in_progress),
                flag(f?.running),
                if (f?.running == true) Coral else White,
            )
            if (f?.active != null)
                FilterRow(
                    t(R.string.ps_type),
                    if (f.active) t(R.string.ps_active) else t(R.string.ps_passive),
                )
            FilterRow(t(R.string.ps_requested), flag(f?.requested))
            FilterRow(t(R.string.ps_authorised), flag(f?.allowed))
            HorizontalDivider(color = Line)
            FilterRow(
                t(R.string.ps_since_last_regeneration),
                km(f?.sinceKm),
                Mint,
            )
            FilterRow(t(R.string.ps_mean_last_10), km(f?.mean10Km))
            if (f?.averageKm != null) FilterRow(t(R.string.ps_obd_moving_average), km(f.averageKm))
            if (f?.averageMinutes != null)
                FilterRow(
                    t(R.string.ps_average_interval),
                    label(f.averageMinutes, "min", 0),
                )
            if (f?.threshold != null) {
                FilterRow(
                    t(R.string.ps_trigger_progress),
                    label(f.threshold, "%"),
                )
                Hint(t(R.string.ps_the_trigger_may_depend_on_distance_or))
            }
        }
        Tile {
            Caption(t(R.string.ps_filter_readings), Coral)
            FilterRow(t(R.string.ps_open_loop_soot), label(f?.openGL, "g/L", 3))
            FilterRow(
                t(R.string.ps_closed_loop_soot),
                label(f?.closedGL, "g/L", 3),
            )
            FilterRow(t(R.string.ps_ash_clogging), label(f?.ashPercent, "%"))
            if (f?.sootLittleEndian != null)
                FilterRow(
                    t(R.string.soot_order) + " · D526",
                    if (f.sootLittleEndian) "LE" else "BE",
                )
            if (!u.demo && !live && f?.sootG != null && f.sootLittleEndian == null)
                Hint(t(R.string.md1_old), Coral)
            Hint(t(R.string.ps_a_dash_means_no_supported_valid_reading))
            if (!u.demo && f?.sootG != null) Hint(t(R.string.md1_compare))
        }
        if (readings.any { it.filter != null }) {
            val series =
                listOf(
                        Triple(t(R.string.ps_soot), "g", { x: FilterReading -> x.sootG }),
                        Triple("ΔP", "mbar", { x: FilterReading -> x.pressureMbar }),
                        Triple(t(R.string.ps_open), "g/L", { x: FilterReading -> x.openGL }),
                        Triple(t(R.string.ps_closed), "g/L", { x: FilterReading -> x.closedGL }),
                        Triple(t(R.string.ps_ash), "%", { x: FilterReading -> x.ashPercent }),
                        Triple(t(R.string.filter_in), "°C", { x: FilterReading -> x.inletC }),
                        Triple(t(R.string.filter_out), "°C", { x: FilterReading -> x.outletC }),
                        Triple(t(R.string.exhaust_in), "°C", { x: FilterReading -> x.preCatInC }),
                        Triple(t(R.string.exhaust_out), "°C", { x: FilterReading -> x.preCatOutC }),
                        Triple(
                            t(R.string.exhaust_catalyst),
                            "°C",
                            { x: FilterReading -> x.deNoxC },
                        ),
                        Triple(t(R.string.exhaust_egt_1), "°C", { x: FilterReading -> x.egt1C }),
                        Triple(t(R.string.exhaust_egt_2), "°C", { x: FilterReading -> x.egt2C }),
                        Triple(t(R.string.exhaust_egt_3), "°C", { x: FilterReading -> x.egt3C }),
                        Triple(t(R.string.exhaust_egt_4), "°C", { x: FilterReading -> x.egt4C }),
                    )
                    .filter { (_, _, get) -> readings.any { r -> r.filter?.let(get) != null } }
            if (series.isNotEmpty()) {
                val index = picked.coerceIn(series.indices)
                val metric = series[index]
                val points = readings.mapNotNull { r ->
                    r.filter?.let(metric.third)?.let { r.at to it }
                }
                var cursor by rememberSaveable(index, drive?.id) { mutableIntStateOf(-1) }
                val at = if (cursor in points.indices) cursor else points.lastIndex
                Tile {
                    Caption(t(R.string.ps_session_history_1), Mint)
                    Choose(series.map { it.first }, index) { picked = it }
                    FilterRow(
                        t.time(points[at].first, false),
                        label(points[at].second, metric.second, 3),
                        Mint,
                    )
                    if (points.size > 1) {
                        LineChart(points.map { it.second }, tone = Mint, selected = at)
                        key(drive?.id, index, points.size) {
                            val slider =
                                rememberSliderState(
                                    at.toFloat(),
                                    trackRange = 0f..points.lastIndex.toFloat(),
                                )
                            Slider(
                                slider,
                                {
                                    slider.value = it
                                    cursor = it.roundToInt()
                                },
                            )
                        }
                    }
                }
            }
        }
        if (id.isBlank() && f?.sootG != null) EngineProfile()
        if (id.isBlank()) {
            val previous = s.drives.filter { d -> d.samples.any { it.filter != null } }.take(12)
            if (previous.isNotEmpty())
                Tile(gap = 3) {
                    Caption(t(R.string.ps_recorded_sessions), Blue)
                    previous.forEach { d ->
                        val last = d.samples.last { it.filter != null }
                        ActionRow(
                            t.time(d.start),
                            listOfNotNull(
                                    last.filter?.sootSummary(t),
                                    last.filter?.pressureMbar?.let { label(it, "mbar") },
                                )
                                .joinToString(" · "),
                            Icons.Rounded.History,
                            Blue,
                        ) {
                            u.go(Page.FILTER, d.id)
                        }
                    }
                }
        }
    }
}
