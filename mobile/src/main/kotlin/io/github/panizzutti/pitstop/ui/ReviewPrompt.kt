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
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*

internal fun ReviewReason.explain(t: Lang) =
    when (this) {
        ReviewReason.EXISTING -> t(R.string.ps_a_purchase_with_these_readings_is_already)
        ReviewReason.INCOMPLETE_PAIR -> t(R.string.ps_you_usually_buy_more_than_one_fuel)
        ReviewReason.ODO_CONFLICT -> t(R.string.ps_the_mileage_conflicts_with_your_history_or)
        ReviewReason.ODO_MISSING -> t(R.string.ps_the_total_odometer_reading_is_missing)
        ReviewReason.ODO_AMBIGUOUS -> t(R.string.ps_check_which_reading_is_the_total_odometer)
        ReviewReason.NO_PURCHASE -> t(R.string.ps_no_purchase_was_recognised_check_the_pump)
        ReviewReason.STATION_TIE -> t(R.string.ps_several_stations_fit_choose_the_one_you)
        ReviewReason.STATION_UNKNOWN -> t(R.string.ps_no_station_was_identified_choose_it_on)
        ReviewReason.STATION_PRIVATE -> t(R.string.ps_a_saved_station_is_nearby_confirm_the)
        ReviewReason.STATION_CONFLICT ->
            t(R.string.ps_the_station_needs_checking_against_the_receipt)
        ReviewReason.OLD_PRICES -> t(R.string.ps_some_prices_are_out_of_date_for)
        ReviewReason.PRICE_UNKNOWN -> t(R.string.ps_the_prices_do_not_identify_a_unique)
        ReviewReason.UNUSUAL_FUEL -> t(R.string.ps_that_price_points_to_a_different_fuel)
        ReviewReason.PRODUCT_TIE -> t(R.string.ps_different_fuels_have_the_same_price_select)
        ReviewReason.PAYMENT -> t(R.string.ps_the_total_is_missing_or_differs_from)
        ReviewReason.QUANTITY -> t(R.string.ps_check_the_amount_of_fuel_purchased)
        ReviewReason.PRODUCT_REPEATED -> t(R.string.ps_a_product_appears_twice_check_for_duplicate)
        ReviewReason.CAPACITY -> t(R.string.ps_the_quantity_exceeds_the_stated_tank_capacity)
        ReviewReason.DATE -> t(R.string.ps_the_receipt_date_differs_from_the_stop)
        ReviewReason.CURRENCY -> t(R.string.ps_check_the_currency_and_measurement_units)
        ReviewReason.SCAN -> t(R.string.ps_at_least_one_photo_could_not_be)
        ReviewReason.MULTIPLE_RECEIPTS -> t(R.string.ps_check_multiple_receipts)
        ReviewReason.INTERRUPTED -> t(R.string.ps_monitoring_stopped_before_this_visit_ended)
        ReviewReason.MANUAL -> t(R.string.ps_you_chose_to_confirm_each_stop)
        ReviewReason.VEHICLE -> t(R.string.ps_this_vehicle_is_missing_from_the_garage)
    }

internal fun Station.reference(t: Lang) =
    if (personal) t(R.string.ps_my_station) else "MIMIT · " + id

@Composable
internal fun CheckReasons(check: StopCheck, firstOnly: Boolean = false) {
    val t = LocalLang.current
    val explanations = check.reasons.filter { it != ReviewReason.MANUAL }
    if (explanations.isEmpty()) {
        Hint(
            t(R.string.ps_the_odometer_station_prices_and_totals_agree),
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
    val u = LocalUi.current
    val history =
        remember(batch, u.book) { PhotoContext.from(u.book.summary(car.id), car, batch.started) }
    val items = batch.purchases.map(history::pump)
    val inferred = batch.blendByVolume(car, station)
    val odo = batch.odometers.mapNotNull { it.receipt.odometer }.distinct().singleOrNull()
    val units = batch.odometers.firstOrNull()?.receipt?.distanceUnit ?: car.units.distance
    Column(
        Modifier.fillMaxWidth().clip(SmallRadius).background(Ink).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ScanOrigin(batch)
        if (station != null) {
            Txt(station.name, 16, White, FontWeight.Bold)
            Hint(
                listOf(station.reference(t), station.address)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
            )
        } else if (result.options.isNotEmpty()) {
            Caption(t(R.string.ps_possible_stations), Blue)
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
                Hint("+ " + (result.options.size - 2) + t(R.string.ps_more))
        }
        if (station != null || result.options.isNotEmpty()) HorizontalDivider(color = Line)
        if (odo != null && history.choose(listOf(OdoChoice(odo, units, 0))).isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Txt(t(R.string.ps_odometer), 13, Muted, modifier = Modifier.weight(1f))
                Txt(t.num(odo, 1) + " " + units, 14, White, FontWeight.Bold)
            }
        }
        items.take(3).forEachIndexed { index, r ->
            val price = result.prices[index]
            val possible =
                if (station != null) batch.offer(station, r)
                else result.options.flatMap { batch.offer(it, r) }
            val names = possible.map { t.fuel(it.label) }.distinct()
            val label =
                when {
                    price != null &&
                        station != null &&
                        ReviewReason.UNUSUAL_FUEL !in result.reasons -> t.fuel(price.label)
                    !r.fuel.isNullOrBlank() -> t.fuel(r.fuel)
                    inferred != null -> "≈ " + t.fuel(inferred[index])
                    names.isNotEmpty() -> names.take(3).joinToString(" / ") + "?"
                    else -> r.fuel?.let(t::fuel) ?: t(R.string.ps_check_fuel_1)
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
                    t.money(
                        r.total?.toString()?.toCents(),
                        r.currency ?: if (price != null) "EUR" else car.currency,
                    ),
                    15,
                    Mint,
                    FontWeight.ExtraBold,
                )
            }
        }
        if (inferred != null) Hint(t(R.string.photo_estimate), Mint)
        if (items.size > 3) Hint("+ " + (items.size - 3) + t(R.string.ps_more_1))
        if (result.justConfirm) {
            HorizontalDivider(color = Line)
            Row(Modifier.fillMaxWidth()) {
                Txt(
                    if (batch.full) t(R.string.ps_full_tank) else t(R.string.ps_partial),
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
                            Icon(Icons.Rounded.Close, t(R.string.ps_close), tint = Muted)
                        }
                    }
                    Txt(
                        if (check.justConfirm) t(R.string.ps_confirm_this_stop)
                        else t(R.string.ps_check_this_stop),
                        22,
                        White,
                        FontWeight.ExtraBold,
                    )
                    CheckReasons(check, true)
                    ScanSummary(batch, check, car)
                    if (check.justConfirm)
                        Primary(
                            t(R.string.ps_confirm_and_save),
                            Icons.Rounded.Done,
                            enabled = !u.busy,
                        ) {
                            u.acceptVerified(batch)
                        }
                    if (!check.justConfirm)
                        Primary(
                            t(R.string.ps_review_matches),
                            Icons.Rounded.Search,
                            enabled = !u.busy,
                        ) {
                            u.reviewStop(batch)
                        }
                    else
                        Secondary(
                            t(R.string.ps_edit_details),
                            Icons.Rounded.Edit,
                            Modifier.fillMaxWidth(),
                            enabled = !u.busy,
                        ) {
                            u.reviewStop(batch)
                        }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton({ later() }, enabled = !u.busy) {
                            Txt(t(R.string.ps_later), 14, Muted, FontWeight.Bold)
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
                                    t(R.string.ps_view_all) + " (" + count + ")",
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
