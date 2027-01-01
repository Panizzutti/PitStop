package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.europe.*
import io.github.panizzutti.pitstop.stops.*
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class AutoPurchaseTest {
    private val now = 1767268800000L
    private val day = "2026-01-01"
    private val car = Vehicle("v1", "Grandland", fuel = "Diesel", capacityL = 53.0)
    private val book = Book(vehicles = listOf(car))
    private val site =
        Station(
            "101",
            "Aurora · Torino",
            "Via Roma 10",
            45.0,
            7.6,
            listOf(Price("Gasolio", 1899, true), Price("HVO", 1799, true)),
            day,
        )
    private val odo = PhotoHit(Receipt(odometer = 85394.0, distanceUnit = "km"), true)
    private val purchase = PhotoHit(Receipt(quantity = 20.0, price = 1.899, total = 37.98))
    private val stop =
        StopBatch(
            car = car.id,
            started = now,
            date = day,
            stations = listOf(site),
            limit = 10,
            full = true,
            auto = true,
            timing = StopTiming.start(site.id, now, 0.0, Habits(), 12000),
        )

    private fun batch(
        pumps: List<Price> = site.prices,
        receipt: Receipt = purchase.receipt,
    ) =
        stop
            .copy(stations = listOf(site.copy(prices = pumps)))
            .scanned(1, now + 30000, odo)
            .scanned(2, now + 50000, PhotoHit(receipt))

    private fun away(sec: Int) = Fix(now + sec * 1000L, 45.003, 7.6, 8f, 16f)

    @Test
    fun ordinaryDieselAndHvoRemainEligibleForAutoSave() {
        val both =
            batch()
                .scanned(
                    3,
                    now + 60000,
                    PhotoHit(Receipt(quantity = 10.0, price = 1.799, total = 17.99)),
                )
        assertEquals(listOf("Gasolio", "HVO"), both.build(book)!!.map { it.fuel })
    }

    @Test
    fun aSevenSegmentPhotoCannotTurnIntoCompressedGasJustFromPrice() {
        val gas = batch(listOf(Price("Metano", 1899, true), Price("Gasolio", 1909, true)))
        assertNull(
            "A diesel car should not auto-save 20 kg of methane: ${gas.build(book)}",
            gas.build(book),
        )
    }

    @Test
    fun conflictingProductOnAnOcrReceiptNeedsReviewEvenIfThePriceIsUnique() {
        val petrol =
            batch(listOf(Price("Benzina", 1899, true)), purchase.receipt.copy(fuel = "Benzina"))
        assertNull(
            "A diesel car should not auto-save petrol: ${petrol.build(book)}",
            petrol.build(book),
        )
    }

    @Test
    fun repeatedPurchaseWithPennyRoundingDifferenceNeedsReview() {
        val b = batch()
        val manual = b.build(book)!!.single().copy(id = "manual", stop = "", cents = 3799)
        assertNull(b.build(book.copy(fills = listOf(manual))))
    }

    @Test
    fun cannotCountAnExistingFillAndAnAutomaticOneOverTheTankCapacityAtTheSameStop() {
        val first =
            Fill(
                car = car.id,
                date = day,
                km = 85394.0,
                liters = 45.0,
                full = false,
                fuel = "HVO",
                station = site.name,
                stationId = site.id,
                at = now + 10000,
            )
        assertNull(batch().build(book.copy(fills = listOf(first))))
    }

    @Test
    fun lateGpsFixCannotAssociateAPictureTakenOnTheRoadWithTheOldPump() {
        // A poll indexed the picture at 90 s before GPS delivered the two fixes.
        val outside =
            stop
                .scanned(1, now + 30000, odo)
                .scanned(2, now + 90000, purchase)
                .observe(away(75))
                .observe(away(102))
        assertEquals(now + 75000, outside.photoEnd)
        assertTrue(outside.hits.first().source!!.at < outside.photoEnd)
        assertNull("Must not auto-save a photo outside the confirmed window", outside.build(book))
    }

    @Test
    fun returnAfterGpsJumpCanStillUseThosePictures() {
        val back =
            stop
                .scanned(1, now + 30000, odo)
                .scanned(2, now + 90000, purchase)
                .observe(away(75))
                .observe(away(102))
                .observe(Fix(now + 120000, 45.0, 7.6, 8f, 0f))
        assertNotNull(back.build(book))
    }

    @Test
    fun latestDailySnapshotDoesNotMakeAnOldReportNew() {
        val registry =
            """Estrazione del 2026-01-01
idImpianto|Gestore|Bandiera|Tipo Impianto|Nome Impianto|Indirizzo|Comune|Provincia|Latitudine|Longitudine
101|Test|Aurora|Street|Test|Via Roma 10|Torino|TO|45.000|7.600"""
        val offers =
            """Estrazione del 2026-01-01
idImpianto|descCarburante|prezzo|isSelf|dtComu
101|Gasolio|1.899|1|01/08/2025 09:00:00
101|HVO|1.799|1|01/01/2026 09:00:00"""
        val data = Stations.parse(registry, offers)
        val q = PumpQuery(45.0, 7.6, "Diesel")
        val quote = italianQuotes(data, q, 30).single()
        assertTrue(
            "Quote re-dated to extraction day ${quote.date}",
            (quote.age(LocalDate.parse(day)) ?: 8) > 7,
        )
        assertNull(batch().copy(stations = data.all).build(book))
        val hvo = italianQuotes(data, q.copy(fuel = "HVO"), 30).single()
        assertEquals(day, hvo.date)
    }

    @Test
    fun changingPriceInTheMiddleOfTheMillisStepIsNotAUniquePrice() {
        val p = purchase.receipt.copy(price = 1.8995, total = 37.99)
        assertNull(
            "A four-decimal reading must not be rounded both ways",
            batch(receipt = p).build(book),
        )
        assertNull(batch(listOf(Price("Gasolio", 1900, true)), p).build(book))
    }
}
