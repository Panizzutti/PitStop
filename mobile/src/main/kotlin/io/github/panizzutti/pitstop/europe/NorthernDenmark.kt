package io.github.panizzutti.pitstop.europe

import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** Denmark publishes retailer feeds. Only fetch networks that list the requested fuel. */
internal object DanishPrices : PumpFeed {
    override val country = "DK"
    override val name = "OK · Shell · OIL!"
    override val website =
        "https://kfst.dk/media/e23na2zv/20251216-vejledning-til-udarbejdelse-af-api-a.pdf"
    override val sharesArea = false
    override val fuels = setOf("Diesel", "Benzina", "HVO")

    private const val OK = "https://mobility-prices.ok.dk/api/v1/fuel-prices"
    private const val SHELL = "https://shellpumpepriser.geoapp.me/v1/prices"
    private const val OIL = "https://apim-fuel-prices-prod.azure-api.net/Oil-FuelPrices/prices"
    private val gps = Regex("""(\d+\.\d+)\s*(?:N,?|,)\s*(\d+\.\d+)\s*E?""")

    override fun lookup(query: PumpQuery, http: PumpHttp): List<PumpQuote> {
        val oilGrade =
            when (query.fuel) {
                "Diesel" -> "DieselB7"
                "Benzina" -> "95E10"
                // OIL! explicitly identifies its BIO100 Diesel as HVO. This applies only to this
                // brand.
                "HVO" -> "BIO100_Diesel"
                else -> return emptyList()
            }
        val today = LocalDate.now(ZoneId.of("Europe/Copenhagen"))
        val days = today.minusDays(30)..today
        val results = mutableListOf<PumpQuote>()
        val urls = buildList {
            if (query.fuel != "HVO") {
                add(OK)
                add(SHELL)
            }
            add("$OIL?fuelType=$oilGrade&limit=1000")
        }
        var failed = false
        for (url in urls) {
            try {
                val json = Json.parseToJsonElement(http.get(url, 768 * 1024).decodeToString())
                val rows =
                    (if (url == OK) json.jsonObject["items"] else json) as? JsonArray
                        ?: throw IOException()
                for (raw in rows) {
                    val row = raw as? JsonObject ?: continue
                    if (url == OK || url == SHELL) {
                        results.addPumpPrices(query, row, url == SHELL, days)
                    } else {
                        oilPrice(query, row, oilGrade, days)?.let(results::add)
                    }
                }
            } catch (_: IOException) {
                failed = true
            } catch (_: IllegalArgumentException) {
                failed = true
            }
        }
        // A healthy network may still supply a useful quote when another network is offline.
        if (failed && results.isEmpty()) throw IOException()
        return results
    }

    // A live feed can still contain individual stations with months-old reports.
    private fun reportDate(value: String, days: ClosedRange<LocalDate>): String? =
        try {
            LocalDate.parse(value.take(10)).takeIf { it in days }?.toString()
        } catch (_: DateTimeParseException) {
            null
        }

    private fun MutableList<PumpQuote>.addPumpPrices(
        query: PumpQuery,
        row: JsonObject,
        shell: Boolean,
        days: ClosedRange<LocalDate>,
    ) {
        val coords = row["coordinates"] as? JsonObject ?: return
        val lat = coords.northernNumber("latitude") ?: return
        val lon = coords.northernNumber("longitude") ?: return
        if (!query.contains(lat, lon)) return
        val key = row.northernText(if (shell) "stationId" else "facility_number")
        if (key.isEmpty()) return
        val source = if (shell) "Shell" else "OK"
        val address =
            listOf(
                    "street",
                    if (shell) "houseNumber" else "house_number",
                    if (shell) "postalCode" else "postal_code",
                    "city",
                )
                .map(row::northernText)
                .filter(String::isNotEmpty)
                .joinToString(" ")
        val products = row["prices"] as? JsonArray ?: return
        for (raw in products) {
            val item = raw as? JsonObject ?: continue
            val product = if (shell) shellGrade(item, query.fuel) else okGrade(item, query.fuel)
            if (product == null) continue
            val updated =
                if (shell) item.northernText("lastUpdated")
                else row.northernText("last_updated_time")
            val date = reportDate(updated, days) ?: continue
            val price = item.northernNumber("price")?.takeIf { it > 0.0 } ?: continue
            add(
                PumpQuote(
                    id = "dk-${source.lowercase()}-$key",
                    name = source,
                    address = address,
                    lat = lat,
                    lon = lon,
                    fuel = query.fuel,
                    product = product,
                    price = price,
                    currency = "DKK",
                    date = date,
                    source = source,
                )
            )
        }
    }

    private fun okGrade(item: JsonObject, fuel: String): String? =
        item.northernText("product_name").takeIf {
            when (fuel) {
                "Diesel" -> it == "Svovlfri Diesel"
                "Benzina" -> it == "Blyfri 95" || it == "Oktan 100"
                else -> false
            }
        }

    private fun shellGrade(item: JsonObject, fuel: String): String? {
        if (item.northernText("currency") != "DKK") return null
        val product = item.northernText("productName")
        return when (item.northernText("fuelType")) {
            "Autodiesel" ->
                product.takeIf {
                    fuel == "Diesel" && (it == "FuelSave Diesel" || it == "V-Power Diesel")
                }
            "Autobenzin" -> {
                val octane = item.northernText("octane")
                if (fuel != "Benzina" || product.isEmpty() || octane !in setOf("95", "98", "100"))
                    null
                else if (octane in product) product else "$product $octane"
            }
            else -> null
        }
    }

    private fun oilPrice(
        query: PumpQuery,
        row: JsonObject,
        grade: String,
        days: ClosedRange<LocalDate>,
    ): PumpQuote? {
        val (latitude, longitude) =
            gps.matchEntire(row.northernText("gps"))?.destructured ?: return null
        val lat = latitude.toDoubleOrNull() ?: return null
        val lon = longitude.toDoubleOrNull() ?: return null
        if (!query.contains(lat, lon)) return null
        val key =
            row.northernText("station_id").ifEmpty {
                return null
            }
        val price = row.northernNumber(grade)?.takeIf { it > 0.0 } ?: return null
        return PumpQuote(
            id = "dk-oil-$key",
            name = row.northernText("station_name").ifBlank { "OIL!" },
            address = row.northernText("address"),
            lat = lat,
            lon = lon,
            fuel = query.fuel,
            product =
                when (grade) {
                    "BIO100_Diesel" -> "BIO100 Diesel (HVO)"
                    "DieselB7" -> "Diesel B7"
                    else -> "95 E10"
                },
            price = price,
            currency = "DKK",
            date = reportDate(row.northernText("updated"), days) ?: return null,
            source = "OIL!",
        )
    }
}
