package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*
import io.github.panizzutti.pitstop.ui.visits
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class PhotoStopTest {
    private val car = Vehicle("v", "Demo", capacityL = 58.0, seedL100 = 6.0)
    private val day = "2026-01-14"
    private val now =
        LocalDate.parse(day).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val station = Station("local-a", "Test pump", "", 50.85, 4.35)
    private val a = CameraPhoto(1, now - 50_000)
    private val b = CameraPhoto(2, now - 40_000)
    private val c = CameraPhoto(3, now - 10_000)
    private val pump =
        PhotoHit(
            Receipt(quantity = 28.0, total = 58.77, price = 2.099),
            source = a,
            engine = Engine.GEMMA,
        )
    private val second =
        PhotoHit(
            Receipt(quantity = 12.0, total = 25.19, price = 2.099),
            source = b,
            engine = Engine.GEMMA,
        )
    private val odo =
        PhotoHit(
            Receipt(odometer = 80500.0, distanceUnit = "km"),
            true,
            listOf(980.0, 80500.0),
            c,
            Engine.GEMMA,
        )
    private val last =
        Fill(car = car.id, date = "2026-01-02", km = 79800.0, liters = 44.0, at = now - 12 * DAY_MS)
    private val book = Book(vehicles = listOf(car), fills = listOf(last))

    private fun batch(vararg hits: PhotoHit) =
        StopBatch(
            car = car.id,
            started = now - 60_000,
            date = day,
            stations = listOf(station),
            limit = 10,
            full = true,
            auto = false,
            hits = hits.toList(),
            recovered = true,
            photoMatch = PhotoMatch.GPS,
        )

    @Test
    fun eitherOrderProducesOneVisitAndALargerDieselPaymentWithoutDroppingTheOther() {
        for (pair in listOf(listOf(pump, second), listOf(second, pump))) {
            for (position in 0..2) {
                val hits = pair.toMutableList().apply { add(position, odo) }
                val draft = batch(*hits.toTypedArray())
                val plan = draft.photoFill(book)!!
                assertEquals(FuelEvidence.VOLUME, plan.evidence)
                assertEquals(station, plan.station)
                assertEquals(8396L, plan.total)
                assertNull(plan.expectedL)
                assertNull(draft.build(book))
                val saved = plan.entries(true, false)
                assertEquals(1, saved.visits().size)
                assertEquals(2, saved.distinctBy { it.id }.size)
                assertEquals(setOf(draft.id), saved.map { it.stop }.toSet())
                assertEquals(28.0, saved.single { it.fuel == "Diesel" }.liters, 0.0)
                assertEquals(12.0, saved.single { it.fuel == "HVO" }.liters, 0.0)
                assertEquals(
                    12.0,
                    plan.entries(true, true).single { it.fuel == "Diesel" }.liters,
                    0.0,
                )
                assertEquals(listOf(false, true), saved.map { it.full })
                assertTrue(
                    saved.all { it.stationId == station.id && it.km == 80500.0 && it.date == day }
                )
                val next = book.copy(fills = book.fills + saved)
                assertEquals(40.0, next.summary(car.id).cycles.single().volume, 0.0)
                assertNull(draft.photoFill(next))
                assertNull(draft.copy(id = uuid()).photoFill(next))
                assertEquals(2, next.fills.visits().size)
            }
        }
    }

    @Test
    fun noHvoDoesNotRequireAZeroOrAnExtraPaymentAndAShortFillIsFlagged() {
        val single = batch(odo, pump)
        val choice = single.photoFill(book)!!
        assertEquals(FuelEvidence.VEHICLE, choice.evidence)
        assertEquals("Diesel", choice.entries(true, false).single().fuel)
        assertTrue(choice.entries(true, false).single().full)
        assertFalse(choice.entries(false, false).single().full)
        assertEquals(42.0, choice.expectedL!!, 0.01)
        assertTrue(ReviewReason.POSSIBLE_PARTIAL in single.check(book).reasons)
        val midway =
            last.copy(
                id = uuid(),
                date = "2026-01-07",
                km = 80200.0,
                liters = 15.0,
                full = false,
                at = now - 7 * DAY_MS,
            )
        val afterTopUp = book.copy(fills = listOf(last, midway))
        assertNull(single.photoFill(afterTopUp)!!.expectedL)
        assertFalse(ReviewReason.POSSIBLE_PARTIAL in single.check(afterTopUp).reasons)
        assertNull(
            single.shortfall(book.copy(fills = listOf(last, midway.copy(missed = true))), 80500.0)
        )
        assertNull(single.shortfall(book.copy(fills = emptyList()), 80500.0))
    }

    @Test
    fun labelsWinAndProblemCasesNeverReachTheShortForm() {
        val tagged = pump.copy(receipt = pump.receipt.copy(fuel = "HVO"))
        val identified = batch(odo, second, tagged).photoFill(book)!!
        assertEquals(listOf("Diesel", "HVO"), identified.payments.map { it.fuel })
        assertNull(batch(odo, pump, pump.copy(source = b)).photoFill(book))
        assertNull(
            batch(odo, pump)
                .copy(stations = listOf(station, station.copy(id = "local-b")))
                .photoFill(book)
        )
        assertNull(batch(odo, pump).copy(interrupted = true).photoFill(book))
        assertNull(batch(odo, pump).copy(needsReview = true).photoFill(book))
        assertNull(
            batch(odo, pump.copy(receipt = pump.receipt.copy(currency = "CHF"))).photoFill(book)
        )
        assertNull(batch(odo, pump.copy(receipt = pump.receipt.copy(total = 7.1))).photoFill(book))
        assertNull(
            batch(odo, pump, second)
                .photoFill(book.copy(vehicles = listOf(car.copy(capacityL = 38.0))))
        )
        assertNull(batch(odo.copy(alternatives = listOf(80333.0)), pump).photoFill(book))
        assertNull(
            batch(odo.copy(receipt = Receipt(odometer = 123.0), alternatives = emptyList()), pump)
                .photoFill(book)
        )
        assertNull(batch(pump, second).photoFill(book))
    }

    @Test
    fun laterPicturesAwayFromTheForecourtDoNotUseUpThePhotoBudget() {
        val fix = Fix(now, 50.85, 4.35, 15f, null)
        val stop = listOf(a, b, c).map { LocatedShot(it, listOf(station), fix.copy(at = it.at)) }
        val unrelated =
            List(12) { i ->
                LocatedShot(CameraPhoto(100L + i, now + i * 40000L), fix = fix.copy(lat = 51.0))
            }
        val mixed = unrelated.reversed() + stop
        val all = mixed.map { it.photo }.toSet()
        val planned = planPhotos(mixed, all, car.id, emptyList(), PhotoMode.AUTO, 12, now + 600_000)
        assertEquals(setOf(a, b, c), planned.single().photos.toSet())
        assertEquals(PhotoMatch.GPS, planned.single().match)
        val untagged = mixed.map { LocatedShot(it.photo) }
        assertTrue(
            planPhotos(untagged, all, car.id, emptyList(), PhotoMode.RECENT, 12, now).isEmpty()
        )
        assertEquals(
            setOf(a, b, c),
            planPhotos(untagged, setOf(a, b, c), car.id, emptyList(), PhotoMode.PICKED, 2, now)
                .single()
                .photos
                .toSet(),
        )
        val two =
            stop.take(2) +
                LocatedShot(c, listOf(station.copy(id = "local-b")), fix.copy(lat = 51.0))
        assertEquals(2, planPhotos(two, all, car.id, emptyList(), PhotoMode.AUTO, 12, now).size)
    }

    @Test
    fun independentDraftsAndExistingFillsCannotReplaceASimilarNeighbour() {
        val one = batch(pump, odo)
        val rows = one.photoFill(book)!!.entries(true, false)
        val original = rows.single()
        val together = book.copy(fills = book.fills + rows)
        assertTrue(together.unchangedStop(rows))
        assertFalse(together.copy(fills = listOf(original.copy(liters = 1.0))).unchangedStop(rows))
        assertFalse(book.unchangedStop(rows))
        val sameDay =
            listOf(
                original,
                original.copy(id = uuid(), stop = uuid()),
                original.copy(id = uuid(), stop = ""),
            )
        assertEquals(3, sameDay.visits().size)
        val separate =
            planPhotos(
                listOf(LocatedShot(b)),
                setOf(b),
                car.id,
                listOf(one),
                PhotoMode.PICKED,
                9,
                now,
            )
        assertNull(separate.single().extend)
    }

    @Test
    fun onlyCertainCompletedVisitsAutoSaveAndASelectionNeverDoes() {
        val prices =
            station.copy(
                id = "800",
                prices = listOf(Price("Gasolio", 2099, true), Price("HVO", 2060, true)),
                asOf = day,
            )
        val draft =
            batch(
                    pump,
                    second.copy(receipt = Receipt(quantity = 12.0, price = 2.06, total = 24.72)),
                    odo.copy(engine = Engine.OCR, alternatives = emptyList()),
                )
                .copy(stations = listOf(prices))
        val group = PhotoSet(listOf(a, b, c), listOf(prices), PhotoMatch.GPS)
        val run = PhotoRun(car.id, PhotoMode.AUTO, listOf(group), now, true, saveVerified = true)
        val entries = draft.verifiedRecovery(book, run)!!
        assertEquals(2, entries.size)
        assertEquals(1, entries.count { it.full })
        assertNull(draft.verifiedRecovery(book, run.copy(mode = PhotoMode.PICKED)))
        assertNull(draft.verifiedRecovery(book, run.copy(saveVerified = false)))
        assertNull(draft.verifiedRecovery(book.copy(fills = book.fills + entries), run))
        assertNull(
            draft.verifiedRecovery(book, run.copy(groups = listOf(group.copy(extend = draft.id))))
        )
        assertNull(
            draft
                .copy(hits = draft.hits.take(2) + odo.copy(alternatives = emptyList()))
                .verifiedRecovery(book, run)
        )
        assertNull(draft.copy(stations = listOf(station)).verifiedRecovery(book, run))
        assertNull(
            draft
                .copy(stations = listOf(prices.copy(prices = listOf(Price("Gasolio", 2099, true)))))
                .verifiedRecovery(book, run)
        )
    }

    @Test
    fun aThirdUnexplainedShotKeepsAnOtherwiseCompleteSinglePumpForReview() {
        val single = batch(pump, odo).copy(seen = listOf(1L, 2L), auto = true)
        val missing = single.copy(seen = listOf(1L, 2L, 3L))
        assertFalse(single.possibleMissedPump)
        assertTrue(missing.possibleMissedPump)
        assertTrue(ReviewReason.SCAN in missing.check(book).reasons)
        assertNull(missing.build(book))
        assertNotNull(missing.photoFill(book))
        assertFalse(missing.copy(hits = listOf(pump, second, odo)).possibleMissedPump)
    }
}
