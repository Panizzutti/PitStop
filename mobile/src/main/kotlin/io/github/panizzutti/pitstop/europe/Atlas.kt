package io.github.panizzutti.pitstop.europe

import android.content.Context
import android.util.AtomicFile
import io.github.panizzutti.pitstop.stops.Pin
import io.github.panizzutti.pitstop.stops.Station
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.math.*

internal const val ATLAS_FILE = "Europe-20261231.tsv.gz"
internal const val ATLAS_SIZE = 3556372
internal const val ATLAS_HASH = "92b2202eb0ba76983d4cf4e18b0f2efb0e9733abacf6011b229668ce61fdd140"
internal const val ATLAS_SITE =
    "https://github.com/Panizzutti/PitStop/blob/main/docs/StationAtlas.md"
internal const val ATLAS_URL =
    "https://raw.githubusercontent.com/Panizzutti/PitStop/main/downloads/$ATLAS_FILE"

internal data class PumpSite(
    val country: String,
    val station: Station,
    val fuels: Set<String> = emptySet(),
    val quotes: List<PumpQuote> = emptyList(),
) {
    val pin
        get() = Pin(station.lat, station.lon)

    val osm
        get() = station.id.startsWith("osm-")

    val cheapest
        get() = quotes.minByOrNull { it.price }

    val currency
        get() = quotes.firstOrNull()?.currency ?: regions[country]?.currency ?: "EUR"

    fun distance(from: Pin) = station.distance(from.lat, from.lon) / 1000.0
}

internal class Atlas(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, ATLAS_FILE))

    fun available() = file.baseFile.length() == ATLAS_SIZE.toLong()

    fun erase() = file.delete()

    fun download(http: PumpHttp) {
        val data = http.get(ATLAS_URL, ATLAS_SIZE)
        require(valid(data))
        val out = file.startWrite()
        try {
            out.write(data)
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    /**
     * Sorted by latitude. Scan only to the northern bound, retaining no travel or search history.
     */
    fun search(query: PumpQuery, country: String = "", text: String = "") =
        file.openRead().use { scan(it, query, country, text) }

    companion object {
        internal fun valid(bytes: ByteArray): Boolean =
            bytes.size == ATLAS_SIZE &&
                MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
                    "%02x".format(Locale.ROOT, it)
                } == ATLAS_HASH

        private val accents = Regex("\\p{M}+")

        private fun String.folded() =
            Normalizer.normalize(lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(accents, "")

        internal fun scan(
            input: InputStream,
            q: PumpQuery,
            country: String = "",
            text: String = "",
        ): List<PumpSite> {
            val term = text.trim().folded()
            val nearby = term.isEmpty()
            val dy = q.radiusKm / 111
            val dx = dy / cos(Math.toRadians(q.lat)).coerceAtLeast(.001)
            val lo = floor((q.lat - dy) * 1e5).toInt()
            val hi = ceil((q.lat + dy) * 1e5).toInt()
            val flags = "DHPLE"
            val rows = mutableListOf<PumpSite>()
            GZIPInputStream(input, 65536).reader(Charsets.UTF_8).buffered(65536).use { r ->
                while (true) {
                    val line = r.readLine() ?: break
                    val y = line.substringBefore('\t').toInt()
                    if (nearby) {
                        if (y < lo) continue
                        if (y > hi) break
                    }
                    val cells = line.split('\t', limit = 7)
                    if (cells.size != 7 || (country.isNotBlank() && cells[2] != country)) continue
                    val x = cells[1].toInt() / 1e5
                    val lat = y / 1e5
                    if (nearby && (abs(x - q.lon) > dx || !q.contains(lat, x))) continue
                    if (!nearby && term !in (cells[5] + " " + cells[6]).folded()) continue
                    val fuels =
                        cells[4].mapNotNull { pumpFuels.getOrNull(flags.indexOf(it)) }.toSet()
                    val st = Station("osm-" + cells[3], cells[5], cells[6], lat, x)
                    rows.add(PumpSite(cells[2], st, fuels))
                }
            }
            return rows.sortedBy { it.station.distance(q.lat, q.lon) }
        }
    }
}

internal fun matchingSites(country: String, quotes: List<PumpQuote>, q: PumpQuery): List<PumpSite> =
    quotes
        .asSequence()
        .filter {
            it.fuel == q.fuel && it.price.isFinite() && it.price > 0 && q.contains(it.lat, it.lon)
        }
        .groupBy { Triple(it.id, it.lat, it.lon) }
        .values
        .map { items ->
            val row = items.first()
            val station = Station(row.id, row.name, row.address, row.lat, row.lon)
            PumpSite(country, station, setOf(q.fuel), items.sortedBy { it.price })
        }
        .sortedBy { it.station.distance(q.lat, q.lon) }
