package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.europe.PumpHttp
import io.github.panizzutti.pitstop.europe.PumpQuery
import io.github.panizzutti.pitstop.europe.germanFeed
import io.github.panizzutti.pitstop.europe.northernFeeds
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class NorthernTest {
    private val denmark = northernFeeds.single { it.country == "DK" }
    private val copenhagen = PumpQuery(55.67, 12.57, "Diesel", 10.0)
    private val day = LocalDate.now(ZoneId.of("Europe/Copenhagen"))
    private val iceland = northernFeeds.single { it.country == "IS" }
    private val germany = germanFeed(UUID.randomUUID().toString())
    private val neverRequest = PumpHttp { _, _ -> error("Unexpected request") }
    private val reykjavik = PumpQuery(64.1, -21.9, "Diesel", 5.0)
    private val berlin = PumpQuery(52.5, 13.4, "Diesel", 10.0)

    @Test
    fun danishHvoOnlyRequestsTheKnownHvoProductAndAcceptsPublicGpsFormats() {
        var calls = 0
        val source = PumpHttp { url, _ ->
            calls++
            assertTrue(url.endsWith("?fuelType=BIO100_Diesel&limit=1000"))
            """[
                {"station_id":1,"gps":"55.67 N, 12.57 E","BIO100_Diesel":22.19,"updated":"$day 11:00:00"},
                {"station_id":2,"gps":"55.67 N 12.57 E","BIO100_Diesel":22.29,"updated":"$day 11:00:00"},
                {"station_id":3,"gps":"55.675, 12.571","BIO100_Diesel":22.39,"updated":"$day 11:00:00"},
                {"station_id":4,"gps":"55.67, 12.57","DieselB7":14.59,"updated":"$day 11:00:00"},
                {"station_id":5,"gps":"55.67, 12.57","BIO100_Diesel":19.99,"updated":"${day.minusDays(31)} 11:00:00"},
                {"station_id":6,"gps":"55.67 W, 12.57 S","BIO100_Diesel":19.99,"updated":"$day 11:00:00"}
            ]"""
                .encodeToByteArray()
        }
        val rows = denmark.lookup(copenhagen.copy(fuel = "HVO"), source)
        assertEquals(1, calls)
        assertEquals(listOf(22.19, 22.29, 22.39), rows.map { it.price })
        assertTrue(
            rows.all { it.fuel == "HVO" && it.currency == "DKK" && it.date == day.toString() }
        )
        assertFalse(denmark.sharesArea)
        assertTrue(denmark.lookup(copenhagen.copy(fuel = "GPL"), neverRequest).isEmpty())
    }

    @Test
    fun danishNetworksRespectFuelGradesAndCanFailIndependently() {
        val source = PumpHttp { url, _ ->
            when {
                url.startsWith("https://mobility-prices.ok.dk/") ->
                    """{"items":[{"facility_number":7,"street":"Vej","house_number":"2","postal_code":1200,
                    "city":"København","coordinates":{"latitude":55.67,"longitude":12.57},
                    "last_updated_time":"${day}T08:30:01.230+01:00","prices":[
                    {"product_name":"Blyfri 95","price":13.49},{"product_name":"Oktan 100","price":14.09},
                    {"product_name":"Svovlfri Diesel","price":13.89},{"product_name":"AdBlue","price":9.0}]}]}"""
                url.startsWith("https://shellpumpepriser.geoapp.me/") ->
                    """[{"stationId":"7","coordinates":{"latitude":"55.68","longitude":"12.58"},
                    "prices":[{"fuelType":"Autobenzin","productName":"V-Power","octane":"98",
                      "price":"15.00","currency":"DKK","lastUpdated":"${day}T10:00:00.000"},
                      {"fuelType":"Autodiesel","productName":"V-Power Diesel","price":"14.49","currency":"DKK","lastUpdated":"$day"},
                      {"fuelType":"Autodiesel","productName":"FuelSave Diesel","price":"13.90","currency":"EUR","lastUpdated":"$day"}]}]"""
                else -> throw IOException()
            }.encodeToByteArray()
        }
        val diesel = denmark.lookup(copenhagen, source)
        assertEquals(listOf("dk-ok-7", "dk-shell-7"), diesel.map { it.id })
        assertEquals(listOf(13.89, 14.49), diesel.map { it.price })
        assertEquals("Vej 2 1200 København", diesel.first().address)
        val petrol = denmark.lookup(copenhagen.copy(fuel = "Benzina"), source)
        assertEquals(listOf("Blyfri 95", "Oktan 100", "V-Power 98"), petrol.map { it.product })
        assertThrows(IOException::class.java) {
            denmark.lookup(copenhagen) { _, _ -> throw IOException() }
        }
    }

    @Test
    fun gasvaktinKeepsStandardIskRatesAndFiltersLocally() {
        val source = PumpHttp { url, max ->
            assertFalse(url.contains("?"))
            assertTrue(max in 1..262144)
            """{"stations":[
                {"key":"near","company":"ÓB","name":"Centre","geo":{"lat":64.1,"lon":-21.91},
                 "diesel":280.7,"diesel_discount":249.5,"bensin95":230.5,"bensin95_discount":215},
                {"key":"far","company":"ÓB","geo":{"lat":65,"lon":-21.9},"diesel":282},
                {"key":"club","company":"Costco Iceland","geo":{"lat":64.1,"lon":-21.9},"diesel":240},
                {"key":"invalid","company":"ÓB","geo":{"lat":64.1,"lon":-21.9},"diesel":0},
                {"key":"card","company":"N1","geo":{"lat":64.1,"lon":-21.9},"diesel_discount":250},
                {"key":"missing","company":"N1","geo":null,"bensin95":212}
            ]}"""
                .encodeToByteArray()
        }
        assertFalse(iceland.sharesArea)
        val diesel = iceland.lookup(reykjavik, source).single()
        assertEquals("is-near", diesel.id)
        assertEquals("ÓB", diesel.name)
        assertEquals("ISK", diesel.currency)
        assertEquals("", diesel.date)
        assertEquals(280.7, diesel.price, 0.0001)
        val petrol = iceland.lookup(reykjavik.copy(fuel = "Benzina"), source).single()
        assertEquals("Bensín 95", petrol.product)
        assertEquals(230.5, petrol.price, 0.0001)
    }

    @Test
    fun unsupportedProductsDoNotRequestOrAssumeSubstitutes() {
        for (feed in listOf(iceland, germany)) {
            for (fuel in listOf("HVO", "GPL", "E85")) {
                assertTrue(feed.lookup(berlin.copy(fuel = fuel), neverRequest).isEmpty())
            }
        }
    }

    @Test
    fun tankerkoenigReportsAvailableGradesIncludingClosedStations() {
        val source = PumpHttp { url, max ->
            assertTrue(url.startsWith("https://creativecommons.tankerkoenig.de/json/list.php?"))
            assertTrue(url.contains("rad=10.0&") && url.contains("type=all&"))
            assertTrue(max in 1..1048576)
            """{"ok":true,"stations":[
                {"id":"a","name":"West","street":"Weg","houseNumber":"2a","postCode":10999,
                 "place":"Berlin","lat":52.5,"lng":13.4,"diesel":1.739,"e5":1.799,"e10":1.739,"isOpen":false},
                {"id":"b","brand":"Ost","lat":52.51,"lng":13.4,"e5":null,"e10":1.699,"diesel":false,"isOpen":true},
                {"id":"c","brand":"Nord","lat":52.49,"lng":13.4,"diesel":1.759,"e5":0,"e10":-1},
                {"id":"d","name":"Süd","lat":51.0,"lng":13.4,"diesel":1.659},
                {"id":"e","name":"Ost","lat":"NaN","lng":13.4,"diesel":1.659}
            ]}"""
                .encodeToByteArray()
        }
        assertTrue(germany.sharesArea)
        val diesel = germany.lookup(berlin, source)
        assertEquals(listOf("de-a", "de-c"), diesel.map { it.id })
        assertEquals(listOf(false, null), diesel.map { it.isOpen })
        assertEquals("Weg 2a 10999 Berlin", diesel.first().address)
        assertEquals("EUR", diesel.first().currency)
        val petrol = germany.lookup(berlin.copy(fuel = "Benzina"), source)
        assertEquals(listOf("Super E5", "Super E10", "Super E10"), petrol.map { it.product })
        assertEquals(listOf(1.799, 1.739, 1.699), petrol.map { it.price })
        assertEquals(true, petrol.last().isOpen)
    }

    @Test
    fun tankerkoenigRejectsMissingKeyAndOversizedRadiusBeforeNetwork() {
        for (bad in listOf("", "bad&lat=12", UUID(0L, 0L).toString())) {
            assertThrows(IllegalArgumentException::class.java) {
                germanFeed(bad).lookup(berlin, neverRequest)
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            germany.lookup(berlin.copy(radiusKm = 25.1), neverRequest)
        }
    }

    @Test
    fun tankerkoenigFailsClosedWithoutExposingRequestOrResponse() {
        val key = UUID.randomUUID().toString()
        val feed = germanFeed(key)
        for (source in
            listOf(
                PumpHttp { url, _ -> throw IOException(url) },
                PumpHttp { url, _ ->
                    """{"ok":false,"message":"$url","stations":[]}""".encodeToByteArray()
                },
                PumpHttp { url, _ -> url.encodeToByteArray() },
                PumpHttp { _, _ -> """{"ok":true}""".encodeToByteArray() },
            )) {
            val failure = assertThrows(IOException::class.java) { feed.lookup(berlin, source) }
            assertFalse(failure.toString().contains(key))
            assertNull(failure.cause)
        }
    }
}
