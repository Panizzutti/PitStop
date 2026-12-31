package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.insights.*
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class InsightsTest {
    private val car = Vehicle("v", "Grandland")
    private val t = Instant.parse("2026-03-20T08:00:00Z").toEpochMilli()
    private val day = 86_400_000L
    private val full = Fill("a", "v", "2026-03-20", 1000.0, 40.0, at = t, fuel = "Diesel")
    private val next =
        full.copy(id = "b", date = "2026-03-21", km = 1500.0, liters = 30.0, at = t + day)

    private fun report(
        vararg drives: Drive,
        fills: List<Fill> = emptyList(),
        seed: Double? = null,
    ): Insights {
        val c = car.copy(seedL100 = seed)
        val book = Book(vehicles = listOf(c), fills = fills, drives = drives.toList()).checked()
        return insights(c, book.summary(c.id), zone = ZoneOffset.UTC)
    }

    private fun session(vararg samples: Reading, source: String = "BLE") =
        Drive(car = car.id, source = source, samples = samples.toList())

    private fun moving(
        start: Long,
        km: Double = 10.0,
        l100: Double = 6.0,
        coolant: Double = 88.0,
        volts: Double = 13.9,
        source: String = "BLE",
    ) =
        Drive(
            car = car.id,
            source = source,
            samples =
                (0..40).map { i ->
                    val d = km * i / 40
                    val at = start + i * 15_000L
                    if (source == "GPS") Reading(at, motion = Motion(d))
                    else
                        Reading(
                            at,
                            motion = Motion(d, d, d * l100 / 100),
                            coolant = coolant,
                            volts = volts,
                        )
                },
        )

    private fun near(expected: Double, actual: Double?) =
        assertEquals(expected, requireNotNull(actual), .00001)

    @Test
    fun emptySinglePointManualAndDifferentVehicle() {
        val other = moving(t).copy(car = "other")
        val one = session(Reading(t, odometer = 1.0))
        val mark = session(Reading(t, odometer = 1.0), source = "ODO")
        val info =
            insights(
                car,
                Summary(
                    listOf(full, next).map { it.copy(car = "other") },
                    emptyList(),
                    listOf(one, mark, other),
                ),
            )
        assertTrue(info.trips.isEmpty())
        assertTrue(info.trends.isEmpty())
        assertNull(info.dpf)
        assertTrue(info.hvo.groups.isEmpty())
    }

    @Test
    fun motionIsRelativeToChunkAndCalculationsUseMetricStorage() {
        val chunk =
            session(
                Reading(t, motion = Motion(120.0, 110.0, 6.0)),
                Reading(t + 300_000, motion = Motion(125.0, 115.0, 6.25)),
            )
        val trip = report(chunk).trips.single()
        near(5.0, trip.km)
        near(.25, trip.liters)
        near(5.0, trip.l100)
        near(20.0, trip.kmPerLiter)
        near(60.0, trip.averageKph)
        assertEquals(FuelSource.FLOW, trip.fuelSource)
        assertNull(trip.baselineL100)
        assertNull(trip.changePercent)
        assertFalse(trip.dpfObserved)
    }

    @Test
    fun idleAndMissingDistanceAreDistinctAndGapsDoNotInventTravel() {
        val idle =
            session(
                Reading(t, speed = 0.0, rate = 1.2),
                Reading(t + 30_000, speed = 0.0, rate = 1.2),
            )
        val gap =
            session(
                Reading(t + 60_000, speed = 60.0, rate = 2.0),
                Reading(t + 600_000, speed = 60.0, rate = 2.0),
            )
        val (empty, stopped) = report(idle, gap, seed = 6.0).trips
        assertNull(empty.km)
        assertNull(empty.liters)
        assertEquals(FuelSource.UNKNOWN, empty.fuelSource)
        near(0.0, stopped.km)
        near(.01, stopped.liters)
        assertNull(stopped.l100)
        assertNull(stopped.kmPerLiter)
    }

    @Test
    fun legacyPairsAreIntegratedOnlyWithMatchingInputsAndTimestamps() {
        val legacy =
            session(
                Reading(t, speed = 24.0, rate = 1.0),
                Reading(t + 30_000, speed = 48.0, rate = 3.0),
            )
        val trip = report(legacy).trips.single()
        near(.3, trip.km)
        near(2.0 / 120, trip.liters)
        val impossible =
            session(Reading(t, motion = Motion()), Reading(t + 15_000, motion = Motion(18.0)))
        assertNull(report(impossible).trips.single().km)
    }

    @Test
    fun partialFlowNeedsAPriorWithoutRetroactiveLearning() {
        fun hybrid(at: Long) =
            session(
                Reading(at, motion = Motion()),
                Reading(at + 600_000, motion = Motion(10.0, 4.0, .2)),
            )
        val before = hybrid(t + 1_000)
        val after = hybrid(next.at!! + 1_000)
        val (recent, original) = report(before, after, fills = listOf(full, next)).trips
        assertEquals(FuelSource.HYBRID, recent.fuelSource)
        near(.56, recent.liters)
        assertEquals(FuelSource.UNKNOWN, original.fuelSource)
        assertNull(original.liters)
        val seeded = report(before, seed = 8.0).trips.single()
        near(.68, seeded.liters)
        val noTime = report(after, fills = listOf(full, next.copy(at = null))).trips.single()
        assertNull(noTime.liters)
        val two =
            report(after, fills = listOf(full, next, next.copy(id = "x", tank = 2)), seed = 8.0)
        assertNull(two.trips.single().liters)
    }

    @Test
    fun counterRequiresMatchingCoverageNoRollbackAndNoDuplicateFlow() {
        fun lifetime(mid: Double, km: Double) =
            session(
                Reading(t, lifetime = Lifetime(1200.0, 500.0), motion = Motion()),
                Reading(
                    t + 300_000,
                    lifetime = Lifetime(1205.0, mid),
                    motion = Motion(5.0, 5.0, .3),
                ),
                Reading(
                    t + 600_000,
                    lifetime = Lifetime(km, 500.7),
                    motion = Motion(10.0, 10.0, .6),
                ),
            )
        val counter = report(lifetime(500.3, 1210.0)).trips.single()
        assertEquals(FuelSource.COUNTER, counter.fuelSource)
        near(.7, counter.liters)
        for (drive in listOf(lifetime(499.9, 1210.0), lifetime(500.3, 1220.0))) {
            val fallback = report(drive).trips.single()
            assertEquals(FuelSource.FLOW, fallback.fuelSource)
            near(.6, fallback.liters)
        }
    }

    @Test
    fun gpsIsPairedByActualOverlapAndNeverAddedTwice() {
        val gps = moving(t, source = "GPS")
        val obd = moving(t + 60_000)
        val separate = moving(t + 660_000, source = "GPS")
        val info = report(separate, obd, gps, seed = 7.0)
        val (last, first) = info.trips
        assertEquals(2, info.trips.size)
        assertEquals(separate, last.drive)
        assertTrue(last.gpsDistance)
        assertFalse(last.partial)
        assertNull(last.linkedGps)
        near(.7, last.liters)
        assertEquals(FuelSource.MODEL, last.fuelSource)
        assertEquals(gps, first.linkedGps)
        assertFalse(first.gpsDistance)
        assertFalse(first.partial)
        near(10.0, first.km)
        near(.6, first.liters)
        val noSpeed = session(Reading(t + 60_000, rpm = 900.0), Reading(t + 540_000, rpm = 950.0))
        val fallback = report(noSpeed, gps).trips.single()
        near(8.0, fallback.km)
        assertTrue(fallback.gpsDistance)
        assertFalse(fallback.partial)
        near(60.0, fallback.averageKph)
        val short = gps.copy(id = "short", samples = gps.samples.take(10))
        assertEquals(gps, report(short, gps, obd).trips.single().linkedGps)
    }

    @Test
    fun incompleteDistanceIsFlaggedAndCannotTrainTheBaseline() {
        val noSpeed = session(Reading(t, rpm = 900.0), Reading(t + 900_000, rpm = 950.0))
        val withGps = report(noSpeed, moving(t, source = "GPS"), seed = 6.0).trips.single()
        near(10.0, withGps.km)
        assertTrue(withGps.gpsDistance)
        assertTrue(withGps.partial)
        assertNull(withGps.averageKph)
        val first = moving(t)
        val broken = first.copy(samples = first.samples + Reading(t + 900_000, rpm = 1000.0))
        val history =
            (0..2).map { dayIndex ->
                broken.copy(
                    id = "broken$dayIndex",
                    samples = broken.samples.map { it.copy(at = it.at + dayIndex * day) },
                )
            }
        val trips = report(*(history + moving(t + 3 * day)).toTypedArray()).trips
        assertTrue(trips.drop(1).all { it.partial && !it.gpsDistance })
        assertNull(trips.first().baselineL100)
    }

    @Test
    fun odometerCanBridgeAGapButFuelFlowCannot() {
        val bridged =
            session(
                Reading(t, odometer = 5230.0, rate = 3.0),
                Reading(t + 600_000, odometer = 5240.0, rate = 3.0),
            )
        val unknown = report(bridged).trips.single()
        near(10.0, unknown.km)
        assertNull(unknown.liters)
        val modeled = report(bridged, seed = 6.5).trips.single()
        near(.65, modeled.liters)
        assertEquals(FuelSource.MODEL, modeled.fuelSource)
        val rollback =
            session(
                bridged.samples.first(),
                Reading(t + 300_000, odometer = 5180.0),
                bridged.samples.last(),
            )
        assertNull(report(rollback).trips.single().km)
    }

    @Test
    fun baselineNeverTrainsOnFutureDataEstimatesOrDifferentUsage() {
        val regular = (0..2).map { moving(t + it * day, l100 = listOf(5.0, 5.5, 6.0)[it]) }
        val gps = moving(t + 3 * day, source = "GPS")
        val slower = moving(t + 4 * day, km = 5.0, l100 = 4.0)
        val latest = moving(t + 5 * day, l100 = 4.4)
        val info = report(*(regular + gps + slower + latest).toTypedArray(), seed = 3.0)
        val trip = info.trips.first()
        near(5.5, trip.baselineL100)
        near(-20.0, trip.changePercent)
        assertEquals(3, trip.comparisonCount)
        assertTrue(info.trips.drop(1).all { it.baselineL100 == null })
        assertTrue(info.trends.isEmpty())
    }

    @Test
    fun trendsRequireSustainedChangesAndIgnoreSingleSpikes() {
        val history = (0..4).map { moving(t + it * day) }
        val latest =
            (5..7).map {
                moving(
                    t + it * day,
                    l100 = 7.0,
                    coolant = 95.0,
                    volts = if (it == 7) 11.0 else 13.9,
                )
            }
        val trends = report(*(history + latest).toTypedArray()).trends.associateBy { it.metric }
        assertEquals(3, trends.size)
        val fuel = trends.getValue(Metric.CONSUMPTION)
        near(7.0, fuel.recent)
        near(6.0, fuel.usual)
        assertEquals(8, fuel.samples)
        assertTrue(fuel.notable)
        assertTrue(trends.getValue(Metric.COOLANT).notable)
        assertFalse(trends.getValue(Metric.VOLTAGE).notable)
    }
}
