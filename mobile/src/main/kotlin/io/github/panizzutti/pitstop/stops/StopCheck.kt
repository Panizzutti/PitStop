package io.github.panizzutti.pitstop.stops

import io.github.panizzutti.pitstop.data.*
import java.time.LocalDate
import kotlin.math.*

/** Evidence is categorical. A unique published price is not a calibrated probability. */
internal enum class ReviewReason {
    EXISTING,
    MULTIPLE_RECEIPTS,
    POSSIBLE_PARTIAL,
    INCOMPLETE_PAIR,
    ODO_CONFLICT,
    ODO_MISSING,
    ODO_AMBIGUOUS,
    NO_PURCHASE,
    STATION_TIE,
    STATION_UNKNOWN,
    STATION_PRIVATE,
    STATION_CONFLICT,
    OLD_PRICES,
    PRICE_UNKNOWN,
    PRODUCT_TIE,
    UNUSUAL_FUEL,
    PAYMENT,
    QUANTITY,
    PRODUCT_REPEATED,
    CAPACITY,
    DATE,
    CURRENCY,
    SCAN,
    INTERRUPTED,
    MANUAL,
    VEHICLE,
}

internal data class StopCheck(
    val reasons: List<ReviewReason>,
    val suggested: Station?,
    val options: List<Station>,
    val prices: List<Price?>,
    val entries: List<Fill>,
) {
    val safe
        get() = reasons.isEmpty() && entries.isNotEmpty()

    val justConfirm
        get() = reasons == listOf(ReviewReason.MANUAL) && entries.isNotEmpty()
}

/** Keep all candidates visible. Never quietly pick the nearest when prices tie. */
internal fun StopBatch.candidates(): List<Station> {
    val day = LocalDate.parse(date)
    val receipts = purchases.filter { it.price != null }
    return stations.sortedByDescending { station ->
        receipts.count { matches(listOf(station), it, day).isNotEmpty() }
    }
}

internal fun StopBatch.offer(station: Station?, receipt: Receipt): List<Price> =
    matches(listOfNotNull(station), receipt, LocalDate.parse(date)).map { it.price }

internal fun StopBatch.check(book: Book): StopCheck {
    val vehicle = book.vehicles.find { it.id == car }
    val reasons = mutableSetOf<ReviewReason>()
    val day = LocalDate.parse(date)
    val items = purchases
    val candidates = candidates()
    val selected = matchingStation()
    val offers = items.map { offer(selected, it) }
    val prices = offers.map { it.singleOrNull() }
    val km =
        odometers.firstOrNull()?.receipt?.odometer?.let { odo ->
            odo *
                when (odometers.first().receipt.distanceUnit) {
                    "mi" -> Units.US.km
                    "km" -> 1.0
                    else -> vehicle?.units?.km ?: 1.0
                }
        }
    if (vehicle == null) reasons += ReviewReason.VEHICLE
    else if (vehicle.currency != "EUR") reasons += ReviewReason.CURRENCY
    if (!auto) reasons += ReviewReason.MANUAL
    if (needsReview || hits.size != windowHits.size || possibleMissedPump)
        reasons += ReviewReason.SCAN
    if (items.any { it.multiplePurchases }) reasons += ReviewReason.MULTIPLE_RECEIPTS
    if (interrupted) reasons += ReviewReason.INTERRUPTED
    if (items.isEmpty()) reasons += ReviewReason.NO_PURCHASE
    else if (missingProduct) reasons += ReviewReason.INCOMPLETE_PAIR
    val odo = odometers
    when {
        km == null -> reasons += ReviewReason.ODO_MISSING
        km <= 0 ||
            km >= 10_000_000 ||
            odo.any { !it.verifiedOdo || it.alternatives.distinct().size > 1 } ||
            odo.map { it.receipt.odometer }.distinct().size > 1 ||
            odo.map { it.receipt.distanceUnit ?: vehicle?.units?.distance }.distinct().size > 1 ->
            reasons += ReviewReason.ODO_AMBIGUOUS
        vehicle != null -> {
            val log = book.summary(car)
            val prev = log.fills.lastOrNull()
            if (
                prev != null && (km < prev.km || km - prev.km > 4000 || date < prev.date) ||
                    !agreesWithOdometer(log, km)
            )
                reasons += ReviewReason.ODO_CONFLICT
        }
    }
    if (full && km != null && shortfall(book, km) != null) reasons += ReviewReason.POSSIBLE_PARTIAL
    if (book.fills.any { it.car == car && it.stop == id }) reasons += ReviewReason.EXISTING
    val withPrice = items.filter { it.price != null }
    when {
        stations.isEmpty() -> reasons += ReviewReason.STATION_UNKNOWN
        stations.any { it.personal } -> reasons += ReviewReason.STATION_PRIVATE
        stations.any { !it.validOn(day) } ||
            withPrice.any { receipt ->
                matches(stations, receipt, day, requireFresh = false).any { !it.price.fresh(day) }
            } -> reasons += ReviewReason.OLD_PRICES
        selected == null && withPrice.isNotEmpty() -> {
            val compatible = candidates.count { s -> withPrice.all { offer(s, it).isNotEmpty() } }
            reasons += if (compatible > 1) ReviewReason.STATION_TIE else ReviewReason.PRICE_UNKNOWN
        }
        selected == null && stations.size > 1 -> reasons += ReviewReason.STATION_TIE
        selected != null -> {
            if (timing != null && (timing.site != selected.id || timing.offset >= 100))
                reasons += ReviewReason.STATION_CONFLICT
            val name = Regex.escape(selected.name.substringBefore(" · ").trim())
            val brand = Regex("""(?<![\p{L}\d])$name(?![\p{L}\d])""", RegexOption.IGNORE_CASE)
            if (
                items
                    .mapNotNull { it.station }
                    .any {
                        it.isNotBlank() && !brand.containsMatchIn(it)
                    }
            )
                reasons += ReviewReason.STATION_CONFLICT
        }
    }
    val entries = mutableListOf<Fill>()
    for ((index, receipt) in items.withIndex()) {
        val quantity = receipt.quantity
        val price = receipt.price
        val total = receipt.total
        val cents = total?.toString()?.toCents()
        if (
            receipt.currency != null && receipt.currency != "EUR" ||
                receipt.unit in listOf("UK_GAL", "US_GAL")
        )
            reasons += ReviewReason.CURRENCY
        if (receipt.date != null && receipt.date != date) reasons += ReviewReason.DATE
        if (offers[index].size > 1) reasons += ReviewReason.PRODUCT_TIE
        if (
            price == null ||
                price <= 0 ||
                !price.isFinite() ||
                selected != null && offers[index].isEmpty()
        )
            reasons += ReviewReason.PRICE_UNKNOWN
        if (quantity == null || !quantity.isFinite() || quantity <= 0 || quantity > 1e6) {
            reasons += ReviewReason.QUANTITY
            continue
        }
        if (
            cents == null ||
                cents <= 0 ||
                total != cents / 100.0 ||
                price != null && price.isFinite() && totalCents(quantity, price) != cents
        )
            reasons += ReviewReason.PAYMENT
        if (km == null || cents == null) continue
        val offer = prices[index]
        if (offer != null && totalCents(quantity, offer.amount) != cents)
            reasons += ReviewReason.PAYMENT
        // Even a perfectly matched OCR label may belong to a different vehicle.
        if (offer != null && vehicle != null) {
            val diesel = setOf("HVO", "Diesel")
            val normal = fuelKind(vehicle.fuel)
            if (!normal.equals(offer.kind, true) && !(normal in diesel && offer.kind in diesel))
                reasons += ReviewReason.UNUSUAL_FUEL
        }
        val entry =
            Fill(
                car = car,
                date = date,
                km = km,
                liters = quantity,
                cents = cents,
                full = false,
                fuel = offer?.label.orEmpty(),
                station = selected?.name.orEmpty(),
                pricePerLiter = price,
                stationId = selected?.id.orEmpty(),
                measure = offer?.unit ?: receipt.measure(),
                stop = id,
                at = started,
            )
        if (book.fills.samePurchase(entry)) reasons += ReviewReason.EXISTING
        if (offer != null && selected != null) entries += entry
    }
    if (entries.map { fuelKind(it.fuel).lowercase() }.distinct().size != entries.size)
        reasons += ReviewReason.PRODUCT_REPEATED
    val liquid = entries.filter { it.measure == "L" }
    if (liquid.isNotEmpty() && vehicle?.capacityL != null) {
        val bought = book.fills.filter { it.sameVisit(liquid.first()) }.sumOf { it.liters }
        if (bought + liquid.sumOf { it.liters } > vehicle.capacityL + .02)
            reasons += ReviewReason.CAPACITY
    }
    if (entries.size != items.size && reasons.isEmpty()) reasons += ReviewReason.PRICE_UNKNOWN
    val rows = entries.mapIndexed { i, f ->
        f.copy(full = full && entries.indexOfLast { it.measure == f.measure } == i)
    }
    return StopCheck(
        reasons.sortedBy { it.ordinal },
        selected.takeUnless {
            ReviewReason.STATION_CONFLICT in reasons || ReviewReason.OLD_PRICES in reasons
        },
        candidates,
        prices,
        rows,
    )
}
