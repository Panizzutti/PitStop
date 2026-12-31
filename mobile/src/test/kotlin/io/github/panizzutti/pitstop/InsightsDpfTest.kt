package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.insights.*
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class InsightsDpfTest {
    private val car = Vehicle("v", "Grandland")
    private val t = Instant.parse("2026-03-20T08:00:00Z").toEpochMilli()
    private val day = 86_400_000L

    private fun report(vararg drives: Drive): Insights {
        val log = Book(vehicles = listOf(car), drives = drives.toList()).checked()
        return insights(car, log.summary(car.id), zone = ZoneOffset.UTC)
    }

    private fun trip(start: Long, vararg readings: FilterReading) =
        Drive(
            car = car.id,
            source = "WIFI",
            samples =
                readings.mapIndexed { i, f ->
                    Reading(start + i * 15_000L, speed = 60.0, filter = f)
                },
        )

    private fun reset(start: Long, km: Double) =
        trip(
            start,
            *listOf(km - .25, km, .0, .25, .5).map { FilterReading(sinceKm = it) }.toTypedArray(),
        )

    @Test
    fun ecuMeanWithCounterAndNoCountdownDuringRegenerationOrPastInterval() {
        val value = FilterReading(sinceKm = 180.0, mean10Km = 420.0, averageKm = 385.0)
        fun check(f: FilterReading) = report(trip(t, f)).dpf!!
        val predicted = check(value)
        assertEquals(DpfBasis.ECU, predicted.basis)
        assertEquals(420.0, predicted.intervalKm!!, .0001)
        assertEquals(240.0, predicted.remainingKm!!, .0001)
        assertEquals(0, predicted.intervals)
        assertEquals(t, predicted.at)
        assertEquals(205.0, check(value.copy(mean10Km = 0.0)).remainingKm!!, .0001)
        assertNull(check(value.copy(sinceKm = 425.0)).remainingKm)
        assertNull(check(value.copy(sinceKm = 420.0)).remainingKm)
        val active = check(value.copy(running = true))
        assertTrue(active.running)
        assertNull(active.remainingKm)
        assertNull(check(value.copy(mean10Km = 0.0, averageKm = 65535.0)).remainingKm)
    }

    @Test
    fun threeStableResetsGiveMedianAndNoEventSpansTwoTrips() {
        val history = listOf(reset(t, 410.0), reset(t + day, 375.0), reset(t + 2 * day, 390.0))
        val current = trip(t + 3 * day, FilterReading(sinceKm = 143.0))
        val info = report(*(history + current).reversed().toTypedArray())
        val prediction = info.dpf!!
        assertEquals(DpfBasis.HISTORY, prediction.basis)
        assertEquals(3, prediction.intervals)
        assertEquals(390.0, prediction.intervalKm!!, .00001)
        assertEquals(247.0, prediction.remainingKm!!, .00001)
        assertEquals(3, info.trips.sumOf { it.regenerations })
        assertTrue(info.trips.all { it.dpfObserved })
        val insufficient = report(*(history.take(2) + current).toTypedArray()).dpf!!
        assertEquals(DpfBasis.NONE, insufficient.basis)
        assertNull(insufficient.remainingKm)
    }

    @Test
    fun duplicateSnapshotsCannotCreateAHistory() {
        val first = reset(t, 409.0)
        val duplicate = report(first, first.copy(id = "two"), first.copy(id = "three"))
        assertEquals(DpfBasis.NONE, duplicate.dpf!!.basis)
    }

    @Test
    fun scatteredOrConflictingIntervalsSuppressPrediction() {
        val first = reset(t, 280.0)
        val second = reset(t + day, 310.0)
        val third = reset(t + 2 * day, 710.0)
        val current = trip(t + 3 * day, FilterReading(sinceKm = 100.0, mean10Km = 670.0))
        val scattered = report(first, second, third).dpf!!
        assertNull(scattered.intervalKm)
        val conflicting = report(first, second, reset(t + 2 * day, 290.0), current).dpf!!
        assertEquals(DpfBasis.NONE, conflicting.basis)
        assertNull(conflicting.remainingKm)
    }

    @Test
    fun rejectDropsFromGlitchesGapsOrSingleLowSnapshot() {
        val high = FilterReading(sinceKm = 370.0, mean10Km = 400.0)
        val low = FilterReading(sinceKm = 0.0, mean10Km = 400.0)
        val glitch = trip(t, high, high, low, low, high)
        val incomplete = trip(t + day, high, high, low)
        val differentSession = trip(t + day * 2, low, low, low)
        val gap =
            reset(t + 3 * day, 410.0).let { drive ->
                drive.copy(
                    samples =
                        drive.samples.mapIndexed { i, s ->
                            if (i > 1) s.copy(at = s.at + 60_000) else s
                        }
                )
            }
        val trip = report(glitch, incomplete, differentSession, gap)
        assertEquals(0, trip.trips.sumOf { it.regenerations })
        assertNull(report(incomplete).dpf!!.remainingKm)
        assertNull(report(trip(t, low, high)).dpf!!.remainingKm)
        val request =
            FilterReading(requested = true, threshold = 90.0, sootG = 31.0, inletC = 650.0)
        val noCounter = report(trip(t, request, request.copy(sootG = .5)))
        assertNull(noCounter.dpf)
        assertFalse(noCounter.trips.single().dpfObserved)
    }

    @Test
    fun noCarryOverOfStaleCounterOrEarlierVehicleRecording() {
        val point = FilterReading(sinceKm = 128.0, mean10Km = 387.0)
        val other = FilterReading(pressureMbar = 32.0)
        assertNull(report(trip(t, point, other, other, other, other)).dpf)
        assertNull(report(trip(t, point), trip(t + day, other)).dpf)
        assertNull(report(trip(t, point.copy(sinceKm = 4096.0))).dpf)
    }
}
