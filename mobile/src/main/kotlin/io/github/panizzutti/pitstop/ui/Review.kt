package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*
import java.time.*
import kotlin.math.*
import kotlinx.serialization.Serializable

@Serializable
private data class PurchaseEdit(
    val amount: String,
    val volume: String,
    val price: String,
    val fuel: String,
    val unit: String,
    val include: Boolean = true,
    val manualFuel: Boolean = false,
)

private val lineSaver =
    Saver<SnapshotStateList<PurchaseEdit>, String>(
        save = { codec.encodeToString(it.toList()) },
        restore = { codec.decodeFromString<List<PurchaseEdit>>(it).toMutableStateList() },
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
                t(R.string.ps_the_vehicle_for_this_stop_was_deleted),
                Coral,
            )
            Secondary(
                t(R.string.ps_discard_stop),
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
    val check = remember(batch, u.book) { batch.check(u.book) }
    val resolved = check.suggested ?: batch.photoStation()
    var day by rememberSaveable { mutableStateOf(batch.date) }
    val history =
        remember(batch, u.book) {
            PhotoContext.from(u.book.summary(c.id), c, batch.started)
        }
    val rawOdometers =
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
    val options = history.choose(rawOdometers.map { OdoChoice(it, null, 0) }).map { it.value }
    var odo by rememberSaveable {
        mutableStateOf(
            t.plain(
                options.singleOrNull()?.takeIf {
                    batch.odometers.all { hit -> hit.verifiedOdo } ||
                        history.beforeKm != null ||
                        history.afterKm != null
                }
            )
        )
    }
    var full by rememberSaveable { mutableStateOf(batch.full) }
    var station by rememberSaveable { mutableStateOf(resolved?.name.orEmpty()) }
    var selectedId by rememberSaveable { mutableStateOf(resolved?.id.orEmpty()) }
    var mapChoice by rememberSaveable { mutableStateOf("") }
    var picker by rememberSaveable { mutableStateOf(false) }
    var unlinked by rememberSaveable { mutableStateOf(false) }
    val extra =
        remember(mapChoice) {
            if (mapChoice.isBlank()) null else codec.decodeFromString<Station>(mapChoice)
        }
    val candidates = (check.options + listOfNotNull(extra) + u.inbox.places).distinctBy { it.id }
    val selectedStation = candidates.firstOrNull { it.id == selectedId }
    // Review uses SI volumes while the regular editor uses the driver's display units.
    val receipts =
        remember(batch, resolved, history) {
            batch.purchases.map { photo ->
                val r = history.pump(photo)
                if (r.currency == null && batch.offer(resolved, r).isNotEmpty())
                    r.copy(currency = "EUR")
                else r
            }
        }
    val suggested = batch.dispenses(c, selectedStation)
    val inferred = suggested?.takeIf { it.evidence == FuelEvidence.VOLUME }?.labels
    val lines =
        rememberSaveable(id, saver = lineSaver) {
            mutableStateListOf<PurchaseEdit>().apply {
                receipts.forEachIndexed { index, r ->
                    val entry = r.forEntry(c.copy(units = Units.METRIC))
                    val m =
                        matches(listOfNotNull(resolved), r, LocalDate.parse(batch.date))
                            .singleOrNull()
                    add(
                        PurchaseEdit(
                            t.plain(entry.total, 2),
                            t.plain(entry.quantity, 6),
                            t.plain(entry.price, 7),
                            m?.price?.label ?: r.fuel ?: suggested?.labels?.get(index).orEmpty(),
                            m?.price?.unit ?: r.measure(),
                        )
                    )
                }
                if (isEmpty()) add(PurchaseEdit("", "", "", "", "L"))
            }
        }
    var error by rememberSaveable { mutableStateOf("") }
    fun link(s: Station?, picked: Price? = null) {
        error = ""
        selectedId = s?.id.orEmpty()
        station = s?.name.orEmpty()
        unlinked = s == null
        val single = lines.indices.singleOrNull { lines[it].include }
        lines.forEachIndexed { index, line ->
            if (picked != null && index == single) {
                // The driver explicitly tapped a product. Keep the amount and
                // the price from the receipt, even if the public price changed.
                lines[index] = line.copy(fuel = picked.label, unit = picked.unit, manualFuel = true)
            } else if (!line.manualFuel) {
                val r = batch.purchases.getOrNull(index) ?: Receipt()
                val choice =
                    matches(
                            listOfNotNull(s),
                            r.copy(price = line.price.decimal(), currency = c.currency),
                            LocalDate.parse(day),
                        )
                        .singleOrNull()
                lines[index] =
                    line.copy(
                        fuel =
                            choice?.price?.label
                                ?: r.fuel
                                ?: batch.dispenses(c, s)?.labels?.get(index).orEmpty(),
                        unit = choice?.price?.unit ?: r.measure(),
                    )
            }
        }
    }
    var confirm by remember { mutableStateOf(false) }
    var override by remember { mutableStateOf<List<Fill>?>(null) }
    fun save(entries: List<Fill>) {
        u.task {
            var duplicate = false
            var stale = false
            u.app.store.edit { b ->
                when {
                    u.app.watch.inbox.value.pending.singleOrNull { it.id == id } != batch -> {
                        stale = true
                        b
                    }
                    b.fills.any { it.stop == id && it.car == c.id } -> {
                        duplicate = true
                        b
                    }
                    entries.any { b.fills.samePurchase(it, confirmed = true) } -> {
                        duplicate = true
                        b
                    }
                    else -> b.copy(fills = b.fills + entries)
                }
            }
            if (stale) {
                error = t(R.string.ps_data_changed_check_the_stop_again)
                return@task
            }
            if (duplicate) {
                error = t(R.string.ps_a_purchase_is_already_in_your_log)
                return@task
            }
            u.app.watch.dismiss(
                id,
                entries.first().stationId.takeIf { it.isNotBlank() && day == batch.date },
            )
            u.select(c.id)
            u.switch(Page.LOG)
            u.message(t(R.string.ps_stop_saved))
        }
    }
    if (picker)
        FullDialog(t(R.string.ps_station_for_this_stop), { picker = false }) {
            StationMap(
                initial = selectedId.takeIf { it.all(Char::isDigit) }.orEmpty(),
                matching =
                    lines
                        .filter { it.include }
                        .singleOrNull()
                        ?.price
                        ?.decimal()
                        ?.takeIf { c.currency == "EUR" },
                onPick = { s, picked ->
                    mapChoice = codec.encodeToString(s)
                    link(candidates.firstOrNull { it.id == s.id } ?: s, picked)
                    picker = false
                },
            )
        }
    override?.let { list ->
        Confirm(
            t(R.string.ps_save_these_amounts),
            t(R.string.ps_some_totals_differ_from_quantity_price_check),
            t(R.string.ps_i_checked_the_totals),
            { override = null },
        ) {
            save(list)
        }
    }
    Screen {
        Caption(c.name + " · " + t.time(batch.started), Mint)
        ScanOrigin(batch)
        Tile(padding = 14) { CheckReasons(check) }
        if (inferred != null && lines.none { it.manualFuel }) Hint(t(R.string.photo_estimate), Mint)
        if (ReviewReason.DATE in check.reasons) DayField(day, t(R.string.ps_date)) { day = it }
        Hint(
            t(
                if (receipts.any { it.unit == "US_GAL" || it.unit == "UK_GAL" })
                    R.string.ps_review_converted_gallons
                else R.string.ps_review_selected_purchases
            )
        )
        Input(
            odo,
            {
                error = ""
                odo = it
            },
            t(R.string.ps_odometer),
            numeric = true,
            suffix = c.units.distance,
        )
        if (options.size > 1 || (options.size == 1 && odo.isBlank()))
            Choose(options.map { t.num(it, 1) }, options.indexOf(odo.decimal())) {
                odo = t.plain(options[it])
            }
        batch.odometers.forEachIndexed { index, hit ->
            ReviewPhoto(
                id,
                hit,
                t(R.string.ps_odometer_photo) +
                    (if (batch.odometers.size > 1) " " + (index + 1) else ""),
            )
        }
        Caption(t(R.string.ps_station_for_this_stop), Mint)
        if (candidates.size > 1 && selectedStation == null && !unlinked)
            Hint(
                t(R.string.ps_select_a_station_by_its_address_no),
                Coral,
            )
        for (s in candidates) StationChoice(s, selectedId == s.id, batch) { link(s) }
        Secondary(
            t(R.string.ps_find_on_the_map),
            Icons.Rounded.Map,
            Modifier.fillMaxWidth(),
            Blue,
        ) {
            picker = true
        }
        if (unlinked || candidates.isEmpty()) {
            Input(
                station,
                {
                    error = ""
                    station = it.take(512)
                    selectedId = ""
                    unlinked = true
                },
                t(R.string.ps_station_name),
            )
            Hint(t(R.string.ps_a_typed_name_is_saved_without_a))
        }
        if (!unlinked)
            TextButton({ link(null) }) {
                Txt(
                    t(R.string.ps_enter_manually_or_skip_station),
                    14,
                    Muted,
                )
            }
        if (unlinked && station.isBlank())
            Hint(
                t(R.string.ps_you_chose_to_save_without_a_station),
                Coral,
            )
        val samePrice =
            remember(batch, selectedStation) { batch.hvoAndDieselAtSamePrice(selectedStation) }
        if (
            samePrice != null &&
                lines.size == 2 &&
                lines.all { it.include && it.unit == "L" } &&
                day == batch.date &&
                lines.indices.all { i ->
                    val r = batch.purchases[i]
                    lines[i].price.decimal() == r.price && lines[i].volume.decimal() == r.quantity
                }
        ) {
            Tile(padding = 14, gap = 10) {
                Caption(
                    t(R.string.ps_same_price) +
                        " · " +
                        t.num(samePrice.hvo.amount, 3, true) +
                        " €/L",
                    Blue,
                )
                Txt(
                    t(R.string.ps_which_photo_shows_hvo),
                    18,
                    White,
                    FontWeight.Bold,
                )
                Hint(t(R.string.ps_if_you_bought_both_pick_one_photo))
                for (i in lines.indices) {
                    val line = lines[i]
                    val chosen =
                        line.fuel == samePrice.hvo.label &&
                            lines[1 - i].fuel == samePrice.diesel.label
                    Tile(
                        tone = if (chosen) Mint.copy(alpha = .12f) else Raised,
                        padding = 12,
                        gap = 5,
                        click = {
                            error = ""
                            lines[i] = lines[i].copy(fuel = samePrice.hvo.label, manualFuel = false)
                            lines[1 - i] =
                                lines[1 - i].copy(fuel = samePrice.diesel.label, manualFuel = false)
                        },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                if (chosen) Icons.Rounded.CheckCircle
                                else Icons.Rounded.RadioButtonUnchecked,
                                null,
                                modifier = Modifier.size(21.dp),
                                tint = if (chosen) Mint else Muted,
                            )
                            Txt(
                                t(R.string.ps_photo) +
                                    (i + 1) +
                                    " · " +
                                    t.num(line.volume.decimal(), 3) +
                                    " L",
                                15,
                                if (chosen) Mint else White,
                                FontWeight.Bold,
                                Modifier.weight(1f),
                            )
                            Txt(
                                t.money(line.amount.toCents(), c.currency),
                                15,
                                Mint,
                                FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
        lines.forEachIndexed { index, line ->
            Tile {
                Setting(t(R.string.ps_purchase) + " " + (index + 1), checked = line.include) {
                    lines[index] = line.copy(include = it)
                }
                if (line.include) {
                    receipts
                        .getOrNull(index)
                        ?.takeIf { it.foreignTo(c) }
                        ?.let { receipt ->
                            Hint(
                                t(R.string.ps_photo_currency_differs_from_the_vehicle_check) +
                                    " · " +
                                    t.money(
                                        receipt.total?.toString()?.toCents(),
                                        receipt.currency!!,
                                    ),
                                Coral,
                            )
                        }
                    batch.windowHits
                        .filter { it.receipt.odometer == null }
                        .getOrNull(index)
                        ?.let { image ->
                            ReviewPhoto(
                                id,
                                image,
                                t(R.string.ps_purchase_photo) + " " + (index + 1),
                            )
                        }
                    val offers = selectedStation?.prices.orEmpty()
                    val exact =
                        matches(
                                listOfNotNull(selectedStation),
                                Receipt(price = line.price.decimal(), currency = c.currency),
                                LocalDate.parse(day),
                            )
                            .map { it.price.label }
                    val conflict =
                        line.fuel.isNotBlank() &&
                            exact.isNotEmpty() &&
                            exact.none {
                                fuelKind(it).equals(fuelKind(line.fuel), true) &&
                                    fuelMeasure(it) == line.unit
                            }
                    val fuels =
                        (exact + offers.map { it.label } + listOf("Diesel", "HVO")).distinctBy(
                            t::fuel
                        )
                    if (exact.isNotEmpty())
                        Hint(
                            "MIMIT · " + exact.joinToString(" / ") { t.fuel(it) },
                            if (exact.size == 1 && !conflict) Mint else Coral,
                        )
                    if (conflict) Hint(t(R.string.ps_receipt_price_conflict), Coral)
                    Choose(
                        fuels.map(t::fuel),
                        fuels.indexOfFirst { t.fuel(it) == t.fuel(line.fuel) },
                    ) { i ->
                        lines[index] =
                            line.copy(
                                fuel = fuels[i],
                                manualFuel = true,
                                unit = fuelMeasure(fuels[i]),
                            )
                    }
                    Input(
                        line.fuel,
                        { lines[index] = line.copy(fuel = it.take(80), manualFuel = true) },
                        t(R.string.ps_fuel),
                    )
                    Choose(listOf("L", "kg", "kWh"), listOf("L", "kg", "kWh").indexOf(line.unit)) {
                        i ->
                        lines[index] =
                            line.copy(unit = listOf("L", "kg", "kWh")[i], manualFuel = true)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Input(
                            line.volume,
                            { lines[index] = line.copy(volume = it) },
                            t(R.string.ps_quantity),
                            Modifier.weight(1f),
                            true,
                            line.unit,
                        )
                        Input(
                            line.price,
                            { value ->
                                val evidence = receipts.getOrNull(index) ?: Receipt()
                                val next =
                                    matches(
                                            listOfNotNull(selectedStation),
                                            evidence.copy(
                                                price = value.decimal(),
                                                currency = c.currency,
                                            ),
                                            LocalDate.parse(day),
                                        )
                                        .singleOrNull()
                                        ?.price
                                lines[index] =
                                    if (
                                        line.manualFuel ||
                                            c.currency != "EUR" ||
                                            selectedStation?.validOn(LocalDate.parse(day)) != true
                                    )
                                        line.copy(price = value)
                                    else
                                        line.copy(
                                            price = value,
                                            fuel =
                                                next?.label
                                                    ?: evidence.fuel
                                                    ?: suggested?.labels?.get(index).orEmpty(),
                                            unit = next?.unit ?: evidence.measure(),
                                        )
                            },
                            t(R.string.ps_unit_price_1),
                            Modifier.weight(1f),
                            true,
                        )
                    }
                    Input(
                        line.amount,
                        { lines[index] = line.copy(amount = it) },
                        t(R.string.ps_total),
                        numeric = true,
                        suffix = c.currency,
                    )
                    val q = line.volume.decimal()
                    val p = line.price.decimal()
                    if (q != null && p != null && q > 0 && p > 0) {
                        val computed = totalCents(q, p)
                        if (computed != null && line.amount.toCents() != computed) {
                            Hint(
                                t(R.string.ps_check_total) + " · " + t.money(computed, c.currency),
                                Coral,
                            )
                            TextButton({
                                lines[index] = line.copy(amount = t.plain(computed / 100.0, 2))
                            }) {
                                Text(t(R.string.ps_use_calculated_total))
                            }
                        }
                    }
                }
            }
        }
        if (lines.size < 50)
            Secondary(
                t(R.string.ps_add_another_purchase),
                Icons.Rounded.Add,
                Modifier.fillMaxWidth(),
            ) {
                lines.add(PurchaseEdit("", "", "", "", "L"))
            }
        Setting(t(R.string.ps_full_tank), checked = full) { full = it }
        val included = lines.filter { it.include }
        val volumes = included.filter { it.unit == "L" }
        val level =
            rememberTankEntry(
                !full && volumes.isNotEmpty(),
                volumes.sumOf { it.volume.decimal() ?: 0.0 },
                1,
            )
        TankField(level)
        Tile(padding = 14, gap = 5) {
            Caption(t(R.string.ps_to_be_saved), Blue)
            Txt(
                station.ifBlank { t(R.string.ps_no_station) },
                16,
                White,
                FontWeight.Bold,
            )
            selectedStation?.let { Hint(it.reference(t) + " · " + it.address) }
            included.forEach { line ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Txt(
                        line.fuel.ifBlank { t(R.string.ps_check_fuel) } +
                            " · " +
                            t.num(line.volume.decimal(), 3) +
                            " " +
                            line.unit,
                        14,
                        White,
                        modifier = Modifier.weight(1f),
                    )
                    Txt(t.money(line.amount.toCents(), c.currency), 14, Mint, FontWeight.Bold)
                }
            }
            if (included.size > 1 && included.all { it.amount.toCents() != null })
                Txt(
                    t(R.string.ps_total_1) +
                        t.money(included.sumOf { it.amount.toCents() ?: 0L }, c.currency),
                    16,
                    White,
                    FontWeight.Bold,
                )
        }
        if (error.isNotBlank()) Hint(error, Danger)
        Primary(
            t(R.string.ps_confirm_and_save),
            Icons.Rounded.Check,
            enabled = !u.busy && !level.invalid,
        ) {
            val km = odo.decimal()?.times(c.units.km)
            val chosen = lines.filter { it.include }
            if (selectedStation == null && !unlinked)
                error = t(R.string.ps_select_the_station_or_choose_manual_entry)
            else if (
                km == null ||
                    km !in 0.0..1e9 ||
                    chosen.isEmpty() ||
                    chosen.any {
                        it.fuel.isBlank() ||
                            (it.volume.decimal() ?: 0.0) !in .000001..1e6 ||
                            (it.amount.toCents() ?: -1) !in 0..1_000_000_000_000L ||
                            (it.price.isNotBlank() && (it.price.decimal() ?: -1.0) !in 0.0..1e8)
                    }
            )
                error = t(R.string.ps_check_odometer_fuel_quantity_and_total)
            else {
                val entries = chosen.mapIndexed { i, l ->
                    Fill(
                        car = c.id,
                        date = day,
                        km = km,
                        liters = l.volume.decimal()!!,
                        cents = l.amount.toCents(),
                        full = full && chosen.indexOfLast { it.unit == l.unit } == i,
                        tankAfterL =
                            level.afterL.takeIf {
                                chosen.indexOfLast { line -> line.unit == "L" } == i
                            },
                        fuel = l.fuel,
                        station = station.trim(),
                        pricePerLiter = l.price.decimal(),
                        measure = l.unit,
                        stationId = selectedStation?.id.orEmpty(),
                        stop = batch.id,
                        at = batch.started.takeIf { batch.date == day },
                    )
                }
                if (
                    entries.indices.any { i ->
                        entries.subList(0, i).samePurchase(entries[i], confirmed = true)
                    }
                )
                    error = t(R.string.ps_deselect_the_repeated_purchase)
                else if (
                    entries.any {
                        it.pricePerLiter != null &&
                            totalCents(it.liters, it.pricePerLiter) != it.cents
                    }
                )
                    override = entries
                else save(entries)
            }
        }
        Secondary(
            t(R.string.ps_discard_stop),
            Icons.Rounded.Delete,
            Modifier.fillMaxWidth(),
            Danger,
        ) {
            confirm = true
        }
    }
    if (confirm)
        Confirm(
            t(R.string.ps_discard),
            t(R.string.ps_original_photos_will_stay_in_your_gallery),
            t(R.string.ps_discard_1),
            { confirm = false },
            true,
        ) {
            u.task {
                u.app.watch.dismiss(id)
                u.back()
            }
        }
}
