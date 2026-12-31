package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.europe.PumpHttp
import io.github.panizzutti.pitstop.europe.PumpQuery
import io.github.panizzutti.pitstop.europe.centralFeeds
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPOutputStream
import org.junit.Assert.*
import org.junit.Test

class CentralTest {
    private val hr = centralFeeds.single { it.country == "HR" }

    private fun gzip(text: String): ByteArray =
        ByteArrayOutputStream()
            .apply {
                GZIPOutputStream(this).use { it.write(text.toByteArray()) }
            }
            .toByteArray()

    private val prices =
        gzip(
            """
            {
              "postajas":[
                {"id":5,"naziv":"BP Luka","adresa":" Cesta 7 ","mjesto":"Zagreb",
                 "long":"45,812","lat":"15.98","cjenici":[
                   {"gorivo_id":100,"cijena":1.52}, {"gorivo_id":101,"cijena":0.83},
                   {"gorivo_id":102,"cijena":"1,72"}, {"gorivo_id":103,"cijena":1.92},
                   {"gorivo_id":104,"cijena":0.78}, {"gorivo_id":105,"cijena":22},
                   {"gorivo_id":106,"cijena":1.42}, {"gorivo_id":999,"cijena":1.03}]},
                {"id":7,"naziv":"BP Jug","lat":45.811,"long":15.99,
                 "cjenici":[{"gorivo_id":100,"cijena":1.44}]},
                {"id":8,"naziv":"Out of radius","long":"44","lat":"16",
                 "cjenici":[{"gorivo_id":100,"cijena":1.42}]},
                {"id":9,"naziv":"Invalid","long":"45.81","lat":"16",
                 "cjenici":[{"gorivo_id":100,"cijena":null}, {"gorivo_id":100,"cijena":-1},
                            {"gorivo_id":100,"cijena":"NaN"}, {"gorivo_id":100,"cijena":12.3},
                            {"gorivo_id":100,"cijena":0}, {"gorivo_id":104,"cijena":3.55}]},
                {"id":11,"naziv":"No coordinates","lat":null,"long":"N/A",
                 "cjenici":[{"gorivo_id":100,"cijena":1.63}]}
              ],
              "gorivos":[
                {"id":100,"vrsta_goriva_id":8,"naziv":"Eurodizel B7 "},
                {"id":101,"vrsta_goriva_id":11,"naziv":"Plavi dizel"},
                {"id":102,"vrsta_goriva_id":2,"naziv":"Eurosuper 95"},
                {"id":103,"vrsta_goriva_id":5,"naziv":"Eurosuper 100"},
                {"id":104,"vrsta_goriva_id":9,"naziv":"Autoplin"},
                {"id":105,"vrsta_goriva_id":21,"naziv":"UNP 10 kg"},
                {"id":106,"vrsta_goriva_id":13,"naziv":"Biodizel"}
              ],
              "naseljes":[{"unused":"ignored"}]
            }
            """
                .trimIndent()
        )
    private val http = PumpHttp { url, limit ->
        assertEquals("https://webservis.mzoe-gor.hr/data.gz", url)
        assertTrue(limit in prices.size..2_000_000)
        prices
    }

    private fun query(fuel: String) = PumpQuery(45.81, 15.98, fuel, 3.0)

    @Test
    fun croatiaJoinsProductsByIdAndAcceptsBothCoordinateOrders() {
        assertFalse(hr.sharesArea)
        val results = hr.lookup(query("Diesel"), http)
        assertEquals(listOf("hr-5", "hr-7"), results.map { it.id })
        assertEquals(listOf(1.52, 1.44), results.map { it.price })
        assertEquals("Eurodizel B7", results.first().product)
        assertEquals("Cesta 7, Zagreb", results.first().address)
        assertEquals(45.812, results.first().lat, 0.000001)
        assertEquals(15.99, results.last().lon, 0.000001)
        assertTrue(
            results.all { it.currency == "EUR" && it.date.isEmpty() && it.source == hr.name }
        )
    }

    @Test
    fun croatiaKeepsGradesSeparateAndRejectsUnsupportedFuelsWithoutNetwork() {
        val petrol = hr.lookup(query("Benzina"), http)
        assertEquals(listOf("Eurosuper 95", "Eurosuper 100"), petrol.map { it.product })
        assertEquals(listOf(1.72, 1.92), petrol.map { it.price })
        assertEquals(0.78, hr.lookup(query("GPL"), http).single().price, 0.001)
        for (fuel in listOf("HVO", "E85")) {
            assertTrue(hr.lookup(query(fuel)) { _, _ -> error("Unnecessary download") }.isEmpty())
        }
    }

    @Test
    fun croatiaIgnoresIsolatedHistoricalOffersEvenWithBelievableEuroPrices() {
        val current =
            (10000..10015).joinToString(",") { id ->
                """{"id":$id,"gorivo_id":7,"cijena":1.59}"""
            }
        val data =
            gzip(
                """
            {
                "postajas":[
                    {"id":5,"naziv":"Old","long":45.81,"lat":15.98,
                     "cjenici":[{"id":3,"gorivo_id":7,"cijena":1.21}]},
                    {"id":6,"naziv":"Local","long":45.81,"lat":15.98,
                     "cjenici":[{"id":9999,"gorivo_id":7,"cijena":1.63}]},
                    {"id":7,"naziv":"Elsewhere","long":44.2,"lat":16.5,"cjenici":[$current]}
                ],
                "gorivos":[{"id":7,"vrsta_goriva_id":7,"naziv":"Eurodizel"}]
            }
            """
                    .trimIndent()
            )
        val offer = hr.lookup(query("Diesel")) { _, _ -> data }.single()
        assertEquals("hr-6", offer.id)
        assertTrue(offer.date.isEmpty())
    }

    @Test
    fun croatiaLimitsInflatedArchiveSizeBeforeParsing() {
        val archive = gzip(" ".repeat(7 * 1024 * 1024))
        assertThrows(IOException::class.java) { hr.lookup(query("Diesel")) { _, _ -> archive } }
    }

    private val md = centralFeeds.single { it.country == "MD" }

    private fun moldova(fuel: String) =
        md.lookup(PumpQuery(47.01, 28.84, fuel, 3.0)) { url, limit ->
            assertEquals("https://api.ecarburanti.anre.md/public/", url)
            assertTrue(limit in 500_000..3_000_000)
            """
            [
              {"station_status":1,"station_name":"Central","x":3210454.114,"y":5943706.480,
               "gasoline":27.15,"diesel":26.34,"gpl":null,"fullstreet":"str. A","addrnum":"5",
               "bua":"Chișinău","lev2":"Chișinău","idno":"unused"},
              {"station_status":1,"station_name":"LPG","x":3210454,"y":5943800,"diesel":0,
               "gasoline":"NaN","gpl":"18,15","roadkm":7,"bua":"extravilan","lev1":"Codru"},
              {"station_status":4,"station_name":"Old","x":3210455,"y":5943705,"diesel":1.5},
              {"station_status":1,"station_name":"Distant","x":3190454,"y":5943706,"diesel":21.1},
              {"station_status":1,"station_name":"Invalid","x":null,"y":5943706,"gpl":15.5},
              {"station_status":1,"station_name":"Missing","x":3210454,"y":5943706,"gpl":-1}
            ]
            """
                .trimIndent()
                .toByteArray()
        }

    @Test
    fun moldovaConvertsWebMercatorAndUsesOnlyActiveStationPrices() {
        assertFalse(md.sharesArea)
        val diesel = moldova("Diesel").single()
        assertEquals(47.01, diesel.lat, 0.000001)
        assertEquals(28.84, diesel.lon, 0.000001)
        assertEquals("md-3210454-5943706", diesel.id)
        assertEquals("str. A 5, Chișinău", diesel.address)
        assertEquals("Motorină", diesel.product)
        assertEquals(26.34, diesel.price, 0.00001)
        assertEquals("MDL", diesel.currency)
        assertEquals(md.name, diesel.source)
        assertTrue(diesel.date.isEmpty())
    }

    @Test
    fun moldovaKeepsLocalGradesDistinctAndNeverInfersHvo() {
        val petrol = moldova("Benzina").single()
        assertEquals("Benzină A95", petrol.product)
        assertEquals(27.15, petrol.price, 0.00001)
        val lpg = moldova("GPL").single()
        assertEquals(18.15, lpg.price, 0.00001)
        assertEquals("km 7, Codru", lpg.address)
        assertTrue(md.lookup(query("HVO")) { _, _ -> error("Unnecessary download") }.isEmpty())
    }
}
