package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import org.junit.Assert.*
import org.junit.Test

class ImportTankLevelTest {
    private val header =
        """
        |## Vehicle
        |Name,Tank1Type,ImportCSVDateFormat
        |Grandland,200,yyyy-MM-dd
        |## Log
        |Data,Odo (km),Fuel (litres),Full,Price (optional),FuelType,Notes (optional),TankCalc
        |2026-03-10 09:00,1000,40,1,72,201,,0
        |"""
            .trimMargin()

    @Test
    fun completingAMixedVisitCannotResurrectALevelThePreviewRejected() {
        val firstCsv = header + "2026-03-15 09:03,1500,21,2,37.80,201,,24"
        val garage = Fuelio.parse(firstCsv).applyTo(Book())
        val vehicle = garage.vehicles.single()
        assertEquals(24.0, garage.fills.last().tankAfterL)
        val both = Fuelio.parse(firstCsv + "\n2026-03-15 09:00,1500,9,0,18,220,HVO,0")
        assertEquals(listOf(7), both.ignoredLevels)
        assertTrue(both.fills.all { it.tankAfterL == null })
        val result = both.applyTo(garage, vehicle)
        assertEquals(3, result.fills.size)
        assertNull(result.summary(vehicle.id).progress(vehicle).lastLevel)
    }

    @Test
    fun targetCapacityStillAppliesWhenTheFuelioFileHasNoCapacity() {
        val target = Vehicle("v1", "Grandland", capacityL = 53.0)
        val garage = Book(vehicles = listOf(target))
        val incoming = Fuelio.parse(header + "2026-03-15 09:03,1500,21,2,37.80,201,,62")
        val merged = incoming.applyTo(garage, target)
        assertEquals(2, merged.fills.size)
        assertEquals(53.0, merged.vehicles.single().capacityL)
        assertNull(merged.fills.last().tankAfterL)
    }

    @Test
    fun targetCapacityMustNotErasePlausibleLevels() {
        val target = Vehicle("v1", "Grandland", capacityL = 53.0)
        val garage = Book(vehicles = listOf(target))
        val incoming = Fuelio.parse(header + "2026-03-15 09:03,1500,21,2,37.80,201,,32")
        val merged = incoming.applyTo(garage, target)
        assertEquals(32.0, merged.fills.last().tankAfterL)
        assertEquals(32.0, merged.summary(target.id).progress(target).remainingL)
    }
}
