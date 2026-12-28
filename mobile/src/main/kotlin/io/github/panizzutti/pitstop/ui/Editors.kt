package io.github.panizzutti.pitstop.ui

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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.stops.*
import java.time.*
import kotlin.math.*
import kotlinx.coroutines.*

@Composable
fun FullDialog(title: String, onExit: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val t = LocalLang.current
    Dialog(
        onExit,
        DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = Ink) {
            Column(
                Modifier.fillMaxSize().safeDrawingPadding().imePadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(Modifier.widthIn(max = 680.dp).fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onExit) { Icon(Icons.Rounded.Close, t("Close", "Chiudi")) }
                        Txt(title, 21, White, FontWeight.ExtraBold, Modifier.weight(1f), lines = 2)
                    }
                    content()
                }
            }
        }
    }
}

@Composable
fun Garage() {
    val t = LocalLang.current
    val u = LocalUi.current
    Screen {
        u.book.vehicles.forEach { v ->
            val selected = u.car?.id == v.id
            val summary = remember(v.id, u.book) { u.book.summary(v.id) }
            Tile(
                click = {
                    u.select(v.id)
                    u.switch(Page.HOME)
                }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Disc(Icons.Rounded.DirectionsCar, if (selected) Mint else Muted, 46)
                    Column(Modifier.weight(1f)) {
                        Txt(v.name, 18, White, FontWeight.ExtraBold)
                        Hint(
                            listOf(v.plate, v.fuel, v.currency)
                                .filter { it.isNotBlank() }
                                .joinToString(" · ")
                        )
                    }
                    IconButton({ u.go(Page.CAR, v.id) }) {
                        Icon(Icons.Rounded.Edit, t("Edit", "Modifica"), tint = Muted)
                    }
                }
                HorizontalDivider(color = Line)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Txt(
                        t.num(summary.km?.div(v.units.km), 0) + " " + v.units.distance,
                        17,
                        White,
                        FontWeight.Bold,
                        Modifier.weight(1f),
                    )
                    if (selected) Tag(t("Selected", "In uso"), Mint, Icons.Rounded.Check)
                }
            }
        }
        Primary(t("Add vehicle", "Aggiungi veicolo"), Icons.Rounded.Add) { u.go(Page.CAR) }
        if (!u.demo)
            Secondary(
                t("Import from Fuelio", "Importa da Fuelio"),
                Icons.Rounded.FileUpload,
                Modifier.fillMaxWidth(),
            ) {
                u.go(Page.TRANSFER)
            }
    }
}

@Composable
fun CarEditor(id: String) {
    val t = LocalLang.current
    val u = LocalUi.current
    val current = remember(id) { u.book.vehicles.find { it.id == id } ?: Vehicle(name = "") }
    var name by rememberSaveable { mutableStateOf(current.name) }
    var plate by rememberSaveable { mutableStateOf(current.plate) }
    var fuel by rememberSaveable { mutableStateOf(current.fuel) }
    var note by rememberSaveable { mutableStateOf(current.note) }
    var units by rememberSaveable { mutableStateOf(current.units) }
    var capacity by rememberSaveable { mutableStateOf(t.plain(current.capacityL)) }
    var seed by rememberSaveable { mutableStateOf(t.plain(current.seedL100)) }
    var currency by rememberSaveable { mutableStateOf(current.currency) }
    var confirm by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf("") }
    val hasMoney = u.book.fills.any { it.car == id } || u.book.costs.any { it.car == id }
    val protected =
        !u.demo &&
            ((u.link.active && u.link.car == id) ||
                (id.isNotBlank() && u.gps.car == id) ||
                u.inbox.active?.car == id ||
                u.inbox.pending.any { it.car == id })
    Screen {
        Input(
            name,
            { name = it.take(100) },
            t("Vehicle name", "Nome veicolo"),
            hint = t("My car", "La mia auto"),
        )
        Caption(t("Default fuel", "Carburante abituale"))
        val fuels =
            listOf("Diesel", "HVO", t("Petrol", "Benzina"), t("LPG", "GPL"), t("CNG", "Metano"))
        Choose(fuels, fuels.indexOf(fuel)) { fuel = fuels[it] }
        Input(fuel, { fuel = it.take(80) }, t("Fuel type", "Tipo di carburante"))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Input(plate, { plate = it.take(40) }, t("Plate", "Targa"), Modifier.weight(1f))
            Input(
                capacity,
                { capacity = it },
                t("Tank", "Serbatoio"),
                Modifier.weight(1f),
                true,
                "L",
            )
        }
        Input(
            seed,
            { seed = it },
            t("Initial consumption · optional", "Consumo iniziale · facoltativo"),
            numeric = true,
            suffix = "L/100 km",
        )
        Hint(
            t(
                "Used until you log two consecutive full tanks.",
                "Serve per le prime stime finché registri due pieni consecutivi.",
            )
        )
        Caption(t("Units", "Unità di misura"))
        Choose(Units.entries.map { it.distance + " · " + it.volume }, units.ordinal) {
            units = Units.entries[it]
        }
        Input(
            currency,
            { currency = it.uppercase().filter { ch -> ch in 'A'..'Z' }.take(3) },
            t("Currency", "Valuta"),
            hint = "EUR",
            enabled = !hasMoney,
        )
        if (hasMoney)
            Hint(
                t(
                    "Currency stays fixed after the first entry.",
                    "La valuta resta fissa dopo la prima registrazione.",
                )
            )
        Input(note, { note = it.take(4000) }, t("Notes", "Note"), lines = 2)
        if (error.isNotBlank()) Hint(error, Danger)
        Primary(t("Save vehicle", "Salva veicolo"), Icons.Rounded.Check, enabled = !u.busy) {
            val cap = capacity.decimal()
            if (
                name.isBlank() ||
                    currency.length != 3 ||
                    (seed.isNotBlank() && seed.decimal()?.let { it in 0.01..1000.0 } != true) ||
                    (capacity.isNotBlank() && (cap == null || cap <= 0 || cap > 1e6))
            ) {
                error =
                    t(
                        "Check name, currency, consumption and tank capacity.",
                        "Controlla nome, valuta, consumo e capacità del serbatoio.",
                    )
            } else {
                val v =
                    current.copy(
                        name = name.trim(),
                        fuel = fuel.trim(),
                        plate = plate.trim(),
                        capacityL = cap,
                        seedL100 = seed.decimal(),
                        units = units,
                        currency = currency,
                        note = note,
                    )
                u.edit(
                    t("Vehicle saved", "Veicolo salvato"),
                    {
                        u.select(v.id)
                        u.switch(Page.HOME)
                    },
                ) {
                    it.copy(vehicles = it.vehicles.upsert(v))
                }
            }
        }
        if (id.isNotBlank()) {
            Secondary(
                t("Delete vehicle", "Elimina veicolo"),
                Icons.Rounded.DeleteOutline,
                Modifier.fillMaxWidth(),
                Danger,
                enabled = !protected && !u.busy,
            ) {
                confirm = true
            }
            if (protected)
                Hint(
                    t(
                        "End recording and review pending photos first.",
                        "Concludi la registrazione e verifica prima le foto in attesa.",
                    )
                )
        }
    }
    if (confirm)
        Confirm(
            t("Delete vehicle?", "Eliminare il veicolo?"),
            t(
                "All fill-ups, expenses and OBD sessions for this vehicle will also be deleted.",
                "Verranno eliminati anche i rifornimenti, le spese e le sessioni OBD del veicolo.",
            ),
            t("Delete", "Elimina"),
            { confirm = false },
            true,
        ) {
            u.edit(t("Vehicle deleted", "Veicolo eliminato"), { u.switch(Page.HOME) }) {
                it.withoutCar(id)
            }
        }
}

@Composable
fun CostEditor(id: String) {
    val t = LocalLang.current
    val u = LocalUi.current
    val c = LocalCar.current
    val categories =
        listOf(
            t("Service", "Manutenzione"),
            t("Insurance", "Assicurazione"),
            t("Tax", "Bollo"),
            t("Tolls", "Pedaggi"),
            t("Parking", "Parcheggi"),
            t("Other", "Altro"),
        )
    val old = u.book.costs.find { it.id == id }
    var day by rememberSaveable { mutableStateOf(old?.date ?: LocalDate.now().toString()) }
    var amount by rememberSaveable { mutableStateOf(t.plain(old?.cents?.div(100.0), 2)) }
    var km by rememberSaveable { mutableStateOf(t.plain(old?.km?.div(c.units.km))) }
    var title by rememberSaveable { mutableStateOf(old?.title.orEmpty()) }
    var cat by rememberSaveable { mutableStateOf(old?.category ?: categories.first()) }
    var note by rememberSaveable { mutableStateOf(old?.note.orEmpty()) }
    var due by rememberSaveable { mutableStateOf(old?.dueOn.orEmpty()) }
    var dueKm by rememberSaveable { mutableStateOf(t.plain(old?.dueKm?.div(c.units.km))) }
    var done by rememberSaveable { mutableStateOf(old?.done == true) }
    var error by rememberSaveable { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    Screen {
        Caption(c.name, Mint)
        DayField(day, t("Date", "Data")) { day = it }
        Choose(categories, categories.indexOf(cat)) { cat = categories[it] }
        Input(title, { title = it.take(256) }, t("Description", "Descrizione"), hint = cat)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Input(
                amount,
                { amount = it },
                t("Cost", "Spesa"),
                Modifier.weight(1f),
                true,
                t.currency(c.currency),
            )
            Input(
                km,
                { km = it },
                t("Odometer", "Contachilometri"),
                Modifier.weight(1f),
                true,
                c.units.distance,
            )
        }
        Input(note, { note = it.take(4000) }, t("Notes", "Note"), lines = 2)
        Tile {
            Caption(t("Next due · optional", "Scadenza · facoltativa"))
            DayField(due, t("Due date", "Scadenza"), true) { due = it }
            Input(
                dueKm,
                { dueKm = it },
                t("Due at", "Scadenza a"),
                numeric = true,
                suffix = c.units.distance,
            )
            Hint(t("Due dates appear on the dashboard.", "Le scadenze compaiono nella panoramica."))
            if (due.isNotEmpty() || dueKm.isNotBlank())
                Setting(t("Completed", "Completata"), checked = done) { done = it }
        }
        if (error.isNotEmpty()) Hint(error, Danger)
        Primary(t("Save cost", "Salva spesa"), Icons.Rounded.Check, enabled = !u.busy) {
            val price = amount.toCents()
            if (
                price == null ||
                    price < 0 ||
                    listOf(km, dueKm).any { it.isNotBlank() && (it.decimal() ?: -1.0) < 0 }
            )
                error = t("Check the amount and distances.", "Verifica importo e distanze.")
            else {
                val cost =
                    Cost(
                        old?.id ?: uuid(),
                        c.id,
                        day,
                        title.trim().ifBlank { cat },
                        cat,
                        price,
                        km.decimal()?.times(c.units.km),
                        note,
                        due,
                        dueKm.decimal()?.times(c.units.km),
                        done,
                    )
                u.edit(t("Cost saved", "Spesa salvata")) { it.copy(costs = it.costs.upsert(cost)) }
            }
        }
        if (old != null)
            Secondary(
                t("Delete cost", "Elimina spesa"),
                Icons.Rounded.Delete,
                Modifier.fillMaxWidth(),
                Danger,
            ) {
                confirm = true
            }
    }
    if (confirm)
        Confirm(
            t("Delete cost?", "Eliminare la spesa?"),
            title,
            t("Delete", "Elimina"),
            { confirm = false },
            true,
        ) {
            u.edit(t("Cost deleted", "Spesa eliminata")) { b ->
                b.copy(costs = b.costs.filterNot { it.id == id })
            }
        }
}
