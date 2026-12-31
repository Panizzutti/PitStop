package io.github.panizzutti.pitstop.europe

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

internal object FrenchPrices : PumpFeed {
    override val country = "FR"
    override val name = "Prix-carburants.gouv.fr"
    override val website = "https://www.prix-carburants.gouv.fr/rubrique/opendata/"
    override val sharesArea = false
    override val fuels = setOf("Diesel", "Benzina", "GPL", "E85")
    private const val URL = "https://donnees.roulez-eco.fr/opendata/instantane_ruptures"
    private const val FILE = "PrixCarburants_instantane_ruptures.xml"
    private val preamble = Regex("""^\s*(?:<\?xml\s+[^<>]*\?>\s*)?<pdv_liste>""")

    override fun lookup(query: PumpQuery, http: PumpHttp): List<PumpQuote> {
        if (query.fuel !in fuels) return emptyList()
        val data = http.get(URL, 4 * 1024 * 1024)
        val stations = FrenchStations(query)
        ZipInputStream(data.inputStream()).use { archive ->
            if (archive.nextEntry?.name != FILE) throw IOException()
            val xml = LimitedXml(archive).bufferedReader(Charsets.ISO_8859_1)
            // Block DTDs independently of SAX implementation by checking the actual prologue.
            xml.mark(512)
            val prefix = CharArray(512)
            val size = xml.read(prefix)
            if (size <= 0 || !preamble.containsMatchIn(String(prefix, 0, size))) throw IOException()
            xml.reset()
            SAXParserFactory.newInstance().newSAXParser().parse(InputSource(xml), stations)
        }
        return stations.quotes
    }
}

// Bound the expanded stream as well as the ZIP. A ZIP entry can omit its size in the header.
private class LimitedXml(input: InputStream) : FilterInputStream(input) {
    private var remaining = 24 * 1024 * 1024

    private fun account(count: Int) {
        remaining -= count
        if (remaining < 0) throw IOException()
    }

    override fun read(): Int = super.read().also { if (it >= 0) account(1) }

    override fun read(b: ByteArray, off: Int, len: Int): Int =
        super.read(b, off, len).also { if (it > 0) account(it) }
}

private class FrenchStations(private val query: PumpQuery) : DefaultHandler() {
    val quotes = mutableListOf<PumpQuote>()
    private val now = LocalDateTime.now(ZoneId.of("Europe/Paris"))
    private val text = StringBuilder()
    private var recording = false
    private var station: Station? = null

    private class Station(val id: String, val post: String?, val lat: Double, val lon: Double) {
        var street = ""
        var city = ""
        val offers = mutableMapOf<String, Pair<Double, String>>()
        val outages = mutableSetOf<String>()
    }

    private fun nearby(attrs: Attributes): Station? {
        val id = attrs.getValue("id")?.takeIf(String::isNotBlank) ?: return null
        // The source uses hundred-thousandths of a degree, including fractional units.
        val lat = (attrs.getValue("latitude")?.toDoubleOrNull() ?: return null) / 100_000.0
        val lon = (attrs.getValue("longitude")?.toDoubleOrNull() ?: return null) / 100_000.0
        if (!query.contains(lat, lon)) return null
        return Station(id, attrs.getValue("cp"), lat, lon)
    }

    override fun resolveEntity(publicId: String?, systemId: String?): InputSource =
        throw IOException()

    private fun active(attrs: Attributes): Boolean {
        fun timestamp(field: String): LocalDateTime? {
            val value = attrs.getValue(field)?.takeIf(String::isNotBlank) ?: return null
            return runCatching { LocalDateTime.parse(value.replace(' ', 'T')) }.getOrNull()
        }
        val start = timestamp("debut") ?: LocalDateTime.MIN
        val end = timestamp("fin") ?: LocalDateTime.MAX
        return start <= now && now < end
    }

    override fun startElement(uri: String?, local: String?, tag: String, attrs: Attributes) {
        if (tag == "pdv") station = nearby(attrs)
        val s = station ?: return
        when (tag) {
            "adresse",
            "ville" -> {
                text.clear()
                recording = true
            }
            "fermeture" -> if (active(attrs)) station = null
            "rupture",
            "prix" -> {
                // Disruptions use "nom" in the ZIP and "fuel" in the published schema.
                val product = attrs.getValue("nom") ?: attrs.getValue("fuel") ?: return
                val fuel =
                    when (product) {
                        "Gazole" -> "Diesel"
                        "SP95",
                        "SP98",
                        "E10" -> "Benzina"
                        "GPLc" -> "GPL"
                        "E85" -> "E85"
                        else -> return
                    }
                if (fuel != query.fuel) return
                if (tag == "rupture") {
                    if (active(attrs)) s.outages.add(product)
                    return
                }
                val price = westernPrice(attrs.getValue("valeur")) ?: return
                val stamp = attrs.getValue("maj")?.take(10) ?: return
                val date = runCatching { LocalDate.parse(stamp).toString() }.getOrNull() ?: return
                s.offers[product] = price to date
            }
        }
    }

    override fun characters(chars: CharArray, start: Int, count: Int) {
        if (recording) text.append(chars, start, count)
    }

    override fun endElement(uri: String?, local: String?, tag: String) {
        val s = station ?: return
        when (tag) {
            "adresse" -> s.street = text.toString().trim()
            "ville" -> s.city = text.toString().trim()
            "pdv" -> {
                station = null
                // The national feed omits brands. Use the actual street as the station label.
                val label = s.street.ifEmpty { s.city }
                if (label.isBlank()) return
                val address = westernAddress(null, s.post, s.city)
                for ((product, offer) in s.offers) {
                    if (product in s.outages) continue
                    quotes +=
                        PumpQuote(
                            "fr-${s.id}",
                            label,
                            address,
                            s.lat,
                            s.lon,
                            query.fuel,
                            product,
                            offer.first,
                            "EUR",
                            offer.second,
                            FrenchPrices.name,
                        )
                }
            }
        }
        recording = false
    }
}
