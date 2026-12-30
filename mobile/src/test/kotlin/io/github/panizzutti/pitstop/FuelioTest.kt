package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class FuelioTest {
    private val header =
        """
        |"## Vehicle"
        |Name,DistUnit,FuelUnit,ImportCSVDateFormat,Tank1Type,Tank1Capacity
        |Demo,0,0,yyyy-MM-dd,200,60.0
        |## Log
        |Data,Odo (km),Fuel (litres),Full,Price (optional),latitude (optional),longitude (optional),Notes (optional),Missed,TankNumber,FuelType,VolumePrice,StationID (optional),TankCalc
        |"""
            .trimMargin()
    private val sample =
        header +
            """
            |"2026-03-22 15:06",2000,22,1,39.6,0.0,0.0,,0,1,201,1.8,0,0
            |"2026-03-22 15:02",2000,8,1,16,0,0,HVO,0,1,220,2,0,0
            |"2026-03-14 08:03:21",1500,12,2,22,0,0,,0,1,201,1.833,0,42
            |"2026-03-01 17:20",1000,30,1,57,0,0,,0,1,201,1.9,0,0
            |"""
                .trimMargin()

    @Test
    fun publishedExampleMatchesTheGuide() {
        val raw = java.io.File("../docs/samples/fuelio.csv").readText()
        val m = Fuelio.parse(raw)
        val book = m.applyTo(Book())
        val s = book.summary(m.vehicle.id)
        assertEquals(4, s.fills.size)
        assertEquals(3, m.visits)
        assertEquals(76.0, s.fills.sumOf { it.liters }, .0001)
        assertEquals(14260L, s.fuelSpent)
        assertEquals(30.0, s.cycles.single().volume, .0001)
        val p = s.progress(m.vehicle)
        assertEquals(500.0, p.distance)
        assertEquals(42.0, p.usedL)
        assertEquals(28.0, p.remainingL)
        assertEquals(22.0, p.neededL)
        assertEquals(0 to 0, Fuelio.parse(raw).countNew(book, m.vehicle))
    }

    @Test
    fun androidTimestampsNumericFuelsAndPartialTank() {
        val m = Fuelio.parse(sample)
        assertTrue(m.rejected.isEmpty())
        assertEquals(4, m.fills.size)
        assertEquals(3, m.visits)
        assertEquals(60.0, m.vehicle.capacityL)
        assertEquals("Diesel", m.vehicle.fuel)
        assertEquals(mapOf(201 to "Diesel", 220 to "HVO"), m.fuelNames)
        assertTrue(m.fills.all { it.location.isEmpty() && it.stationId.isEmpty() })
        val s = m.applyTo(Book()).summary(m.vehicle.id)
        assertEquals(4, s.fills.count { it.at != null })
        assertEquals(2, s.fills.count { it.full })
        val partial = s.fills[1]
        assertEquals("2026-03-14", partial.date)
        assertEquals(
            LocalTime.of(8, 3, 21),
            Instant.ofEpochMilli(partial.at!!).atZone(ZoneId.systemDefault()).toLocalTime(),
        )
        assertEquals(42.0, partial.tankAfterL)
        assertFalse(partial.full)
        assertEquals("HVO", s.fills[2].fuel)
        assertTrue(s.fills[2].stop.isNotBlank())
        assertEquals(s.fills[2].stop, s.fills[3].stop)
        assertTrue(s.fills[3].full)
        val cycle = s.cycles.single()
        assertEquals(42.0, cycle.volume, .0001)
        assertEquals(1000.0, cycle.distance, .0001)
        assertEquals(7760L, cycle.cents)
        assertEquals(listOf(30.0, 12.0), s.levelIntervals(m.vehicle, 1).map { it.volume })
    }

    @Test
    fun mergeKeepsIdentityAndImportedValuesAcrossCsvAndRename() {
        val m = Fuelio.parse(sample).withFuelNames(mapOf(220 to "XTL", 201 to "B7"))
        val target = Vehicle(name = "Existing", fuel = "")
        val book = m.applyTo(Book(vehicles = listOf(target)), target)
        val car = book.vehicles.single()
        assertEquals("Existing", car.name)
        assertEquals("B7", car.fuel)
        assertEquals(60.0, car.capacityL)
        assertEquals(0 to 0, Fuelio.parse(sample).countNew(book, car))
        assertEquals(book, Fuelio.parse(sample).applyTo(book, car))
        val s = book.summary(car.id)
        val back = Fuelio.parse(Fuelio.export(car, s))
        assertEquals(car.capacityL, back.vehicle.capacityL)
        assertEquals(car.fuel, back.vehicle.fuel)
        assertEquals(3, back.visits)
        assertEquals(s.fills.map { it.fuel }, back.fills.asReversed().map { it.fuel })
        assertEquals(s.fills.map { it.tankAfterL }, back.fills.asReversed().map { it.tankAfterL })
        assertEquals(s.fills.map { it.at }, back.fills.asReversed().map { it.at })
        assertEquals(book, back.applyTo(book, car))
        val other = target.copy(capacityL = 75.0)
        assertEquals(75.0, m.applyTo(Book(), other).vehicles.single().capacityL)
    }

    @Test
    fun noGuessForUnknownCodeOrMissingLevelAndNoMergeAcrossStationsOrLongBreaks() {
        val m =
            Fuelio.parse(
                header +
                    """
                    |2026-03-17 01:15,999,10,2,22,0,0,,0,1,220,2.2,0,0
                    |2026-03-17 01:14,999,10,1,22,0,0,,0,1,201,2.2,3,0
                    |2026-03-17 03:00,999,8,2,12,0,0,,0,1,100,1.5,0,4
                    |2026-03-17,999,9,0,16,0,0,,0,1,100,1.777,0,22
                    |2026-03-18 25:60,1011,8,1,15,0,0,,0,1,201,1.875,0,0
                    |2026-02-30 09:00,1220,8,1,15,0,0,,0,1,201,1.875,0,0
                    |"""
                        .trimMargin()
            )
        assertEquals(4, m.visits)
        assertEquals(2, m.rejected.size)
        assertEquals(2, m.ignoredLevels.size)
        assertEquals("Fuelio 220", m.fills.first().fuel)
        assertNull(m.fills.last().at)
        assertTrue(m.fills.none { it.tankAfterL != null || it.stop.isNotEmpty() })
    }

    @Test
    fun measuredFirstHalfOfMixedStopDoesNotResetInterval() {
        val m =
            Fuelio.parse(
                sample.replace(
                    "2000,8,1,16,0,0,HVO,0,1,220,2,0,0",
                    "2000,8,2,16,0,0,HVO,0,1,220,2,0,38",
                )
            )
        val s = m.applyTo(Book()).summary(m.vehicle.id)
        assertEquals(38.0, s.fills[2].tankAfterL)
        assertEquals(42.0, s.cycles.single().volume, .00001)
        assertEquals(listOf(30.0, 12.0), s.levelIntervals(m.vehicle, 1).map { it.volume })
        assertNull(s.progress(m.vehicle).lastLevel)
    }

    @Test
    fun equalPriceProductsAreDistinctAndDieselAliasesMatchExistingEntry() {
        val m =
            Fuelio.parse(
                header +
                    """
                    |2026-03-19 10:11,1570,13,1,25,0,0,,0,1,201,1.923,0,0
                    |2026-03-19 10:12,1570,13,1,25,0,0,HVO,0,1,220,1.923,0,0
                    """
                        .trimMargin()
            )
        val car = m.vehicle
        assertEquals(2, m.fills.size)
        assertEquals(1, m.visits)
        val f = m.fills.first().copy(fuel = "Gasolio", fuelioType = null)
        val existing = Book(vehicles = listOf(car), fills = listOf(f))
        assertEquals(1 to 0, m.countNew(existing, car))
        assertEquals(2, m.applyTo(existing, car).fills.size)
        val renamed = m.withFuelNames(mapOf(220 to "Diesel"))
        assertEquals(0 to 0, renamed.countNew(m.applyTo(Book()), car))
    }

    @Test
    fun gallonsAndCapacityUseTheSameFactor() {
        val sample =
            header
                .replace("Demo,0,0", "Demo,1,1")
                .replace("200,60.0", "200,14")
                .replace("Odo (km)", "Odo (mi)")
                .replace("litres", "us gallons") + "2026-10-04T07:11,25,4,2,12,0,0,,0,1,201,3,0,9"
        val m = Fuelio.parse(sample)
        val c = m.vehicle
        assertEquals(Units.US, c.units)
        assertEquals(14 * Units.US.liters, c.capacityL!!, .00001)
        assertEquals(9 * Units.US.liters, m.fills.single().tankAfterL!!, .00001)
        val back = Fuelio.parse(Fuelio.export(c, m.applyTo(Book()).summary(c.id)))
        assertEquals(c.capacityL, back.vehicle.capacityL)
        assertEquals(m.fills.single().tankAfterL, back.fills.single().tankAfterL)
    }
}
