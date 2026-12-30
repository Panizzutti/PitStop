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
    val check = remember(batch, u.book) { batch.check(u.book) }
    val resolved = check.suggested
    var day by rememberSaveable { mutableStateOf(batch.date) }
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
    var odo by rememberSaveable {
        mutableStateOf(
            t.plain(
                options.singleOrNull()?.takeIf {
                    batch.odometers.all { hit -> hit.verifiedOdo }
                }
            )
        )
    }
    var full by rememberSaveable { mutableStateOf(batch.full && !batch.missingProduct) }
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
    val lines =
        rememberSaveable(id, saver = lineSaver) {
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
    var error by rememberSaveable { mutableStateOf("") }
    fun link(s: Station?) {
        error = ""
        selectedId = s?.id.orEmpty()
        station = s?.name.orEmpty()
        unlinked = s == null
        lines.forEachIndexed { index, line ->
            if (!line.manualFuel) {
                val r = batch.purchases.getOrNull(index) ?: Receipt()
                val choice =
                    matches(
                            listOfNotNull(s),
                            r.copy(price = line.price.decimal()),
                            LocalDate.parse(day),
                        )
                        .singleOrNull()
                lines[index] =
                    line.copy(
                        fuel = choice?.price?.label ?: r.fuel.orEmpty(),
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
            u.app.store.edit { b ->
                when {
                    b.fills.any { it.stop == id && it.car == c.id } -> b
                    entries.any { b.fills.samePurchase(it) } -> {
                        duplicate = true
                        b
                    }
                    else -> b.copy(fills = b.fills + entries)
                }
            }
            if (duplicate) {
                error =
                    t(
                        "A purchase is already in your log. Deselect it or discard this proposal.",
                        "Un acquisto è già nel registro. Deselezionalo o scarta la proposta.",
                    )
                return@task
            }
            u.app.watch.dismiss(
                id,
                entries.first().stationId.takeIf { it.isNotBlank() && day == batch.date },
            )
            u.select(c.id)
            u.switch(Page.LOG)
            u.message(t("Stop saved", "Sosta salvata"))
        }
    }
    if (picker)
        FullDialog(t("Station for this stop", "Distributore della sosta"), { picker = false }) {
            StationMap(
                initial = selectedId.takeIf { it.all(Char::isDigit) }.orEmpty(),
                matching = lines.filter { it.include }.singleOrNull()?.price?.decimal(),
                onPick = { s, _ ->
                    mapChoice = codec.encodeToString(s)
                    link(candidates.firstOrNull { it.id == s.id } ?: s)
                    picker = false
                },
            )
        }
    override?.let { list ->
        Confirm(
            t("Save these amounts?", "Salvare questi importi?"),
            t(
                "Some totals differ from quantity × price. Check for discounts or OCR errors before confirming.",
                "Alcuni totali differiscono da quantità × prezzo. Verifica gli sconti o eventuali errori di lettura prima di confermare.",
            ),
            t("I checked the totals", "Ho controllato gli importi"),
            { override = null },
        ) {
            save(list)
        }
    }
    Screen {
        Caption(c.name + " · " + t.time(batch.started), Mint)
        Tile(padding = 14) { CheckReasons(check) }
        if (ReviewReason.DATE in check.reasons) DayField(day, t("Date", "Data")) { day = it }
        Hint(
            t(
                "Review each purchase in the photographed units. Only checked lines will be saved.",
                "Controlla ogni acquisto nelle unità fotografate. Verranno salvate solo le righe selezionate.",
            )
        )
        Input(
            odo,
            {
                error = ""
                odo = it
            },
            t("Odometer", "Contachilometri"),
            numeric = true,
            suffix = c.units.distance,
        )
        if (options.isNotEmpty())
            Choose(options.map { t.num(it, 1) }, options.indexOf(odo.decimal())) {
                odo = t.plain(options[it])
            }
        batch.odometers.forEachIndexed { index, hit ->
            ReviewPhoto(
                id,
                hit,
                t("Odometer photo", "Foto contachilometri") +
                    (if (batch.odometers.size > 1) " " + (index + 1) else ""),
            )
        }
        Caption(t("Station for this stop", "Distributore della sosta"), Mint)
        if (candidates.size > 1 && selectedStation == null && !unlinked)
            Hint(
                t(
                    "Select a station by its address. No station is selected.",
                    "Scegli dall’indirizzo. Nessun impianto è preselezionato.",
                ),
                Coral,
            )
        for (s in candidates) StationChoice(s, selectedId == s.id, batch) { link(s) }
        Secondary(
            t("Find on the map", "Cerca sulla mappa"),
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
                t("Station name", "Nome distributore"),
            )
            Hint(
                t(
                    "A typed name is saved without a station ID.",
                    "Se scrivi solo il nome, la voce non avrà un ID impianto.",
                )
            )
        }
        if (!unlinked)
            TextButton({ link(null) }) {
                Txt(
                    t("Enter manually or skip station", "Inserisci a mano o salta impianto"),
                    14,
                    Muted,
                )
            }
        if (unlinked && station.isBlank())
            Hint(
                t(
                    "You chose to save without a station.",
                    "Hai scelto di salvare senza distributore.",
                ),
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
                    t("Same price", "Stesso prezzo") +
                        " · " +
                        t.num(samePrice.hvo.amount, 3, true) +
                        " €/L",
                    Blue,
                )
                Txt(
                    t("Which photo shows HVO?", "Quale foto è dell’HVO?"),
                    18,
                    White,
                    FontWeight.Bold,
                )
                Hint(
                    t(
                        "If you bought both, pick one photo for HVO and the other will be marked as diesel. You can also edit them separately below.",
                        "Se hai acquistato entrambi i carburanti, scegli la foto dell’HVO. L’altra verrà associata al gasolio. Puoi anche correggere le voci qui sotto.",
                    )
                )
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
                                t("Photo ", "Foto ") +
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
                Setting(t("Purchase", "Acquisto") + " " + (index + 1), checked = line.include) {
                    lines[index] = line.copy(include = it)
                }
                if (line.include) {
                    batch.hits
                        .filter { it.receipt.odometer == null }
                        .getOrNull(index)
                        ?.let { image ->
                            ReviewPhoto(
                                id,
                                image,
                                t("Purchase photo", "Foto acquisto") + " " + (index + 1),
                            )
                        }
                    val offers = selectedStation?.prices.orEmpty()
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
                                manualFuel = true,
                                unit = offers.find { it.label == fuels[i] }?.unit ?: "L",
                            )
                    }
                    Input(
                        line.fuel,
                        { lines[index] = line.copy(fuel = it.take(80), manualFuel = true) },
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
                            { value ->
                                val next =
                                    offers
                                        .filter {
                                            abs(it.amount - (value.decimal() ?: -1.0)) < .000501
                                        }
                                        .distinctBy { it.label }
                                        .singleOrNull()
                                lines[index] =
                                    if (
                                        line.manualFuel ||
                                            selectedStation?.validOn(LocalDate.parse(day)) != true
                                    )
                                        line.copy(price = value)
                                    else
                                        line.copy(
                                            price = value,
                                            fuel = next?.label.orEmpty(),
                                            unit = next?.unit ?: line.unit,
                                        )
                            },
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
                        if (computed != null && line.amount.toCents() != computed) {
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
            Caption(t("To be saved", "Riepilogo"), Blue)
            Txt(
                station.ifBlank { t("No station", "Nessun distributore") },
                16,
                White,
                FontWeight.Bold,
            )
            selectedStation?.let { Hint(it.reference(t) + " · " + it.address) }
            included.forEach { line ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Txt(
                        line.fuel.ifBlank { t("Check fuel", "Verifica carburante") } +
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
                    t("Total · ", "Totale · ") +
                        t.money(included.sumOf { it.amount.toCents() ?: 0L }, c.currency),
                    16,
                    White,
                    FontWeight.Bold,
                )
        }
        if (error.isNotBlank()) Hint(error, Danger)
        Primary(
            t("Confirm and save", "Conferma e salva"),
            Icons.Rounded.Check,
            enabled = !u.busy && !level.invalid,
        ) {
            val km = odo.decimal()?.times(c.units.km)
            val chosen = lines.filter { it.include }
            if (selectedStation == null && !unlinked)
                error =
                    t(
                        "Select the station or choose manual entry.",
                        "Seleziona l’impianto o scegli l’inserimento manuale.",
                    )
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
                error =
                    t(
                        "Check odometer, fuel, quantity and total.",
                        "Controlla chilometraggio, carburante, quantità e totale.",
                    )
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
                    entries
                        .map { listOf(it.measure, it.fuel.lowercase(), it.liters, it.cents) }
                        .distinct()
                        .size != entries.size
                )
                    error = t("Deselect the repeated purchase.", "Deseleziona la voce ripetuta.")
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
