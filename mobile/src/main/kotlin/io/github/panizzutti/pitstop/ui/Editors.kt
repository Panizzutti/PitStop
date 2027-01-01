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
import io.github.panizzutti.pitstop.R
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
                        IconButton(onExit) { Icon(Icons.Rounded.Close, t(R.string.ps_close)) }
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
                            listOf(v.plate, t.fuel(v.fuel), v.currency)
                                .filter { it.isNotBlank() }
                                .joinToString(" · ")
                        )
                    }
                    IconButton({ u.go(Page.CAR, v.id) }) {
                        Icon(Icons.Rounded.Edit, t(R.string.ps_edit), tint = Muted)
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
                    if (selected) Tag(t(R.string.ps_selected), Mint, Icons.Rounded.Check)
                }
            }
        }
        Primary(t(R.string.ps_add_vehicle), Icons.Rounded.Add) { u.go(Page.CAR) }
        if (!u.demo)
            Secondary(
                t(R.string.ps_import_from_fuelio),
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
    val fuels = listOf("Diesel", "HVO", "Benzina", "GPL", "Metano")
    val fuelLabels = fuels.map(t::fuel)
    var fuel by rememberSaveable { mutableStateOf(t.fuel(current.fuel)) }
    var note by rememberSaveable { mutableStateOf(current.note) }
    var units by rememberSaveable { mutableStateOf(current.units) }
    var capacity by rememberSaveable { mutableStateOf(t.plain(current.capacityL)) }
    var seed by rememberSaveable { mutableStateOf(t.plain(current.seedL100)) }
    var currency by rememberSaveable { mutableStateOf(current.currency) }
    var confirm by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf("") }
    fun Book.hasEntries() = fills.any { it.car == id } || costs.any { it.car == id }
    val hasMoney = u.book.hasEntries()
    val protected = u.protectsVehicle(id)
    LaunchedEffect(protected) { if (protected) confirm = false }
    // A verified stop can arrive while a draft currency is being edited.
    LaunchedEffect(hasMoney) { if (hasMoney) currency = current.currency }
    Screen {
        Input(
            name,
            { name = it.take(100) },
            t(R.string.ps_vehicle_name),
            hint = t(R.string.ps_my_car),
        )
        Caption(t(R.string.ps_default_fuel))
        Choose(fuelLabels, fuelLabels.indexOf(fuel)) { fuel = fuelLabels[it] }
        Input(fuel, { fuel = it.take(80) }, t(R.string.ps_fuel_type))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Input(plate, { plate = it.take(40) }, t(R.string.ps_plate), Modifier.weight(1f))
            Input(
                capacity,
                { capacity = it },
                t(R.string.ps_tank_1),
                Modifier.weight(1f),
                true,
                "L",
            )
        }
        Input(
            seed,
            { seed = it },
            t(R.string.ps_initial_consumption_optional),
            numeric = true,
            suffix = "L/100 km",
        )
        Hint(t(R.string.ps_used_until_you_log_two_consecutive_full))
        Caption(t(R.string.ps_units))
        Choose(Units.entries.map { it.distance + " · " + it.volume }, units.ordinal) {
            units = Units.entries[it]
        }
        Input(
            if (hasMoney) current.currency else currency,
            { currency = it.uppercase().filter { ch -> ch in 'A'..'Z' }.take(3) },
            t(R.string.ps_currency),
            hint = "EUR",
            enabled = !hasMoney,
        )
        if (hasMoney) Hint(t(R.string.ps_currency_stays_fixed_after_the_first_entry))
        Input(note, { note = it.take(4000) }, t(R.string.ps_notes), lines = 2)
        if (error.isNotBlank()) Hint(error, Danger)
        Primary(t(R.string.ps_save_vehicle), Icons.Rounded.Check, enabled = !u.busy) {
            val cap = capacity.decimal()
            if (
                name.isBlank() ||
                    currency.length != 3 ||
                    (seed.isNotBlank() && seed.decimal()?.let { it in 0.01..1000.0 } != true) ||
                    (capacity.isNotBlank() && (cap == null || cap <= 0 || cap > 1e6))
            ) {
                error = t(R.string.ps_check_name_currency_consumption_and_tank_capacity)
            } else {
                val v =
                    current.copy(
                        name = name.trim(),
                        // Keep the stored product (including custom labels) when editing other
                        // fields.
                        fuel =
                            if (fuel == t.fuel(current.fuel)) current.fuel
                            else fuels.getOrNull(fuelLabels.indexOf(fuel.trim())) ?: fuel.trim(),
                        plate = plate.trim(),
                        capacityL = cap,
                        seedL100 = seed.decimal(),
                        units = units,
                        currency = if (hasMoney) current.currency else currency,
                        note = note,
                    )
                u.edit(
                    t(R.string.ps_vehicle_saved),
                    {
                        u.select(v.id)
                        u.switch(Page.HOME)
                    },
                ) {
                    if (id.isNotBlank()) {
                        check(
                            it.vehicles.find { row -> row.id == id } == current &&
                                (current.currency == v.currency || !it.hasEntries())
                        ) {
                            "stale"
                        }
                    }
                    it.copy(vehicles = it.vehicles.upsert(v))
                }
            }
        }
        if (id.isNotBlank()) {
            Secondary(
                t(R.string.ps_delete_vehicle),
                Icons.Rounded.DeleteOutline,
                Modifier.fillMaxWidth(),
                Danger,
                enabled = !protected && !u.busy,
            ) {
                confirm = true
            }
            if (protected) Hint(t(R.string.ps_end_recording_and_review_pending_photos_first))
        }
    }
    if (confirm && !protected)
        Confirm(
            t(R.string.ps_delete_vehicle_1),
            t(R.string.ps_all_fill_ups_expenses_and_obd_sessions),
            t(R.string.ps_delete),
            { confirm = false },
            true,
        ) {
            u.edit(t(R.string.ps_vehicle_deleted), { u.switch(Page.HOME) }) {
                check(!u.protectsVehicle(id, latest = true)) { "stale" }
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
            t(R.string.ps_service),
            t(R.string.ps_insurance),
            t(R.string.ps_tax),
            t(R.string.ps_tolls),
            t(R.string.ps_parking),
            t(R.string.ps_other),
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
        DayField(day, t(R.string.ps_date)) { day = it }
        Choose(categories, categories.indexOf(cat)) { cat = categories[it] }
        Input(title, { title = it.take(256) }, t(R.string.ps_description), hint = cat)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Input(
                amount,
                { amount = it },
                t(R.string.ps_cost),
                Modifier.weight(1f),
                true,
                t.currency(c.currency),
            )
            Input(
                km,
                { km = it },
                t(R.string.ps_odometer),
                Modifier.weight(1f),
                true,
                c.units.distance,
            )
        }
        Input(note, { note = it.take(4000) }, t(R.string.ps_notes), lines = 2)
        Tile {
            Caption(t(R.string.ps_next_due_optional))
            DayField(due, t(R.string.ps_due_date), true) { due = it }
            Input(
                dueKm,
                { dueKm = it },
                t(R.string.ps_due_at),
                numeric = true,
                suffix = c.units.distance,
            )
            Hint(t(R.string.ps_due_dates_appear_on_the_dashboard))
            if (due.isNotEmpty() || dueKm.isNotBlank())
                Setting(t(R.string.ps_completed), checked = done) { done = it }
        }
        if (error.isNotEmpty()) Hint(error, Danger)
        Primary(t(R.string.ps_save_cost), Icons.Rounded.Check, enabled = !u.busy) {
            val price = amount.toCents()
            if (
                price == null ||
                    price < 0 ||
                    listOf(km, dueKm).any { it.isNotBlank() && (it.decimal() ?: -1.0) < 0 }
            )
                error = t(R.string.ps_check_the_amount_and_distances)
            else {
                val cost =
                    Cost(
                        old?.id ?: uuid(),
                        c.id,
                        day,
                        title.trim().ifBlank { cat },
                        cat,
                        price,
                        if (old != null && km == t.plain(old.km?.div(c.units.km))) old.km
                        else km.decimal()?.times(c.units.km),
                        note,
                        due,
                        if (old != null && dueKm == t.plain(old.dueKm?.div(c.units.km))) old.dueKm
                        else dueKm.decimal()?.times(c.units.km),
                        done,
                    )
                u.edit(t(R.string.ps_cost_saved)) { it.copy(costs = it.costs.upsert(cost)) }
            }
        }
        if (old != null)
            Secondary(
                t(R.string.ps_delete_cost),
                Icons.Rounded.Delete,
                Modifier.fillMaxWidth(),
                Danger,
            ) {
                confirm = true
            }
    }
    if (confirm)
        Confirm(
            t(R.string.ps_delete_cost_1),
            title,
            t(R.string.ps_delete),
            { confirm = false },
            true,
        ) {
            u.edit(t(R.string.ps_cost_deleted)) { b ->
                b.copy(costs = b.costs.filterNot { it.id == id })
            }
        }
}
