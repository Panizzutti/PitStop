package io.github.panizzutti.pitstop.stops

import io.github.panizzutti.pitstop.data.*

/** A pattern changes how long we wait and whether to ask. It never supplies a price or a fuel. */
internal fun List<Fill>.expectedProducts(car: String, site: String, now: Long, reset: Long): Int {
    val recent = filter {
        it.car == car &&
            it.stop.isNotBlank() &&
            it.fuel.isNotBlank() &&
            it.at != null &&
            it.at > reset &&
            now - it.at in 0L until 90 * DAY_MS
    }
        .groupBy { it.stop }
        .values
        .filter { group ->
            group.map { it.stationId }.distinct().size == 1
        }
        .sortedByDescending { it.first().at }
    val local = recent.filter { it.first().stationId == site }
    val sample = local.ifEmpty { if (recent.size >= 2) recent else return 1 }.take(8)
    val counts = sample.map { stop -> stop.map { fuelKind(it.fuel).lowercase() }.distinct().size }
    return counts.upperQuartile().coerceIn(1, 49)
}

/** The same price is common for HVO and diesel. A preference or amount is not proof of either. */
internal data class EqualPriceFuels(val hvo: Price, val diesel: Price)

internal fun StopBatch.hvoAndDieselAtSamePrice(station: Station?): EqualPriceFuels? {
    val items = purchases
    if (
        station == null ||
            station.personal ||
            items.size != 2 ||
            items.any {
                !it.fuel.isNullOrBlank() || (it.quantity ?: 0.0) <= 0.0 || it.price == null
            }
    )
        return null
    if (
        items.first().quantity == items.last().quantity || items.first().price != items.last().price
    )
        return null
    val options = offer(station, items.first())
    if (options.size != 2 || options != offer(station, items.last())) return null
    val bio = options.singleOrNull { it.kind == "HVO" } ?: return null
    val diesel = options.singleOrNull { it.kind == "Diesel" } ?: return null
    if (bio.mills != diesel.mills || bio.unit != "L" || diesel.unit != "L") return null
    return EqualPriceFuels(bio, diesel)
}

/** The receipt and price belong to one purchase. The odometer and station belong to its visit. */
internal fun List<Fill>.visitTank(row: Fill): List<Fill> =
    if (row.stop.isBlank()) listOf(row)
    else
        filter {
                it.car == row.car &&
                    it.stop == row.stop &&
                    it.measure == row.measure &&
                    it.tank == row.tank
            }
            .sortedWith(fillOrder)

internal fun Book.saveFillAtStation(entry: Fill, wholeTank: Boolean = false): Book {
    val old = fills.find { it.id == entry.id }
    if (old == null || old.stop.isBlank() || old.stop != entry.stop || old.car != entry.car)
        return copy(fills = fills.upsert(entry))

    val tank = fills.upsert(entry).visitTank(entry)
    // Keep the original closing ID when possible. A later manual fuel reading references it.
    val closing =
        if (old.tank == entry.tank && old.measure == entry.measure) fills.visitTank(old).last()
        else tank.last()
    val changeLevel = wholeTank || old.full != entry.full || old.tankAfterL != entry.tankAfterL
    val group = tank.mapTo(mutableSetOf()) { it.id }
    if (changeLevel && entry.tankAfterL != null)
        require(validTankLevel(entry.tankAfterL, tank.sumOf { it.liters }, null))
    val next = fills.map { line ->
        if (line.car != old.car || line.stop != old.stop) return@map line
        val item =
            if (line.id == entry.id) entry
            else
                line.copy(
                    station = entry.station,
                    stationId = entry.stationId,
                    km = entry.km,
                    date = entry.date,
                    at = if (old.date != entry.date) entry.at else line.at,
                )
        if (!changeLevel || item.id !in group || tank.size == 1) return@map item
        val last = item.id == closing.id
        item.copy(
            full = last && entry.full,
            // Preserve a separate intermediate reading imported from Fuelio.
            tankAfterL = if (last) entry.tankAfterL else line.tankAfterL,
        )
    }
    return copy(fills = next)
}

// An odometer photo often has no decimals. A 53-litre tank cannot take another
// 53 litres just because an earlier entry recorded the same visit to 100 m.
internal fun Fill.sameVisit(entry: Fill, rounded: Boolean = true) =
    car == entry.car &&
        tank == entry.tank &&
        measure == entry.measure &&
        date == entry.date &&
        (kotlin.math.abs(km - entry.km) < .01 ||
            rounded &&
                kotlin.math.abs(km - entry.km) <= .5 &&
                (km % 1.0 == 0.0 || entry.km % 1.0 == 0.0))

// An automatic match stays conservative, even when OCR produced a different fuel.
// In review the driver can confirm two different products with identical amounts.
internal fun List<Fill>.samePurchase(entry: Fill, confirmed: Boolean = false) = any {
    it.sameVisit(entry, rounded = !confirmed) &&
        (!confirmed || fuelKind(it.fuel).equals(fuelKind(entry.fuel), ignoreCase = true)) &&
        (it.cents == entry.cents ||
            !confirmed && (it.cents == null || entry.cents == null) ||
            it.cents != null &&
                entry.cents != null &&
                kotlin.math.abs(it.cents - entry.cents) <= 1L) &&
        kotlin.math.abs(it.liters - entry.liters) < .005
}

// Any edit propagating shared station details must be based on the same saved visit.
internal fun Book.unchangedStop(snapshot: List<Fill>): Boolean {
    val first = snapshot.firstOrNull() ?: return true
    if (first.stop.isBlank()) return fills.singleOrNull { it.id == first.id } == first
    return fills.filter { it.car == first.car && it.stop == first.stop }.toSet() == snapshot.toSet()
}
