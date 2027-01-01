package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*
import org.junit.Assert.*
import org.junit.Test

class TicketIdentificationTest {
    private val car = Vehicle("v1", "Grandland", fuel = "Diesel", capacityL = 53.0)
    private val book = Book(vehicles = listOf(car))
    private val day = "2026-03-20"
    private val now = 1_774_008_000_000L
    private val station =
        Station(
            "101",
            "IP · Torino",
            "Via Roma 10",
            45.0,
            7.6,
            listOf(Price("Gasolio", 1899, true), Price("HVO", 1799, true)),
            day,
        )
    private val odo = PhotoHit(Receipt(odometer = 85394.0, distanceUnit = "km"), true)
    private val diesel =
        Receipt(quantity = 20.0, price = 1.899, total = 37.98, fuel = "Gasolio", unit = "L")
    private val batch =
        StopBatch(
            car = car.id,
            started = now,
            date = day,
            stations = listOf(station),
            limit = 10,
            full = true,
            auto = true,
            hits = listOf(odo, PhotoHit(diesel)),
            timing = StopTiming.start(station.id, now, 12.0, Habits(), 12_000),
        )
    private val manual =
        Fill(
            car = car.id,
            date = day,
            km = 85394.0,
            liters = 20.0,
            cents = 3798,
            fuel = "Gasolio",
            station = station.name,
            stationId = station.id,
            at = now - 80_000L,
        )

    private fun ticket(header: String): StopBatch {
        val r = ReceiptParser.parse("$header\n20,00 L\nPrezzo 1,899 EUR/L\nTotale 37,98 EUR")
        assertEquals(20.0, r.quantity ?: 0.0, 0.0)
        assertEquals(1.899, r.price ?: 0.0, 0.0)
        assertEquals(37.98, r.total ?: 0.0, 0.0)
        return batch.copy(hits = listOf(odo, PhotoHit(r)))
    }

    @Test
    fun distinctBrandsAtOnePriceRequireActualBrandEvidence() {
        val matching = ticket("IP VIA FILIPPO ROSSI\nGasolio")
        assertEquals(station.id, matching.build(book)?.single()?.stationId)
        val conflict = ticket("Q8 VIA FILIPPO ROSSI\nGasolio")
        assertEquals("Q8 VIA FILIPPO ROSSI", conflict.purchases.single().station)
        assertNull("IP in FILIPPO is not the brand of the Q8 ticket", conflict.build(book))
    }

    @Test
    fun octaneGradeAndRomanianCurrencyAreNotInterchangeable() {
        val euro =
            ReceiptParser.parse("Benzina 95 RON\n20,00L\nPrezzo 1,899 EUR/L\nTotale 37,98 EUR")
        assertEquals("EUR", euro.currency)
        assertEquals("L", euro.unit)
        assertFalse(euro.multiplePurchases)
        val lei = ReceiptParser.parse("Motorina\n20,00 L\n7,330 RON/L\nTotal 146,60 RON")
        assertEquals("RON", lei.currency)
        assertNull(lei.forEntry(car).total)
        assertEquals("RON", ReceiptParser.parse("Total 40 RON").currency)
        assertEquals("US_GAL", ReceiptParser.parse("8.5gal\nTotal 41.23 USD").unit)
    }

    @Test
    fun anExistingPurchaseMayNotYetHaveAPrice() {
        val prior = manual.copy(cents = null)
        assertNull(
            "Same day, odometer, station, fuel and quantity",
            batch.build(book.copy(fills = listOf(prior))),
        )
    }

    @Test
    fun aRoundedDashboardReadingDoesNotProveASecondPurchase() {
        val prior = manual.copy(km = 85393.8)
        assertNull(
            "Same day, station, fuel, quantity and amount, odometer rounded",
            batch.build(book.copy(fills = listOf(prior))),
        )
    }

    @Test
    fun theDisplayedKmAndTheDecimalKmMustShareTheCapacityCheck() {
        val prior =
            manual.copy(km = 85393.8, fuel = "HVO", liters = 40.0, cents = 7196, full = false)
        val control = prior.copy(km = 85394.0)
        assertTrue(ReviewReason.CAPACITY in batch.check(book.copy(fills = listOf(control))).reasons)
        assertNull(
            "60 litres in a 53 litre tank over 200 metres",
            batch.build(book.copy(fills = listOf(prior))),
        )
    }

    @Test
    fun twoTicketsInOnePhotoMustNotCloseTheTankWithJustTheLastProduct() {
        val raw =
            """
            Prodotto: Gasolio 10,00 L
            Prezzo 1,899 EUR/L
            Totale 18,99 EUR

            Prodotto: HVO 20,00 L
            Prezzo 1,799 EUR/L
            Totale 35,98 EUR
            """
                .trimIndent()
        val r = ReceiptParser.parse(raw)
        val stop = batch.copy(hits = listOf(odo, PhotoHit(r)))
        val saved = stop.build(book)
        assertTrue(
            "Two tickets became one automatic full tank: $saved",
            saved == null || saved.map { it.cents } == listOf(1899L, 3598L),
        )
    }

    @Test
    fun anExplicitHvoLabelIsNotLostWhenTheTransactionIncludesADiscount() {
        val stop = ticket("Prodotto: HVO con sconto")
        assertNull("An HVO label must prevent a price-only Diesel match", stop.build(book))
    }

    @Test
    fun aRoundedPriceMustAlsoReproduceThePrintedTotal() {
        val pump = Receipt(quantity = 40.0, price = 1.8994, total = 75.98)
        val stop = batch.copy(hits = listOf(odo, PhotoHit(pump)))
        assertEquals(7598L, totalCents(40.0, 1.8994))
        assertEquals(7596L, totalCents(40.0, 1.899))
        assertNull(
            "Only the four-decimal reading reproduces the total, not the station price",
            stop.build(book),
        )
    }

    @Test
    fun theUsualAnonymousDisplayAndLabelledHvoRemainEligible() {
        assertEquals("Gasolio", ticket("").build(book)?.single()?.fuel)
        val hvo = ticket("Prodotto: HVO")
        assertNull(hvo.build(book))
        val shared =
            station.copy(prices = listOf(Price("Gasolio", 1899, true), Price("HVO", 1899, true)))
        assertEquals("HVO", hvo.copy(stations = listOf(shared)).build(book)?.single()?.fuel)
    }
}
