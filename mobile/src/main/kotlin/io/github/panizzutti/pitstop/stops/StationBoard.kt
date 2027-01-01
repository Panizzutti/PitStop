package io.github.panizzutti.pitstop.stops

import java.text.Normalizer
import java.util.Locale
import kotlin.math.*
import kotlinx.serialization.json.JsonPrimitive

const val BOTH = "both"
const val ALL = "all"

data class Pin(val lat: Double, val lon: Double)

data class Viewport(
    val center: Pin,
    val zoom: Double,
    val south: Double,
    val west: Double,
    val north: Double,
    val east: Double,
) {
    fun contains(station: Station) = station.lat in south..north && station.lon in west..east
}

data class Offer(
    val station: Station,
    val main: Price?,
    val diesel: Price? = null,
    val ratio: Int = 30,
) {
    // Mix in exact hundredths of a mill. Sort with the full precision, then
    // use one half-up rounding rule for the map, the list and the detail sheet.
    private val weighted =
        when {
            main == null -> null
            diesel == null -> main.mills * 100
            else -> ratio * main.mills + (100 - ratio) * diesel.mills
        }
    val cost
        get() = weighted?.div(100000.0)

    val displayMills
        get() = weighted?.let { (it + 50) / 100 }

    val reported
        get() = minOf(main?.reported ?: station.asOf, diesel?.reported ?: station.asOf)

    fun matches(amount: Double?) = diesel == null && main?.matches(amount) == true
}

private fun String.searchable(): String {
    val lower = lowercase(Locale.ROOT)
    val raw =
        if (lower.all { it.code < 128 }) lower else Normalizer.normalize(lower, Normalizer.Form.NFD)
    return buildString(raw.length) {
        for (c in raw) when (c) {
            in 'a'..'z',
            in '0'..'9' -> append(c)
            in '\u0300'..'\u036f' -> Unit
            else -> if (isNotEmpty() && last() != ' ') append(' ')
        }
        if (lastOrNull() == ' ') deleteCharAt(length - 1)
    }
}

/** Search and compare locally. A blend requires BOTH products sold by this same station. */
class StationBoard(stations: List<Station>) {
    private val rows = stations.distinctBy { it.id }
    private val text by lazy {
        rows.map { (it.name + " " + it.address + " " + it.id).searchable() }
    }
    private val towns by lazy { rows.map { it.name.substringAfterLast(" · ", "").searchable() } }
    val fuels = buildSet {
        addAll(listOf("Diesel", "HVO", BOTH, "Benzina", "GPL", "Metano", ALL))
        addAll(
            rows
                .asSequence()
                .flatMap { it.prices.asSequence() }
                .map { it.kind }
                .filter { it.isNotBlank() }
                .distinct()
                .sorted()
                .toList()
        )
    }
        .toList()

    fun filter(
        query: String,
        fuel: String,
        self: Boolean,
        ratio: Int,
        updated: Map<String, Station> = emptyMap(),
        matching: Double? = null,
    ): List<Offer> {
        val term = query.searchable()
        val byId = term.isNotBlank() && term.all { it.isDigit() } && rows.any { it.id == term }
        val byTown = !byId && term.isNotBlank() && term in towns
        val tokens = term.split(' ').filter { it.isNotBlank() }
        val phrase = !byTown && tokens.size > 1 && text.any { term in it }
        return buildList {
            for (i in rows.indices) {
                // Searching "Torino" must not mix in "Via Torino" hundreds of km away.
                if (byId) {
                    if (rows[i].id != term) continue
                } else if (byTown) {
                    if (towns[i] != term) continue
                } else if (phrase) {
                    if (term !in text[i]) continue
                } else if (tokens.any { it !in text[i] }) continue
                val s = updated[rows[i].id] ?: rows[i]
                fun lowest(kind: String): Price? {
                    var best: Price? = null
                    for (p in s.prices) if (
                        (!self || p.self) &&
                            p.kind.equals(kind, true) &&
                            (best == null || p.mills < best.mills)
                    )
                        best = p
                    return best
                }
                if (fuel == ALL) {
                    if (!self || s.prices.any { it.self }) {
                        val exact =
                            if (matching == null) null
                            else
                                s.prices
                                    .filter {
                                        (!self || it.self) && it.matches(matching)
                                    }
                                    .singleOrNull()
                        add(Offer(s, exact))
                    }
                    continue
                }
                val main = lowest(if (fuel == BOTH) "HVO" else fuel) ?: continue
                if (fuel == BOTH)
                    add(Offer(s, main, lowest("Diesel") ?: continue, ratio.coerceIn(0, 100)))
                else add(Offer(s, main))
            }
        }
    }
}

/** Prices always come from the current filter, even while native map tiles are being updated. */
fun Offer.mapPrice(italian: Boolean): String {
    val mills = displayMills ?: return ""
    return (mills / 1000).toString() +
        (if (italian) "," else ".") +
        (mills % 1000).toString().padStart(3, '0')
}

/** Give MapLibre only the public identifiers and coordinates needed to cluster these stations. */
fun offerGeoJson(items: List<Offer>): String =
    buildString(items.size * 125 + 70) {
        append("{\"type\":\"FeatureCollection\",\"features\":[")
        items.forEachIndexed { i, o ->
            if (i > 0) append(',')
            append("{\"type\":\"Feature\",\"properties\":{\"sid\":")
            val id = o.station.id
            if (id.all { it in '0'..'9' }) append('"').append(id).append('"')
            else append(JsonPrimitive(id))
            append("},\"geometry\":{\"type\":\"Point\",\"coordinates\":[")
            append(o.station.lon).append(',').append(o.station.lat).append("]}}")
        }
        append("]}")
    }
