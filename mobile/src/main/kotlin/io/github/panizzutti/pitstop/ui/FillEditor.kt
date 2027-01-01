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
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.stops.*
import java.time.*
import kotlin.math.*
import kotlinx.coroutines.*

@Composable
fun FillEditor(id: String) {
    val t = LocalLang.current
    val u = LocalUi.current
    val car = LocalCar.current
    val s = LocalSummary.current
    val old = s.fills.find { it.id == id }
    val preset = if (old == null) u.fillPreset else null
    val located = preset?.station
    val units = car.units
    val symbol = t.currency(car.currency)
    var day by rememberSaveable { mutableStateOf(old?.date ?: LocalDate.now().toString()) }
    var odo by rememberSaveable { mutableStateOf(t.plain(old?.km?.div(units.km))) }
    var measure by rememberSaveable {
        mutableStateOf(old?.measure ?: preset?.unit ?: fuelMeasure(car.fuel))
    }
    val factor = if (measure == "L") units.liters else 1.0
    val volumeUnit = if (measure == "L") units.volume else measure
    var qty by rememberSaveable { mutableStateOf(t.plain(old?.liters?.div(factor))) }
    var total by rememberSaveable { mutableStateOf(t.plain(old?.cents?.div(100.0), 2)) }
    var price by rememberSaveable {
        mutableStateOf(t.plain((old?.price ?: preset?.amount)?.times(factor), 4))
    }
    var station by rememberSaveable { mutableStateOf((old?.station ?: located?.name).orEmpty()) }
    var stationId by rememberSaveable { mutableStateOf((old?.stationId ?: located?.id).orEmpty()) }
    var fuel by rememberSaveable {
        mutableStateOf(old?.fuel?.ifBlank { car.fuel } ?: preset?.label ?: car.fuel)
    }
    val visit = remember(s, old) { old?.let { s.fills.visitTank(it) }.orEmpty() }
    var full by rememberSaveable { mutableStateOf(visit.lastOrNull()?.full ?: true) }
    var missed by rememberSaveable { mutableStateOf(old?.missed ?: false) }
    var tank by rememberSaveable { mutableIntStateOf(old?.tank ?: 1) }
    var note by rememberSaveable { mutableStateOf(old?.note.orEmpty()) }
    var error by rememberSaveable { mutableStateOf("") }
    var scan by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var warn by remember { mutableStateOf("") }
    var stationPicker by remember { mutableStateOf(false) }
    var autoField by rememberSaveable { mutableStateOf(if (old == null) "total" else "") }
    var scanned by rememberSaveable { mutableStateOf(false) }
    var verifyFuel by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val progress = rememberProgress(tank)
    val fromObd =
        (if (!u.demo && u.link.car == car.id) u.link.live?.odometer ?: s.latestOdo else s.latestOdo)
            ?.takeIf {
                old == null &&
                    day == LocalDate.now().toString() &&
                    it >= (s.fills.lastOrNull()?.km ?: 0.0) &&
                    it >= (progress.lastKm ?: 0.0)
            }
    fun otherVisit(f: Fill) =
        f.id != id && (old == null || old.stop.isBlank() || f.stop != old.stop)
    val prev = remember(s, day, id) { s.fills.lastOrNull { it.date <= day && otherVisit(it) } }
    val next = remember(s, day, id) { s.fills.firstOrNull { it.date > day && otherVisit(it) } }
    val fuels =
        remember(car.fuel, fuel, t) {
            listOf("Diesel", "HVO", car.fuel, "Benzina", "GPL", "Metano", "GNL", "E10")
                .filter { it.isNotBlank() }
                .distinctBy { t.fuel(it) }
        }
    fun recalc(last: String) {
        if (autoField == last) autoField = ""
        if (qty.isBlank() && last != "qty") autoField = "qty"
        else if (price.isBlank() && last != "price") autoField = "price"
        else if (total.isBlank() && last != "total") autoField = "total"
        val q = qty.decimal()
        val p = price.decimal()
        val c = total.decimal()
        when (autoField) {
            "total" ->
                total =
                    if (q != null && p != null && q in 0.0..1e6 && p in 0.0..1e8)
                        t.plain(totalCents(q, p)?.div(100.0), 2)
                    else ""
            "price" -> price = if (q != null && q > 0 && c != null) t.plain(c / q, 4) else ""
            "qty" -> qty = if (p != null && p > 0 && c != null) t.plain(c / p, 3) else ""
        }
    }
    fun accept(result: Receipt, isOdo: Boolean) {
        val active = u.inbox.active?.takeIf { it.car == car.id }
        val hit =
            if (isOdo || active == null) null
            else
                matches(active.stations, result, LocalDate.parse(result.date ?: day)).singleOrNull()
        val receipt =
            if (result.currency == null && hit != null) result.copy(currency = "EUR") else result
        val converted = receipt.forEntry(car)
        if (isOdo) {
            converted.odometer?.let { odo = t.plain(it) }
            return
        }
        val m = result.measure()
        if (m != measure) {
            qty = ""
            price = ""
        }
        measure = m
        if (receipt.foreignTo(car)) {
            total = ""
            price = ""
        }
        converted.quantity?.let { qty = t.plain(it, 4) }
        converted.price?.let { price = t.plain(it, 4) }
        converted.total?.let { total = t.plain(it, 2) }
        converted.date?.let { day = it }
        converted.station?.let {
            if (stationId.isBlank()) station = it
            else if (!it.equals(station, true))
                error = t(R.string.ps_compare_the_station_on_the_receipt_with)
        }
        converted.fuel?.let { fuel = it }
        if (converted.quantity != null || converted.price != null || converted.total != null) {
            autoField = ""
            if (qty.isBlank() || total.isBlank() || price.isBlank()) recalc("")
        }
        scanned = true
        verifyFuel = converted.fuel.isNullOrBlank()
        if (active != null) {
            if (hit != null && (stationId.isBlank() || stationId == hit.station.id)) {
                verifyFuel = false
                fuel = hit.price.label
                station = hit.station.name
                stationId = hit.station.id
                measure = hit.price.unit
            }
        }
        if (verifyFuel && old == null) fuel = ""
        if (receipt.foreignTo(car))
            error = t(R.string.ps_photo_currency_differs_from_the_vehicle_check)
    }

    // Keep exact stored SI values on a note-only edit. The localized display may
    // round a mile, gallon or derived unit price to just a few decimal places.
    val quantity = qty.decimal()
    val added =
        if (old != null && old.measure == measure && qty == t.plain(old.liters / factor)) old.liters
        else quantity?.times(factor)
    val shared = visit.size > 1 && old?.tank == tank && old.measure == measure
    val otherLiters = if (shared) visit.filterNot { it.id == id }.sumOf { it.liters } else 0.0
    val level =
        rememberTankEntry(
            !full && measure == "L",
            otherLiters + (added ?: 0.0),
            tank,
            if (shared) visit.last().tankAfterL else old?.tankAfterL,
        )
    val unitPrice = price.decimal()
    val amount = total.toCents()
    val distance =
        if (old != null && odo == t.plain(old.km / units.km)) old.km
        else odo.decimal()?.times(units.km)
    val conflict =
        quantity != null &&
            unitPrice != null &&
            amount != null &&
            abs(quantity * unitPrice - amount / 100.0) > .05
    fun save() {
        if (
            distance == null ||
                distance !in 0.0..1e9 ||
                added == null ||
                added <= 0 ||
                added > 1e6 ||
                (price.isNotBlank() && (unitPrice == null || unitPrice < 0)) ||
                (total.isNotBlank() && (amount == null || amount < 0))
        ) {
            error = t(R.string.ps_enter_a_valid_odometer_and_quantity_check)
            return
        }
        val entry =
            Fill(
                old?.id ?: uuid(),
                car.id,
                day,
                distance,
                added,
                amount,
                full,
                missed,
                fuel.trim(),
                station.trim(),
                note,
                tank,
                if (
                    old != null &&
                        old.measure == measure &&
                        price == t.plain(old.price?.times(factor), 4)
                )
                    old.pricePerLiter
                else unitPrice?.div(factor),
                old?.location.orEmpty(),
                measure,
                stationId,
                old?.stop.orEmpty(),
                if (old?.date == day) old.at
                else if (day == LocalDate.now().toString()) System.currentTimeMillis() else null,
                tankAfterL = level.afterL,
                fuelioType = old?.fuelioType.takeIf { fuel.trim() == old?.fuel },
            )
        u.edit(t(R.string.ps_fill_up_saved)) {
            it.saveFillAtStation(entry, wholeTank = shared)
        }
    }
    Screen {
        Caption(car.name, Mint)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Secondary(
                t(R.string.ps_pump_receipt),
                Icons.Rounded.PhotoCamera,
                Modifier.weight(1.15f),
                Mint,
            ) {
                scan = false
            }
            Secondary(
                t(R.string.ps_odometer),
                Icons.Rounded.Speed,
                Modifier.weight(1f),
                Mint,
            ) {
                scan = true
            }
        }
        if (id.isEmpty() && !scanned) RecentPhotoButton()
        if (scanned)
            Hint(
                t(R.string.ps_photo_values_applied_verify_fuel_type_and),
                Mint,
            )
        DayField(day, t(R.string.ps_date)) { day = it }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Input(
                odo,
                { odo = it },
                t(R.string.ps_odometer),
                numeric = true,
                suffix = units.distance,
            )
            if (prev != null)
                Hint(
                    t(R.string.ps_last_entry) +
                        " · " +
                        t.num(prev.km / units.km, 1) +
                        " " +
                        units.distance
                )
            if (fromObd != null)
                Tag(
                    t(R.string.ps_use_obd_reading) +
                        " · " +
                        t.num(fromObd / units.km, 1) +
                        " " +
                        units.distance,
                    Blue,
                    Icons.Rounded.Sensors,
                ) {
                    odo = t.plain(fromObd / units.km, 1)
                }
            val tracked = progress.odoKm
            if (
                old == null &&
                    day == LocalDate.now().toString() &&
                    tracked != null &&
                    tracked > (prev?.km ?: 0.0) &&
                    (fromObd == null || tracked > fromObd + .05)
            ) {
                val estimate = progress.extraKm > 0
                Tag(
                    (if (estimate) t(R.string.ps_estimated_mileage)
                    else t(R.string.ps_last_reading)) +
                        "  ·  " +
                        t.num(tracked / units.km, 1) +
                        " " +
                        units.distance,
                    Blue,
                    Icons.Rounded.Speed,
                ) {
                    odo = t.plain(tracked / units.km, 1)
                }
                if (estimate) Hint(t(R.string.ps_confirm_estimated_mileage_on_the_dashboard))
            }
        }
        if (verifyFuel)
            Hint(
                t(R.string.ps_select_the_fuel_or_match_the_unit),
                Coral,
            )
        Choose(fuels.map(t::fuel), fuels.indexOfFirst { t.fuel(it) == t.fuel(fuel) }) {
            verifyFuel = false
            error = ""
            fuel = fuels[it]
            measure = fuelMeasure(fuel)
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Input(
                fuel,
                {
                    verifyFuel = false
                    error = ""
                    fuel = it.take(80)
                },
                t(R.string.ps_fuel),
                Modifier.weight(1f),
            )
            var expanded by remember { mutableStateOf(false) }
            Box {
                Secondary(volumeUnit, Icons.Rounded.ExpandMore) { expanded = true }
                DropdownMenu(expanded, { expanded = false }) {
                    listOf("L", "kg", "kWh").forEach { m ->
                        DropdownMenuItem(
                            { Text(if (m == "L") units.volume else m) },
                            onClick = {
                                measure = m
                                expanded = false
                            },
                        )
                    }
                }
            }
        }
        Tile(gap = 12) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Input(
                    qty,
                    {
                        qty = it
                        recalc("qty")
                    },
                    t(R.string.ps_quantity),
                    Modifier.weight(1f),
                    true,
                    volumeUnit,
                )
                Input(
                    price,
                    {
                        price = it
                        recalc("price")
                    },
                    t(R.string.ps_price),
                    Modifier.weight(1f),
                    true,
                    "$symbol/$volumeUnit",
                )
            }
            Input(
                total,
                {
                    total = it
                    recalc("total")
                },
                t(R.string.ps_total_paid),
                numeric = true,
                suffix = symbol,
            )
            Hint(
                if (conflict) t(R.string.ps_total_and_unit_price_differ_check_the)
                else t(R.string.ps_enter_any_two_values_the_third_is),
                if (conflict) Coral else Muted,
            )
            if (conflict)
                TextButton({
                    autoField = "total"
                    recalc("price")
                }) {
                    Text(t(R.string.ps_recalculate_total))
                }
        }
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Input(
                station,
                {
                    if (!it.trim().equals(station.trim(), true)) stationId = ""
                    station = it.take(512)
                },
                t(R.string.ps_station),
            )
            LinkedStation(stationId) {
                station = it.name
                stationId = it.id
            }
            if (
                old != null &&
                    old.stop.isNotEmpty() &&
                    s.fills.any { it.id != old.id && it.stop == old.stop }
            )
                Hint(
                    t(R.string.ps_changing_the_station_updates_both_products_of),
                    Blue,
                )
            if (!u.demo)
                TextButton({ stationPicker = true }) {
                    Icon(Icons.Rounded.LocationOn, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(t(R.string.ps_match_station_fuel_mimit))
                }
        }
        Tile(gap = 4) {
            Setting(
                t(R.string.ps_full_tank),
                t(R.string.ps_turn_off_for_a_partial_fill),
                full,
            ) {
                full = it
            }
            if (level.visible && otherLiters > 0)
                Hint(
                    t(R.string.ps_also_included_from_this_stop) +
                        " · " +
                        t.num(otherLiters / factor, 3) +
                        " " +
                        volumeUnit,
                    Blue,
                )
            TankField(level)
            HorizontalDivider(color = Line)
            Setting(
                t(R.string.ps_missed_a_fill_up),
                t(R.string.ps_reset_the_consumption_calculation),
                missed,
            ) {
                missed = it
            }
            if (tank > 1 || s.multiTank)
                Choose((1..max(2, tank)).map { t(R.string.ps_tank_1) + " " + it }, tank - 1) {
                    tank = it + 1
                }
        }
        Input(note, { note = it.take(4000) }, t(R.string.ps_notes), lines = 2)
        if (error.isNotBlank()) Hint(error, Danger)
        Primary(
            t(R.string.ps_save_fill_up),
            Icons.Rounded.Check,
            enabled = !u.busy && !level.invalid,
        ) {
            if (verifyFuel || fuel.isBlank()) {
                error = t(R.string.ps_choose_a_fuel_type_first)
                return@Primary
            }
            warn =
                when {
                    distance != null &&
                        (prev != null && distance < prev.km ||
                            next != null && distance > next.km) ->
                        t(R.string.ps_the_odometer_is_outside_the_previous_or)
                    s.fills.any {
                        it.id != id &&
                            it.date == day &&
                            it.km == distance &&
                            it.cents == amount &&
                            it.tank == tank &&
                            it.measure == measure &&
                            fuelKind(it.fuel).equals(fuelKind(fuel), true)
                    } -> t(R.string.ps_this_looks_like_an_existing_entry)
                    conflict -> t(R.string.ps_total_and_price_dont_match)
                    else -> ""
                }
            if (warn.isEmpty()) save()
        }
        if (old != null)
            Secondary(
                t(R.string.ps_delete_fill_up),
                Icons.Rounded.Delete,
                Modifier.fillMaxWidth(),
                Danger,
            ) {
                confirm = true
            }
    }
    if (warn.isNotBlank())
        Confirm(t(R.string.ps_save_anyway), warn, t(R.string.ps_save), { warn = "" }) {
            save()
        }
    if (confirm)
        Confirm(
            t(R.string.ps_delete_fill_up_1),
            t.date(day) + " · " + t.money(amount, car.currency),
            t(R.string.ps_delete),
            { confirm = false },
            true,
        ) {
            u.edit(t(R.string.ps_fill_up_deleted)) { b ->
                b.copy(fills = b.fills.filterNot { it.id == id })
            }
        }
    scan?.let { odoMode ->
        ScanDialog(odoMode, { scan = null }) { result ->
            accept(result, odoMode)
            scan = null
        }
    }
    if (stationPicker)
        FullDialog(t(R.string.ps_match_fuel), { stationPicker = false }) {
            StationMap(
                matching = unitPrice?.div(factor)?.takeIf { car.currency == "EUR" },
                onPick = { st, offer ->
                    station = st.name
                    stationId = st.id
                    if (offer != null) {
                        verifyFuel = false
                        fuel = offer.label
                        measure = offer.unit
                        if (car.currency == "EUR") {
                            price =
                                t.plain(offer.amount * if (measure == "L") units.liters else 1.0, 4)
                            if (total.isBlank() || qty.isBlank()) recalc("price")
                        } else {
                            price = ""
                            autoField = ""
                            error = t(R.string.ps_price_omitted_because_your_currency_is_not)
                        }
                    }
                    stationPicker = false
                },
            )
        }
}
