package io.github.panizzutti.pitstop.europe

import java.io.IOException
import java.util.concurrent.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Requires the user's personal key from https://onboarding.tankerkoenig.de/. Invoke only on
 * explicit request. Never publish keys, log URLs or redistribute responses.
 */
internal fun germanFeed(apiKey: String): PumpFeed = Tankerkoenig(apiKey.trim())

private val keyFormat = Regex("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")

private class Tankerkoenig(private val apiKey: String) : PumpFeed {
    override val country = "DE"
    override val name = "Tankerkönig · MTS-K"
    override val website = "https://creativecommons.tankerkoenig.de/"
    override val sharesArea = true
    override val fuels = setOf("Diesel", "Benzina")

    override fun lookup(query: PumpQuery, http: PumpHttp): List<PumpQuote> {
        if (query.fuel !in fuels) return emptyList()
        require(keyFormat.matches(apiKey) && !apiKey.startsWith("00000000-0000-0000-0000-"))
        require(query.lat in -90.0..90.0 && query.lon in -180.0..180.0)
        require(query.radiusKm > 0 && query.radiusKm <= 25.0)
        val url =
            website +
                "json/list.php?lat=${query.lat}&lng=${query.lon}&rad=${query.radiusKm}" +
                "&type=all&sort=dist&apikey=$apiKey"
        // Transport exceptions can contain the complete URL. Never propagate their messages/causes.
        val root =
            try {
                Json.parseToJsonElement(http.get(url, 1024 * 1024).decodeToString()).jsonObject
            } catch (_: CancellationException) {
                throw CancellationException()
            } catch (_: Exception) {
                throw IOException("Tankerkönig")
            }
        if ((root["ok"] as? JsonPrimitive)?.booleanOrNull != true) throw IOException("Tankerkönig")
        val products =
            if (query.fuel == "Diesel") listOf("diesel" to "Diesel")
            else listOf("e5" to "Super E5", "e10" to "Super E10")
        return buildList {
            for (row in root.northernStations()) {
                val key = row.northernText("id").ifBlank { continue }
                val lat = row.northernNumber("lat") ?: continue
                val lon = row.northernNumber("lng") ?: continue
                if (!query.contains(lat, lon)) continue
                val station = row.northernText("name").ifBlank { row.northernText("brand") }
                val address =
                    listOf("street", "houseNumber", "postCode", "place")
                        .map { row.northernText(it) }
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                val isOpen = (row["isOpen"] as? JsonPrimitive)?.booleanOrNull
                for ((field, label) in products) {
                    // Closed and unreported are independent. Retain every reported price.
                    val price = row.northernNumber(field)?.takeIf { it > 0 } ?: continue
                    add(
                        PumpQuote(
                            id = "de-$key",
                            name = station.ifBlank { address },
                            address = address,
                            lat = lat,
                            lon = lon,
                            fuel = query.fuel,
                            product = label,
                            price = price,
                            currency = "EUR",
                            date = "",
                            source = name,
                            isOpen = isOpen,
                        )
                    )
                }
            }
        }
    }
}
