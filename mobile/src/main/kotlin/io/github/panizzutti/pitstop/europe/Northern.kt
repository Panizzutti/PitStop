package io.github.panizzutti.pitstop.europe

import java.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject

internal val northernFeeds: List<PumpFeed> = listOf(Gasvaktin, DanishPrices)

internal fun JsonObject.northernText(key: String) =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

internal fun JsonObject.northernNumber(key: String) =
    (this[key] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() }

internal fun JsonObject.northernStations(): List<JsonObject> =
    (this["stations"] as? JsonArray)?.filterIsInstance<JsonObject>() ?: throw IOException()

/** Gasvaktin publishes a nationwide, keyless snapshot. Coordinates never leave the device. */
private object Gasvaktin : PumpFeed {
    override val country = "IS"
    override val name = "Gasvaktin"
    override val website = "https://gasvaktin.is/"
    override val sharesArea = false
    override val fuels = setOf("Diesel", "Benzina")
    private const val URL =
        "https://raw.githubusercontent.com/gasvaktin/gasvaktin/master/vaktin/gas.min.json"

    override fun lookup(query: PumpQuery, http: PumpHttp): List<PumpQuote> {
        val field =
            when (query.fuel) {
                "Diesel" -> "diesel"
                "Benzina" -> "bensin95"
                else -> return emptyList()
            }
        val data = http.get(URL, 256 * 1024)
        val rows = Json.parseToJsonElement(data.decodeToString()).jsonObject.northernStations()
        return rows.mapNotNull { row ->
            val geo = row["geo"] as? JsonObject ?: return@mapNotNull null
            val lat = geo.northernNumber("lat") ?: return@mapNotNull null
            val lon = geo.northernNumber("lon") ?: return@mapNotNull null
            if (!query.contains(lat, lon)) return@mapNotNull null
            val key = row.northernText("key")
            val company = row.northernText("company")
            // Costco requires a membership. Other companies' *_discount fields are card rates.
            if (key.isEmpty() || company.isEmpty() || company.startsWith("Costco", true))
                return@mapNotNull null
            val price = row.northernNumber(field)?.takeIf { it > 0 } ?: return@mapNotNull null
            PumpQuote(
                id = "is-$key",
                name = company,
                address = row.northernText("name"),
                lat = lat,
                lon = lon,
                fuel = query.fuel,
                product = if (field == "diesel") "Diesel" else "Bensín 95",
                price = price,
                currency = "ISK",
                date = "",
                source = name,
            )
        }
    }
}
