package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.insights.*
import io.github.panizzutti.pitstop.obd.*
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class TravelCoverageTest {
    private val t = Instant.parse("2026-03-20T08:00:00Z").toEpochMilli()
    private val utc = ZoneOffset.UTC
    // Deliberately different from the measured 6 L/100 km.
    private val car = Vehicle("grandland", "Grandland", seedL100 = 9.0)
    private val full = Fill("base", car.id, "2026-03-20", 20_000.0, 35.0, at = t, fuel = "Diesel")

    private fun summary(vararg drives: Drive) =
        Book(
                vehicles = listOf(car),
                fills = listOf(full),
                drives = drives.toList(),
            )
            .checked()
            .summary(car.id)

    private fun tenKm(speed: (Int) -> Double?): Drive {
        val integrator = TripIntegrator()
        val recorder = DriveRecorder(car.id, "BLE", false)
        for (i in 0..600) {
            val p =
                Reading(
                    t + i * 1_000L,
                    speed = speed(i),
                    odometer = full.km + i / 60,
                    rate = 3.6,
                )
            recorder.push(integrator.record(p), emptyList())
        }
        recorder.finish()
        return recorder.drive!!
    }

    private fun intermittent() = tenKm { if (it % 60 in 1..30) 60.0 else null }

    @Test
    fun mixingSpeedAndWholeKilometreStepsShouldNotCountTheSameRoadTwice() {
        val drive = intermittent()
        val replay = insights(car, summary(drive), zone = utc).trips.single()
        assertEquals(10.0, replay.km!!, .03)
        assertEquals(60.0, replay.averageKph!!, .2)
    }

    @Test
    fun intermittentSpeedWithUninterruptedFlowShouldNotForceAFullModelEstimate() {
        val progress = summary(intermittent()).progress(car, zone = utc)
        assertEquals(10.0, progress.distance!!, .001)
        assertEquals(
            "Source = ${progress.source}, motion = ${progress.flow}",
            .6,
            progress.usedL!!,
            .01,
        )
    }

    @Test
    fun sameRouteWithEitherSensorAloneUsesTheRealFlow() {
        for (speed in listOf(60.0, null)) {
            val drive = tenKm { speed }
            val progress = summary(drive).progress(car, zone = utc)
            assertEquals(10.0, progress.distance!!, .001)
            assertEquals(.6, progress.usedL!!, .01)
        }
    }

    @Test
    fun savedOdometerMustNotTurnAnUnmeteredBlackoutIntoMeasuredFuel() {
        val integrator = TripIntegrator()
        val drive =
            Drive(
                car = car.id,
                source = "BLE",
                samples =
                    listOf(
                        integrator.record(Reading(t, odometer = full.km, rate = 12.0)),
                        integrator.record(
                            Reading(t + 30_000, odometer = full.km + 1.0, rate = 12.0)
                        ),
                    ),
            )
        assertEquals(Motion(), drive.samples.last().motion)
        val p = summary(drive).progress(car, zone = utc)
        assertEquals(1.0, p.distance!!, .001)
        assertNotEquals(
            "Unobserved interval counted as ${p.usedL} L of flow",
            FuelSource.FLOW,
            p.source,
        )
        assertEquals(.09, p.usedL!!, .001)
    }

    @Test
    fun oneShortSpeedReadingMustNotHideTheOnlyCompleteGpsDistance() {
        val gps =
            Drive(
                car = car.id,
                source = "GPS",
                samples =
                    (0..40).map { i ->
                        Reading(t + i * 15_000L, motion = Motion(i * .25))
                    },
            )
        val integrator = TripIntegrator()
        // The adapter keeps reporting coolant. GPS fixes arrive every 15 s with no
        // speed field, so the 12 s live speed fallback cannot be used.
        val obd =
            Drive(
                car = car.id,
                source = "BLE",
                samples =
                    (0..40).map { i ->
                        integrator.record(
                            Reading(t + i * 15_000L, speed = 60.0.takeIf { i <= 1 }, coolant = 81.0)
                        )
                    },
            )
        val log = summary(obd, gps)
        val p = log.progress(car, zone = utc)
        assertEquals(10.0, p.distance!!, .001)
        val replays = insights(car, log, zone = utc).trips
        assertTrue("Trip distances = " + replays.map { it.km }, replays.any { it.km == 10.0 })
    }

    @Test
    fun gpsDistanceAndMeasuredFlowSurviveAnUnchangedOdometer() {
        assertGpsAndFlow(40, false)
    }

    @Test
    fun recordedGpsCanPairWithFuelFlowWhenNoSpeedOrOdometerIsAvailable() {
        assertGpsAndFlow(40, null)
    }

    @Test
    fun gpsAfterLastWholeKilometreDoesNotReplayTheEntireTrackTwice() {
        assertGpsAndFlow(43, true)
    }

    private fun assertGpsAndFlow(count: Int, advances: Boolean?) {
        val integration = TripIntegrator()
        val obd =
            Drive(
                car = car.id,
                source = "BLE",
                samples =
                    (0..count).map { i ->
                        integration.record(
                            Reading(
                                t + i * 15_000L,
                                rate = 3.6,
                                odometer = advances?.let { full.km + if (it) i / 4 else 0 },
                            )
                        )
                    },
            )
        val gps =
            Drive(
                car = car.id,
                source = "GPS",
                samples =
                    (0..count).map { i ->
                        Reading(t + i * 15_000L, motion = Motion(i * .25))
                    },
            )
        val log = summary(obd, gps)
        val p = log.progress(car, zone = utc)
        val trip = insights(car, log, zone = utc).trips.single()
        assertEquals("Dashboard distance", count * .25, p.distance!!, .0001)
        assertEquals("Dashboard fuel", count * .015, p.usedL!!, .0001)
        assertEquals("Replay distance", count * .25, trip.km!!, .0001)
        assertEquals("Replay fuel", count * .015, trip.liters!!, .0001)
        assertEquals(FuelSource.FLOW, trip.fuelSource)
        assertTrue(trip.gpsDistance)
    }

    @Test
    fun aFrozenFuelCounterMustNotZeroTenKmOfContinuousPositiveFlow() {
        val drive =
            Drive(
                car = car.id,
                source = "BLE",
                samples =
                    (0..40).map { i ->
                        val km = i * .25
                        Reading(
                            t + i * 15_000L,
                            odometer = full.km + km,
                            speed = 60.0,
                            rate = 3.6,
                            motion = Motion(km, km, km * .06),
                            lifetime = Lifetime(full.km + km, 1_200.0).takeIf { i % 2 == 0 },
                        )
                    },
            )
        val log = summary(drive)
        val replay = insights(car, log, zone = utc).trips.single()
        assertEquals(.6, replay.liters!!, .001)
        val p = log.progress(car, zone = utc)
        assertEquals("Dashboard source = ${p.source}", replay.liters, p.usedL!!, .001)
    }

    @Test
    fun twoManualMeterMarksAfterAPartialFillShouldUpdateTheKnownRemainingLevel() {
        val top =
            full.copy(
                id = "top",
                full = false,
                km = 20_100.0,
                at = t + 3_600_000L,
                liters = 10.0,
                tankAfterL = 30.0,
            )
        fun meter(hours: Int, liters: Double) =
            Drive(
                car = car.id,
                source = "ODO",
                samples =
                    listOf(
                        Reading(
                            t + hours * 3_600_000L + 60_000L,
                            odometer = full.km + hours * 100.0,
                            measured = FuelMeter(full.id, 1, liters),
                        )
                    ),
            )
        val log =
            Book(
                    vehicles = listOf(car),
                    fills = listOf(full, top),
                    drives = listOf(meter(1, 6.0), meter(2, 14.0)),
                )
                .checked()
                .summary(car.id)
        val p = log.progress(car, zone = utc)
        assertEquals(14.0, p.usedL!!, .001)
        assertEquals(30.0 - (14.0 - 6.0), p.remainingL!!, .001)
    }

    @Test
    fun firstKilometreShouldNotLosePositiveMeasuredFuelBeforeOdometerTicks() {
        val integrator = TripIntegrator()
        val drive =
            Drive(
                car = car.id,
                source = "BLE",
                samples =
                    (0..3).map { i ->
                        integrator.record(
                            Reading(t + i * 15_000L, speed = 60.0, odometer = full.km, rate = 3.6)
                        )
                    },
            )
        val p = summary(drive).progress(car, zone = utc)
        assertEquals(.045, drive.samples.last().motion!!.liters, .0001)
        assertEquals("Source = ${p.source}, motion = ${p.flow}", .045, p.usedL!!, .0001)
    }

    @Test
    fun cachedLifetimeBeforeTheNextPollCannotEraseLiveDistanceAndFuel() {
        // LivePoller reads 09 17 every 15 s, serving the same snapshot between polls.
        val integrator = TripIntegrator()
        val points =
            (0..10).map { i ->
                integrator.record(
                    Reading(
                        t + i * 1_000L,
                        speed = 60.0,
                        rate = 3.6,
                        lifetime = Lifetime(full.km, 1_200.0),
                    )
                )
            }
        val drive = Drive(car = car.id, source = "BLE", samples = listOf(points.first()))
        val p = summary(drive).progress(car, live = points.last(), liveDrive = drive.id, zone = utc)
        assertEquals("Source = ${p.source}, used L = ${p.usedL}", 10.0 / 60, p.distance!!, .0001)
        assertEquals(.010, p.usedL!!, .0001)
    }

    @Test
    fun aSingleEcuFuelReadingCannotBeAttributedInFullToTwoDifferentTanks() {
        val dual = car.copy(name = "Bi-fuel", fuel = "Petrol")
        val petrol = full.copy(fuel = "Petrol")
        val lpg = full.copy(id = "lpg", tank = 2, fuel = "LPG")
        val drive = tenKm { 60.0 }
        val log =
            Book(
                    vehicles = listOf(dual),
                    fills = listOf(petrol, lpg),
                    drives = listOf(drive),
                )
                .checked()
                .summary(car.id)
        val results = (1..2).map { log.progress(dual, tank = it, zone = utc) }
        val measured = results.filter { it.source == FuelSource.FLOW }.sumOf { it.usedL ?: 0.0 }
        val actual = drive.samples.last().motion!!.liters
        assertTrue("Measured $measured L for $actual L of ECU flow", measured <= actual + .001)
    }
}
