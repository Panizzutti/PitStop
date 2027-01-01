package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class MixedPurchasesTest {
    private val car = Vehicle("v", "Grandland", capacityL = 53.0, seedL100 = 6.0)
    private val first = Fill("a", "v", "2026-03-10", 1000.0, 40.0, 7200, fuel = "Diesel")
    private val day = "2026-03-15"
    private val rows = blendEntries(car, 1, day, 1500.0, 9.0, 21.0, null, null, "Pompa", true)
    private val mixed = Book(vehicles = listOf(car), fills = listOf(first) + rows).checked()
    private val header =
        """
        |## Vehicle
        |Name,Tank1Type,Tank1Capacity,ImportCSVDateFormat
        |Grandland,200,53,yyyy-MM-dd
        |## Log
        |Data,Odo (km),Fuel (litres),Full,Price (optional),FuelType,Notes (optional),TankCalc
        |2026-03-10 09:00,1000,40,1,72,201,,0
        |"""
            .trimMargin()

    @Test
    fun correctingMixedVisitOdometerKeepsBothProductsOnSameCycle() {
        val edited = mixed.saveFillAtStation(rows.first().copy(km = 1501.0)).checked()
        val log = edited.summary(car.id)
        assertEquals(30.0, log.cycles.single().volume, 1e-6)
        assertEquals(501.0, log.cycles.single().distance, 1e-6)
        assertEquals(0.0, log.progress(car).topUps, 1e-6)
    }

    @Test
    fun mixedVisitCanOnlyCloseOneFull() {
        val edited = mixed.saveFillAtStation(rows.first().copy(full = true)).checked()
        val log = edited.summary(car.id)
        assertEquals(30.0, log.cycles.single().volume, 1e-6)
        assertEquals(1, log.fills.count { it.stop == rows.first().stop && it.full })
    }

    @Test
    fun ignoredPostLevelWhenBelowCombinedPurchaseAtOneStop() {
        val m =
            Fuelio.parse(
                header +
                    "2026-03-15 09:00,1500,9,0,18,220,HVO,0\n" +
                    "2026-03-15 09:03,1500,21,2,37.8,201,,24"
            )
        assertEquals(2, m.visits)
        val p = m.applyTo(Book()).summary(m.vehicle.id).progress(m.vehicle)
        assertNull("30 L delivered cannot result in 24 L remaining", p.lastLevel)
        assertEquals(listOf(8), m.ignoredLevels)
        assertEquals(3, m.fills.size)
    }

    @Test
    fun incrementalMixedVisitImportRestoresSingleCycleAndVisit() {
        val a = header + "2026-03-15 09:00,1500,9,1,18,220,HVO,0"
        val b = a + "\n2026-03-15 09:03,1500,21,1,37.8,201,,0"
        val initial = Fuelio.parse(a).applyTo(Book())
        val target = initial.vehicles.single()
        val more = Fuelio.parse(b)
        assertEquals(1 to 0, more.countNew(initial, target))
        val merged = more.applyTo(initial, target)
        val log = merged.summary(target.id)
        assertEquals(3, log.fills.size)
        assertEquals(30.0, log.cycles.single().volume, 1e-6)
        assertEquals(1, log.fills.filter { it.km == 1500.0 }.map { it.stop }.distinct().size)
        assertEquals(0 to 0, Fuelio.parse(b).countNew(merged, target))
    }

    @Test
    fun distinctCashTransactionsSeparatedByTimeSurviveRepeatedImports() {
        val firstCsv = header + "2026-03-15 09:00,1500,10,0,18,201,,0"
        val csv = firstCsv + "\n2026-03-15 09:03,1500,10,1,18,201,,0"
        val m = Fuelio.parse(csv)
        val initial = Fuelio.parse(firstCsv).applyTo(Book())
        val target = initial.vehicles.single()
        assertEquals(1 to 0, m.countNew(initial, target))
        val log = m.applyTo(initial, target)
        assertEquals(3, log.fills.size)
        assertEquals(20.0, log.summary(target.id).cycles.single().volume, 1e-6)
        assertEquals(0 to 0, Fuelio.parse(csv).countNew(log, target))
    }

    @Test
    fun odometerRollbackBetweenTopUpsBreaksSameBaselineAsIntervals() {
        val a = first.copy(id = "b", date = day, full = false, km = 1500.0, liters = 12.0)
        val b = a.copy(id = "c", date = "2026-03-16", km = 1450.0)
        val log = mixed.copy(fills = listOf(first, a, b)).checked().summary(car.id)
        val p = log.progress(car)
        assertTrue(p.gap)
        assertNull(p.distance)
        assertNull(p.neededL)
        val last = first.copy(id = "d", date = "2026-03-17", km = 1600.0)
        assertTrue(intervals(log.fills + last).isEmpty())
    }

    @Test
    fun pumpDisplayWithMinimumDeliveryLabelKeepsDispensedVolume() {
        val r = ReceiptParser.parse("55,95 €\n26,91 L\nMMQ 5 L\n2,079 €/L")
        assertEquals(26.91, r.quantity)
    }

    @Test
    fun conflictingProductAdInReceiptCannotSilentlyChooseHvo() {
        val r =
            ReceiptParser.parse(
                "Enilive\nGasolio 20 L\nPrezzo 1,800 €/L\nTotale 36,00 €\nProva HVOlution"
            )
        val station =
            Station(
                "1",
                "Enilive",
                "",
                45.0,
                11.0,
                listOf(Price("Gasolio", 1800, true), Price("HVO", 1800, true)),
                day,
            )
        val batch =
            StopBatch(
                car = car.id,
                started = 1773561600000L,
                date = day,
                stations = listOf(station),
                limit = 3,
                full = true,
                auto = true,
                hits =
                    listOf(
                        PhotoHit(r),
                        PhotoHit(Receipt(odometer = 1500.0, distanceUnit = "km"), true),
                    ),
            )
        val verified = batch.build(Book(vehicles = listOf(car), fills = listOf(first)))
        assertFalse("Misclassified diesel as HVO: $verified", verified?.single()?.fuel == "HVO")
    }

    @Test
    fun amountLabelIsNotAStationName() {
        val r = ReceiptParser.parse("Diesel 20 L\nPrice 1.800 €/L\nTOTAL 36.00 €")
        assertNull(r.station)
        assertEquals(36.0, r.total)
    }
}
