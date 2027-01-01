package io.github.panizzutti.pitstop.stops

import io.github.panizzutti.pitstop.data.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import kotlin.math.*
import kotlinx.serialization.Serializable

@Serializable
data class Price(
    val label: String,
    val mills: Int,
    val self: Boolean,
    val reported: String? = null,
) {
    @kotlinx.serialization.Transient val kind = fuelKind(label)

    val unit
        get() = fuelMeasure(label)

    val amount
        get() = mills / 1000.0

    // At exactly half a mill the receipt is compatible with two published prices.
    fun matches(value: Double?) = value != null && abs(mills - value * 1000) < .5 - 1e-8

    // A missing field in an older saved stop uses its station snapshot. An unreadable
    // date in a new feed is unknown and can never authorize automatic saving.
    fun fresh(day: LocalDate): Boolean {
        val date = reported ?: return true
        val stamp = runCatching { LocalDate.parse(date) }.getOrNull() ?: return false
        return day.toEpochDay() - stamp.toEpochDay() in 0..7
    }
}

internal fun fuelMeasure(label: String) =
    when (fuelKind(label).uppercase()) {
        "GNL",
        "L-GNC",
        "METANO" -> "kg"
        "KWH" -> "kWh"
        else -> "L"
    }

fun fuelKind(raw: String): String {
    val key = raw.lowercase().trim()
    return when {
        "hvo" in key -> "HVO"
        "diesel" in key || "gasolio" in key || key in setOf("b7", "gazole", "gasoil", "gas-oil") ->
            "Diesel"
        "benzina" in key ||
            key in
                setOf(
                    "petrol",
                    "gasoline",
                    "essence",
                    "sans plomb",
                    "benzin",
                    "super benzin",
                    "super e10",
                    "sp95",
                    "sp98",
                    "senza piombo",
                    "unleaded",
                    "e5",
                    "e10",
                ) -> "Benzina"
        key == "lpg" || key in setOf("gpl", "autogas", "gpl-c") -> "GPL"
        key == "cng" || key in setOf("metano", "erdgas", "gnv", "gnc") -> "Metano"
        key == "gnl" || key == "lng" -> "GNL"
        else -> raw.trim()
    }
}

@Serializable
data class Station(
    val id: String,
    val name: String,
    val address: String,
    val lat: Double,
    val lon: Double,
    val prices: List<Price> = emptyList(),
    val asOf: String = "",
    val live: Boolean = false,
) {
    val personal
        get() = id.startsWith("local-")

    fun distance(y: Double, x: Double) = meters(lat, lon, y, x)

    fun validOn(day: LocalDate): Boolean {
        val listed = runCatching { LocalDate.parse(asOf) }.getOrNull() ?: return false
        return (day.toEpochDay() - listed.toEpochDay()) in 0..1
    }
}

fun meters(lat: Double, lon: Double, y: Double, x: Double): Double =
    hypot((lat - y) * 111195.0, (lon - x) * 111195.0 * cos(Math.toRadians((lat + y) * .5)))

data class Match(val station: Station, val price: Price)

// Don't use a preferred fuel to break price ties. Even an HVO-capable car may
// have filled ordinary diesel. Match the pump's exact thousandths in EUR.
fun matches(
    stations: List<Station>,
    receipt: Receipt,
    date: LocalDate,
    requireFresh: Boolean = true,
): List<Match> {
    val p = receipt.price ?: return emptyList()
    if (
        p <= 0 ||
            p > 1000 ||
            receipt.currency?.let { it != "EUR" } == true ||
            receipt.unit in listOf("UK_GAL", "US_GAL")
    )
        return emptyList()
    val key = receipt.fuel?.let { fuelKind(it) }?.takeIf { it.isNotBlank() }
    return stations
        .filter { !requireFresh || it.validOn(date) }
        .flatMap { station ->
            station.prices
                .filter {
                    it.matches(p) &&
                        (!requireFresh || it.fresh(date)) &&
                        (receipt.unit == null || receipt.measure() == it.unit) &&
                        (key == null || it.kind.equals(key, true) || it.label.equals(key, true))
                }
                .map { Match(station, it) }
        }
        .distinctBy { it.station.id to it.price.label.lowercase() }
}

class Stations(val day: String, val all: List<Station>) {
    val board by lazy { StationBoard(all) }

    fun nearby(lat: Double, lon: Double, radius: Double = 125.0): List<Station> {
        val dy = radius / 111000.0
        val dx = dy / cos(Math.toRadians(lat)).coerceAtLeast(.001)
        return all.asSequence()
            .filter {
                abs(it.lat - lat) <= dy &&
                    abs(it.lon - lon) <= dx &&
                    it.distance(lat, lon) <= radius
            }
            .sortedBy { it.distance(lat, lon) }
            .take(12)
            .toList()
    }

    companion object {
        private val communicationDate =
            DateTimeFormatter.ofPattern("dd/MM/uuuu").withResolverStyle(ResolverStyle.STRICT)

        private fun day(first: String): String {
            val text = Regex("""\d{4}-\d\d-\d\d""").find(first)?.value ?: error("MIMIT date")
            return LocalDate.parse(text).toString()
        }

        private fun String.number(): Double? =
            try {
                trim().replace(',', '.').toDouble().takeIf { it.isFinite() }
            } catch (_: NumberFormatException) {
                null
            }

        // Both the legacy semicolon and current pipe exports are accepted.
        fun parse(registry: String, offers: String): Stations {
            val stations = registry.lineSequence().iterator()
            val prices = offers.lineSequence().iterator()
            val registryDate = day(stations.next())
            val pricesDate = day(prices.next())
            require(
                abs(
                    LocalDate.parse(registryDate).toEpochDay() -
                        LocalDate.parse(pricesDate).toEpochDay()
                ) <= 2
            )
            val splitStations = if ('|' in stations.next()) '|' else ';'
            val splitPrices = if ('|' in prices.next()) '|' else ';'
            val groups = mutableMapOf<String, MutableList<Price>>()
            val days = mutableMapOf<String, String>()
            for (line in prices) {
                val a = line.indexOf(splitPrices)
                val b = line.indexOf(splitPrices, a + 1)
                val c = line.indexOf(splitPrices, b + 1)
                val d = line.indexOf(splitPrices, c + 1)
                if (a < 1 || b <= a || c <= b || d <= c) continue
                val amount = line.substring(b + 1, c).number() ?: continue
                val title = line.substring(a + 1, b).trim().take(80)
                if (amount !in .01..1000.0 || title.isBlank()) continue
                val date = line.substring(d + 1).trim().take(10)
                val reported =
                    days.getOrPut(date) {
                        runCatching {
                                LocalDate.parse(
                                        date,
                                        if ('/' in date) communicationDate
                                        else DateTimeFormatter.ISO_LOCAL_DATE,
                                    )
                                    .toString()
                            }
                            .getOrDefault("")
                    }
                groups.getOrPut(line.substring(0, a).trim()) { mutableListOf() } +=
                    Price(
                        title,
                        (amount * 1000).roundToInt(),
                        line.substring(c + 1, d).trim() == "1",
                        reported,
                    )
            }
            val list = mutableListOf<Station>()
            for (line in stations) {
                val cols = line.split(splitStations)
                if (cols.size < 10) continue
                val id = cols[0].trim()
                if (id.toLongOrNull() == null) continue
                val lat = cols[cols.lastIndex - 1].number() ?: continue
                val lon = cols.last().number() ?: continue
                if (lat !in 35.0..48.0 || lon !in 6.0..19.0) continue
                val brand = cols[2].trim()
                val name =
                    if (brand.isBlank() || brand.equals("Pompe Bianche", true)) cols[4].trim()
                    else brand
                val city = cols[cols.lastIndex - 3].trim()
                list +=
                    Station(
                        id,
                        (name + " · " + city).take(125),
                        cols[5].trim().take(160),
                        lat,
                        lon,
                        groups[id].orEmpty(),
                        pricesDate,
                    )
            }
            require(list.isNotEmpty() && groups.isNotEmpty())
            return Stations(pricesDate, list)
        }
    }
}
