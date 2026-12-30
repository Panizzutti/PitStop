package io.github.panizzutti.pitstop.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.genai.common.FeatureStatus
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.stops.*
import java.time.*
import kotlin.math.*
import kotlinx.coroutines.*

@Composable
fun More() {
    val t = LocalLang.current
    val u = LocalUi.current
    val c = LocalCar.current
    val enabled by u.app.watch.running.collectAsStateWithLifecycle()
    var nano by remember { mutableIntStateOf(-1) }
    var download by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { nano = Scanner.status() }
    Screen {
        VehicleHeader(t("Settings", "Impostazioni"))
        Tile(padding = 13, gap = 2) {
            ActionRow(
                t("App updates", "Aggiornamenti"),
                u.app.updates.release?.let {
                    t("New version", "Nuova versione") + " · " + it.versionName
                } ?: "PitStop " + io.github.panizzutti.pitstop.BuildConfig.VERSION_NAME,
                Icons.Rounded.SystemUpdate,
                if (u.app.updates.release == null) Blue else Mint,
            ) {
                u.go(Page.UPDATES)
            }
            ActionRow(
                t("Garage", "Garage"),
                t("Manage vehicles and units", "Veicoli e unità di misura"),
                Icons.Rounded.DirectionsCar,
            ) {
                u.go(Page.GARAGE)
            }
            ActionRow(
                t("Fuel stop detection", "Rileva rifornimenti"),
                if (enabled)
                    t("Active", "Attivo") +
                        " · " +
                        u.inbox.pending.size +
                        " " +
                        t("pending", "da verificare")
                else
                    t(
                        if (u.app.watch.adaptive) "Photos · Adaptive window"
                        else "Photos · 20 minutes",
                        if (u.app.watch.adaptive) "Foto · Finestra intelligente"
                        else "Foto · 20 minuti",
                    ),
                Icons.Rounded.AddAPhoto,
                Coral,
            ) {
                u.go(Page.WATCH)
            }
            ActionRow(
                t("Station prices", "Prezzi alla pompa"),
                "MIMIT · Diesel, HVO, GPL…",
                Icons.Rounded.LocalGasStation,
                Blue,
            ) {
                u.go(Page.MAP)
            }
            ActionRow(
                t("Statistics", "Statistiche"),
                t("Consumption and costs", "Consumi e costi"),
                Icons.Rounded.BarChart,
            ) {
                u.go(Page.STATS)
            }
        }
        Caption(t("Your data", "I tuoi dati"))
        Tile(padding = 13, gap = 3) {
            ActionRow(
                t("Import & export", "Importa ed esporta"),
                t("Fuelio, CSV and full backup", "Fuelio, CSV e backup completo"),
                Icons.Rounded.ImportExport,
            ) {
                u.go(Page.TRANSFER)
            }
            ActionRow(
                t("Personal server", "Server personale"),
                if (u.app.connection.configured)
                    t("Manual sync · OpenAI", "Sincronizzazione manuale · OpenAI")
                else
                    t(
                        "Local only · setup optional",
                        "Solo sul telefono · configurazione facoltativa",
                    ),
                Icons.Rounded.CloudSync,
                Blue,
            ) {
                u.go(Page.SYNC)
            }
        }
        Tile {
            Caption(t("Photo recognition", "Lettura foto"))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(
                    "OCR + " + t("display", "display"),
                    15,
                    White,
                    FontWeight.Bold,
                    Modifier.weight(1f),
                )
                Tag(t("Included", "Incluso"), Mint)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt("Gemini Nano", 15, White, FontWeight.Bold, Modifier.weight(1f))
                Tag(
                    when (nano) {
                        -1 -> "…"
                        FeatureStatus.AVAILABLE -> t("Available", "Disponibile")
                        FeatureStatus.DOWNLOADABLE -> t("Optional", "Facoltativo")
                        FeatureStatus.DOWNLOADING -> t("Downloading", "Download")
                        else -> t("Unavailable", "Non disponibile")
                    },
                    if (nano == FeatureStatus.AVAILABLE) Mint else Muted,
                )
            }
            if (nano == FeatureStatus.DOWNLOADABLE) {
                Hint(
                    t(
                        "The optional model can require a large download. Use Wi-Fi.",
                        "Il modello facoltativo può richiedere un download consistente. Usa il Wi-Fi.",
                    )
                )
                Secondary(
                    t("Download model", "Scarica modello"),
                    Icons.Rounded.Download,
                    Modifier.fillMaxWidth(),
                    enabled = !download,
                ) {
                    download = true
                    scope.launch {
                        runCatching { Scanner.download() }
                            .onFailure {
                                u.message(t("Model unavailable", "Modello non disponibile"))
                            }
                        nano = Scanner.status()
                        download = false
                    }
                }
            }
            if (download) LinearProgressIndicator(Modifier.fillMaxWidth())
            Hint(
                t(
                    "Photo scans run on this phone. To use OpenAI, configure your server and choose it for each photo.",
                    "Le scansioni avvengono sul dispositivo. Per usare OpenAI configura il server e selezionalo per la singola foto.",
                )
            )
        }
        Tile {
            Caption(t("Language", "Lingua"))
            Choose(listOf("English", "Italiano"), if (t.italian) 1 else 0) { u.language(it == 1) }
        }
        if (!u.demo)
            Secondary(
                t("Explore demo garage", "Prova il garage demo"),
                Icons.Rounded.PlayCircle,
                Modifier.fillMaxWidth(),
            ) {
                u.demo(true)
            }
        Hint(
            "PitStop " +
                io.github.panizzutti.pitstop.BuildConfig.VERSION_NAME +
                "  ·  Android 8+\n" +
                t("Station data", "Dati impianti") +
                " © MIMIT · IODL 2.0\nMapLibre · OpenFreeMap · © OpenMapTiles\n© OpenStreetMap contributors\nManrope · SIL OFL 1.1"
        )
    }
}

@Composable
fun Transfer(open: (String) -> Unit, save: (Export) -> Unit) {
    val t = LocalLang.current
    val u = LocalUi.current
    Screen {
        Tile {
            Caption(t("Migrate from Fuelio", "Passa da Fuelio"), Mint)
            Txt(t("Bring your logbook", "Importa il tuo storico"), 19, White, FontWeight.Bold)
            Hint(
                t(
                    "In Fuelio choose Settings → Backup → Export CSV. Choose one vehicle file at a time. Review quantities, currency and dates before importing.",
                    "In Fuelio scegli Impostazioni → Backup → Esporta CSV. Seleziona un veicolo alla volta e verifica quantità, valuta e date prima dell’importazione.",
                )
            )
            Primary(
                t("Open Fuelio CSV", "Apri CSV Fuelio"),
                Icons.Rounded.FileUpload,
                enabled = !u.busy,
            ) {
                open("csv")
            }
        }
        Tile(padding = 14, gap = 4) {
            Caption(t("Full backup", "Backup completo"))
            if (u.book.vehicles.isNotEmpty())
                ActionRow(
                    t("Save a backup", "Crea backup"),
                    t(
                        "All vehicles, entries and OBD data · JSON",
                        "Veicoli, registrazioni e dati OBD · JSON",
                    ),
                    Icons.Rounded.SaveAlt,
                ) {
                    save(Export.JSON)
                }
            ActionRow(
                t("Restore from JSON", "Ripristina da JSON"),
                t(
                    "Review before replacing local data",
                    "Verifica prima di sostituire i dati locali",
                ),
                Icons.Rounded.Restore,
                Coral,
            ) {
                open("json")
            }
            ActionRow(
                t("Sync with server", "Sincronizza con il server"),
                t("Optional · HTTPS", "Facoltativo · HTTPS"),
                Icons.Rounded.CloudSync,
                Blue,
            ) {
                u.go(Page.SYNC)
            }
            Hint(
                t(
                    "Files are readable by anyone with access. Store them privately. Tokens, photos and pending stops are excluded.",
                    "I file sono leggibili da chi può accedervi. Conservali in privato. Token, foto e soste in attesa sono esclusi.",
                )
            )
        }
        u.car?.let { c ->
            Tile(padding = 14, gap = 4) {
                Caption(c.name)
                ActionRow(
                    t("Fuel and costs CSV", "CSV carburante e spese"),
                    t("One vehicle · Fuelio layout", "Un veicolo · tracciato Fuelio"),
                    Icons.Rounded.TableChart,
                ) {
                    save(Export.LOG)
                }
                ActionRow(
                    t("Sensor readings CSV", "CSV letture OBD"),
                    t("All sessions · SI units", "Tutte le sessioni · unità SI"),
                    Icons.Rounded.MonitorHeart,
                    Blue,
                ) {
                    save(Export.SENSORS)
                }
            }
        }
    }
}

@Composable
fun ImportPreview() {
    val t = LocalLang.current
    val u = LocalUi.current
    val source = u.csv
    var names by remember(source) { mutableStateOf(source?.fuelNames.orEmpty()) }
    val migration = remember(source, names) { source?.withFuelNames(names) }
    val backup = u.restore
    val vehicles = u.book.vehicles
    var which by remember {
        mutableIntStateOf(
            vehicles.indexOfFirst { it.name.equals(migration?.vehicle?.name, true) } + 1
        )
    }
    var currency by remember { mutableStateOf(migration?.vehicle?.currency ?: "EUR") }
    val target = vehicles.getOrNull(which - 1)
    var name by remember { mutableStateOf(migration?.vehicle?.name.orEmpty()) }
    var confirm by remember { mutableStateOf(false) }
    val close = {
        u.csv = null
        u.restore = null
    }
    FullDialog(
        if (migration != null) t("Review import", "Controlla importazione")
        else t("Restore backup", "Ripristina backup"),
        close,
    ) {
        Screen {
            if (migration != null) {
                val (fills, costs) =
                    remember(which, migration) { migration.countNew(u.book, target) }
                val ignored =
                    migration.fills.size + migration.costs.size - fills - costs +
                        migration.duplicates
                val units = migration.vehicle.units
                Tile {
                    Caption("Fuelio  ·  " + units.distance + " / " + units.volume, Mint)
                    Txt(migration.vehicle.name, 20, White, FontWeight.ExtraBold)
                    Row {
                        Metric(
                            t("New purchases", "Nuove erogazioni"),
                            fills.toString(),
                            modifier = Modifier.weight(1f),
                            tint = Mint,
                        )
                        Metric(
                            t("New costs", "Nuove spese"),
                            costs.toString(),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (migration.fills.isNotEmpty())
                        Hint(
                            t.date(migration.fills.minOf { it.date }) +
                                " – " +
                                t.date(migration.fills.maxOf { it.date })
                        )
                    if (migration.fills.isNotEmpty()) {
                        val levels = migration.fills.count { it.tankAfterL != null }
                        Hint(
                            t("Visits in file", "Soste nel file") +
                                " · " +
                                migration.visits +
                                if (levels == 0) ""
                                else
                                    "    " +
                                        t("Tank readings", "Livelli serbatoio") +
                                        " · " +
                                        levels,
                            Mint,
                        )
                        val liters =
                            migration.fills.filter { it.measure == "L" }.sumOf { it.liters }
                        val cents = migration.fills.sumOf { it.cents ?: 0L }
                        if (liters > 0)
                            Hint(
                                t.num(liters / units.liters, 3) +
                                    " " +
                                    units.volume +
                                    (if (migration.fills.all { it.cents != null })
                                        "    ·    " +
                                            t.money(
                                                cents,
                                                target?.currency
                                                    ?: currency.takeIf { it.length == 3 }
                                                    ?: "EUR",
                                            )
                                    else "")
                            )
                        if (migration.vehicle.capacityL != null)
                            Hint(
                                t("Tank capacity", "Capacità serbatoio") +
                                    " · " +
                                    t.num(migration.vehicle.capacityL / units.liters, 2) +
                                    " " +
                                    units.volume
                            )
                        if (
                            target?.capacityL != null &&
                                migration.vehicle.capacityL != null &&
                                abs(target.capacityL - migration.vehicle.capacityL) > .001
                        )
                            Hint(
                                t(
                                    "Keeping existing tank capacity",
                                    "Mantengo la capacità già impostata",
                                ) +
                                    " · " +
                                    t.num(target.capacityL / units.liters, 2) +
                                    " " +
                                    units.volume,
                                Coral,
                            )
                    }
                    if (migration.ignoredLevels.isNotEmpty())
                        Hint(
                            t(
                                "Invalid tank reading, purchase kept. Rows ",
                                "Livello non valido, acquisto conservato. Righe ",
                            ) + migration.ignoredLevels.take(20).joinToString(", "),
                            Coral,
                        )
                    if (ignored > 0)
                        Hint(t("Duplicates ignored", "Duplicati ignorati") + " · " + ignored, Coral)
                    if (migration.skippedTemplates > 0)
                        Hint(
                            t("Templates skipped", "Modelli ignorati") +
                                " · " +
                                migration.skippedTemplates,
                            Coral,
                        )
                    if (migration.rejected.isNotEmpty())
                        Hint(
                            t("Unreadable lines", "Righe non leggibili") +
                                " (" +
                                migration.rejected.size +
                                "): " +
                                migration.rejected.take(20).joinToString(", "),
                            Danger,
                        )
                }
                if (names.isNotEmpty())
                    Tile {
                        Caption(t("Check fuel types", "Verifica i carburanti"), Blue)
                        Hint(
                            t(
                                "Fuelio uses numeric codes. Edit the suggested names for all matching purchases.",
                                "Fuelio usa codici numerici. Puoi cambiare il nome proposto per tutte le erogazioni con lo stesso codice.",
                            )
                        )
                        val counts =
                            remember(source) {
                                source?.fills?.groupingBy { it.fuelioType }?.eachCount().orEmpty()
                            }
                        names.forEach { (code, fuelName) ->
                            Input(
                                fuelName,
                                { names = names + (code to it.take(80)) },
                                "Fuelio " +
                                    code +
                                    "  ·  " +
                                    counts[code] +
                                    if (counts[code] == 1) t(" purchase", " erogazione")
                                    else t(" purchases", " erogazioni"),
                            )
                        }
                    }
                Choose(
                    listOf(t("New vehicle", "Nuovo veicolo")) + vehicles.map { it.name },
                    which,
                ) {
                    which = it
                }
                if (target == null) {
                    Input(name, { name = it.take(100) }, t("Name", "Nome"))
                    Input(
                        currency,
                        { currency = it.uppercase().filter { ch -> ch in 'A'..'Z' }.take(3) },
                        t("Currency", "Valuta"),
                    )
                } else Hint(t("Add to", "Aggiungi a") + " " + target.name + " · " + target.currency)
                Hint(
                    t(
                        "No currency conversion. Check the currency matches the original file.",
                        "Nessuna conversione di valuta. Controlla che la valuta coincida con quella del file.",
                    )
                )
                Primary(
                    t("Import", "Importa") + " " + (fills + costs),
                    Icons.Rounded.Check,
                    enabled =
                        !u.busy &&
                            fills + costs > 0 &&
                            names.values.none { it.isBlank() } &&
                            (target != null || name.isNotBlank() && currency.length == 3),
                ) {
                    val car =
                        target ?: migration.vehicle.copy(name = name.trim(), currency = currency)
                    u.edit(
                        t("Import completed", "Importazione completata"),
                        {
                            close()
                            u.select(car.id)
                            u.switch(Page.HOME)
                        },
                    ) {
                        migration.applyTo(it, car)
                    }
                }
            }
            if (backup != null) {
                Tile {
                    Caption(t("Backup contents", "Contenuto backup"))
                    Txt(
                        backup.vehicles.joinToString(" · ") { it.name }.ifBlank { "—" },
                        18,
                        White,
                        FontWeight.ExtraBold,
                    )
                    Hint(
                        "${backup.fills.size} " +
                            t("fill-ups", "rifornimenti") +
                            " · ${backup.costs.size} " +
                            t("costs", "spese") +
                            " · ${backup.drives.size} ${t("sessions","sessioni")}"
                    )
                }
                val allowed = !u.link.active && u.inbox.active == null && u.inbox.pending.isEmpty()
                if (!allowed)
                    Hint(
                        t(
                            "Finish active recordings and review pending stops first.",
                            "Termina le registrazioni e verifica le soste in attesa.",
                        ),
                        Coral,
                    )
                Hint(
                    t(
                        "This replaces the entire phone log. Export the current version before restoring.",
                        "L’intero registro locale verrà sostituito. Esporta la versione attuale prima del ripristino.",
                    ),
                    Coral,
                )
                Primary(
                    t("Restore", "Ripristina"),
                    Icons.Rounded.Restore,
                    enabled = !u.busy && allowed,
                ) {
                    confirm = true
                }
                if (confirm)
                    Confirm(
                        t("Replace local data?", "Sostituire i dati locali?"),
                        t(
                            "The change cannot be undone without another backup.",
                            "La modifica è irreversibile senza un altro backup.",
                        ),
                        t("Replace", "Sostituisci"),
                        { confirm = false },
                        true,
                    ) {
                        u.task {
                            u.app.store.restore(backup)
                            close()
                            u.switch(Page.HOME)
                            u.message(t("Backup restored", "Backup ripristinato"))
                        }
                    }
            }
        }
    }
}

@Composable
fun Synchronization() {
    val u = LocalUi.current
    val t = LocalLang.current
    val connection = u.app.connection
    var saved by remember { mutableStateOf(connection.configured) }
    var address by remember { mutableStateOf(connection.address) }
    val tokenField = remember { TextFieldState() }
    val token = tokenField.text.toString()
    var plan by remember { mutableStateOf<Plan?>(null) }
    var phone by remember { mutableStateOf(true) }
    var confirm by remember { mutableStateOf(false) }
    var clear by remember { mutableStateOf(false) }
    val blocked = u.link.active || u.inbox.active != null
    fun preview() {
        u.task {
            plan = withContext(Dispatchers.IO) { u.app.store.plan(connection.client()) }
        }
    }
    val grant =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) preview()
            else u.message(t("Local access denied", "Accesso alla rete locale negato"))
        }

    Screen {
        Caption(if (saved) t("Configured", "Configurato") else t("Optional", "Facoltativo"), Mint)
        Hint(
            t(
                "A PitStop server can sync all vehicles and analyze photos with OpenAI. Sync runs only when you request it. Your personal server stores a readable copy of your log.",
                "Un server PitStop può sincronizzare i veicoli e leggere le foto con OpenAI. La sincronizzazione parte solo su richiesta. Il server conserva una copia leggibile del registro.",
            )
        )
        Input(
            address,
            {
                address = it
                plan = null
            },
            "HTTPS",
            hint = "https://example.org/pitstop/",
            enabled = !u.busy,
        )
        OutlinedSecureTextField(
            tokenField,
            Modifier.fillMaxWidth(),
            enabled = !u.busy,
            label = { Text(t("Server token", "Token del server")) },
            placeholder =
                if (saved)
                    ({
                        Text(
                            t("Saved on this device", "Salvato su questo dispositivo"),
                            color = Muted,
                        )
                    })
                else null,
            shape = SmallRadius,
            colors =
                OutlinedTextFieldDefaults.colors(
                    unfocusedBorderColor = Line,
                    unfocusedLabelColor = Muted,
                    focusedBorderColor = Mint,
                    focusedTextColor = White,
                    unfocusedTextColor = White,
                ),
        )
        LaunchedEffect(token) { if (token.isNotEmpty()) plan = null }
        Hint(
            t(
                "Use the PitStop access token. Keep the OpenAI API key on the server.",
                "Usa il token di accesso PitStop. Conserva la chiave API OpenAI sul server.",
            )
        )
        if (!saved || token.isNotBlank() || address != connection.address) {
            Primary(
                t("Save connection", "Salva connessione"),
                Icons.Rounded.Lock,
                enabled =
                    !u.busy &&
                        validToken(token.trim()) &&
                        runCatching { serverAddress(address) }.isSuccess,
            ) {
                u.task {
                    withContext(Dispatchers.IO) { connection.save(address, token) }
                    saved = true
                    tokenField.clearText()
                    address = connection.address
                    plan = null
                    u.message(t("Connection saved", "Connessione salvata"))
                }
            }
        } else {
            if (u.local.lastSync > 0)
                Hint(t("Last sync", "Ultima sincronizzazione") + " · " + t.time(u.local.lastSync))
            if (blocked)
                Hint(
                    t(
                        "End active recordings and stops before syncing.",
                        "Concludi registrazioni e soste prima di sincronizzare.",
                    ),
                    Coral,
                )
            Primary(
                t("Preview sync", "Anteprima sincronizzazione"),
                Icons.Rounded.Sync,
                enabled = !u.busy && !blocked,
            ) {
                preview()
            }
            if (
                Build.VERSION.SDK_INT >= 37 &&
                    u.app.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) !=
                        PackageManager.PERMISSION_GRANTED
            )
                TextButton({ grant.launch(Manifest.permission.ACCESS_LOCAL_NETWORK) }) {
                    Text(t("Allow a LAN server", "Autorizza server sulla rete locale"))
                }
        }
        val p = plan
        if (p != null) {
            val result = if (phone) p.phone else p.server
            Tile {
                Caption(t("Changes", "Modifiche"), Mint)
                Txt(t("To phone", "Sul telefono") + " · " + result.received)
                Txt(t("To server", "Sul server") + " · " + result.sent)
                if (result.deletions > 0)
                    Hint(
                        t("Records to delete", "Registrazioni da eliminare") +
                            " · " +
                            result.deletions,
                        Coral,
                    )
                if (result.conflicts > 0) {
                    Hint(
                        t(
                            "Same records changed on both sides. Choose which version wins.",
                            "Le stesse voci sono cambiate su entrambi i dispositivi. Scegli quale versione tenere.",
                        ) + " · " + result.conflicts,
                        Coral,
                    )
                    Choose(
                        listOf(t("Phone", "Telefono"), t("Server", "Server")),
                        if (phone) 0 else 1,
                    ) {
                        phone = it == 0
                    }
                }
                Hint(
                    t("Vehicles after sync", "Veicoli dopo la sincronizzazione") +
                        " · " +
                        result.combined.vehicles.joinToString(", ") { it.name }
                )
                val orphans =
                    u.inbox.pending.any { batch ->
                        result.combined.vehicles.none { it.id == batch.car }
                    }
                if (orphans)
                    Hint(
                        t("Review pending stops first.", "Verifica prima le soste in attesa."),
                        Coral,
                    )
                Primary(
                    t("Apply sync", "Sincronizza"),
                    Icons.Rounded.DoneAll,
                    enabled = !blocked && !u.busy && !orphans,
                ) {
                    confirm = true
                }
            }
            if (confirm)
                Confirm(
                    t("Apply changes?", "Applicare le modifiche?"),
                    t(
                        "Both devices will use this combined log.",
                        "Il telefono e il server useranno il registro unificato.",
                    ),
                    t("Apply", "Applica"),
                    { confirm = false },
                ) {
                    u.task {
                        withContext(Dispatchers.IO) {
                            u.app.store.confirm(connection.client(), p, phone)
                        }
                        plan = null
                        u.switch(Page.HOME)
                        u.message(t("Synchronized", "Sincronizzazione completata"))
                    }
                }
        }
        if (saved)
            Secondary(
                t("Forget server", "Dimentica server"),
                Icons.Rounded.LinkOff,
                Modifier.fillMaxWidth(),
                Danger,
                enabled = !u.busy,
            ) {
                clear = true
            }
    }
    if (clear)
        Confirm(
            t("Forget server?", "Dimenticare il server?"),
            t(
                "Remove the saved token from this phone. No logs will be deleted.",
                "Rimuovi il token salvato dal telefono. I registri resteranno intatti.",
            ),
            t("Remove", "Rimuovi"),
            { clear = false },
        ) {
            u.task {
                withContext(Dispatchers.IO) { connection.clear() }
                address = ""
                tokenField.clearText()
                plan = null
                saved = false
            }
        }
}
