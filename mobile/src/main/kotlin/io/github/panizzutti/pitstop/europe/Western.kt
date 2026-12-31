package io.github.panizzutti.pitstop.europe

import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream

internal val westernFeeds: List<PumpFeed> = listOf(FrenchPrices, SpanishPrices, PortuguesePrices)

private val pricePattern = Regex("""[0-9]+(?:[.,][0-9]+)?""")

internal fun westernPrice(raw: String?): Double? =
    raw?.trim()?.takeIf(pricePattern::matches)?.replace(',', '.')?.toDoubleOrNull()?.takeIf {
        it.isFinite() && it > 0.0
    }

internal fun westernAddress(street: String?, post: String?, city: String?): String =
    listOfNotNull(street, post, city).map(String::trim).filter(String::isNotEmpty).joinToString(" ")

// National snapshots can be large. Read only the fields we use, without a UTF-16 copy or a JSON
// tree.
private val feedJson = Json { ignoreUnknownKeys = true }

@OptIn(ExperimentalSerializationApi::class)
private inline fun <reified T> ByteArray.snapshot(): T = feedJson.decodeFromStream(inputStream())

@Serializable
private class SpanishList(
    @SerialName("ResultadoConsulta") val result: String,
    @SerialName("Fecha") val date: String,
    @SerialName("ListaEESSPrecio") val stations: List<SpanishStation>,
)

@Serializable
private class SpanishStation(
    @SerialName("IDEESS") val id: String? = null,
    @SerialName("Tipo Venta") val sale: String? = null,
    @SerialName("Rótulo") val label: String? = null,
    @SerialName("Dirección") val street: String? = null,
    @SerialName("C.P.") val post: String? = null,
    @SerialName("Localidad") val town: String? = null,
    @SerialName("Latitud") val latitude: String? = null,
    @SerialName("Longitud (WGS84)") val longitude: String? = null,
    @SerialName("Precio Gasoleo A") val diesel: String? = null,
    @SerialName("Precio Gasoleo Premium") val premium: String? = null,
    @SerialName("Precio Gasolina 95 E5") val e5: String? = null,
    @SerialName("Precio Gasolina 95 E5 Premium") val e5Premium: String? = null,
    @SerialName("Precio Gasolina 95 E10") val e10: String? = null,
    @SerialName("Precio Gasolina 98 E5") val e5High: String? = null,
    @SerialName("Precio Gasolina 98 E10") val e10High: String? = null,
    @SerialName("Precio Gasolina 95 E85") val e85: String? = null,
    @SerialName("Precio Gases licuados del petróleo") val lpg: String? = null,
)

private object SpanishPrices : PumpFeed {
    override val country = "ES"
    override val name = "MITECO"
    override val website = "https://geoportalgasolineras.es/geoportal-instalaciones/Inicio"
    override val sharesArea = false
    // "Diésel renovable" includes fuels other than HVO. See docs/PricesWest.md.
    override val fuels = setOf("Diesel", "Benzina", "GPL", "E85")
    private const val URL =
        "https://energia.serviciosmin.gob.es/ServiciosRESTCarburantes/PreciosCarburantes/EstacionesTerrestres/"
    private val dateFormat =
        DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT)

    override fun lookup(query: PumpQuery, http: PumpHttp): List<PumpQuote> {
        if (query.fuel !in fuels) return emptyList()
        val list = http.get(URL, 18 * 1024 * 1024).snapshot<SpanishList>()
        if (list.result != "OK") throw IOException()
        // The ministry supplies a single report date shared by all stations in this file.
        val day = LocalDate.parse(list.date.substringBefore(' '), dateFormat).toString()
        return buildList {
            for (s in list.stations) {
                if (s.sale != "P" || s.id.isNullOrBlank() || s.label.isNullOrBlank()) continue
                val lat = s.latitude?.replace(',', '.')?.toDoubleOrNull() ?: continue
                val lon = s.longitude?.replace(',', '.')?.toDoubleOrNull() ?: continue
                if (!query.contains(lat, lon)) continue
                val address = westernAddress(s.street, s.post, s.town)
                fun offer(product: String, raw: String?) {
                    val price = westernPrice(raw) ?: return
                    add(
                        PumpQuote(
                            "es-${s.id}",
                            s.label.trim(),
                            address,
                            lat,
                            lon,
                            query.fuel,
                            product,
                            price,
                            "EUR",
                            day,
                            name,
                        )
                    )
                }
                when (query.fuel) {
                    "Diesel" -> {
                        offer("Gasóleo A", s.diesel)
                        offer("Gasóleo Premium", s.premium)
                    }
                    "Benzina" -> {
                        offer("Gasolina 95 E5", s.e5)
                        offer("Gasolina 95 E5 Premium", s.e5Premium)
                        offer("Gasolina 95 E10", s.e10)
                        offer("Gasolina 98 E5", s.e5High)
                        offer("Gasolina 98 E10", s.e10High)
                    }
                    "E85" -> offer("Gasolina 95 E85", s.e85)
                    "GPL" -> offer("GLP", s.lpg)
                }
            }
        }
    }
}

@Serializable
private class PortugueseList(
    val status: Boolean,
    val resultado: List<PortuguesePrice>,
)

@Serializable
private class PortuguesePrice(
    @SerialName("Id") val id: Long? = null,
    @SerialName("Nome") val name: String? = null,
    @SerialName("Combustivel") val product: String? = null,
    @SerialName("DataAtualizacao") val updated: String? = null,
    @SerialName("Preco") val price: String? = null,
    @SerialName("Morada") val street: String? = null,
    @SerialName("CodPostal") val post: String? = null,
    @SerialName("Localidade") val town: String? = null,
    @SerialName("Municipio") val municipality: String? = null,
    @SerialName("Latitude") val lat: Double? = null,
    @SerialName("Longitude") val lon: Double? = null,
    @SerialName("Quantidade") val total: Int,
)

private object PortuguesePrices : PumpFeed {
    override val country = "PT"
    override val name = "DGEG"
    override val website = "https://precoscombustiveis.dgeg.gov.pt/"
    override val sharesArea = false
    private val groups =
        mapOf(
            "Diesel" to mapOf(2101 to "Gasóleo simples", 2105 to "Gasóleo especial"),
            "Benzina" to
                mapOf(
                    3201 to "Gasolina simples 95",
                    3205 to "Gasolina especial 95",
                    3400 to "Gasolina 98",
                    3405 to "Gasolina especial 98",
                ),
            "GPL" to mapOf(1120 to "GPL Auto"),
        )
    override val fuels = groups.keys
    private const val URL = "https://precoscombustiveis.dgeg.gov.pt/api/PrecoComb/PesquisarPostos"
    private val time =
        DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT)

    override fun lookup(query: PumpQuery, http: PumpHttp): List<PumpQuote> {
        val group = groups[query.fuel] ?: return emptyList()
        val ids = group.keys.joinToString(",")
        val url = "$URL?idsTiposComb=$ids&qtdPorPagina=25000&pagina=1"
        val list = http.get(url, 6 * 1024 * 1024).snapshot<PortugueseList>()
        // Do not rank an incomplete or unexpectedly paginated national snapshot.
        if (!list.status || list.resultado.any { it.total != list.resultado.size })
            throw IOException()
        return list.resultado.mapNotNull { row ->
            val lat = row.lat ?: return@mapNotNull null
            val lon = row.lon ?: return@mapNotNull null
            if (
                !query.contains(lat, lon) ||
                    row.id == null ||
                    row.id <= 0L ||
                    row.name.isNullOrBlank()
            )
                return@mapNotNull null
            val product = row.product?.takeIf { it in group.values } ?: return@mapNotNull null
            val raw = row.price?.trim()?.takeIf { it.endsWith('€') } ?: return@mapNotNull null
            val price = westernPrice(raw.dropLast(1)) ?: return@mapNotNull null
            val stamp = row.updated ?: return@mapNotNull null
            val updated =
                runCatching { LocalDateTime.parse(stamp, time) }.getOrNull()
                    ?: return@mapNotNull null
            // Retain the hour shown by DGEG (Portugal local time), independent of the device zone.
            PumpQuote(
                "pt-${row.id}",
                row.name.trim(),
                westernAddress(
                    row.street,
                    row.post,
                    row.town?.takeIf(String::isNotBlank) ?: row.municipality,
                ),
                lat,
                lon,
                query.fuel,
                product,
                price,
                "EUR",
                updated.toLocalDate().toString(),
                "$name · ${stamp.takeLast(5)} PT",
            )
        }
    }
}
