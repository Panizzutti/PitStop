package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.insights.*
import io.github.panizzutti.pitstop.journal.*
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.stops.*
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class DriveContinuityTest {
    private val t = Instant.parse("2026-03-20T08:00:00Z").toEpochMilli()
    private val vehicle = Vehicle("grandland", "Grandland", seedL100 = 6.0)
    private val fill =
        Fill(
            car = vehicle.id,
            date = "2026-03-20",
            km = 20000.0,
            liters = 35.0,
            at = t,
            fuel = "Diesel",
        )

    private fun summary(vararg drives: Drive) =
        Book(
                vehicles = listOf(vehicle),
                fills = listOf(fill),
                drives = drives.toList(),
            )
            .checked()
            .summary(vehicle.id)

    private fun reports(vararg drives: Drive) =
        insights(vehicle, summary(*drives), zone = ZoneOffset.UTC)

    private fun gps(seconds: Int) =
        Drive(
            car = vehicle.id,
            source = "GPS",
            samples =
                (0..seconds step 15).map { seconds ->
                    Reading(t + seconds * 1000L, motion = Motion(seconds / 60.0))
                },
        )

    @Test
    fun aBriefObdConnectionShouldNotHideASubstantialManualGpsRecording() {
        val route = gps(1200)
        // Manual GPS is independent. A passenger tries OBD for 15 s before the end.
        val obd =
            Drive(
                car = vehicle.id,
                source = "BLE",
                samples =
                    listOf(
                        Reading(t + 1_185_000, speed = 60.0, rate = 3.6),
                        Reading(t + 1_200_000, speed = 60.0, rate = 3.6),
                    ),
            )
        val log = summary(route, obd)
        assertEquals(20.0, log.progress(vehicle, zone = ZoneOffset.UTC).distance!!, .0001)
        val trips = reports(route, obd).trips
        assertTrue(
            "Available replay durations = " + trips.map { it.drive.end - it.drive.start },
            trips.any { it.drive.start == route.start && it.drive.end == route.end },
        )
    }

    private fun wholeKilometerTrip(withSpeed: Boolean = false): Drive {
        val integrator = TripIntegrator()
        val recorder = DriveRecorder(vehicle.id, "BLE", false)
        for (i in 0..600) {
            // D49C has whole kilometre resolution. No speed PID, but flow and odometer work.
            val raw =
                Reading(
                    at = t + i * 1_000L,
                    speed = if (withSpeed) 60.0 else null,
                    odometer = 20_000.0 + i / 60,
                    rate = 3.6,
                )
            recorder.push(integrator.record(raw), emptyList())
        }
        recorder.finish()
        return recorder.drive!!
    }

    @Test
    fun wholeKmOdometerShouldNotTurnMovingTripIntoTenMinutesOfIdling() {
        val d = wholeKilometerTrip()
        val trip = reports(d).trips.single()
        assertEquals(10.0, trip.km!!, .0001)
        assertEquals(60.0, trip.averageKph!!, .0001)
    }

    @Test
    fun wholeKmOdometerWithFlowShouldNotChargeIdleOnTopOfModelWhileMoving() {
        val d = wholeKilometerTrip()
        val result = summary(d).progress(vehicle, zone = ZoneOffset.UTC)
        assertEquals(10.0, result.distance!!, .0001)
        assertEquals(.6, result.usedL!!, .02)
    }

    @Test
    fun continuousSpeedIsUnaffectedByWholeKilometreOdometer() {
        val d = wholeKilometerTrip(withSpeed = true)
        val result = summary(d).progress(vehicle, zone = ZoneOffset.UTC)
        assertEquals(10.0, result.distance!!, .0001)
        assertEquals(.6, result.usedL!!, .02)
        assertEquals(10.0, reports(d).trips.single().km!!, .0001)
    }

    @Test
    fun activeAndPreviousVehicleMomentsStayIsolated() {
        val saved = mutableMapOf<String, Moment>()
        val b = MomentBuffer { m, _ -> saved[m.id] = m }
        b.push("a", "s1", "trip1", Reading(t, speed = 20.0))
        assertEquals(Mark.OK, b.mark("a", "s1", t))
        b.push("b", "s2", "trip2", Reading(t + 500, speed = 50.0))
        assertEquals(Mark.NO_SIGNAL, b.mark("a", "s1", t + 500))
        assertEquals(Mark.OK, b.mark("b", "s2", t + 500))
        b.finish("s1")
        b.push("b", "s2", "trip2", Reading(t + 1000, speed = 55.0))
        b.finish("s2")
        assertEquals(listOf(20.0), saved.values.single { it.car == "a" }.points.map { it.speed })
        assertEquals(
            listOf(50.0, 55.0),
            saved.values.single { it.car == "b" }.points.map { it.speed },
        )
    }

    @Test
    fun sporadicDpfReadingsShouldNotDropAConfirmedRegenerationFromTheLab() {
        val trip =
            Drive(
                car = vehicle.id,
                source = "BLE",
                samples =
                    (0..40).map { i ->
                        val counter = if (i < 20) 370.0 + (i - 18) * .25 else (i - 20) * .25
                        Reading(
                            t + 60_000L + i * 15_000L,
                            speed = 60.0,
                            motion = Motion(i * .25),
                            filter = if (i % 2 == 0) FilterReading(sinceKm = counter) else null,
                        )
                    },
            )
        val next = fill.copy(id = "next", date = "2026-03-21", km = 20600.0, at = t + 86_400_000)
        val book =
            Book(vehicles = listOf(vehicle), fills = listOf(fill, next), drives = listOf(trip))
                .checked()
        val info = insights(vehicle, book.summary(vehicle.id), zone = ZoneOffset.UTC)
        assertEquals(1, info.trips.single().regenerations)
        val group = info.hvo.groups.single()
        assertEquals(1, group.regenerations)
        assertEquals(10.0, group.observedKm, .001)
        // The same 30s intervals count as observed for DPF, but as 0 km in HVO Lab.
        assertEquals(10.0, group.dpfObservedKm, .001)
    }

    @Test
    fun anOutageWithNoMotionSamplesMustNotOverrideValidGpsWithZero() {
        val integrator = TripIntegrator()
        val a = integrator.record(Reading(t, speed = 60.0))
        val b = integrator.record(Reading(t + 60_000, speed = 60.0))
        val obd = Drive(car = vehicle.id, source = "BT", samples = listOf(a, b))
        val trip = reports(obd, gps(60)).trips.single()
        assertEquals(1.0, trip.km!!, .0001)
        assertTrue(trip.gpsDistance)
    }

    @Test
    fun persistedTravelAfterLossOfSignalMustNotLookLikeACompleteTrip() {
        val integrator = TripIntegrator()
        val obd =
            Drive(
                car = vehicle.id,
                source = "BT",
                samples =
                    listOf(
                        integrator.record(Reading(t, speed = 60.0, rate = 3.6)),
                        integrator.record(Reading(t + 15_000, speed = 60.0, rate = 3.6)),
                        integrator.record(Reading(t + 150_000, speed = 60.0, rate = 3.6)),
                    ),
            )
        val trip = reports(obd).trips.single()
        assertEquals(.25, trip.km!!, .0001)
        assertTrue(trip.partial)
        assertNull(trip.averageKph)
    }

    @Test
    fun longDiscontinuitiesMustNotConfirmADpfReset() {
        val trip =
            Drive(
                car = vehicle.id,
                source = "BLE",
                samples =
                    listOf(370.0, 370.25, 0.0, .25, .50).mapIndexed { i, km ->
                        val pause = if (i >= 2) 46_000L else 0L
                        Reading(
                            t + i * 15_000L + pause,
                            speed = 60.0,
                            filter = FilterReading(sinceKm = km),
                        )
                    },
            )
        val report = reports(trip).trips.single()
        assertEquals(0, report.regenerations)
    }

    @Test
    fun afterAHardStopReplayingANewTripDoesNotReuseThePreviousDistance() {
        val recorder = GpsRecorder().apply { keepRoute = true }
        val points = mutableListOf<Reading>()
        fun point(seconds: Int, lat: Double, speed: Float) {
            points += recorder.push(Fix(t + seconds * 1_000L, lat, 9.0, 4f, speed))
        }
        point(0, 45.0, 0f)
        point(10, 45.001, 11f)
        point(25, 45.001, 0f)
        point(900, 45.1, 0f)
        point(910, 45.101, 11f)
        points += recorder.finish()
        val trace = recorder.drain(points.last().at)
        assertEquals(2, trace.segments().size)
        assertNull(trace.position(t + 120_000L))
        val trip = reports(Drive(car = vehicle.id, source = "GPS", samples = points)).trips.single()
        assertEquals(.22239, trip.km!!, .001)
        assertTrue(trip.partial)
    }

    @Test
    fun mechanicExportsKeepTheSameNeutralD52fLabelAsTheDashboard() {
        val reading = Reading(t, filter = FilterReading(ashPercent = 25.0))
        val moment = Moment("m", vehicle.id, null, t, listOf(reading)).csv()
        val telemetry =
            Fuelio.readingsCsv(
                summary(Drive(car = vehicle.id, source = "BLE", samples = listOf(reading)))
            )
        for (export in listOf(moment, telemetry)) {
            val header = export.lineSequence().first().lowercase()
            assertTrue(
                "The D52F index must not be labelled as proven ash or soot mass",
                "d52f" in header && "ash_pct" !in header && "ash_percent" !in header,
            )
        }
    }
}
