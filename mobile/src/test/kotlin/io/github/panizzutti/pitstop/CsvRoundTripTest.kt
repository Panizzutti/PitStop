package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import org.junit.Assert.*
import org.junit.Test

class CsvRoundTripTest {
    private val car = Vehicle("v", "Grandland", capacityL = 53.0)
    private val fill = Fill("a", "v", "2026-03-10", 1000.0, 40.0, 7200, fuel = "Diesel")

    @Test
    fun reimportingMileageAfterSwitchingDisplayUnitsDoesNotDuplicateExpenses() {
        val c = car.copy(units = Units.MILES_L)
        val expense =
            Cost(
                car = c.id,
                title = "Oil",
                category = "Service",
                date = "2026-03-15",
                cents = 2500,
                km = 105470.0,
            )
        val book = Book(vehicles = listOf(c), costs = listOf(expense)).checked()
        val csv = Fuelio.export(c, book.summary(c.id))
        val m = Fuelio.parse(csv)
        assertEquals(0 to 0, m.countNew(book, c))
    }

    @Test
    fun exportRetainsValidWesternLongitudes() {
        val record = fill.copy(location = "40.4168,-3.7038", station = "Madrid")
        val book = Book(vehicles = listOf(car), fills = listOf(record)).checked()
        val parsed = Fuelio.parse(Fuelio.export(car, book.summary(car.id)))
        assertEquals(record.location, parsed.fills.single().location)
    }

    @Test
    fun decimalCommaCoordinatesUseAnUnambiguousSeparator() {
        val parsed =
            Fuelio.parse(
                "## Log\nData;Odo (km);Fuel (litres);Full;Price;Latitude;Longitude\n" +
                    "2026-03-10;1000;40;1;72,00;45,123;10,678"
            )
        assertEquals("45.123,10.678", parsed.fills.single().location)
    }

    @Test
    fun safetyPrefixDoesNotDuplicateAnExistingExpenseOnReimport() {
        val expense =
            Cost(
                car = car.id,
                title = "Oil",
                category = "Service",
                date = "2026-03-15",
                cents = 2500,
                km = 1200.0,
                note = "- 5W30",
            )
        val book = Book(vehicles = listOf(car), costs = listOf(expense)).checked()
        val csv = Fuelio.export(car, book.summary(car.id))
        assertTrue(csv.contains("'- 5W30"))
        val m = Fuelio.parse(csv)
        assertEquals(0 to 0, m.countNew(book, car))
    }

    @Test
    fun takingSameCsvAcrossGarageAndBackPreservesExactFuelMoneyAndPartialLevels() {
        for (u in Units.entries) {
            val c = car.copy(units = u)
            val mixed =
                blendEntries(
                    c,
                    1,
                    "2026-03-13",
                    1500.0,
                    9.0 / u.liters,
                    21.0 / u.liters,
                    1.8 * u.liters,
                    1.7 * u.liters,
                    "Test",
                    true,
                )
            val top =
                blendEntries(
                    c,
                    1,
                    "2026-03-18",
                    2000.0,
                    3.0 / u.liters,
                    7.0 / u.liters,
                    1.8 * u.liters,
                    1.7 * u.liters,
                    "Test",
                    false,
                    tankAfterL = 33.0,
                )
            val b = Book(vehicles = listOf(c), fills = listOf(fill) + mixed + top).checked()
            val m = Fuelio.parse(Fuelio.export(c, b.summary(c.id)))
            val restored = m.applyTo(Book())
            val s = restored.summary(m.vehicle.id)
            assertEquals(3, m.visits)
            assertEquals(5, s.fills.size)
            assertEquals(14120L, s.fuelSpent)
            assertEquals(30.0, s.cycles.single().volume, 1e-6)
            assertEquals(33.0, s.progress(m.vehicle).remainingL!!, 1e-6)
            assertEquals(0 to 0, m.countNew(b, c))
        }
    }
}
