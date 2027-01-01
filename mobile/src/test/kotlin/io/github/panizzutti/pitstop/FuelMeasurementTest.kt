package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class FuelMeasurementTest {
    private val car = Vehicle("v", "Grandland", seedL100 = 6.0)
    private val now = Instant.parse("2026-03-15T10:00:00Z").toEpochMilli()
    private val first = Fill("a", "v", "2026-03-10", 1000.0, 40.0, 7200, fuel = "Diesel")
    private val top =
        first.copy(
            id = "b",
            date = "2026-03-15",
            at = now,
            full = false,
            km = 1500.0,
            liters = 10.0,
            tankAfterL = 30.0,
        )
    private val drive =
        Drive(
            car = car.id,
            source = "BLE",
            samples =
                listOf(
                    Reading(now + 60000L, odometer = 1500.0, motion = Motion()),
                    Reading(now + 3660000L, odometer = 1600.0, motion = Motion(100.0, 100.0, 8.0)),
                ),
        )

    @Test
    fun levelAfterTopUpUsesObservedBurnEvenWhenTankCapacityIsUnknown() {
        val garage =
            Book(
                    vehicles = listOf(car),
                    fills = listOf(first, top),
                    drives = listOf(drive),
                )
                .checked()
        val p = garage.summary(car.id).progress(car)
        assertEquals(38.0, p.usedL)
        assertEquals(600.0, p.distance)
        assertEquals(22.0, p.remainingL)
    }

    @Test
    fun aPreviousFullCannotEraseCurrentObservedConsumption() {
        val vehicle = car.copy(seedL100 = null)
        val garage =
            Book(
                    vehicles = listOf(vehicle),
                    fills = listOf(top),
                    drives = listOf(drive),
                )
                .checked()
        assertEquals(22.0, garage.summary(car.id).progress(vehicle).remainingL)
        val withOlderFull = garage.copy(fills = listOf(first, top))
        assertEquals(22.0, withOlderFull.summary(car.id).progress(vehicle).remainingL)
    }

    @Test
    fun dashboardMileageAndConsumptionAreNotAReceipt() {
        val raw = "Totale 85.394 km\nConsumo medio 5,3 L/100 km"
        val chosen = Odometer.candidates(raw)
        assertTrue(Odometer.reliable(chosen))
        assertEquals(85394.0, chosen.single().value, 1e-6)
        val parsed = ReceiptParser.parse(raw)
        assertEquals(
            emptyList<Double>(),
            listOfNotNull(parsed.total, parsed.quantity, parsed.price),
        )
    }

    @Test
    fun averageConsumptionWithOdoDoesNotHideTheOnlyOdometerReading() {
        val raw = "ODO 85394 km\n5.3 L/100 km"
        val chosen = Odometer.candidates(raw)
        assertTrue(Odometer.reliable(chosen))
        val r = ReceiptParser.parse(raw)
        assertNull(r.quantity)
    }

    @Test
    fun costWithSameDateAndMileageShouldNotShadowALaterMeterMark() {
        val expense =
            Cost(
                car = car.id,
                title = "Oil",
                category = "Service",
                date = "2026-03-15",
                cents = 2500,
                km = 1500.0,
            )
        val meter =
            Drive(
                car = car.id,
                source = "ODO",
                samples =
                    listOf(
                        Reading(now, odometer = 1500.0, measured = FuelMeter(first.id, 1, 30.0))
                    ),
            )
        val trip = drive.copy(samples = drive.samples.map { it.copy(odometer = null) })
        val garage =
            Book(
                    vehicles = listOf(car),
                    fills = listOf(first),
                    costs = listOf(expense),
                    drives = listOf(meter, trip),
                )
                .checked()
        val p = garage.summary(car.id).progress(car)
        assertEquals(600.0, p.distance)
        assertEquals(38.0, p.usedL)
    }
}
