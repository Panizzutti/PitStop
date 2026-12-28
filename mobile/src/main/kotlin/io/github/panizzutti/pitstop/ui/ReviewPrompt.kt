package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*

internal fun ReviewReason.explain(t: Lang) =
    when (this) {
        ReviewReason.EXISTING ->
            t(
                "A purchase with these readings is already in your log.",
                "Nel registro c’è già un acquisto con questi dati.",
            )
        ReviewReason.INCOMPLETE_PAIR ->
            t(
                "You usually buy more than one fuel. Is a picture missing?",
                "Di solito fai più carburanti. Manca una foto?",
            )
        ReviewReason.ODO_CONFLICT ->
            t(
                "The mileage conflicts with your history or the vehicle reading.",
                "I km non coincidono con lo storico o con la lettura dell’auto.",
            )
        ReviewReason.ODO_MISSING ->
            t(
                "The total odometer reading is missing.",
                "Manca la lettura del contachilometri totale.",
            )
        ReviewReason.ODO_AMBIGUOUS ->
            t(
                "Check which reading is the total odometer.",
                "Verifica quale lettura indica i km totali.",
            )
        ReviewReason.NO_PURCHASE ->
            t(
                "No purchase was recognised. Check the pump or receipt.",
                "Mancano i dati della pompa o dello scontrino.",
            )
        ReviewReason.STATION_TIE ->
            t(
                "Several stations fit. Choose the one you used.",
                "Ci sono più distributori compatibili. Scegli quello giusto.",
            )
        ReviewReason.STATION_UNKNOWN ->
            t(
                "No station was identified. Choose it on the map.",
                "Impianto non identificato. Sceglilo sulla mappa.",
            )
        ReviewReason.STATION_PRIVATE ->
            t(
                "A saved station is nearby. Confirm the products and prices.",
                "C’è un tuo impianto vicino. Conferma prodotti e prezzi.",
            )
        ReviewReason.STATION_CONFLICT ->
            t(
                "The station needs checking against the receipt and location.",
                "Verifica il distributore rispetto allo scontrino e alla posizione.",
            )
        ReviewReason.OLD_PRICES ->
            t(
                "Some prices are out of date for this stop.",
                "Alcuni prezzi non sono aggiornati per la data della sosta.",
            )
        ReviewReason.PRICE_UNKNOWN ->
            t(
                "The prices do not identify a unique offer. Check the photo.",
                "I prezzi non identificano un’offerta certa. Controlla la foto.",
            )
        ReviewReason.UNUSUAL_FUEL ->
            t(
                "That price points to a different fuel from your vehicle’s setting.",
                "Il prezzo corrisponde a un carburante diverso da quello impostato per l’auto.",
            )
        ReviewReason.PRODUCT_TIE ->
            t(
                "Different fuels have the same price. Select the right one.",
                "Più carburanti hanno lo stesso prezzo. Scegli il prodotto.",
            )
        ReviewReason.PAYMENT ->
            t(
                "The total is missing or differs from quantity × price.",
                "Manca il totale o non coincide con quantità × prezzo.",
            )
        ReviewReason.QUANTITY ->
            t("Check the amount of fuel purchased.", "Controlla la quantità erogata.")
        ReviewReason.PRODUCT_REPEATED ->
            t(
                "A product appears twice. Check for duplicate photos.",
                "Un prodotto compare due volte. Verifica le foto doppie.",
            )
        ReviewReason.CAPACITY ->
            t(
                "The quantity exceeds the stated tank capacity.",
                "La quantità supera la capacità indicata per il serbatoio.",
            )
        ReviewReason.DATE ->
            t(
                "The receipt date differs from the stop date.",
                "Lo scontrino e la sosta hanno date diverse.",
            )
        ReviewReason.CURRENCY ->
            t("Check the currency and measurement units.", "Controlla valuta e unità di misura.")
        ReviewReason.SCAN ->
            t("At least one photo could not be read.", "Non ho potuto leggere almeno una foto.")
        ReviewReason.INTERRUPTED ->
            t(
                "Monitoring stopped before this visit ended.",
                "Rilevamento interrotto durante la sosta.",
            )
        ReviewReason.MANUAL ->
            t("You chose to confirm each stop.", "Hai scelto di confermare ogni sosta.")
        ReviewReason.VEHICLE ->
            t("This vehicle is missing from the garage.", "Il veicolo manca dal garage.")
    }

internal fun Station.reference(t: Lang) =
    if (personal) t("My station", "Il mio impianto") else "MIMIT · " + id

@Composable
internal fun CheckReasons(check: StopCheck, firstOnly: Boolean = false) {
    val t = LocalLang.current
    val explanations = check.reasons.filter { it != ReviewReason.MANUAL }
    if (explanations.isEmpty()) {
        Hint(
            t(
                "The odometer, station prices and totals agree.",
                "Contachilometri, prezzi dell’impianto e importi sono coerenti.",
            ),
            Mint,
        )
    } else {
        for (r in explanations.take(if (firstOnly) 1 else explanations.size)) Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Rounded.Info, null, tint = Coral, modifier = Modifier.size(18.dp))
            Txt(r.explain(t), 14, Coral, FontWeight.SemiBold, Modifier.weight(1f))
        }
    }
}

@Composable
private fun ScanSummary(batch: StopBatch, result: StopCheck, car: Vehicle) {
    val t = LocalLang.current
    val station = result.suggested
    val items = batch.purchases
    val odo = batch.odometers.mapNotNull { it.receipt.odometer }.distinct().singleOrNull()
    val units = batch.odometers.firstOrNull()?.receipt?.distanceUnit ?: car.units.distance
    Column(
        Modifier.fillMaxWidth().clip(SmallRadius).background(Ink).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (station != null) {
            Txt(station.name, 16, White, FontWeight.Bold)
            Hint(
                listOf(station.reference(t), station.address)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
            )
        } else if (result.options.isNotEmpty()) {
            Caption(t("Possible stations", "Impianti possibili"), Blue)
            result.options.take(2).forEach { place ->
                Txt(place.name + " · " + place.reference(t), 14, White, FontWeight.Bold, lines = 2)
                val services =
                    items
                        .singleOrNull()
                        ?.let { place.serviceFor(batch.offer(place, it), t) }
                        .orEmpty()
                val details =
                    listOf(place.address, services).filter { it.isNotBlank() }.joinToString(" · ")
                if (details.isNotBlank()) Hint(details)
            }
            if (result.options.size > 2)
                Hint("+ " + (result.options.size - 2) + t(" more", " altri"))
        }
        if (station != null || result.options.isNotEmpty()) HorizontalDivider(color = Line)
        if (odo != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Txt(t("Odometer", "Contachilometri"), 13, Muted, modifier = Modifier.weight(1f))
                Txt(t.num(odo, 1) + " " + units, 14, White, FontWeight.Bold)
            }
        }
        items.take(3).forEachIndexed { index, r ->
            val price = result.prices[index]
            val possible =
                if (station != null) batch.offer(station, r)
                else result.options.flatMap { batch.offer(it, r) }
            val names = possible.map { it.label }.distinct()
            val label =
                when {
                    price != null &&
                        station != null &&
                        ReviewReason.UNUSUAL_FUEL !in result.reasons -> price.label
                    names.isNotEmpty() -> names.take(3).joinToString(" / ") + "?"
                    else -> r.fuel ?: t("Check fuel", "Carburante da verificare")
                }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    Txt(label, 14, if (label.endsWith("?")) Coral else White, FontWeight.Bold)
                    val unit = r.unit?.takeIf { it.endsWith("GAL") } ?: price?.unit ?: r.measure()
                    Txt(
                        t.num(r.quantity, 3) + " " + unit + " × " + t.num(r.price, 3, true),
                        13,
                        Muted,
                    )
                }
                Txt(
                    t.money(r.total?.toString()?.toCents(), r.currency ?: car.currency),
                    15,
                    Mint,
                    FontWeight.ExtraBold,
                )
            }
        }
        if (items.size > 3) Hint("+ " + (items.size - 3) + t(" more", " altri acquisti"))
        if (result.justConfirm) {
            HorizontalDivider(color = Line)
            Row(Modifier.fillMaxWidth()) {
                Txt(
                    if (batch.full) t("Full tank", "Pieno completo") else t("Partial", "Parziale"),
                    14,
                    Muted,
                    modifier = Modifier.weight(1f),
                )
                Txt(
                    t.money(result.entries.sumOf { it.cents ?: 0L }, car.currency),
                    16,
                    White,
                    FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
internal fun ReviewPrompt(batch: StopBatch) {
    val u = LocalUi.current
    val t = LocalLang.current
    val car = u.book.vehicles.firstOrNull { it.id == batch.car } ?: return
    val check = remember(batch, u.book) { batch.check(u.book) }
    val count = u.inbox.pending.size
    fun later() {
        if (!u.busy) u.proposedStop = ""
    }
    Dialog(::later, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
            Tile(Modifier.widthIn(max = 454.dp), padding = 18, gap = 0) {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Disc(
                            Icons.Rounded.LocalGasStation,
                            if (check.justConfirm) Mint else Coral,
                            43,
                        )
                        Column(Modifier.weight(1f)) {
                            Caption(car.name, Mint)
                            Txt(t.time(batch.started), 13, Muted)
                        }
                        IconButton({ later() }) {
                            Icon(Icons.Rounded.Close, t("Close", "Chiudi"), tint = Muted)
                        }
                    }
                    Txt(
                        if (check.justConfirm) t("Confirm this stop?", "Confermi la sosta?")
                        else t("Check this stop", "Controlla questa sosta"),
                        22,
                        White,
                        FontWeight.ExtraBold,
                    )
                    CheckReasons(check, true)
                    ScanSummary(batch, check, car)
                    if (check.justConfirm)
                        Primary(
                            t("Confirm and save", "Conferma e salva"),
                            Icons.Rounded.Done,
                            enabled = !u.busy,
                        ) {
                            u.acceptVerified(batch)
                        }
                    if (!check.justConfirm)
                        Primary(
                            t("Review matches", "Verifica corrispondenze"),
                            Icons.Rounded.Search,
                            enabled = !u.busy,
                        ) {
                            u.reviewStop(batch)
                        }
                    else
                        Secondary(
                            t("Edit details", "Modifica dati"),
                            Icons.Rounded.Edit,
                            Modifier.fillMaxWidth(),
                            enabled = !u.busy,
                        ) {
                            u.reviewStop(batch)
                        }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton({ later() }, enabled = !u.busy) {
                            Txt(t("Later", "Più tardi"), 14, Muted, FontWeight.Bold)
                        }
                        if (count > 1)
                            TextButton(
                                {
                                    later()
                                    if (u.current.page != Page.WATCH) u.go(Page.WATCH)
                                },
                                enabled = !u.busy,
                            ) {
                                Txt(
                                    t("View all", "Vedi tutte") + " (" + count + ")",
                                    14,
                                    Mint,
                                    FontWeight.Bold,
                                )
                            }
                    }
                }
            }
        }
    }
}
