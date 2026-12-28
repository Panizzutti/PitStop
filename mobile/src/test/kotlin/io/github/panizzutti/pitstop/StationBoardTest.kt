package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class StationBoardTest {
    private val a =
        Station(
            "14",
            "AB · San Donà",
            "Via dell’Unità",
            45.0,
            12.0,
            listOf(
                Price("HVOlution", 2000, true),
                Price("Gasolio", 1800, true),
                Price("Diesel", 1900, false),
            ),
        )
    private val b =
        a.copy(id = "25", name = "Fuel · Venezia", prices = listOf(Price("Diesel", 1600, true)))
    private val c =
        a.copy(id = "35", name = "ZZ · Trieste", prices = listOf(Price("HVO", 1700, false)))
    private val board = StationBoard(listOf(a, b, c))

    @Test
    fun matchingFuelsAreFromOneStationAndMixUsesExactRatio() {
        val hit = board.filter("", BOTH, true, 30).single()
        assertEquals(a, hit.station)
        assertEquals(1.86, hit.cost!!, 1e-8)
        assertEquals(1.9, board.filter("", BOTH, false, 50).single().cost!!, 1e-8)
        assertEquals(2, board.filter("", "HVO", false, 30).size)
        assertEquals(1, board.filter("", "HVO", true, 30).size)
        assertTrue(
            board
                .filter("", BOTH, false, 30, mapOf("14" to a.copy(prices = listOf(a.prices[0]))))
                .isEmpty()
        )
    }

    @Test
    fun searchNormalizesAccentsAndWorksWithoutGps() {
        assertEquals(a, board.filter("unita DONA", ALL, false, 30).single().station)
        assertEquals(b, board.filter("25", "Diesel", false, 30).single().station)
        assertTrue(board.filter("Trieste", BOTH, false, 30).isEmpty())
        assertEquals(b, board.filter("VENEZIA", ALL, false, 30).single().station)
        assertTrue(Viewport(Pin(45.0, 12.0), 5.0, 44.0, 11.0, 46.0, 13.0).contains(a))
    }

    @Test
    fun municipalityBeatsAStreetAndCachedSearchAcceptsLivePrices() {
        val board = StationBoard(listOf(a.copy(address = "via Venezia"), b, c))
        assertEquals(listOf("25"), board.filter("Venezia", ALL, false, 30).map { it.station.id })
        assertEquals("14", board.filter("via Venezia", ALL, false, 30).single().station.id)
        assertEquals(
            "Diesel",
            board.filter("", ALL, false, 30, matching = 1.6).single { it.main != null }.main?.label,
        )
        val duplicate =
            b.copy(prices = listOf(Price("HVO", 1600, true), Price("Gasolio", 1600, true)))
        assertNull(
            board.filter("Venezia", ALL, false, 30, mapOf("25" to duplicate), 1.6).single().main
        )
    }

    @Test
    fun blendRoundingIsConsistentEvenAtHalfAMill() {
        val offer = Offer(a, Price("HVO", 1895, true), Price("Gasolio", 1890, true), 30)
        assertEquals(1.8915, offer.cost!!, 1e-8)
        assertEquals(1892, offer.displayMills)
        assertEquals(1891, offer.copy(ratio = 29).displayMills)
        assertEquals("1,892", offer.mapPrice(true))
        assertEquals("1.892", offer.mapPrice(false))
    }

    @Test
    fun changingThePriceDoesNotChangeTheStationsOnTheMap() {
        val mixed = board.filter("San Donà", BOTH, false, 30)
        val hvo = board.filter("San Donà", "HVO", false, 30)
        val raw = offerGeoJson(mixed)
        assertEquals(raw, offerGeoJson(hvo))
        assertEquals("1,860", mixed.single().mapPrice(true))
        assertEquals("2,000", hvo.single().mapPrice(true))
        val f =
            codec
                .parseToJsonElement(raw)
                .jsonObject
                .getValue("features")
                .jsonArray
                .single()
                .jsonObject
        assertEquals("14", f["properties"]!!.jsonObject["sid"]!!.jsonPrimitive.content)
        assertEquals(setOf("sid"), f["properties"]!!.jsonObject.keys)
        assertEquals(
            listOf(12.0, 45.0),
            f["geometry"]!!.jsonObject["coordinates"]!!.jsonArray.map { it.jsonPrimitive.double },
        )
        assertFalse(raw.contains(a.name))
        assertFalse(raw.contains("DON"))
        assertTrue(
            codec
                .parseToJsonElement(offerGeoJson(emptyList()))
                .jsonObject["features"]!!
                .jsonArray
                .isEmpty()
        )
    }
}
