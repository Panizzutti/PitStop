package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.insights.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class InsightsHvoTest {
    private val car = Vehicle("v", "Grandland")
    private val t = Instant.parse("2026-03-20T08:00:00Z").toEpochMilli()
    private val day = 86_400_000L

    private fun fill(index: Int, km: Double, liters: Double, fuel: String = "Diesel") =
        Fill(
            id = "fill$index",
            car = car.id,
            date = LocalDate.of(2026, 3, 20).plusDays(index.toLong()).toString(),
            km = km,
            liters = liters,
            at = t + index * day,
            fuel = fuel,
        )

    private fun log(vararg fills: Fill, drives: List<Drive> = emptyList(), tank: Int = 1): HvoLab {
        val book = Book(vehicles = listOf(car), fills = fills.toList(), drives = drives).checked()
        return insights(car, book.summary(car.id), tank, ZoneOffset.UTC).hvo
    }

    private fun trip(
        at: Long,
        km: Double = 10.0,
        odo: Double? = null,
        coolant: Double = 85.0,
        inlet: Double? = 270.0,
    ) =
        Drive(
            car = car.id,
            source = "BLE",
            samples =
                (0..40).map { i ->
                    val d = km * i / 40
                    Reading(
                        at + i * 15_000L,
                        odometer = odo?.plus(d),
                        coolant = coolant,
                        motion = Motion(d),
                        filter = FilterReading(sinceKm = 60.0 + d, inletC = inlet),
                    )
                },
        )

    private fun near(expected: Double, actual: Double?) =
        assertEquals(expected, requireNotNull(actual), .00001)

    @Test
    fun openingPurchaseDeterminesGroupClosingVolumeDeterminesConsumption() {
        val diesel = fill(0, 1000.0, 41.0, "Gasolio")
        val hvo = fill(1, 1500.0, 9.0, "HVO100").copy(stop = "mixed", full = false, id = "hvo")
        val blend = fill(1, 1500.0, 21.0).copy(stop = "mixed")
        val pure = fill(2, 2200.0, 49.0, "HVO")
        val closing = fill(3, 3000.0, 44.0)
        val lab = log(closing, pure, blend, diesel, hvo)
        assertEquals(3, lab.cycles)
        assertEquals(0, lab.skipped)
        val (base, mixed, high) = lab.groups
        near(0.0, base.hvoPercent)
        near(30.0, base.liters)
        near(6.0, base.l100)
        near(30.0, mixed.hvoPercent)
        near(700.0, mixed.km)
        near(7.0, mixed.l100)
        near(100.0, high.hvoPercent)
        near(5.5, high.l100)
        assertNull(mixed.coolantC)
        assertNull(mixed.exhaustC)
        assertNull(mixed.regenerationKm)
        assertTrue(lab.comparableGroups.isEmpty())
    }

    @Test
    fun commonDirectoryLabelsAgreeWithTheStationRecognizer() {
        val next = fill(1, 1500.0, 30.0)
        for (label in
            listOf("BCHVO", "HVOlution", "HVO 100", "Diesel HVO", "Gasolio Bio HVO 100", "REHVO")) {
            near(100.0, log(fill(0, 1000.0, 35.0, label), next).groups.single().hvoPercent)
        }
        near(0.0, log(fill(0, 1000.0, 35.0, "Diesel+"), next).groups.single().hvoPercent)
    }

    @Test
    fun distancesWeightAveragesAndTanksNeverMix() {
        val a = fill(0, 1000.0, 41.0)
        val b = fill(1, 1300.0, 21.0)
        val c = fill(2, 2000.0, 35.0)
        val d = a.copy(id = "aux", tank = 2, fuel = "HVO")
        val e = b.copy(id = "extra", tank = 2, liters = 27.0)
        val main = log(a, b, c, d, e).groups.single()
        assertEquals(2, main.cycles)
        near(5.6, main.l100)
        val aux = log(a, b, c, d, e, tank = 2).groups.single()
        near(100.0, aux.hvoPercent)
        near(9.0, aux.l100)
    }

    @Test
    fun ambiguousProductsPartialStopsMissingFillsAndOdometerRollbacks() {
        val a = fill(0, 1000.0, 40.0)
        val b = fill(1, 1200.0, 10.0, "HVO").copy(full = false)
        val c = fill(2, 1500.0, 21.0)
        val partial = log(a, b, c)
        assertEquals(1, partial.skipped)
        assertTrue(partial.groups.isEmpty())
        assertEquals(0, log(a, b.copy(missed = true), c).cycles)
        assertEquals(0, log(a, b.copy(km = 920.0), c).cycles)
        for (unknown in listOf("", "Fuelio 202", "HVO + Diesel", "HVO30", "Biodiesel")) {
            val result = log(a.copy(fuel = unknown), c)
            assertEquals(1, result.skipped)
            assertTrue(result.groups.isEmpty())
        }
        assertTrue(log(a, b.copy(date = a.date, km = a.km, at = a.at), c).groups.isEmpty())
    }

    @Test
    fun dateOnlyBoundariesRequireOdometerEvidenceAndTripCrossingFillIsExcluded() {
        val a = fill(0, 1000.0, 41.0).copy(at = null)
        val b = fill(1, 1500.0, 32.0).copy(at = null)
        val known = trip(t + 600_000, odo = 1300.0)
        val uncertain = trip(t + 1_800_000, coolant = 40.0)
        val wrongOdo = trip(t + day, odo = 1501.0, coolant = 62.0)
        val group = log(a, b, drives = listOf(uncertain, known, wrongOdo)).groups.single()
        near(10.0, group.observedKm)
        near(10.0, group.dpfObservedKm)
        near(85.0, group.coolantC)
        near(270.0, group.exhaustC)
        near(60.0, group.averageKph)
        near(10.0, group.meanTripKm)
        val crossing = trip(t - 60_000)
        val none =
            log(a.copy(at = t), b.copy(at = t + day), drives = listOf(crossing)).groups.single()
        near(0.0, none.observedKm)
        assertNull(none.coolantC)
    }

    @Test
    fun resetWhoseIntervalSpansPurchaseCountsButIsNotAssignedToTheNewProduct() {
        fun withReset(odo: Double): HvoGroup {
            val base = trip(t + 120_000L, odo = odo)
            val event =
                base.copy(
                    samples =
                        base.samples.mapIndexed { i, p ->
                            val since = if (i < 20) 370.0 + (i - 19) * .25 else (i - 20) * .25
                            p.copy(filter = FilterReading(sinceKm = since, outletC = 350.0))
                        }
                )
            return log(fill(0, 1000.0, 31.0), fill(1, 1600.0, 32.0), drives = listOf(event))
                .groups
                .single()
        }
        val across = withReset(1050.0)
        assertEquals(1, across.regenerations)
        assertNull(across.regenerationKm)
        assertNull(across.exhaustC)
        near(370.0, withReset(1450.0).regenerationKm)
    }

    @Test
    fun similarUsageRequiresSharedBandsRepeatedCyclesAndAdequateCoverage() {
        val stops =
            (0..4).map { fill(it, 1000.0 + it * 30, 1.8, if (it % 2 == 0) "HVO" else "Diesel") }
        val drives =
            (0..3).flatMap { i ->
                listOf(trip(t + i * day + 30_000), trip(t + i * day + 900_000))
            }
        fun matched(rows: List<Drive>) = log(*stops.toTypedArray(), drives = rows).comparableGroups
        val good = matched(drives)
        assertEquals(2, good.size)
        assertTrue(good.all { it.cycles == 2 })
        assertTrue(matched(drives.dropLast(1)).isEmpty())
        val faster = drives.dropLast(1) + trip(drives.last().start, km = 17.0)
        assertTrue(matched(faster).isEmpty())
    }
}
