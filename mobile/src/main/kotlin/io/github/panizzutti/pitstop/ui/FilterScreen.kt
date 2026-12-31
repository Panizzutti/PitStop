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
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.core.content.edit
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
        Caption(t("Read-only profile", "Profilo in lettura"), Mint)
        Setting("Grandland X · 1.5 BlueHDi", "DV5RC 130 CV · Bosch MD1CS003", use, !u.link.active) {
            if (it) confirming = true else save(false)
        }
        Hint(
            when {
                u.link.active ->
                    t(
                        "End recording to change the profile.",
                        "Termina la registrazione per cambiare profilo.",
                    )
                use ->
                    t(
                        "CAN 6A8 → 688 · Standard readings stay enabled.",
                        "CAN 6A8 → 688 · Letture standard attive.",
                    )
                else ->
                    t(
                        "Standard OBD-II. Enable only for this engine and ECU.",
                        "OBD-II standard. Attiva solo per questo motore e questa centralina.",
                    )
            }
        )
        if (use) {
            HorizontalDivider(color = Line)
            Setting(
                t("Extended DPF session", "Sessione DPF estesa"),
                t(
                    "Try this if soot is missing. Connect when parked. Requires an ECU speed reading of zero.",
                    "Provala se manca la fuliggine. Collegati da fermo. La centralina deve indicare 0 km/h.",
                ),
                extended,
                !u.link.active,
            ) {
                if (it) confirmExtended = true else setSession(false)
            }
        }
    }
    if (confirmExtended)
        Confirm(
            t("Request diagnostic mode?", "Richiedere la modalità diagnostica?"),
            t(
                "For a confirmed MD1CS003 only. Each connection can request one temporary UDS session (10 03) at standstill, then read the sensors. No coding, code clearing or forced regeneration.",
                "Solo per MD1CS003 confermata. A ogni collegamento, da fermo, PitStop può richiedere una sessione diagnostica temporanea (10 03) e leggere i sensori. Nessuna codifica, cancellazione guasti o rigenerazione forzata.",
            ),
            t("Enable", "Attiva"),
            { confirmExtended = false },
        ) {
            setSession(true)
        }
    if (confirming)
        Confirm(
            t("Use this ECU profile?", "Usare questo profilo ECU?"),
            t(
                "Only for a Grandland X 1.5 diesel with Bosch MD1CS003. Experimental. The ECU may not expose every sensor. Read only, no forced regeneration.",
                "Solo per Grandland X 1.5 diesel con Bosch MD1CS003. Profilo sperimentale. Alcuni dati potrebbero mancare. Sola lettura, nessuna rigenerazione forzata.",
            ),
            t("Enable", "Attiva"),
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

@Composable
fun FilterCard(point: Reading?, driveId: String = "") {
    val t = LocalLang.current
    val u = LocalUi.current
    val f = point?.filter
    val quick =
        listOfNotNull(
                f?.sootG?.let { t.num(it, 2) + " g" },
                f?.pressureMbar?.let { t.num(it, 1) + " mbar" },
                f?.running?.takeIf { it }?.let { t("Regenerating", "Rigenerazione in corso") },
            )
            .joinToString("  ·  ")
    Tile(padding = 11, gap = 0, click = { u.go(Page.FILTER, driveId) }) {
        ActionRow(
            t("DPF & soot", "DPF e fuliggine"),
            quick.ifBlank { t("Filter readings and profile", "Dati filtro e profilo Grandland") },
            Icons.Rounded.Grain,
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
    val sample = if (live) current else drive?.samples?.lastOrNull()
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
            true -> t("Yes", "Sì")
            false -> "No"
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
                    else if (sample == null) t("Offline", "Disconnesso")
                    else t("Saved", "Registrato"),
                    if (current != null) Mint else Blue,
                )
            }
            FilterDrawing(color)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Metric(
                    t("Soot mass", "Fuliggine"),
                    t.num(f?.sootG, 2),
                    "g",
                    Modifier.weight(1f),
                    Mint,
                    24,
                )
                Metric(
                    t("Pressure drop", "Pressione Δ"),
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
                    t(
                        "No filter values in this reading. Check the engine profile and supported sensors.",
                        "Nessun dato filtro in questa lettura. Controlla profilo motore e sensori disponibili.",
                    ),
                    Coral,
                )
        }
        if (id.isBlank() && !u.demo && u.link.car == c.id) ProfileDiagnostics(u.link)
        if (id.isBlank() && f?.sootG == null) EngineProfile()
        if (id.isBlank() && !u.demo && !u.link.active)
            Primary(t("Connect adapter", "Collega adattatore"), Icons.Rounded.BluetoothConnected) {
                u.go(Page.CONNECT)
            }
        Tile {
            Caption(t("Regeneration", "Rigenerazione"), Blue)
            FilterRow(
                t("In progress", "In corso"),
                flag(f?.running),
                if (f?.running == true) Coral else White,
            )
            if (f?.active != null)
                FilterRow(
                    t("Type", "Tipo"),
                    if (f.active) t("Active", "Attiva") else t("Passive", "Passiva"),
                )
            FilterRow(t("Requested", "Richiesta"), flag(f?.requested))
            FilterRow(t("Authorised", "Autorizzata"), flag(f?.allowed))
            HorizontalDivider(color = Line)
            FilterRow(
                t("Since last regeneration", "Dall’ultima rigenerazione"),
                km(f?.sinceKm),
                Mint,
            )
            FilterRow(t("Mean · last 10", "Media ultime 10"), km(f?.mean10Km))
            if (f?.averageKm != null)
                FilterRow(t("OBD moving average", "Media mobile OBD"), km(f.averageKm))
            if (f?.averageMinutes != null)
                FilterRow(
                    t("Average interval", "Intervallo medio"),
                    label(f.averageMinutes, "min", 0),
                )
            if (f?.threshold != null) {
                FilterRow(
                    t("Trigger progress", "Avanzamento verso la soglia"),
                    label(f.threshold, "%"),
                )
                Hint(
                    t(
                        "The trigger may depend on distance or time as well as soot.",
                        "La soglia può dipendere anche da km o tempo. La fuliggine è indicata separatamente.",
                    )
                )
            }
        }
        Tile {
            Caption(t("Filter readings", "Letture filtro"), Coral)
            FilterRow(t("Open loop soot", "Fuliggine · anello aperto"), label(f?.openGL, "g/L", 3))
            FilterRow(
                t("Closed loop soot", "Fuliggine · anello chiuso"),
                label(f?.closedGL, "g/L", 3),
            )
            FilterRow(t("Ash clogging", "Intasamento da ceneri"), label(f?.ashPercent, "%"))
            FilterRow(t("Inlet", "Ingresso"), label(f?.inletC, "°C"))
            FilterRow(t("Outlet", "Uscita"), label(f?.outletC, "°C"))
            Hint(
                t(
                    "A dash means no supported, valid reading. The diagram is illustrative.",
                    "Il trattino indica un dato assente o non valido. Lo schema è illustrativo.",
                )
            )
        }
        if (readings.any { it.filter != null }) {
            val series =
                listOf(
                        Triple(t("Soot", "Fuliggine"), "g", { x: FilterReading -> x.sootG }),
                        Triple("ΔP", "mbar", { x: FilterReading -> x.pressureMbar }),
                        Triple(t("Open", "Aperto"), "g/L", { x: FilterReading -> x.openGL }),
                        Triple(t("Closed", "Chiuso"), "g/L", { x: FilterReading -> x.closedGL }),
                        Triple(t("Ash", "Ceneri"), "%", { x: FilterReading -> x.ashPercent }),
                        Triple(t("Inlet", "Ingresso"), "°C", { x: FilterReading -> x.inletC }),
                        Triple(t("Outlet", "Uscita"), "°C", { x: FilterReading -> x.outletC }),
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
                    Caption(t("Session history", "Storico sessione"), Mint)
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
                    Caption(t("Recorded sessions", "Sessioni registrate"), Blue)
                    previous.forEach { d ->
                        val last = d.samples.last { it.filter != null }
                        ActionRow(
                            t.time(d.start),
                            listOfNotNull(
                                    last.filter?.sootG?.let { label(it, "g", 2) },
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
