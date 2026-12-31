package io.github.panizzutti.pitstop.europe

import java.io.IOException
import java.util.zip.GZIPInputStream
import kotlin.math.atan
import kotlin.math.roundToLong
import kotlin.math.sinh
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

internal val centralFeeds: List<PumpFeed> = listOf(Min2Go, Anre)

private const val CREDITS = "https://github.com/Panizzutti/PitStop/blob/main/docs/PricesCentral.md"
private val json = Json { ignoreUnknownKeys = true }

private fun JsonPrimitive?.number() =
    this?.contentOrNull?.trim()?.replace(',', '.')?.toDoubleOrNull()?.takeIf(Double::isFinite)

/** Ministry of Economy, Croatia. The public file is a gzip archive, not HTTP gzip encoding. */
private object Min2Go : PumpFeed {
    override val country = "HR"
    override val name = "Min2Go · MINGO HR"
    override val website = "$CREDITS#croatia"
    override val sharesArea = false

    // Only the road fuels in vrsta_gorivas. Dyed diesel and bottled LPG have separate codes.
    private val categories =
        mapOf("Benzina" to setOf(1, 2, 5, 6), "Diesel" to setOf(7, 8), "GPL" to setOf(9))
    override val fuels = categories.keys

    private const val URL = "https://webservis.mzoe-gor.hr/data.gz"
    private const val MAX_INFLATED = 6 * 1024 * 1024

    // Decode the two relevant tables only. The archive also contains thousands of unrelated
    // settlements, opening hours, company details and services.
    @Serializable private class Snapshot(val postajas: List<Station>, val gorivos: List<Product>)

    @Serializable
    private class Station(
        val id: Int? = null,
        val naziv: String? = null,
        val adresa: String? = null,
        val mjesto: String? = null,
        val lat: JsonPrimitive? = null,
        val long: JsonPrimitive? = null,
        val cjenici: List<Tariff>? = null,
    )

    @Serializable
    private class Product(
        val id: Int? = null,
        val naziv: String? = null,
        val vrsta_goriva_id: Int? = null,
    )

    @Serializable
    private class Tariff(
        val id: Long? = null,
        val gorivo_id: Int? = null,
        val cijena: JsonPrimitive? = null,
    )

    // Even euro-denominated rows can be years old. The public file contains sequential
    // tariff IDs but no dates. Drop extreme low outliers (Tukey outer fence) without
    // sending the user's shortlist of stations to the per-station history endpoint.
    private fun Snapshot.tariffFloor(): Long? {
        val ids = postajas.flatMap { it.cjenici.orEmpty() }.mapNotNull { it.id }.sorted()
        if (ids.size < 8) return null
        val q1 = ids[ids.size / 4]
        val q3 = ids[3 * ids.size / 4]
        return if (q3 > q1) q1 - 3 * (q3 - q1) else null
    }

    private fun snapshot(bytes: ByteArray): Snapshot {
        val text =
            GZIPInputStream(bytes.inputStream()).bufferedReader(Charsets.UTF_8).use { reader ->
                buildString {
                    val buffer = CharArray(8192)
                    while (true) {
                        val count = reader.read(buffer)
                        if (count < 0) break
                        if (length + count > MAX_INFLATED)
                            throw IOException("Min2Go archive too large")
                        append(buffer, 0, count)
                    }
                }
            }
        return json.decodeFromString<Snapshot>(text)
    }

    override fun lookup(query: PumpQuery, http: PumpHttp): List<PumpQuote> {
        val types = categories[query.fuel] ?: return emptyList()
        val data = snapshot(http.get(URL, 1024 * 1024))
        val minTariffId = data.tariffFloor()
        val products = buildMap {
            for (p in data.gorivos) {
                val id = p.id ?: continue
                val label = p.naziv?.trim().orEmpty()
                if (id > 0 && label.isNotEmpty() && p.vrsta_goriva_id in types) put(id, label)
            }
        }
        // Some historical listings still contain kuna amounts or cents entered as euros.
        val range = if (query.fuel == "GPL") 0.3..2.5 else 0.5..5.0
        return buildList {
            for (station in data.postajas) {
                val id = station.id?.takeIf { it > 0 } ?: continue
                val title = station.naziv?.trim()?.takeIf { it.isNotBlank() } ?: continue
                // Most entries have swapped axis labels, a few use the normal order.
                val a = station.long.number() ?: continue
                val b = station.lat.number() ?: continue
                val lat = maxOf(a, b)
                val lon = minOf(a, b)
                if (lat !in 42.0..47.0 || lon !in 13.0..20.0 || !query.contains(lat, lon)) continue
                val address =
                    listOf(station.adresa, station.mjesto)
                        .mapNotNull { it?.trim()?.takeIf(String::isNotBlank) }
                        .joinToString(", ")
                for (tariff in station.cjenici.orEmpty()) {
                    if (minTariffId != null && (tariff.id ?: continue) < minTariffId) continue
                    val label = products[tariff.gorivo_id] ?: continue
                    val price = tariff.cijena.number()?.takeIf { it in range } ?: continue
                    add(
                        PumpQuote(
                            id = "hr-$id",
                            name = title,
                            address = address,
                            lat = lat,
                            lon = lon,
                            fuel = query.fuel,
                            product = label,
                            price = price,
                            currency = "EUR",
                            date = "", // No per-price timestamp in this snapshot.
                            source = name,
                        )
                    )
                }
            }
        }
    }
}

/** ANRE, Moldova. Read public pump prices only, never the reference caps or licence records. */
private object Anre : PumpFeed {
    override val country = "MD"
    override val name = "ANRE · e-Carburanți"
    override val website = "$CREDITS#moldova"
    override val sharesArea = false
    override val fuels = setOf("Diesel", "Benzina", "GPL")
    private const val URL = "https://api.ecarburanti.anre.md/public/"
    private const val EARTH_RADIUS = 6378137.0

    @Serializable
    private class Station(
        val station_status: Int? = null,
        val x: JsonPrimitive? = null,
        val y: JsonPrimitive? = null,
        val station_name: String? = null,
        val fullstreet: String? = null,
        val addrnum: String? = null,
        val bua: String? = null,
        val lev1: String? = null,
        val lev2: String? = null,
        val roadkm: Int? = null,
        val gasoline: JsonPrimitive? = null,
        val diesel: JsonPrimitive? = null,
        val gpl: JsonPrimitive? = null,
    ) {
        fun address(): String {
            val street =
                listOfNotNull(fullstreet, addrnum).joinToString(" ").trim().ifEmpty {
                    roadkm?.let { "km $it" }.orEmpty()
                }
            val locality = bua?.takeUnless { it.isBlank() || it.equals("extravilan", true) } ?: lev1
            return listOfNotNull(street, locality, lev2)
                .filter(String::isNotBlank)
                .distinct()
                .joinToString(", ")
        }
    }

    override fun lookup(query: PumpQuery, http: PumpHttp): List<PumpQuote> {
        val label =
            when (query.fuel) {
                "Diesel" -> "Motorină"
                "Benzina" -> "Benzină A95"
                "GPL" -> "GPL"
                else -> return emptyList()
            }
        val bytes = http.get(URL, 2 * 1024 * 1024)
        return json.decodeFromString<List<Station>>(bytes.decodeToString()).mapNotNull { station ->
            if (station.station_status != 1) return@mapNotNull null
            val price =
                when (query.fuel) {
                        "Diesel" -> station.diesel
                        "Benzina" -> station.gasoline
                        else -> station.gpl
                    }
                    .number()
                    ?.takeIf { it > 0.0 } ?: return@mapNotNull null
            val title =
                station.station_name?.trim()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val x = station.x.number() ?: return@mapNotNull null
            val y = station.y.number() ?: return@mapNotNull null
            // ANRE publishes EPSG:3857 metres. Invert Web Mercator before filtering by distance.
            val lat = Math.toDegrees(atan(sinh(y / EARTH_RADIUS)))
            val lon = Math.toDegrees(x / EARTH_RADIUS)
            if (lat !in 45.0..49.0 || lon !in 26.0..31.0 || !query.contains(lat, lon))
                return@mapNotNull null
            PumpQuote(
                // No public station ID. Use the pump location, never the operator's tax ID.
                id = "md-${x.roundToLong()}-${y.roundToLong()}",
                name = title,
                address = station.address(),
                lat = lat,
                lon = lon,
                fuel = query.fuel,
                product = label,
                price = price,
                currency = "MDL",
                date = "",
                source = name,
            )
        }
    }
}
