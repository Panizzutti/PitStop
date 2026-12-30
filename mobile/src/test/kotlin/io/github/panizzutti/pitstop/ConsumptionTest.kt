package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.Fix
import io.github.panizzutti.pitstop.stops.GpsRecorder
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class ConsumptionTest {
    private val car = Vehicle("v", "Grandland", capacityL = 53.0)
    private val now = Instant.parse("2026-03-20T08:00:00Z").toEpochMilli()
    private val full = Fill("full", "v", "2026-03-20", 1000.0, 41.0, at = now)
    private val first =
        full.copy(id = "first", km = 500.0, at = now - 86400000, date = "2026-03-19")
    private val last = full.copy(liters = 30.0)

    private fun book(vararg f: Fill, drives: List<Drive> = emptyList()) =
        Book(vehicles = listOf(car), fills = f.toList(), drives = drives).checked().summary(car.id)

    private fun mark(km: Double, at: Long = now + 3600000, measured: Double? = null) =
        Drive(
            car = "v",
            source = "ODO",
            samples =
                listOf(
                    Reading(
                        at,
                        odometer = km,
                        measured = measured?.let { FuelMeter("full", 1, it) },
                    )
                ),
        )

    private fun trace(vararg samples: Reading, source: String = "BLE") =
        Drive(car = "v", source = source, samples = samples.toList())

    private fun assertNear(want: Double, got: Double?) =
        assertEquals(want, requireNotNull(got), .00001)

    @Test
    fun tankEntryWorksBeforeOrAfterAndRejectsImpossibleAmounts() {
        assertNear(27.5, tankLevelAfter(7.5, true, 20.0, 53.0))
        assertNear(27.5, tankLevelAfter(27.5, false, 20.0, 53.0))
        assertNear(20.0, tankLevelAfter(0.0, true, 20.0, 53.0))
        assertNear(
            7 * Units.US.liters,
            tankLevelAfter(2.0, true, 5 * Units.US.liters, 53.0, Units.US),
        )
        assertNull(tankLevelAfter(-1.0, true, 20.0, null))
        assertNull(tankLevelAfter(19.9, false, 20.0, null))
        assertNull(tankLevelAfter(34.0, true, 20.0, 53.0))
        assertNull(tankLevelAfter(Double.NaN, true, 2.0, 53.0))
        assertTrue(runCatching { book(full.copy(tankAfterL = 50.0)) }.isFailure)
        assertTrue(
            runCatching { book(full.copy(full = false, measure = "kg", tankAfterL = 50.0)) }
                .isFailure
        )
    }

    private val top =
        full.copy(
            id = "top",
            km = 1500.0,
            liters = 20.0,
            full = false,
            tankAfterL = 38.0,
            at = now + 1200000,
        )

    @Test
    fun recordedLevelCorrectsUseWithoutMovingRealFullOrLearningTwice() {
        val p = book(first, last, top).progress(car)
        assertNear(500.0, p.distance)
        assertNear(35.0, p.usedL)
        assertNear(38.0, p.remainingL)
        assertNear(15.0, p.neededL)
        assertEquals(FuelSource.TOP_UP, p.source)
        assertEquals(1, p.history.size)
        val later = book(first, last, top, drives = listOf(mark(1600.0))).progress(car)
        assertNear(41.0, later.usedL)
        assertNear(32.0, later.remainingL)
        assertNear(21.0, later.neededL)
        assertNear(6.3, blend(later.neededL!!)?.hvo)
        val more =
            top.copy(id = "more", km = 1600.0, liters = 8.0, tankAfterL = null, at = now + 3600000)
        val again = book(first, last, top, more).progress(car)
        assertNear(41.0, again.usedL)
        assertNear(40.0, again.remainingL)
        assertNear(13.0, again.neededL)
        val next = full.copy(id = "next", km = 1800.0, liters = 26.0, at = now + 7200000)
        val s = book(first, last, top, more, next)
        assertEquals(2, s.cycles.size)
        assertNear(54.0, s.cycles.last().volume)
        assertNear(0.0, s.progress(car).neededL)
        assertNull(s.progress(car).lastLevel)
        assertEquals(s.cycles, book(first, last, top.copy(tankAfterL = 37.0), more, next).cycles)
    }

    @Test
    fun standaloneReadingDoesNotCreateFullAndCannotCrossAMissedStop() {
        val p = book(top).progress(car)
        assertNull(p.full)
        assertNull(p.usedL)
        assertNull(p.distance)
        assertNear(38.0, p.remainingL)
        assertNear(15.0, p.neededL)
        val unknown = book(top).progress(car.copy(capacityL = null))
        assertNear(38.0, unknown.remainingL)
        assertNull(unknown.neededL)
        val drive = listOf(mark(1600.0))
        assertNull(book(top, drives = drive).progress(car).remainingL)
        val more = book(top, drives = drive).progress(car.copy(seedL100 = 5.0))
        assertNear(33.0, more.remainingL)
        assertNear(20.0, more.neededL)
        val newBase = book(full, top.copy(missed = true)).progress(car)
        assertTrue(newBase.gap)
        assertNear(38.0, newBase.remainingL)
        assertNull(newBase.usedL)
        val missing =
            top.copy(id = "gap", km = 1700.0, missed = true, tankAfterL = null, at = now + 3600000)
        val broken = book(full, top, missing).progress(car)
        assertTrue(broken.gap)
        assertNull(broken.neededL)
        assertNull(broken.remainingL)
        assertNull(book(full, top.copy(tank = 2)).progress(car).lastLevel)
    }

    @Test
    fun manualConsumptionAfterPartialOverridesLevelAndEarlierReadingDoesNot() {
        val prev = mark(1200.0, now + 600000, 14.0)
        val later = mark(1600.0, now + 3600000, 40.5)
        assertNear(35.0, book(full, top, drives = listOf(prev)).progress(car).usedL)
        val p = book(full, top, drives = listOf(prev, later)).progress(car)
        assertNear(40.5, p.usedL)
        assertNear(32.5, p.remainingL)
        assertNear(20.5, p.neededL)
        assertEquals(FuelSource.METER, p.source)
    }

    @Test
    fun twoStandaloneReadingsSupplyAnEstimateUntilTheNextFull() {
        val second =
            top.copy(
                id = "again",
                km = 1800.0,
                liters = 18.0,
                tankAfterL = 35.0,
                at = now + 2400000,
            )
        val s = book(top, second, drives = listOf(mark(1900.0)))
        val p = s.progress(car)
        assertNull(p.full)
        assertNull(p.usedL)
        assertTrue(p.history.isEmpty())
        assertNear(21.0, s.levelIntervals(car, 1).single().volume)
        assertNear(28.0, p.remainingL)
        assertNear(25.0, p.neededL)
        assertTrue(book(top, second.copy(missed = true)).levelIntervals(car, 1).isEmpty())
    }

    @Test
    fun newMixtureStoresOnlyOnePostFillReading() {
        fun generate(level: Double) =
            blendEntries(
                car,
                1,
                top.date,
                top.km,
                6.0,
                14.0,
                null,
                null,
                "",
                false,
                tankAfterL = level,
            )
        assertTrue(runCatching { generate(18.0) }.isFailure)
        val entries = generate(38.0)
        assertEquals(1, entries.count { it.tankAfterL != null })
        val p = book(full, *entries.reversed().toTypedArray()).progress(car)
        assertNear(35.0, p.usedL)
        assertNear(15.0, p.neededL)
    }

    @Test
    fun splitKeepsEveryCentilitreAndHonoursResidual() {
        assertEquals(Blend(40.0, 12.0, 28.0, 30.0, false), blend(40.0))
        val pump = blend(26.91)!!
        assertNear(8.07, pump.hvo)
        assertNear(18.84, pump.diesel)
        val mixed = blend(20.0, 30.0, 30.0, 0.0)!!
        assertNear(15.0, mixed.hvo)
        assertNear(5.0, mixed.diesel)
        val over = blend(5.0, 30.0, 30.0, 90.0)!!
        assertTrue(over.limited)
        assertNear(0.0, over.hvo)
        assertNear(27.0 / 35 * 100, over.achieved)
        assertTrue(blend(5.0, 30.0, 40.0, 0.0)!!.limited)
        assertNear(7.0, blend(7.0, 100.0)?.hvo)
        assertNear(7.0, blend(7.0, 0.0)?.diesel)
        assertNull(blend(1.0, 101.0))
        assertNull(blend(-4.0))
        assertNull(blend(Double.NaN))
        assertNull(blend(5.0, 30.0, Double.POSITIVE_INFINITY))
    }

    @Test
    fun oneMixedStopClosesOnceEvenInGallons() {
        val entries =
            blendEntries(
                car.copy(units = Units.US),
                1,
                "2026-03-21",
                1400.0,
                3.0,
                7.0,
                4.0,
                3.0,
                "Station",
                true,
            )
        assertEquals(listOf(false, true), entries.map { it.full })
        assertEquals(listOf("HVO", "Diesel"), entries.map { it.fuel })
        assertEquals(1, entries.map { it.stop }.distinct().size)
        val cycle = book(full, *entries.toTypedArray()).cycles.single()
        assertNear(10 * Units.US.liters, cycle.volume)
        assertEquals(3300L, cycle.cents)
    }

    @Test
    fun calculatingFromFullDoesNotResetOnTopUps() {
        val top = full.copy(id = "top", km = 1200.0, liters = 5.0, full = false, at = now + 1200000)
        val data = book(first, last, top, drives = listOf(mark(1400.0)))
        val p = data.progress(car)
        assertNear(400.0, p.distance)
        assertNear(24.0, p.usedL)
        assertNear(19.0, p.neededL)
        assertNear(5.7, blend(p.neededL!!)?.hvo)
        assertEquals(FuelSource.MODEL, p.source)
        val broken = book(last, top.copy(missed = true)).progress(car)
        assertTrue(broken.gap)
        assertNull(broken.neededL)
        assertNull(book(top).progress(car).distance)
        assertNull(book(last, top).progress(car).usedL)
        assertNear(12.0, book(last, top).progress(car.copy(seedL100 = 6.0)).usedL)
        val next =
            top.copy(id = "close", full = true, liters = 21.0, km = 1400.0, at = now + 4200000)
        val done = book(first, last, top, next, drives = listOf(mark(1400.0))).progress(car)
        assertNear(0.0, done.distance)
        assertNear(26.0, done.history.last().cycle.volume)
        assertNear(24.0, done.history.last().predictedL)
        assertNear(2.0, done.history.last().errorL)
        assertNear(6.25, done.rate)
        assertNull(done.history.first().predictedL)
        assertNear(0.0, done.usedL)
        assertNear(0.0, done.neededL)
    }

    @Test
    fun correctedHistoricalAmountsRecomputeOnlySubsequentPredictions() {
        val second = last.copy(id = "b", km = 1500.0, liters = 35.0, at = now + 4500000)
        val baseline = book(first, last, second).progress(car)
        val changed = book(first, last, second.copy(liters = 40.0)).progress(car)
        assertNear(30.0, baseline.history.last().predictedL)
        assertEquals(baseline.history.last().predictedL, changed.history.last().predictedL)
        assertTrue(changed.rate!! > baseline.rate!!)
        val gap = book(first, last, second.copy(missed = true)).progress(car)
        assertEquals(1, gap.history.size)
        assertNear(0.0, gap.distance)
        val other = book(first, last, second.copy(tank = 2)).progress(car)
        assertEquals(1, other.history.size)
        assertNear(6.0, other.rate)
        assertNear(500.0, other.distance)
    }

    @Test
    fun preferKnownConsumptionAndExtendItOnlyAcrossTheNewDistance() {
        val m = mark(1200.0, measured = 14.0)
        val data = book(first, last, drives = listOf(m))
        assertNear(14.0, data.progress(car).usedL)
        assertEquals(FuelSource.METER, data.progress(car).source)
        val later = data.progress(car, live = Reading(now + 5600000, odometer = 1300.0))
        assertNear(20.0, later.usedL)
        assertEquals(FuelSource.HYBRID, later.source)
        val next = last.copy(id = "next", km = 1250.0, at = now + 4600000)
        assertNear(0.0, book(first, last, next, drives = listOf(m)).progress(car).usedL)
    }

    @Test
    fun matchingLifetimePairsOverrideModelAndIgnoreRollback() {
        fun run(end: Lifetime, offset: Long = 0L): FuelProgress {
            val d =
                trace(
                    Reading(now + offset, odometer = 1000.0, lifetime = Lifetime(2000.0, 100.0)),
                    Reading(now + 8000000, odometer = 1150.0, lifetime = end),
                )
            return book(first, last, drives = listOf(d)).progress(car)
        }
        val p = run(Lifetime(2150.0, 110.35))
        assertEquals(FuelSource.COUNTER, p.source)
        assertNear(10.35, p.usedL)
        assertNear(9.0, run(Lifetime(2150.0, 13.4)).usedL)
        assertNear(9.0, run(Lifetime(6000.0, 112.0)).usedL)
        assertNear(9.0, run(Lifetime(2150.0, 110.0), 3700000L).usedL)
    }

    @Test
    fun lifetimeDistanceCanSubstituteForMissingOdometerAfterMatchingThePump() {
        fun calculate(km: Double): FuelProgress {
            val d =
                trace(
                    Reading(now, lifetime = Lifetime(km, 112.0)),
                    Reading(now + 5000000, lifetime = Lifetime(km + 80, 117.24)),
                )
            return book(first, last, drives = listOf(d)).progress(car)
        }
        val ok = calculate(1000.0)
        assertNear(80.0, ok.distance)
        assertNear(5.24, ok.usedL)
        assertEquals(FuelSource.COUNTER, ok.source)
        assertNear(0.0, calculate(500.0).distance)
        assertNear(0.0, calculate(1200.0).usedL)
    }

    @Test
    fun liveRateAndSpeedAreIntegratedWithoutBridgingGaps() {
        val counter = TripIntegrator()
        val a = counter.record(Reading(now, speed = 60.0, rate = 6.0))
        val b = counter.record(Reading(now + 15000, speed = 60.0, rate = 6.0))
        val c = counter.record(Reading(now + 30000, speed = 60.0, rate = 6.0))
        val d = trace(a, b)
        val s = book(first, last, drives = listOf(d))
        val live = s.progress(car, live = c, liveDrive = d.id)
        assertEquals(FuelSource.FLOW, live.source)
        assertNear(.5, live.distance)
        assertNear(.05, live.usedL)
        val missing = counter.record(Reading(now + 200000, speed = 60.0, rate = 6.0))
        assertNear(.5, missing.motion?.km)
        assertNear(.05, missing.motion?.liters)
        assertNear(.25, s.progress(car).distance)
        val corrected = book(first, last, drives = listOf(d, mark(1002.0))).progress(car)
        assertNear(2.0, corrected.distance)
        assertNear(.025 + 1.75 * .06, corrected.usedL)
    }

    @Test
    fun dayOnlyImportCanUseLaterTripMeterWithoutCountingTheMorningAgain() {
        val noStamp = last.copy(at = null)
        val morning =
            trace(Reading(now - 50_000, speed = 60.0), Reading(now - 40_000, speed = 60.0))
        val meter = mark(1030.0, now + 200_000, 2.4)
        val afternoon =
            trace(Reading(now + 300_000, speed = 60.0), Reading(now + 330_000, speed = 60.0))
        val p =
            book(first, noStamp, drives = listOf(morning, meter, afternoon))
                .progress(car, zone = ZoneOffset.UTC)
        assertNear(30.5, p.distance)
        assertNear(2.43, p.usedL)
        assertEquals(FuelSource.HYBRID, p.source)
    }

    @Test
    fun firstFillUsesAnObservedRateIfNoEarlierAverageExists() {
        val m = mark(1100.0, measured = 7.0)
        val p = book(last, drives = listOf(m, mark(1200.0, now + 8000000))).progress(car)
        assertNear(14.0, p.usedL)
        assertEquals(FuelSource.HYBRID, p.source)
        assertNull(p.rate)
        val partial = mark(1001.0, measured = 1.0)
        assertNull(
            book(last, drives = listOf(partial, mark(1100.0, now + 8000000))).progress(car).usedL
        )
    }

    @Test
    fun parkedGpsTimeIsNotProratedAcrossAFillOrAnOdometerUpdate() {
        val r = GpsRecorder()
        val saved = mutableListOf<Reading>()
        fun move(sec: Int, x: Double, speed: Float = 12f) {
            saved += r.push(Fix(now + 1000L * sec, 45.0 + x, 7.0, 3f, speed))
        }
        move(0, 0.0)
        move(5, .0005)
        move(10, .001)
        move(12, .001, 0f)
        move(26, .001, 0f)
        move(1200, .001, 0f)
        move(1205, .0015)
        move(1210, .002)
        saved += r.finish()
        assertTrue(r.finish().isEmpty())
        assertEquals(listOf(0L, 10L, 1200L, 1210L), saved.map { (it.at - now) / 1000 })
        val gps = trace(*saved.toTypedArray(), source = "GPS")
        val p = book(first, last.copy(at = now + 600_000), drives = listOf(gps)).progress(car)
        assertNear(.111195, p.distance)
        assertNear(.111195 * .06, p.usedL)
    }

    @Test
    fun neverAccumulateGpsAndObdTwiceAndHandleInterruptedDrive() {
        val gps =
            trace(
                Reading(now, motion = Motion()),
                Reading(now + 60000, motion = Motion(1.0)),
                source = "GPS",
            )
        val obd = trace(Reading(now + 30000, speed = 60.0), Reading(now + 60000, speed = 60.0))
        val s = book(first, last, drives = listOf(gps, obd))
        assertNear(1.0, s.progress(car).distance)
        assertNear(.06, s.progress(car).usedL)
        assertEquals(listOf(obd), s.drives)
        assertEquals(listOf(gps), s.checkpoints)
        val half = last.copy(at = now + 30000)
        assertNear(.5, book(first, half, drives = s.records).progress(car).distance)
        val correction = book(first, last, drives = s.records + mark(1005.0)).progress(car)
        assertNear(5.0, correction.distance)
    }
}
