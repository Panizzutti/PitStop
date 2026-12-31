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

private enum class Sensor(
    val en: String,
    val it: String,
    val label: String,
    val tone: Color,
    val icon: ImageVector,
    val digits: Int = 0,
    val x: Float = 0f,
    val y: Float = 0f,
    val read: (Reading) -> Double?,
) {
    ENGINE(
        "Engine speed",
        "Regime motore",
        "rpm",
        Coral,
        Icons.Rounded.Speed,
        0,
        .265f,
        .52f,
        { it.rpm },
    ),
    TEMP(
        "Coolant",
        "Refrigerante",
        "°C",
        Mint,
        Icons.Rounded.Thermostat,
        0,
        .138f,
        .763f,
        { it.coolant },
    ),
    VOLT(
        "ECU voltage",
        "Tensione centralina",
        "V",
        Blue,
        Icons.Rounded.Bolt,
        2,
        .365f,
        .642f,
        { it.volts },
    ),
    FUEL(
        "Fuel level",
        "Livello serbatoio",
        "%",
        Color(0xFFFFCC70),
        Icons.Rounded.LocalGasStation,
        1,
        .715f,
        .5f,
        { it.tank },
    ),
    SPEED(
        "Speed",
        "Velocità",
        "km/h",
        White,
        Icons.Rounded.TireRepair,
        0,
        .466f,
        .831f,
        { it.speed },
    ),
    INTAKE(
        "Intake air",
        "Aria aspirata",
        "°C",
        Color(0xFF81E4FF),
        Icons.Rounded.Air,
        0,
        .139f,
        .515f,
        { it.intake },
    ),
    ODOMETER(
        "Odometer",
        "Contachilometri",
        "km",
        Mint,
        Icons.Rounded.Route,
        1,
        .49f,
        .335f,
        { it.odometer },
    ),
    LOAD("Engine load", "Carico motore", "%", Coral, Icons.Rounded.Tune, 1, read = { it.load }),
    THROTTLE(
        "Throttle",
        "Farfalla",
        "%",
        Blue,
        Icons.Rounded.LinearScale,
        1,
        read = { it.throttle },
    ),
    OIL(
        "Oil temperature",
        "Temperatura olio",
        "°C",
        Color(0xFFFFCC70),
        Icons.Rounded.OilBarrel,
        read = { it.oil },
    ),
    RATE(
        "Fuel rate",
        "Portata carburante",
        "L/h",
        Mint,
        Icons.Rounded.WaterDrop,
        2,
        read = { it.rate },
    );

    fun name(t: Lang) = t(en, it)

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
        LinkPhase.IDLE -> t("Disconnected", "Disconnesso")
        LinkPhase.CONNECTING -> t("Connecting to the adapter…", "Connessione all’adattatore…")
        LinkPhase.READING -> t("Recording", "Registrazione")
        LinkPhase.STOPPING -> t("Disconnecting…", "Disconnessione…")
        LinkPhase.DONE -> t("Session ended", "Sessione terminata")
        LinkPhase.NO_CAR ->
            t(
                "No ECU data. Check ignition and vehicle support.",
                "Nessun dato dalla centralina. Controlla quadro e compatibilità.",
            )
        LinkPhase.UNSUPPORTED ->
            t(
                "Unsupported serial service or adapter.",
                "Servizio seriale o adattatore non supportato.",
            )
        LinkPhase.TIMEOUT ->
            t(
                "No response. Check the adapter and ignition.",
                "Nessuna risposta. Controlla adattatore e quadro.",
            )
        LinkPhase.STORAGE ->
            t(
                "Recording stopped. Check storage space.",
                "Registrazione interrotta. Verifica lo spazio disponibile.",
            )
        LinkPhase.FAILED ->
            t(
                "Connection lost or unavailable. Check the adapter settings.",
                "Connessione interrotta o non disponibile. Controlla l’adattatore.",
            )
    }

@Composable
private fun CarMap(point: Reading?, sensor: Sensor, pick: (Sensor) -> Unit) {
    val t = LocalLang.current
    val c = LocalCar.current
    var shell by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(Radius).background(Deep).border(1.dp, Line, Radius)) {
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1.5f)) {
            Image(
                painterResource(if (shell) R.drawable.exterior else R.drawable.cutaway),
                t("Illustrative component map", "Schema indicativo dei componenti"),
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
                    t("Show or hide parts", "Mostra o nascondi componenti"),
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
                    if (point == null) t("No readings", "Nessun dato")
                    else if (sensor.read(point) == null) t("Unavailable", "Non disponibile")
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
        Sensor.entries.forEach { s ->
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
                Txt(t("Stored fault codes", "Codici di guasto"), 16, White, FontWeight.Bold)
                Hint(
                    when {
                        codes == null ->
                            t("Service 03 did not return data", "Nessuna risposta al servizio 03")
                        codes.isEmpty() ->
                            t("No codes reported at start", "Nessun codice a inizio sessione")
                        else -> t("Read at session start", "Letti a inizio sessione")
                    }
                )
            }
        }
        if (!codes.isNullOrEmpty()) Txt(codes.joinToString("   "), 19, Coral, FontWeight.ExtraBold)
        val mil = drive.samples.last().mil
        if (mil != null)
            Hint(
                t("Engine warning light", "Spia motore") +
                    " · " +
                    if (mil) t("On", "Accesa") else t("Off", "Spenta"),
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
                VehicleHeader(t("Diagnostics  /  OBD-II", "Diagnostica  /  OBD-II"))
                Choose(
                    listOf(t("Dashboard", "Cruscotto"), t("Car diagram", "Schema auto")),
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
                            Tag(t("Last session", "Ultima sessione"), Blue, Icons.Rounded.History)
                        else Tag(t("Offline", "Disconnesso"), Muted, Icons.Rounded.SensorsOff)
                        if (point != null) Txt(t.time(point.at).substringBefore('·'), 12, Muted)
                    }
                    CarMap(point, sensor) { sensor = it }
                    Hint(
                        t(
                            "Tap a point or select a sensor below. This diagram is illustrative.",
                            "Tocca un punto o scegli un sensore qui sotto. Lo schema è indicativo.",
                        )
                    )
                    if (ours && link.phase !in listOf(LinkPhase.IDLE, LinkPhase.READING))
                        Hint(phaseText(link.phase, t), Coral)
                    if (link.active && !ours)
                        Hint(
                            t(
                                "Recording another vehicle.",
                                "Registrazione attiva su un altro veicolo.",
                            ),
                            Coral,
                        )
                    if (!u.demo) {
                        if (link.active)
                            Secondary(
                                t("End recording", "Termina registrazione"),
                                Icons.Rounded.StopCircle,
                                Modifier.fillMaxWidth(),
                                Coral,
                                link.phase != LinkPhase.STOPPING,
                            ) {
                                ObdService.stop(u.app)
                            }
                        else
                            Primary(
                                t("Connect adapter", "Collega adattatore"),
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
                            t("Last session", "Ultima sessione") + " · " + t.time(point.at),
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
                            t("Session averages", "Medie per sessione"),
                            16,
                            White,
                            FontWeight.ExtraBold,
                        )
                        LineChart(last, tone = sensor.tone)
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Hint(t("Min", "Min") + " " + t.num(last.min(), sensor.digits))
                            Hint(
                                t("Max", "Max") +
                                    " " +
                                    t.num(last.max(), sensor.digits) +
                                    " " +
                                    sensor.unit(c.units)
                            )
                        }
                    } else
                        Hint(
                            t(
                                "Compare this sensor across two or more sessions.",
                                "Confronta il sensore dopo almeno due sessioni.",
                            )
                        )
                }
            }
            item { Faults(drive) }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TitleAction(
                    t("All sensors", "Sensori"),
                    if (showSensors) t("Hide", "Nascondi") else t("Show", "Mostra"),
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
        item { Head(t("Session history", "Storico sessioni")) }
        if (data.drives.isEmpty())
            item {
                Hint(
                    t(
                        "Readings are saved every 15 seconds while connected. The adapter can only read supported sensors.",
                        "I dati vengono salvati ogni 15 secondi durante il collegamento. I sensori disponibili dipendono dal veicolo.",
                    )
                )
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
                                d.samples.size +
                                " " +
                                t("samples", "letture")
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
            else Hint(t("No data for this sensor.", "Nessun dato per questo sensore."))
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
                t("Delete session", "Elimina sessione"),
                Icons.Rounded.Delete,
                Modifier.fillMaxWidth(),
                Danger,
            ) {
                confirm = true
            }
    }
    if (confirm)
        Confirm(
            t("Delete session?", "Eliminare la sessione?"),
            t.time(drive.start),
            t("Delete", "Elimina"),
            { confirm = false },
            true,
        ) {
            u.edit(t("Session deleted", "Sessione eliminata")) { b ->
                b.copy(drives = b.drives.filterNot { it.id == id })
            }
        }
}
