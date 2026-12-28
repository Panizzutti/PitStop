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
    val counts = sample.map { stop -> stop.map { it.fuel.trim().lowercase() }.distinct().size }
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

/** The station belongs to the whole stop. A correction must not leave the second fuel behind. */
internal fun Book.saveFillAtStation(entry: Fill): Book {
    val old = fills.find { it.id == entry.id }
    val update =
        old != null &&
            old.stop.isNotBlank() &&
            old.stop == entry.stop &&
            (old.station != entry.station || old.stationId != entry.stationId)
    val next =
        if (!update) fills
        else
            fills.map {
                if (it.car == entry.car && it.stop == entry.stop)
                    it.copy(station = entry.station, stationId = entry.stationId)
                else it
            }
    return copy(fills = next.upsert(entry))
}

internal fun List<Fill>.samePurchase(entry: Fill) = any {
    it.car == entry.car &&
        it.measure == entry.measure &&
        kotlin.math.abs(it.km - entry.km) < .01 &&
        it.cents == entry.cents &&
        kotlin.math.abs(it.liters - entry.liters) < .005
}
