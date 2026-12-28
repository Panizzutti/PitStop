package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class AdaptiveStopTest {
    private val now = 12345L * DAY_MS
    private val station = Station("17", "Example", "Street", 44.0, 12.0)

    private fun fix(seconds: Int, meters: Double = 0.0, speed: Float? = 0f, accuracy: Float = 8f) =
        Fix(now + 1000L * seconds, 44.0 + meters / 111195, 12.0, accuracy, speed)

    private fun visit(seconds: Int, site: String = station.id, filled: Boolean = true) =
        Visit("car", site, now / DAY_MS, seconds, seconds * 3 / 4, 25, filled)

    private fun window(h: Habits = Habits()) =
        StopBatch(
            car = "car",
            started = now,
            date = "2026-03-10",
            stations = listOf(station),
            limit = 10,
            full = true,
            auto = true,
            timing = StopTiming.start(station.id, now, 13.0, h, 12_000),
        )

    private fun photo(at: Int, hit: PhotoHit?) = window().scanned(1, now + at * 1000L, hit)

    private val pump = PhotoHit(Receipt(quantity = 20.0, total = 41.98, price = 2.099))
    private val odo = PhotoHit(Receipt(odometer = 85394.0, distanceUnit = "km"), true)

    @Test
    fun arrivalsUseMovementHistoryAndLearnFromFalseStops() {
        val det = ArrivalDetector()
        fun arrive(f: Fix, h: Habits = Habits()) = det.observe(f, listOf(station), h)
        assertNull(arrive(fix(0, speed = 19f)))
        assertNull(arrive(fix(5, accuracy = 125f)))
        assertNull(arrive(fix(10, speed = null)))
        assertNull(arrive(fix(22, 16.0, speed = null)))
        assertNull(arrive(fix(34, 32.0, speed = null)))
        assertNull(arrive(fix(40, 0.0, speed = 8f)))
        assertNull(arrive(fix(50)))
        assertNull(arrive(fix(62, 3.0)))
        val arrival = requireNotNull(arrive(fix(75, 1.0)))
        assertEquals(now + 50_000, arrival.at)
        assertEquals(arrival.at + WINDOW, arrival.timing.deadline)
        assertNull(arrive(fix(900)))
        assertNull(arrive(fix(985, 300.0)))
        assertNull(arrive(fix(997, 350.0)))
        assertNull(arrive(fix(1010)))
        assertNotNull(arrive(fix(1032)))
        val h = Habits.from(List(3) { visit(35, filled = false) }, station.id)
        assertTrue(h.dwell > 45_000)
        det.reset()
        assertNull(arrive(fix(0), h))
        assertNull(arrive(fix(24), h))
        assertNotNull(arrive(fix(72), h))
    }

    @Test
    fun twoNearbyForecourtsDoNotRestartTheClockOrChooseAFuel() {
        val det = ArrivalDetector()
        val second = station.copy(id = "other", lat = station.lat + .00012)
        val a = fix(0, 4.0)
        val b = fix(21, 8.0)
        assertNull(det.observe(a, listOf(station, second), Habits()))
        val sites = det.candidates(b, listOf(second, station))
        assertEquals(listOf(station, second), sites)
        assertEquals(a.at, requireNotNull(det.observe(b, sites, Habits())).at)
        assertNull(window().copy(stations = sites).matchingStation())
    }

    @Test
    fun habitsDistinguishRegularStationsLongBreaksAndOneOutlier() {
        val short = listOf(visit(215), visit(270), visit(310), visit(4800))
        val longer = List(4) { visit(1910, "motorway") }
        val visits = short + longer
        val local = Habits.from(visits, station.id)
        val far = Habits.from(visits, "motorway")
        assertTrue(local.expected < 10 * 60_000)
        assertTrue(local.dwell < 20_000)
        assertTrue(far.expected > 35 * 60_000)
        assertEquals(4, local.localCount)
        assertEquals(8, Habits.from(visits, "unfamiliar").learned)
        assertEquals(WINDOW, Habits.from(emptyList(), station.id).expected)
        assertNotEquals(local.expected, Habits.from(listOf(visit(215)), station.id).expected)
        val det = ArrivalDetector()
        assertNull(det.observe(fix(0), listOf(station), local))
        assertNotNull(det.observe(fix(12), listOf(station), local))
        det.reset()
        assertNull(det.observe(fix(0, 100.0), listOf(station), local))
        assertNull(det.observe(fix(12, 101.0), listOf(station), local))
        assertNotNull(det.observe(fix(35, 99.0), listOf(station), local))
    }

    @Test
    fun aLongBreakAfterThePhotosIsDifferentFromALongQueueBeforeThem() {
        val early = List(4) { visit(2400).copy(photoDelay = 120) }
        val late = List(4) { visit(2400).copy(photoDelay = 2350) }
        assertTrue(Habits.from(early, station.id).expected < 10 * 60_000)
        assertTrue(Habits.from(late, station.id).expected > 40 * 60_000)
    }

    @Test
    fun maxPhotosEndsTheWindowEvenWhenNothingWasRecognized() {
        var waiting =
            window().copy(limit = 2).scanned(1, now + 35_000, null).scanned(2, now + 45_000, null)
        for (i in 60..2400 step 12) waiting = waiting.observe(fix(i))
        assertEquals(now + WINDOW, waiting.end)
    }

    @Test
    fun departureIsConfirmedAndLateGalleryFilesMustBeTakenAtTheStop() {
        val start = window()
        val unsure = start.observe(fix(75, 220.0, 13f))
        assertEquals(start.end, unsure.end)
        assertNull(unsure.timing?.departure)
        val leaving = unsure.observe(fix(90, 440.0, 17f))
        assertEquals(now + 75_000, leaving.timing?.departure)
        assertEquals(now + 75_000, leaving.photoEnd)
        assertTrue(leaving.end in now + 130_000..now + 240_000)
        assertEquals(leaving, leaving.observe(fix(100, 490.0, 17f)))
        assertEquals(leaving, leaving.observe(fix(1400)))
        val restored = codec.decodeFromString<StopBatch>(codec.encodeToString(leaving))
        assertEquals(leaving.end, restored.end)
        assertEquals(leaving.photoEnd, restored.photoEnd)
        assertEquals(75, restored.visit(now + 200_000)?.duration)
        assertFalse(restored.visit(now + 200_000)!!.filled)
    }

    @Test
    fun gpsJumpsAndReturningToThePumpDoNotEndOrSplitTheStop() {
        val original = window()
        assertEquals(original, original.observe(fix(45, 500.0, 12f, 95f)))
        val first = original.observe(fix(45, 270.0))
        assertEquals(first, first.observe(fix(43, 290.0)))
        val recovered = first.observe(fix(60, 0.0))
        assertNull(recovered.timing!!.outsideAt)
        assertEquals(recovered.end, recovered.photoEnd)
        val driven = recovered.observe(fix(75, 180.0)).observe(fix(90, 300.0))
        val back = driven.observe(fix(125, 17.0))
        assertNull(back.timing!!.departure)
        assertEquals(now + WINDOW, back.end)
        assertEquals(original.id, back.id)
        assertNull(first.timing!!.settle(now + 240_000).outsideAt)
    }

    @Test
    fun longStationaryBreakExtendsForLatePhotosButDoesNotFollowTheCarForever() {
        var waiting = window()
        for (i in 12..2450 step 12) waiting = waiting.observe(fix(i))
        assertTrue(waiting.end > now + 2450_000)
        assertTrue(waiting.timing!!.extended)
        val a = waiting.scanned(1, now + 2460_000, pump)
        val b = a.scanned(2, now + 2470_000, odo)
        val c =
            b.scanned(
                3,
                now + 2510_000,
                pump.copy(receipt = pump.receipt.copy(price = 2.079, total = 41.58)),
            )
        assertEquals(2, c.purchases.size)
        assertEquals(2510, c.visit(now + 2700_000, station.id)!!.photoDelay)
        assertTrue(c.end >= now + 2510_000 + c.timing!!.quiet)
        for (i in 2460..8000 step 12) waiting = waiting.observe(fix(i))
        assertEquals(now + MAX_AUTO, waiting.end)
        // Missing GPS or an isolated picture never starts an indefinite timer.
        assertEquals(now + WINDOW, window().end)
        assertEquals(now + WINDOW, photo(1195, null).end)
        assertTrue(photo(1195, pump).end > now + WINDOW)
        assertEquals(now + WINDOW, photo(1201, pump).end)
    }

    @Test
    fun reviewAndExplicitExtensionsRemainUnderDriverControl() {
        val active = window().scanned(1, now + 180_000, pump)
        assertNull(active.visit(now + 400_000))
        assertTrue(active.visit(now + 400_000, station.id)!!.filled)
        assertNull(
            active
                .copy(timing = active.timing!!.copy(remember = false))
                .visit(now + 400_000, station.id)
        )
        val leaving = active.observe(fix(240, 200.0)).observe(fix(260, 300.0))
        val longer = leaving.extend()
        assertEquals(leaving.end + 600_000, longer.end)
        assertEquals(longer.end, longer.photoEnd)
        val fixed = active.copy(timing = null)
        assertEquals(now + WINDOW, fixed.observe(fix(390, 400.0)).observe(fix(420, 650.0)).end)
        assertNull(fixed.visit(now + WINDOW, station.id))
        var manual = fixed
        repeat(30) { manual = manual.extend() }
        assertEquals(now + MAX_MANUAL, manual.end)
    }

    @Test
    fun localMemoryIsBoundedPerCarAndContainsNoCoordinatesOrImages() {
        var rows = listOf(visit(150).copy(car = "two"), visit(876).copy(day = now / DAY_MS - 90))
        repeat(90) { rows = rows.remember(visit(100 + it), now) }
        assertEquals(48, rows.recent("car", now).size)
        assertEquals(189, rows.recent("car", now).first().duration)
        assertEquals(1, rows.recent("two", now).size)
        assertTrue(rows.recent("car", now + 91 * DAY_MS).isEmpty())
        val json = codec.encodeToString(rows)
        for (key in
            listOf(
                "lat",
                "lon",
                "images",
                "stationName",
                "receipt",
                "address",
                "mediaId",
            )) assertFalse(json.contains("\"$key\""))
    }
}
