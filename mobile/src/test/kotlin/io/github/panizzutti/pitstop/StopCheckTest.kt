package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*
import org.junit.Assert.*
import org.junit.Test

class StopCheckTest {
    private val car = Vehicle("test", "Grandland", capacityL = 60.0)
    private val book = Book(vehicles = listOf(car))
    private val date = "2026-03-20"
    private val now = 1_774_008_000_000L
    private val station =
        Station(
            "123",
            "Vega · Pavia",
            "Via Roma",
            45.0,
            12.0,
            listOf(Price("Gasolio", 2099, true), Price("HVOlution", 2079, true)),
            date,
        )
    private val diesel = PhotoHit(Receipt(quantity = 20.0, total = 41.98, price = 2.099))
    private val hvo = PhotoHit(Receipt(quantity = 20.0, total = 41.58, price = 2.079))
    private val odo = PhotoHit(Receipt(odometer = 85201.0, distanceUnit = "km"), true)
    private val timing = StopTiming.start(station.id, now, 12.0, Habits(), 12_000)
    private val batch =
        StopBatch(
            car = car.id,
            started = now,
            date = date,
            stations = listOf(station),
            limit = 10,
            full = true,
            auto = true,
            hits = listOf(odo, diesel, hvo),
            timing = timing,
        )

    @Test
    fun anAnonymousPriceForTheWrongEngineIsNotProofOfFuelType() {
        val alt = station.copy(prices = listOf(Price("Benzina", 2099, true)))
        val unknown = batch.copy(stations = listOf(alt), hits = listOf(odo, diesel))
        assertTrue(ReviewReason.UNUSUAL_FUEL in unknown.check(book).reasons)
        assertNull(unknown.build(book))
        assertNotNull(unknown.build(book.copy(vehicles = listOf(car.copy(fuel = "Benzina")))))
    }

    @Test
    fun aPhotoCanBeReopenedOnlyFromTheLocalBatch() {
        val record = batch.copy(hits = listOf(odo, hvo)).scanned(123, now + 3000, diesel)
        val restored = codec.decodeFromString<StopBatch>(codec.encodeToString(record))
        assertNull(restored.hits.first().source)
        assertEquals(CameraPhoto(123, now + 3000), restored.hits.last().source)
        val history =
            restored.build(book)!!.mapIndexed { index, row ->
                if (index == 0) row.copy(stationId = "local-test") else row
            }
        val saved = book.copy(fills = history)
        val encoded = codec.encodeToString(saved)
        assertFalse(encoded.contains("\"seen\""))
        assertFalse(encoded.contains("\"source\""))
        val exported = Fuelio.export(car, saved.summary(car.id))
        val imported = Fuelio.parse(exported)
        assertEquals(listOf<Int>(), imported.rejected)
        assertEquals(setOf("123", "local-test"), imported.fills.map { it.stationId }.toSet())
    }

    @Test
    fun aStationIdTakesPriorityOverUnrelatedStreetNumbers() {
        val directory =
            StationBoard(listOf(station.copy(address = "Street 14"), station.copy(id = "14")))
        assertEquals("14", directory.filter("14", ALL, false, 30).single().station.id)
    }

    @Test
    fun twoDieselProductsAtTheSamePriceStillNeedExplicitSelection() {
        val place =
            station.copy(prices = listOf(Price("Gasolio", 2099, true), Price("HVO", 2099, true)))
        val smaller = diesel.copy(receipt = diesel.receipt.copy(quantity = 12.0, total = 25.19))
        val stop = batch.copy(stations = listOf(place), hits = listOf(odo, diesel, smaller))
        assertTrue(ReviewReason.PRODUCT_TIE in stop.check(book).reasons)
        assertNull(stop.build(book))
        val choices = requireNotNull(stop.hvoAndDieselAtSamePrice(place))
        assertEquals("HVO", choices.hvo.label)
        assertEquals("Gasolio", choices.diesel.label)
        assertNull(stop.hvoAndDieselAtSamePrice(null))
        assertNull(stop.hvoAndDieselAtSamePrice(place.copy(asOf = "2024-01-01")))
        assertNull(
            stop.hvoAndDieselAtSamePrice(
                place.copy(prices = place.prices + Price("Benzina", 2099, true))
            )
        )
        assertNull(stop.copy(hits = listOf(odo, diesel, diesel)).hvoAndDieselAtSamePrice(place))
        assertNull(
            stop.copy(hits = listOf(odo, diesel, smaller, hvo)).hvoAndDieselAtSamePrice(place)
        )
        assertNull(
            stop
                .copy(
                    hits =
                        listOf(
                            odo,
                            diesel,
                            smaller.copy(receipt = smaller.receipt.copy(fuel = "HVO")),
                        )
                )
                .hvoAndDieselAtSamePrice(place)
        )
        assertNull(batch.hvoAndDieselAtSamePrice(station))
    }

    @Test
    fun noSilentStationChoiceOrProductChoiceOnTies() {
        val other = station.copy(id = "321", address = "Via Po")
        val tie = batch.copy(stations = listOf(other, station))
        assertEquals(ReviewReason.STATION_TIE, tie.check(book).reasons.single())
        assertNull(tie.check(book).suggested)
        assertEquals(2, tie.check(book).options.size)
        assertNull(tie.build(book))
        val shared = station.copy(prices = station.prices + Price("Gasolio speciale", 2099, false))
        val fuelTie = batch.copy(stations = listOf(shared))
        assertEquals(ReviewReason.PRODUCT_TIE, fuelTie.check(book).reasons.single())
        assertNull(fuelTie.check(book).prices.first())
        assertNull(fuelTie.build(book))
    }

    @Test
    fun aCentOrAStationConflictNeedsConfirmation() {
        val wrong = diesel.copy(receipt = diesel.receipt.copy(total = 41.99))
        val labelled = diesel.copy(receipt = diesel.receipt.copy(station = "Altro impianto"))
        val cases =
            listOf(
                batch.copy(hits = listOf(wrong, odo)) to ReviewReason.PAYMENT,
                batch.copy(hits = listOf(labelled, odo)) to ReviewReason.STATION_CONFLICT,
                batch.copy(timing = timing.copy(site = "other")) to ReviewReason.STATION_CONFLICT,
                batch.copy(timing = timing.copy(offset = 100)) to ReviewReason.STATION_CONFLICT,
                batch.copy(stations = emptyList()) to ReviewReason.STATION_UNKNOWN,
                batch.copy(stations = listOf(station.copy(asOf = "2024-01-01"))) to
                    ReviewReason.OLD_PRICES,
                batch.copy(stations = listOf(station.copy(id = "local-1"))) to
                    ReviewReason.STATION_PRIVATE,
                batch.copy(
                    hits = listOf(odo.copy(alternatives = listOf(111.0, 85201.0)), diesel)
                ) to ReviewReason.ODO_AMBIGUOUS,
                batch.copy(interrupted = true) to ReviewReason.INTERRUPTED,
                batch.copy(hits = listOf(diesel)) to ReviewReason.ODO_MISSING,
                batch.copy(hits = listOf(odo)) to ReviewReason.NO_PURCHASE,
                batch.copy(hits = emptyList(), needsReview = true) to ReviewReason.SCAN,
            )
        for ((b, reason) in cases) {
            assertTrue(reason.toString(), reason in b.check(book).reasons)
            assertFalse(b.check(book).justConfirm)
            assertNull(b.build(book))
            assertTrue(b.hasContent())
        }
    }

    @Test
    fun onlyAnUnambiguousOptOutCanBeConfirmedInOneTap() {
        val tentative = batch.copy(auto = false)
        val accepted = tentative.check(book)
        assertTrue(accepted.justConfirm)
        assertNull(tentative.build(book))
        assertEquals(listOf("123", "123"), accepted.entries.map { it.stationId })
        assertEquals(listOf(false, true), accepted.entries.map { it.full })
        val changed = book.copy(fills = accepted.entries)
        assertFalse(tentative.check(changed).justConfirm)
        assertTrue(ReviewReason.EXISTING in tentative.check(changed).reasons)
        assertNull(batch.build(changed))
    }

    @Test
    fun waitForHabitualSecondProductAndNeverInventIt() {
        val past = batch.build(book)!!.map { it.copy(at = now - DAY_MS) }
        assertEquals(2, past.expectedProducts(car.id, station.id, now, 0))
        assertEquals(1, past.expectedProducts(car.id, station.id, now, now - 30000))
        assertEquals(1, past.expectedProducts("another", station.id, now, 0))
        assertEquals(1, past.expectedProducts(car.id, "999", now, 0))
        assertEquals(1, past.expectedProducts(car.id, station.id, now + 90 * DAY_MS, 0))
        var single =
            batch
                .copy(hits = emptyList(), timing = timing.copy(expectedProducts = 2))
                .scanned(1, now + 30000, odo)
                .scanned(2, now + 75000, diesel)
        for (i in 90..2000 step 12) single =
            single.observe(Fix(now + i * 1000L, 45.0, 12.0, 8f, 0f))
        assertTrue(single.end > now + 2_000_000L)
        assertTrue(single.missingProduct)
        assertNull(single.build(book))
        assertTrue(ReviewReason.INCOMPLETE_PAIR in single.check(book).reasons)
        val both = single.scanned(3, now + 2_000_000L, hvo)
        assertFalse(both.missingProduct)
        assertEquals(2, both.build(book)!!.size)
        val moved =
            single
                .observe(Fix(now + 2_016_000L, 45.004, 12.0, 8f, 17f))
                .observe(Fix(now + 2_028_000L, 45.007, 12.0, 8f, 17f))
        assertEquals(1, moved.check(book).entries.size)
        assertTrue(moved.end < single.end)
    }

    @Test
    fun stationCorrectionIsSharedOnlyWithinTheSameStopAndCar() {
        val rows = batch.build(book)!!
        val other = rows.first().copy(id = "elsewhere", stop = "separate", stationId = "777")
        val anotherCar = rows.first().copy(id = "foreign", car = "different", stationId = "42")
        val corrected = rows.first().copy(stationId = "567", station = "Via Milano")
        val original = book.copy(fills = rows + other + anotherCar)
        val changed = original.saveFillAtStation(corrected)
        assertEquals(listOf("567", "567", "777", "42"), changed.fills.map { it.stationId })
        assertEquals(changed.fills.first().station, changed.fills[1].station)
        assertEquals(rows[1].fuel, changed.fills[1].fuel)
        assertEquals(rows[1].cents, changed.fills[1].cents)
        assertEquals(4, changed.fills.size)
        assertTrue(changed.fills.samePurchase(corrected.copy(id = "new")))
        assertFalse(changed.fills.samePurchase(corrected.copy(car = "missing")))
    }
}
