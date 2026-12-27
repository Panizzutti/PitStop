package io.github.panizzutti.pitstop.stops

import io.github.panizzutti.pitstop.data.*
import java.time.*
import kotlin.math.*
import kotlinx.serialization.Serializable

@Serializable
data class Price(val label: String, val mills: Int, val self: Boolean) {
    val kind
        get() = fuelKind(label)

    val unit
        get() =
            when (label.uppercase()) {
                "GNL",
                "L-GNC",
                "METANO",
                "CNG",
                "LNG" -> "kg"
                else -> "L"
            }

    val amount
        get() = mills / 1000.0
}

fun fuelKind(raw: String): String {
    val key = raw.lowercase().trim()
    return when {
        "hvo" in key -> "HVO"
        "diesel" in key || "gasolio" in key || key == "b7" -> "Diesel"
        "benzina" in key ||
            key in setOf("petrol", "gasoline", "senza piombo", "unleaded", "e5", "e10") -> "Benzina"
        key == "lpg" || key == "gpl" -> "GPL"
        key == "cng" || key == "metano" -> "Metano"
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
                    abs(it.mills - p * 1000) < .50001 &&
                        (receipt.unit == null || receipt.measure() == it.unit) &&
                        (key == null || it.kind.equals(key, true) || it.label.equals(key, true))
                }
                .map { Match(station, it) }
        }
        .distinctBy { it.station.id to it.price.label.lowercase() }
}

class Stations(val day: String, val all: List<Station>) {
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
        private fun day(first: String): String {
            val text = Regex("""\d{4}-\d\d-\d\d""").find(first)?.value ?: error("MIMIT date")
            return LocalDate.parse(text).toString()
        }

        // MIMIT switched both exports from semicolons to pipes in February 2026.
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
            for (line in prices) {
                val cols = line.split(splitPrices)
                if (cols.size < 5) continue
                val amount = cols[2].decimal() ?: continue
                if (amount !in .01..1000.0 || cols[1].isBlank()) continue
                groups.getOrPut(cols[0].trim()) { mutableListOf() } +=
                    Price(
                        cols[1].trim().take(80),
                        (amount * 1000).roundToInt(),
                        cols[3].trim() == "1",
                    )
            }
            val list = mutableListOf<Station>()
            for (line in stations) {
                val cols = line.split(splitStations)
                if (cols.size < 10) continue
                val id = cols[0].trim()
                if (id.toLongOrNull() == null) continue
                val lat = cols[cols.lastIndex - 1].decimal() ?: continue
                val lon = cols.last().decimal() ?: continue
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
