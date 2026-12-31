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
            t("Level from a top-up", "Livello dal rabbocco")
        gap -> t("A missed stop interrupted this tank", "Manca un rifornimento")
        full == null -> t("Start with a full tank", "Registra un pieno per iniziare")
        else ->
            when (source) {
                FuelSource.METER -> t("Trip computer", "Computer di bordo")
                FuelSource.COUNTER -> t("ECU fuel counter", "Contatore litri della centralina")
                FuelSource.TOP_UP -> t("Entered tank level", "Livello indicato al rabbocco")
                FuelSource.LEVEL -> t("Tank level estimate", "Stima dal livello del serbatoio")
                FuelSource.FLOW -> t("Integrated OBD flow", "Stima dalla portata OBD")
                FuelSource.MODEL ->
                    if (history.isEmpty()) t("Initial consumption", "Consumo iniziale")
                    else t("Learned from full tanks", "Stima dai pieni precedenti")
                FuelSource.HYBRID -> t("Observed and estimated", "Dati rilevati e stima")
                FuelSource.EMPTY -> t("Waiting for mileage", "In attesa di nuovi km")
                FuelSource.UNKNOWN ->
                    t(
                        "Add a consumption rate or litres used",
                        "Inserisci consumo medio o litri usati",
                    )
            }
    }

@Composable
fun Tanks(tank: Int, select: (Int) -> Unit) {
    val t = LocalLang.current
    val tanks = LocalSummary.current.tanks()
    if (tanks.size > 1)
        Choose(tanks.map { t("Tank ", "Serbatoio ") + it }, tanks.indexOf(tank)) {
            select(tanks[it])
        }
}

@Composable
fun AutoGpsSetting() {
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
        t("Start GPS with OBD", "Avvia GPS con OBD"),
        t(
            "For this car, start GPS when you connect and stop it at disconnect. Only distance and time are saved. A manual trip stays independent.",
            "Su questa auto il GPS parte e si ferma con l’OBD. Salva solo distanze e orari. I viaggi avviati a mano restano indipendenti.",
        ),
        enabled,
    ) { value ->
        denied = false
        if (!value || TripService.allowed(u.app)) set(value)
        else grant.launch(TripService.permissions())
    }
    if (denied || (enabled && !TripService.allowed(u.app))) {
        Hint(
            t(
                "GPS needs precise location and notifications. You can still use OBD.",
                "Per il GPS servono posizione precisa e notifiche. Puoi comunque usare l’OBD.",
            ),
            Coral,
        )
        if (enabled)
            TextButton({ grant.launch(TripService.permissions()) }) {
                Text(t("Grant access", "Consenti accesso"))
            }
    }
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
                Txt(t("GPS trip", "Viaggio GPS"), 17, White, FontWeight.Bold)
                Hint(
                    when {
                        ours && gps.fresh(now) ->
                            t.num(gps.km / c.units.km, 2) +
                                " " +
                                c.units.distance +
                                " · " +
                                if (gps.linked) t("Linked to OBD", "Con OBD")
                                else t("Recording", "In corso")
                        ours -> t("Waiting for GPS", "In attesa del segnale")
                        active -> t("Recording another car", "Registrazione su un’altra auto")
                        else -> t("Not recording", "Registrazione spenta")
                    }
                )
            }
        }
        Hint(
            t(
                "Start before leaving and stop when parked. Only distances and times are saved. GPS may miss tunnels and uses battery.",
                "Avvia prima di partire e interrompi al parcheggio. Si salvano solo distanze e orari. Il GPS consuma batteria e può perdere tratti in galleria.",
            )
        )
        if (denied || gps.error)
            Hint(
                t(
                    "Check GPS, precise location and notification permissions.",
                    "Controlla GPS e permessi per posizione precisa e notifiche.",
                ),
                Coral,
            )
        if (active)
            Secondary(
                t("Stop GPS", "Interrompi GPS"),
                Icons.Rounded.StopCircle,
                Modifier.fillMaxWidth(),
                Coral,
            ) {
                TripService.stop(u.app)
            }
        else
            Secondary(
                t("Start GPS", "Avvia GPS"),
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
    var scan by remember { mutableStateOf(false) }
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
                    t("Travelled", "Percorsi"),
                    t.num(p.distance?.div(unit.km), 1),
                    dist,
                    Modifier.weight(1f),
                    Mint,
                    27,
                )
                Metric(
                    if (p.estimated()) t("Estimated use", "Consumo stimato")
                    else t("Fuel used", "Consumato"),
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
                    t("Includes ", "Include ") +
                        km(p.extraKm) +
                        t(
                            " from recorded motion. Confirm on the dash.",
                            " stimati in viaggio. Verifica sul quadro.",
                        )
                )
            if (p.full == null || p.gap) {
                Hint(
                    t(
                        "The next full tank starts a fresh count. Top-ups keep it running.",
                        "Il prossimo pieno avvia il conteggio. I rabbocchi lo mantengono attivo.",
                    )
                )
                Primary(
                    t("Add a fill-up", "Aggiungi rifornimento"),
                    Icons.Rounded.LocalGasStation,
                ) {
                    u.go(Page.FILL)
                }
            }
            if (p.full != null && !p.gap || p.neededL != null) {
                HorizontalDivider(color = Line)
                if (p.topUps > 0 && !p.gap)
                    Hint(t("Top-ups", "Rabbocchi") + "   " + volume(p.topUps))
                ActionRow(
                    t("HVO & diesel", "HVO e gasolio"),
                    t("To refill", "Da reintegrare") + "  ·  " + volume(p.neededL),
                    Icons.Rounded.WaterDrop,
                    Coral,
                ) {
                    u.go(Page.BLEND, tank.toString())
                }
            }
        }
        Tile {
            Txt(t("Update mileage", "Aggiorna km"), 17, White, FontWeight.Bold)
            if (p.odoKm != null) Hint(t("Current reading", "Lettura attuale") + " · " + km(p.odoKm))
            Input(
                odo,
                {
                    odo = it
                    error = ""
                },
                t("Odometer now", "Contachilometri attuale"),
                numeric = true,
                suffix = dist,
            )
            if (!u.demo)
                Secondary(
                    t("Scan odometer", "Leggi dal quadro"),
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
                    t("Fuel used · optional", "Carburante usato · facoltativo"),
                    numeric = true,
                    suffix = vol,
                )
                Hint(
                    t(
                        "Enter the trip computer’s total since the last full tank. Otherwise PitStop estimates it.",
                        "Se lo conosci, inserisci il totale consumato dall’ultimo pieno. Altrimenti PitStop lo stima.",
                    )
                )
            }
            if (error.isNotBlank()) Hint(error, Danger)
            Primary(t("Save reading", "Salva lettura"), Icons.Rounded.Check, enabled = !u.busy) {
                val km = odo.decimal()?.times(unit.km)
                val used = amount.decimal()?.times(unit.liters)
                val floor =
                    maxOf(p.full?.km ?: 0.0, s.fills.lastOrNull()?.km ?: 0.0, p.lastKm ?: 0.0)
                if (km == null || km !in floor..429496729.5) {
                    error =
                        t("Check the odometer. Minimum ", "Verifica il quadro. Minimo ") +
                            t.num(floor / unit.km, 2) +
                            " " +
                            dist
                } else if (
                    amount.isNotBlank() &&
                        (used == null || used !in 0.0..1e6 || p.full == null || p.gap)
                ) {
                    error = t("Check the fuel total.", "Controlla il consumo totale.")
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
                        t("Mileage updated", "Percorrenza aggiornata"),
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
            Caption(t("Learning from fills", "Stima dai pieni"), Mint)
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
                Hint(
                    t(
                        "After two consecutive full tanks the measured average replaces the starting value.",
                        "Dopo due pieni consecutivi il consumo misurato sostituisce il dato iniziale.",
                    )
                )
                Secondary(
                    t("Set starting consumption", "Imposta consumo iniziale"),
                    Icons.Rounded.Tune,
                    Modifier.fillMaxWidth(),
                ) {
                    u.go(Page.CAR, c.id)
                }
            } else {
                Hint(
                    t(
                        "Each full tank updates the estimate. Longer and more recent intervals count more.",
                        "Ogni pieno aggiorna la stima. Pesano di più i tragitti lunghi e recenti.",
                    )
                )
                if (h.size >= 2)
                    LineChart(h.takeLast(16).map { unit.efficiency(100.0, it.updatedL100) })
                Caption(t("Forecast vs actual", "Previsto e reale"), Blue)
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
                Hint(
                    t(
                        "Difference = actual amount including top-ups minus the forecast from earlier full tanks.",
                        "Scarto = litri effettivi inclusi i rabbocchi meno la previsione basata sui pieni precedenti.",
                    )
                )
            }
        }
        val estimates = remember(s, c, tank) { s.levelIntervals(c, tank) }
        if (estimates.isNotEmpty())
            Tile {
                Caption(t("From tank readings", "Stime dai livelli del serbatoio"), Mint)
                Hint(
                    t(
                        "Based on the fuel added and the change in tank level. Full tanks still set the long-term average.",
                        "Il calcolo usa i litri aggiunti e la variazione del livello. La media storica continua a basarsi sui pieni completi.",
                    )
                )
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
            Caption(t("Mileage history", "Storico percorrenza"))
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
                                    t("Remove reading", "Elimina lettura"),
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
            t("Remove reading?", "Eliminare la lettura?"),
            t.time(d.end),
            t("Remove", "Elimina"),
            { remove = null },
            true,
        ) {
            u.edit(t("Reading removed", "Lettura eliminata"), after = {}) { b ->
                b.copy(drives = b.drives.filterNot { it.id == d.id })
            }
        }
    }
}
