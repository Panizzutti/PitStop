package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.europe.*
import io.github.panizzutti.pitstop.stops.*
import io.github.panizzutti.pitstop.ui.fillPreset
import java.io.File
import java.time.LocalDate
import java.util.zip.GZIPInputStream
import org.junit.Assert.*
import org.junit.Test

class EuropeTest {
    @Test
    fun netIncludesRoundTripFuelAndHandlesCurrencies() {
        val s = comparePumps(1.90, 1.77, 50.0, 6.0, 20.0)!!
        assertEquals(6.50, s.gross, .00001)
        val demo = comparePumps(1.829, 1.702, 45.0, 6.1, 8.4)!!
        assertEquals(5.72, demo.gross.toDisplayAmount(), 0.0)
        assertEquals(4.78, demo.net.toDisplayAmount(), 0.0)
        assertEquals(-0.01, comparePumps(1.5, 1.501, 5.0, 6.1, 0.0)!!.net.toDisplayAmount(), 0.0)
        assertEquals(1.2, s.extraLiters, .00001)
        assertEquals(2.28, s.roadCost, .00001)
        assertEquals(4.22, s.net, .00001)
        assertEquals(57.0175, s.breakEvenKm!!, .0001)
        assertEquals(s.net, comparePumps(1.90, 1.77 * 7.45, 50.0, 6.0, 20.0, 7.45)!!.net, .0001)
        assertEquals(0.0, comparePumps(2.0, 1.90, 10.0, 5.0, 10.0)!!.net, .0001)
        assertNull(comparePumps(1.80, 1.95, 30.0, 6.0, 1.0)!!.breakEvenKm)
        assertNull(comparePumps(1.80, 1.95, 30.0, 6.0, -1.0))
        assertNull(comparePumps(1.80, 1.95, 30.0, 6.0, 0.0, 0.0))
        assertNull(comparePumps(1.80, 1.95, 30.0, Double.NaN, 0.0))
    }

    @Test
    fun exchangeIndependentOfBaseAndMissingCurrencyStaysUnknown() {
        val xml =
            """<Cube time='2026-12-30'><Cube currency="CHF" rate="0.92"/><Cube currency='DKK' rate='7.46'/></Cube>"""
        val result = exchange(xml.toByteArray())
        assertEquals("2026-12-30", result.date.toString())
        assertEquals(7.46 / .92, result.cross("CHF", "DKK")!!, 1e-8)
        assertEquals(1.0 / 7.46, result.cross("DKK", "EUR")!!, 1e-8)
        assertNull(result.cross("CHF", "ABC"))
        assertTrue(runCatching { exchange("not data".toByteArray()) }.isFailure)
    }

    private fun matrix(data: String, radius: Double = 1.0): ByteArray {
        val n = if (data.contains("[0,2500,")) 3 else 2
        val snap = List(n) { """{"distance":$radius}""" }.joinToString(",", "[", "]")
        return """{"code":"Ok","distances":$data,"durations":$data,"sources":$snap,"destinations":$snap}"""
            .toByteArray()
    }

    @Test
    fun roadUsesDirectedDistancesAndSubtractsDirectRoute() {
        val linear = matrix("[[0,2500,6000],[2500,0,5000],[7500,5000,0]]")
        val n = Routing.parse(linear, true)
        assertEquals(1.5, n.extraKm, 0.0)
        assertEquals(7.5, n.km, 0.0)
        assertEquals(6.0, n.directKm, 0.0)
        val r =
            Routing.lookup(Pin(45.0, 7.0), Pin(44.0, 8.0), null) { url, _ ->
                assertTrue(
                    url.endsWith("7.00000,45.00000;8.00000,44.00000?annotations=distance,duration")
                )
                matrix("[[0,2000],[3000,0]]")
            }
        assertEquals(5.0, r.extraKm, 0.0)
        assertTrue(runCatching { Routing.parse(matrix("[[0,2000],[null,0]]"), false) }.isFailure)
        assertTrue(
            runCatching { Routing.parse(matrix("[[0,2000],[3000,0]]", 1200.0), false) }.isFailure
        )
        assertTrue(Routing.accept(5000))
        assertFalse(Routing.accept(6000))
        assertTrue(Routing.accept(6200))
    }

    @Test
    fun europeanDatabaseIsAuthenticatedAndOffline() {
        val file =
            listOf(File("../downloads", ATLAS_FILE), File("downloads", ATLAS_FILE)).first {
                it.exists()
            }
        val bytes = file.readBytes()
        assertTrue(Atlas.valid(bytes))
        val tally = mutableMapOf<String, Int>()
        val count =
            GZIPInputStream(bytes.inputStream()).bufferedReader().useLines { lines ->
                lines
                    .onEach {
                        val cells = it.split('\t')
                        assertEquals(7, cells.size)
                        tally[cells[2]] = (tally[cells[2]] ?: 0) + 1
                    }
                    .count()
            }
        assertEquals(173615, count)
        assertEquals(regions.keys, tally.keys)
        assertFalse(tally.containsKey("GB"))
        val q = PumpQuery(45.073, 7.684, "Diesel", 3.0)
        val pois = Atlas.scan(bytes.inputStream(), q)
        assertTrue(
            pois.size > 15 && pois.none { it.country != "IT" || !it.osm || it.quotes.isNotEmpty() }
        )
        assertTrue(pois.all { it.distance(Pin(q.lat, q.lon)) <= 3 })
        val swiss = Atlas.scan(bytes.inputStream(), q, "CH", "Zurich")
        assertTrue(swiss.isNotEmpty() && swiss.all { it.country == "CH" })
        bytes[30] = 42
        assertFalse(Atlas.valid(bytes))
    }

    @Test
    fun noCapOnProviderResultsAndHvoRequiresAnExactProduct() {
        val stations =
            (0..35).map {
                Station(
                    "id$it",
                    "Station $it",
                    "",
                    45.0 + it * .0001,
                    7.0,
                    listOf(
                        Price("Gasolio", 1800, true),
                        Price("Gasolio", 1900, false),
                        Price("HVO", 1600, true),
                    ),
                    "2026-12-01",
                )
            }
        val pump = Stations("2026-12-01", stations)
        val q = PumpQuery(45.0, 7.0, "Diesel", 10.0)
        val match = matchingSites("IT", italianQuotes(pump, q, 30), q)
        assertEquals(36, match.size)
        assertEquals(2, match.first().quotes.size)
        assertEquals(1.80, match.first().cheapest!!.price, .0001)
        assertEquals(30L, match.first().cheapest!!.age(LocalDate.parse("2026-12-31"))!!)
        val combo = italianQuotes(pump, q.copy(fuel = BOTH), 30)
        assertEquals(1.74, combo.first().price, .0001)
        assertTrue(combo.all { it.fuel == BOTH })
        assertEquals(1.60, italianQuotes(pump, q.copy(fuel = "HVO"), 30).first().price, .0001)
        assertTrue(italianQuotes(pump, q.copy(fuel = "Benzina"), 30).isEmpty())
    }

    @Test
    fun foreignFillCarriesStationAndOnlyCompatiblePrices() {
        val st = Station("fr-33", "Alpha", "Address", 44.0, 1.0)
        val q =
            PumpQuote(
                st.id,
                st.name,
                st.address,
                st.lat,
                st.lon,
                "Diesel",
                "Gazole",
                1.723,
                "EUR",
                LocalDate.now().toString(),
                "feed",
            )
        fun fill(quote: PumpQuote?, currency: String = "EUR") =
            PumpSite("FR", st, quotes = listOfNotNull(quote)).fillPreset(quote, currency, "Station")
        assertEquals(st, fill(q).station)
        assertEquals("Diesel", fill(q).label)
        assertEquals(q.price, fill(q).amount)
        assertNull(fill(q, "CHF").amount)
        assertNull(fill(q.copy(date = "")).amount)
        assertNull(fill(q.copy(date = LocalDate.now().minusDays(8).toString())).amount)
        assertNull(fill(q.copy(fuel = BOTH)).amount)
        assertNull(fill(q.copy(fuel = BOTH)).label)
        assertNull(fill(null).amount)
        assertNull(fill(null).label)
    }

    @Test
    fun smallCacheDoesNotRedownloadNationalFile() {
        var hits = 0
        val files = NationalFiles { _, _ ->
            hits++
            byteArrayOf(1, 2)
        }
        repeat(3) { assertEquals(2, files.get("example", 1024).size) }
        assertEquals(1, hits)
    }
}
