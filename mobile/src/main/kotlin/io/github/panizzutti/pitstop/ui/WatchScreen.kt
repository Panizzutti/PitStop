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
    var onOpen by remember { mutableStateOf(prefs.getBoolean("reviewOnOpen", true)) }
    var full by remember { mutableStateOf(prefs.getBoolean("autoFull", true)) }
    var live by remember { mutableStateOf(prefs.getBoolean("livePrices", false)) }
    var confirm by remember { mutableStateOf(false) }
    var adaptive by remember { mutableStateOf(watch.adaptive) }
    var skip by remember(active?.id) { mutableStateOf(false) }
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
                WindowStatus(active, now)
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
                if (running) {
                    Primary(t("Finish now", "Concludi adesso"), Icons.Rounded.DoneAll) {
                        StopService.action(u.app, "FINISH")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (active.end < active.started + MAX_MANUAL && now < active.end)
                            Secondary(
                                "+ 10 min",
                                Icons.Rounded.MoreTime,
                                Modifier.weight(1f),
                                Blue,
                            ) {
                                StopService.action(u.app, "EXTEND")
                            }
                        Secondary(
                            t("Skip stop", "Salta sosta"),
                            modifier = Modifier.weight(1f),
                            tint = Muted,
                        ) {
                            skip = true
                        }
                    }
                } else
                    Secondary(
                        t("Move to review", "Sposta in verifica"),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        u.task { watch.finish(true) }
                    }
            }
        } else if (running)
            Secondary(
                t("Manual stop · 20 minutes", "Sosta manuale · 20 minuti"),
                Icons.Rounded.Timer,
                Modifier.fillMaxWidth(),
            ) {
                StopService.action(u.app, "MANUAL")
            }
        AdaptiveSettings(adaptive, active != null) {
            adaptive = it
            prefs.edit { putBoolean("adaptiveStops", it) }
        }
        if (u.inbox.pending.isNotEmpty()) {
            Caption(t("To review", "Da verificare"), Coral)
            u.inbox.pending.forEach { batch ->
                Tile(padding = 12) {
                    ActionRow(
                        batch.matchingStation()?.name
                            ?: if (batch.stations.size > 1) t("Check station", "Verifica impianto")
                            else t("Fuel stop", "Sosta"),
                        t.time(batch.started) + " · " + batch.hits.size + " " + t("photos", "foto"),
                        Icons.Rounded.PhotoLibrary,
                        Coral,
                    ) {
                        u.reviewStop(batch)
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
                    "Only new camera shots from the stop. Changes apply to the next stop.",
                    "Solo i nuovi scatti della fotocamera durante la sosta. Le modifiche valgono dalla prossima sosta.",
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
                t("Review when opening", "Conferma all’apertura"),
                t(
                    "See proposals with the station, products and reason for review.",
                    "Vedi le proposte con distributore, prodotti e motivo del dubbio.",
                ),
                onOpen,
            ) {
                onOpen = it
                prefs.edit { putBoolean("reviewOnOpen", it) }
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
                    "At the pump, take one photo per fuel and one of the total odometer. PitStop checks the photos on this device and groups them when the stop ends.",
                    "Alla pompa scatta una foto per carburante e una del contachilometri totale. PitStop le legge sul telefono e le raggruppa alla chiusura della sosta.",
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
    if (skip && active != null)
        Confirm(
            t("Skip this stop?", "Saltare questa sosta?"),
            t(
                "PitStop discards this draft and keeps monitoring. Original photos stay in your gallery.",
                "PitStop scarterà questa bozza e continuerà il rilevamento. Le foto restano in galleria.",
            ),
            t("Skip stop", "Salta sosta"),
            { skip = false },
            true,
        ) {
            StopService.action(u.app, "SKIP")
        }
    if (confirm)
        Confirm(
            t("Enable detection?", "Attivare il rilevamento?"),
            t(
                "PitStop uses precise background location with a notification and reads new camera photos only during stops. It stores no route or photo copies. You can stop at any time." +
                    if (adaptive)
                        " Adaptive mode remembers up to 48 station visits per vehicle for 90 days on this phone."
                    else "",
                "PitStop usa la posizione precisa in background con una notifica e legge i nuovi scatti solo durante la sosta. Non archivia percorsi né copie delle foto. Puoi interrompere quando vuoi." +
                    if (adaptive)
                        " La modalità intelligente conserva su questo telefono fino a 48 soste per veicolo per 90 giorni."
                    else "",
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
                here == null || here.accuracy !in 0.1f..65f || here.phoneTimeIfFresh(20_000) == null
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
