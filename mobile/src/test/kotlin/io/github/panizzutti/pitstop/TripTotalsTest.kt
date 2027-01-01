package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class TripTotalsTest {
    private val zone = ZoneId.of("Europe/Rome")
    private val midnight = LocalDate.of(2026, 3, 29).atStartOfDay(zone).toInstant().toEpochMilli()
    private val now = midnight + 8 * 3_600_000L
    private val car = Vehicle("v", "Demo car")

    private fun summary(vararg d: Drive) =
        Book(vehicles = listOf(car), drives = d.toList()).summary(car.id)

    private fun leg(
        at: Long,
        km: Double,
        liters: Double? = null,
        source: String = "BT",
        dt: Long = 15_000L,
    ) =
        Drive(
            car = car.id,
            source = source,
            samples =
                listOf(
                    Reading(at, motion = Motion()),
                    Reading(
                        at + dt,
                        motion = Motion(km, if (liters == null) 0.0 else km, liters ?: 0.0),
                    ),
                ),
        )

    private fun amount(expected: Double, v: Burn) = assertEquals(expected, v.liters!!, .000001)

    @Test
    fun startsAtLocalMidnightWithoutResettingAnOvernightTrip() {
        val d = leg(midnight - 10_000, .4, .024, dt = 20_000)
        val counts = summary(d).tripTotals(now, 8.0, zone = zone)
        amount(.024, counts.trip)
        amount(.012, counts.today)
        assertFalse(counts.today.estimated)
        val tomorrow = midnight + 23 * 3_600_000L // First day of daylight saving in Rome
        val after = summary(d).tripTotals(tomorrow, 8.0, zone = zone)
        assertNull(after.today.liters)
        amount(.024, after.trip)
    }

    @Test
    fun overlapsUseObdOnlyOnceAndEstimateJustTheMissingStretch() {
        val p = now - 30_000
        val obd = leg(p, .3, .03)
        val gps = leg(p, .6, source = "GPS", dt = 30_000)
        val previous = leg(now - 120_000L, .2, .04)
        val log =
            summary(
                previous,
                gps,
                obd,
                obd.copy(id = "other"),
                leg(now, .2, .11),
                previous.copy(id = "otherCar", car = "outside"),
            )
        val totals = log.tripTotals(now, 5.0, zone = zone)
        amount(.045, totals.trip)
        amount(.085, totals.today)
        assertTrue(totals.trip.estimated)
        assertEquals(.3, totals.today.estimatedKm, .00001)
        assertEquals(.07, totals.today.measuredL, .00001)
        val uncertain = log.tripTotals(now, null, zone = zone)
        amount(.07, uncertain.today)
        assertTrue(uncertain.today.partial)
        assertFalse(uncertain.today.estimated)
    }

    @Test
    fun inProgressObdAndGpsAreIncludedOnlyOnceBeforeAndAfterPersistence() {
        val past = leg(now - 100_000, .25, .04)
        val obd = leg(now - 30_000, .3, .02)
        val live = Reading(now, motion = Motion(.6, .6, .05))
        val gps = leg(now - 30_000, .6, source = "GPS", dt = 30_000)
        val active = CurrentRecording(obd.start, obd, live, gps.samples)
        for (log in listOf(summary(past), summary(past, obd, gps))) {
            val result = log.tripTotals(now, 7.0, active, zone)
            amount(.05, result.trip)
            amount(.09, result.today)
            assertFalse(result.trip.estimated)
        }
        val replay =
            summary(past, obd.copy(samples = obd.samples + live), gps)
                .tripTotals(now, 7.0, zone = zone)
        amount(.05, replay.trip)
        amount(.09, replay.today)
    }

    @Test
    fun gpsOnlyAndMissingAverageDoNotInventIdleFuel() {
        val gps = leg(now - 15_000, .3, source = "GPS")
        val current = CurrentRecording(gps.start, gps = gps.samples)
        val log = summary()
        val estimated = log.tripTotals(now, 6.0, current, zone)
        amount(.018, estimated.today)
        assertTrue(estimated.today.estimated)
        assertNull(log.tripTotals(now, null, current, zone).trip.liters)
        assertNull(log.tripTotals(now, 5.0, zone = zone).today.liters)
        val idling =
            Drive(
                car = car.id,
                source = "BLE",
                samples = listOf(Reading(now - 10_000, rate = 1.8), Reading(now, rate = 1.8)),
            )
        val measured = summary(idling).tripTotals(now, 9.0, zone = zone)
        amount(.005, measured.today)
        assertEquals(0.0, measured.today.km, .000001)
        assertFalse(measured.today.estimated)
        val outage =
            idling.copy(
                samples = listOf(Reading(now - 600_000, rate = 1.8), Reading(now, rate = 1.8))
            )
        assertNull(summary(outage).tripTotals(now, 9.0, zone = zone).today.liters)
    }

    @Test
    fun counterResetAndOdometerCheckpointsDoNotAddFuel() {
        val obd = leg(now - 20_000, .4, dt = 20_000)
        val a = obd.samples.first().copy(lifetime = Lifetime(42.0, 4.0))
        val b = obd.samples.last().copy(lifetime = Lifetime(42.4, 4.03))
        val d = obd.copy(samples = listOf(a, b))
        val mark =
            Drive(
                car = car.id,
                source = "ODO",
                samples =
                    listOf(
                        Reading(now, odometer = 12345.0, measured = FuelMeter("filled", 1, 19.5))
                    ),
            )
        amount(.03, summary(d, mark).tripTotals(now, 6.0, zone = zone).today)
        val reset = d.copy(samples = listOf(a, b.copy(lifetime = Lifetime(.4, .1))))
        val total = summary(reset).tripTotals(now, 6.0, zone = zone).today
        amount(.024, total)
        assertTrue(total.estimated)
    }

    @Test
    fun consecutiveRecorderChunksAndAnEarlierDayStaySeparate() {
        val earlier = leg(midnight - 100_000, .1, .2)
        val first = leg(now - 30_000, .4, .023)
        val second = leg(now - 15_000, .3, .017)
        val result = summary(second, earlier, first).tripTotals(now, 6.0, zone = zone)
        amount(.04, result.trip)
        amount(.04, result.today)
    }
}
