package io.github.panizzutti.pitstop.ui

import android.Manifest
import android.content.Intent
import android.location.Location
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.stops.*
import java.time.*
import kotlin.math.*
import kotlinx.coroutines.*

@Composable
fun WatchSettings() {
    val u = LocalUi.current
    val t = LocalLang.current
    val car = LocalCar.current
    val watch = u.app.watch
    val prefs = u.app.settings
    val active = u.inbox.active
    val running by watch.running.collectAsStateWithLifecycle()
    val status by watch.status.collectAsStateWithLifecycle()
    val photoLimit = rememberSliderState(prefs.getInt("limit", 10).toFloat(), 47, 2f..50f)
    var auto by remember { mutableStateOf(prefs.getBoolean("autoSave", true)) }
    var full by remember { mutableStateOf(prefs.getBoolean("autoFull", true)) }
    var live by remember { mutableStateOf(prefs.getBoolean("livePrices", false)) }
    var confirm by remember { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(active?.started) {
        while (active != null) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    fun start() {
        denied = false
        StopService.action(u.app, "START")
    }
    val grant =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (watch.allowed()) start() else denied = true
        }
    Screen {
        Tile {
            Setting(t("Detect fuel stops", "Rileva le soste"), car.name, running) {
                if (it) confirm = true else StopService.action(u.app, "STOP")
            }
            Hint(
                when (status) {
                    "location" ->
                        t(
                            "Waiting for a precise location. Check that GPS is on.",
                            "In attesa di una posizione precisa. Controlla il GPS.",
                        )
                    "loading" -> t("Updating the station list…", "Aggiornamento impianti…")
                    "offline" ->
                        t(
                            "MIMIT unavailable. Saved places and manual stops still work.",
                            "MIMIT non disponibile. Puoi usare gli impianti salvati e le soste manuali.",
                        )
                    "local" ->
                        t(
                            "Outside Italy · saved stations only",
                            "Fuori Italia · solo impianti salvati",
                        )
                    "error" ->
                        t(
                            "Monitoring stopped. Check permissions and storage.",
                            "Rilevamento interrotto. Verifica permessi e memoria.",
                        )
                    "window" -> t("Checking new camera photos", "Lettura delle nuove foto")
                    "ready" -> t("Active · waiting for a stop", "Attivo · in attesa di una sosta")
                    else ->
                        t(
                            "Off · no location or gallery monitoring",
                            "Disattivato · nessun controllo di posizione o foto",
                        )
                },
                if (running) Mint else Muted,
            )
            if (denied) {
                Hint(
                    t(
                        "Grant precise location, notifications and full photo access. Selected photos won’t include new shots.",
                        "Servono posizione precisa, notifiche e accesso a tutte le foto. La selezione limitata esclude gli scatti futuri.",
                    ),
                    Coral,
                )
                Secondary(
                    t("Open Android settings", "Apri impostazioni Android"),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    u.app.startActivity(
                        Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                ("package:" + u.app.packageName).toUri(),
                            )
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
        }
        if (active != null) {
            Tile {
                val left = ((active.end - now) / 1000).coerceIn(0, 1200)
                Caption(t("Photography window", "Finestra foto"), Mint)
                Txt("%02d:%02d".format(left / 60, left % 60), 28, Mint, FontWeight.ExtraBold)
                LinearProgressIndicator(
                    progress = { left / 1200f },
                    modifier = Modifier.fillMaxWidth(),
                )
                Txt(
                    active.stations.firstOrNull()?.name ?: t("Manual stop", "Sosta manuale"),
                    16,
                    White,
                    FontWeight.Bold,
                )
                Hint(
                    t("Photos checked", "Foto controllate") +
                        " " +
                        active.seen.size +
                        "/" +
                        active.limit +
                        "  ·  " +
                        t("Relevant", "Utili") +
                        " " +
                        active.hits.size
                )
                if (running)
                    Primary(t("Finish now", "Concludi adesso"), Icons.Rounded.DoneAll) {
                        StopService.action(u.app, "FINISH")
                    }
                else
                    Secondary(
                        t("Move to review", "Sposta in verifica"),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        u.task { watch.finish(true) }
                    }
            }
        } else if (running)
            Secondary(
                t("Start a 20-minute window", "Avvia finestra di 20 minuti"),
                Icons.Rounded.Timer,
                Modifier.fillMaxWidth(),
            ) {
                StopService.action(u.app, "MANUAL")
            }
        if (u.inbox.pending.isNotEmpty()) {
            Caption(t("To review", "Da verificare"), Coral)
            u.inbox.pending.forEach { batch ->
                Tile(padding = 12) {
                    ActionRow(
                        batch.stations.firstOrNull()?.name ?: t("Fuel stop", "Sosta"),
                        t.time(batch.started) + " · " + batch.hits.size + " " + t("photos", "foto"),
                        Icons.Rounded.PhotoLibrary,
                        Coral,
                    ) {
                        if (u.book.vehicles.any { it.id == batch.car }) u.select(batch.car)
                        u.go(Page.REVIEW, batch.id)
                    }
                }
            }
        }
        Tile {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(
                    t("Latest camera photos", "Ultime foto"),
                    16,
                    White,
                    FontWeight.Bold,
                    Modifier.weight(1f),
                )
                Tag("N = " + photoLimit.value.roundToInt(), Mint)
            }
            Slider(
                photoLimit,
                { photoLimit.value = it },
                onValueChangeFinished = {
                    prefs.edit { putInt("limit", photoLimit.value.roundToInt()) }
                },
            )
            Hint(
                t(
                    "Only new camera shots from the 20-minute window. Changes apply to the next stop.",
                    "Solo nuovi scatti della fotocamera nei 20 minuti. Le modifiche valgono dalla prossima sosta.",
                )
            )
            HorizontalDivider(color = Line)
            Setting(
                t("Save verified stops", "Salva soste verificate"),
                t(
                    "A single odometer, matching amounts and a unique fuel match are required.",
                    "Servono un chilometraggio, importi coerenti e una corrispondenza univoca per ogni carburante.",
                ),
                auto,
            ) {
                auto = it
                prefs.edit { putBoolean("autoSave", it) }
            }
            Setting(
                t("Assume full tank", "Considera pieno completo"),
                t(
                    "Mark only the last photo as full when mixing diesel and HVO.",
                    "Con diesel e HVO nello stesso serbatoio solo l’ultima voce chiude il pieno.",
                ),
                full,
            ) {
                full = it
                prefs.edit { putBoolean("autoFull", it) }
            }
            Setting(
                t("Check live prices", "Verifica prezzi in tempo reale"),
                t(
                    "Send nearby station IDs to Osservaprezzi when stopped. This may reveal the area. No photos are sent.",
                    "Invia gli ID degli impianti vicini a Osservaprezzi durante la sosta. Può rivelare la zona. Nessuna foto viene inviata.",
                ),
                live,
            ) {
                live = it
                prefs.edit { putBoolean("livePrices", it) }
            }
        }
        SavedStations()
        Tile {
            Caption("MIMIT · Italia", Mint)
            Hint(
                t(
                    "After at least 20 seconds at low speed within 125 m of a listed station, take one photo per fuel and one of the total odometer. PitStop reads them locally and groups them at the end of 20 minutes.",
                    "Dopo almeno 20 secondi a bassa velocità entro 125 m da un impianto censito, scatta una foto per carburante e una del contachilometri totale. PitStop le legge sul telefono e le raggruppa al termine dei 20 minuti.",
                )
            )
            Hint(
                t(
                    "Location monitoring uses battery. Keep the notification active. Restart detection after a reboot or if Android stops the service.",
                    "Il rilevamento consuma batteria. Lascia attiva la notifica. Riattiva il servizio dopo un riavvio o se Android lo interrompe.",
                )
            )
            ActionRow(
                t("Explore station prices", "Consulta i prezzi"),
                "Osservaprezzi · MIMIT",
                Icons.Rounded.LocalGasStation,
            ) {
                u.go(Page.MAP)
            }
        }
    }
    if (confirm)
        Confirm(
            t("Enable detection?", "Attivare il rilevamento?"),
            t(
                "While enabled, PitStop uses precise location in the background with an ongoing notification. Android requires photo access to read new camera shots. Only the stop window is scanned. Photos and your route are not saved by PitStop. You can stop at any time.",
                "PitStop userà la posizione precisa in background con una notifica permanente. Android richiede accesso alle foto per leggere i nuovi scatti. L’analisi è limitata alla finestra della sosta. PitStop non archivia foto o percorsi. Puoi interrompere quando vuoi.",
            ),
            t("Continue", "Continua"),
            { confirm = false },
        ) {
            if (watch.allowed()) start() else grant.launch(watch.permissions().toTypedArray())
        }
}

@Composable
private fun SavedStations() {
    val u = LocalUi.current
    val t = LocalLang.current
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("") }
    var locating by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<Location?>(null) }
    var remove by remember { mutableStateOf<Station?>(null) }
    var problem by remember { mutableStateOf("") }
    fun locate() {
        scope.launch {
            locating = true
            problem = ""
            val here = runCatching { position(u.app, 15_000) }.getOrNull()
            if (
                here == null ||
                    here.accuracy !in 0.1f..65f ||
                    System.currentTimeMillis() - here.time !in -2000..20_000
            )
                problem =
                    t(
                        "Couldn’t get a precise fix. Check GPS and try again.",
                        "Posizione non precisa. Verifica il GPS e riprova.",
                    )
            else if (u.inbox.places.any { it.distance(here.latitude, here.longitude) < 35 })
                problem = t("You already saved a station here.", "Hai già salvato un impianto qui.")
            else found = here
            locating = false
        }
    }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (it[Manifest.permission.ACCESS_FINE_LOCATION] == true) locate()
            else
                problem =
                    t(
                        "Allow precise location for this action.",
                        "Per salvare l’impianto consenti la posizione precisa.",
                    )
        }

    Tile {
        Caption(t("My stations", "I miei impianti"), Mint)
        Hint(
            t(
                "Missing a station or travelling abroad? Save it while parked there. Coordinates stay on your phone. You’ll confirm fuel types after each stop.",
                "Se manca un impianto o sei all’estero, salvalo mentre sei lì. Le coordinate restano nel telefono. Confermerai i carburanti a ogni sosta.",
            )
        )
        u.inbox.places.forEach { station ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(station.name, 15, White, FontWeight.Bold, Modifier.weight(1f))
                IconButton({ remove = station }) {
                    Icon(
                        Icons.Rounded.Delete,
                        t("Remove", "Rimuovi") + " " + station.name,
                        tint = Coral,
                    )
                }
            }
        }
        if (problem.isNotEmpty()) Hint(problem, Coral)
        Secondary(
            if (locating) t("Locating…", "Ricerca posizione…")
            else t("Add at my location", "Aggiungi qui"),
            Icons.Rounded.AddLocationAlt,
            Modifier.fillMaxWidth(),
            enabled = !locating && !u.busy,
        ) {
            permission.launch(
                arrayOf(
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                )
            )
        }
    }
    found?.let { here ->
        AlertDialog(
            onDismissRequest = { found = null },
            containerColor = Panel,
            title = { Txt(t("Save this station", "Salva impianto"), 21, White, FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Input(name, { name = it.take(80) }, t("Station name", "Nome impianto"))
                    Hint(
                        t("GPS accuracy", "Precisione GPS") +
                            " ± " +
                            here.accuracy.roundToInt() +
                            " m"
                    )
                }
            },
            dismissButton = { TextButton({ found = null }) { Text(t("Cancel", "Annulla")) } },
            confirmButton = {
                TextButton(
                    {
                        val label = name.trim()
                        found = null
                        u.task {
                            u.app.watch.addPlace(label, here.latitude, here.longitude)
                            name = ""
                            u.message(t("Station saved", "Impianto salvato"))
                        }
                    },
                    enabled = name.isNotBlank() && !u.busy,
                ) {
                    Text(t("Save", "Salva"))
                }
            },
        )
    }
    remove?.let { place ->
        Confirm(
            t("Remove saved station?", "Rimuovere l’impianto?"),
            place.name,
            t("Remove", "Rimuovi"),
            { remove = null },
            true,
        ) {
            u.task { u.app.watch.removePlace(place.id) }
        }
    }
}

private data class PurchaseEdit(
    val amount: String,
    val volume: String,
    val price: String,
    val fuel: String,
    val unit: String,
    val include: Boolean = true,
)

@Composable
fun Review(id: String) {
    val t = LocalLang.current
    val u = LocalUi.current
    val batch = u.inbox.pending.find { it.id == id } ?: return
    val c = u.book.vehicles.find { it.id == batch.car }
    if (c == null) {
        Screen {
            Hint(
                t(
                    "The vehicle for this stop was deleted. Restore the vehicle from backup or discard the stop.",
                    "Il veicolo della sosta è stato eliminato. Ripristina il veicolo dal backup o scarta la sosta.",
                ),
                Coral,
            )
            Secondary(
                t("Discard stop", "Scarta sosta"),
                Icons.Rounded.Delete,
                Modifier.fillMaxWidth(),
                Danger,
            ) {
                u.task {
                    u.app.watch.dismiss(id)
                    u.back()
                }
            }
        }
        return
    }
    val resolved = remember(batch) { batch.matchingStation() }
    val options =
        batch.odometers
            .flatMap { h ->
                val factor =
                    when (h.receipt.distanceUnit) {
                        "mi" -> Units.US.km
                        "km" -> 1.0
                        else -> c.units.km
                    }
                (h.alternatives + listOfNotNull(h.receipt.odometer)).distinct().map {
                    it * factor / c.units.km
                }
            }
            .distinct()
    var odo by rememberSaveable { mutableStateOf(t.plain(options.singleOrNull())) }
    var full by rememberSaveable { mutableStateOf(batch.full) }
    var selected by rememberSaveable {
        mutableIntStateOf(batch.stations.indexOfFirst { it.id == resolved?.id }.coerceAtLeast(0))
    }
    var station by rememberSaveable {
        mutableStateOf(batch.stations.getOrNull(selected)?.name.orEmpty())
    }
    val lines =
        remember(id) {
            mutableStateListOf<PurchaseEdit>().apply {
                batch.purchases.forEach { r ->
                    val m =
                        matches(listOfNotNull(resolved), r, LocalDate.parse(batch.date))
                            .singleOrNull()
                    add(
                        PurchaseEdit(
                            t.plain(r.total, 2),
                            t.plain(r.quantity),
                            t.plain(r.price, 4),
                            m?.price?.label ?: r.fuel.orEmpty(),
                            m?.price?.unit ?: r.measure(),
                        )
                    )
                }
                if (isEmpty()) add(PurchaseEdit("", "", "", "", "L"))
            }
        }
    var confirm by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf("") }
    Screen {
        Caption(c.name + " · " + t.date(batch.date), Mint)
        Hint(
            t(
                "Review each purchase in the photographed units. Only checked lines will be saved.",
                "Controlla ogni acquisto nelle unità fotografate. Verranno salvate solo le righe selezionate.",
            )
        )
        Input(
            odo,
            { odo = it },
            t("Odometer", "Contachilometri"),
            numeric = true,
            suffix = c.units.distance,
        )
        if (options.isNotEmpty())
            Choose(options.map { t.num(it, 1) }, options.indexOf(odo.decimal())) {
                odo = t.plain(options[it])
            }
        if (batch.stations.size > 1)
            Choose(batch.stations.map { it.name }, selected) {
                selected = it
                station = batch.stations[it].name
            }
        Input(station, { station = it }, t("Station", "Distributore"))
        lines.forEachIndexed { index, line ->
            Tile {
                Setting(t("Purchase", "Acquisto") + " " + (index + 1), checked = line.include) {
                    lines[index] = line.copy(include = it)
                }
                if (line.include) {
                    val offers = batch.stations.getOrNull(selected)?.prices.orEmpty()
                    val exact =
                        offers
                            .filter { abs(it.amount - (line.price.decimal() ?: -1.0)) < .000501 }
                            .map { it.label }
                            .distinct()
                    val fuels =
                        (exact + listOf("Diesel", "HVO") + offers.map { it.label }).distinct()
                    if (exact.isNotEmpty())
                        Hint(
                            "MIMIT · " + exact.joinToString(" / "),
                            if (exact.size == 1) Mint else Coral,
                        )
                    Choose(fuels, fuels.indexOf(line.fuel)) { i ->
                        lines[index] =
                            line.copy(
                                fuel = fuels[i],
                                unit = offers.find { it.label == fuels[i] }?.unit ?: "L",
                            )
                    }
                    Input(
                        line.fuel,
                        { lines[index] = line.copy(fuel = it) },
                        t("Fuel", "Carburante"),
                    )
                    Choose(listOf("L", "kg", "kWh"), listOf("L", "kg", "kWh").indexOf(line.unit)) {
                        i ->
                        lines[index] = line.copy(unit = listOf("L", "kg", "kWh")[i])
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Input(
                            line.volume,
                            { lines[index] = line.copy(volume = it) },
                            t("Quantity", "Quantità"),
                            Modifier.weight(1f),
                            true,
                            line.unit,
                        )
                        Input(
                            line.price,
                            { lines[index] = line.copy(price = it) },
                            t("Unit price", "Prezzo"),
                            Modifier.weight(1f),
                            true,
                        )
                    }
                    Input(
                        line.amount,
                        { lines[index] = line.copy(amount = it) },
                        t("Total", "Totale"),
                        numeric = true,
                        suffix = c.currency,
                    )
                    val q = line.volume.decimal()
                    val p = line.price.decimal()
                    if (q != null && p != null && q > 0 && p > 0) {
                        val computed = totalCents(q, p)
                        if (
                            computed != null &&
                                (line.amount.toCents()?.let { abs(it - computed) > 5 } != false)
                        ) {
                            Hint(
                                t("Check total", "Verifica totale") +
                                    " · " +
                                    t.money(computed, c.currency),
                                Coral,
                            )
                            TextButton({
                                lines[index] = line.copy(amount = t.plain(computed / 100.0, 2))
                            }) {
                                Text(t("Use calculated total", "Usa il totale calcolato"))
                            }
                        }
                    }
                }
            }
        }
        if (lines.size < 50)
            Secondary(
                t("Add another purchase", "Aggiungi un acquisto"),
                Icons.Rounded.Add,
                Modifier.fillMaxWidth(),
            ) {
                lines.add(PurchaseEdit("", "", "", "", "L"))
            }
        Setting(t("Full tank", "Pieno completo"), checked = full) { full = it }
        if (error.isNotBlank()) Hint(error, Danger)
        Primary(t("Save purchases", "Salva acquisti"), Icons.Rounded.Check, enabled = !u.busy) {
            val km = odo.decimal()?.times(c.units.km)
            val chosen = lines.filter { it.include }
            if (
                km == null ||
                    km < 0 ||
                    chosen.isEmpty() ||
                    chosen.any {
                        it.fuel.isBlank() ||
                            (it.volume.decimal() ?: 0.0) <= 0 ||
                            (it.amount.toCents() ?: -1) < 0 ||
                            (it.price.isNotBlank() && (it.price.decimal() ?: -1.0) < 0)
                    }
            )
                error =
                    t(
                        "Check odometer, fuel, quantity and total.",
                        "Controlla chilometraggio, carburante, quantità e totale.",
                    )
            else {
                val entries = chosen.mapIndexed { i, l ->
                    Fill(
                        car = c.id,
                        date = batch.date,
                        km = km,
                        liters = l.volume.decimal()!!,
                        cents = l.amount.toCents(),
                        full = full && chosen.indexOfLast { it.unit == l.unit } == i,
                        fuel = l.fuel,
                        station = station,
                        pricePerLiter = l.price.decimal(),
                        measure = l.unit,
                        stationId =
                            batch.stations
                                .getOrNull(selected)
                                ?.takeIf { !it.personal && it.name == station }
                                ?.id
                                .orEmpty(),
                        stop = batch.id,
                        at = batch.started,
                    )
                }
                u.task {
                    u.app.store.edit { b ->
                        if (b.fills.any { it.stop == id }) b else b.copy(fills = b.fills + entries)
                    }
                    u.app.watch.dismiss(id)
                    u.switch(Page.LOG)
                    u.message(t("Stop saved", "Sosta salvata"))
                }
            }
        }
        Secondary(
            t("Discard stop", "Scarta sosta"),
            Icons.Rounded.Delete,
            Modifier.fillMaxWidth(),
            Danger,
        ) {
            confirm = true
        }
    }
    if (confirm)
        Confirm(
            t("Discard?", "Scartare?"),
            t(
                "Original photos will stay in your gallery.",
                "Le foto originali resteranno nella galleria.",
            ),
            t("Discard", "Scarta"),
            { confirm = false },
            true,
        ) {
            u.task {
                u.app.watch.dismiss(id)
                u.back()
            }
        }
}
