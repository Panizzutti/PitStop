package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import java.util.TimeZone
import org.junit.Assert.*
import org.junit.Test

class ImportContinuityTest {
    private val car = Vehicle("v", "Grandland", capacityL = 53.0)
    private val first = Fill("a", "v", "2026-03-10", 1000.0, 40.0, 7200, fuel = "Diesel")
    private val csv =
        """
        |## Vehicle
        |Name,Tank1Type,Tank1Capacity,ImportCSVDateFormat
        |Grandland,200,53,yyyy-MM-dd
        |## Log
        |Data,Odo (km),Fuel (litres),Full,Price (optional),FuelType,Notes (optional)
        |2026-03-10 09:00,1000,40,1,72,201,
        |2026-03-15 09:01,1500,9,0,18,220,HVO
        |2026-03-15 09:03,1500,21,1,37.80,201,
        """
            .trimMargin()

    @Test
    fun importingTheSameFuelioFileWhenTravellingCannotDuplicateAnEntireGarage() {
        val previous = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Rome"))
            val home = Fuelio.parse(csv).applyTo(Book())
            val vehicle = home.vehicles.single()
            assertEquals(0 to 0, Fuelio.parse(csv).countNew(home, vehicle))
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Lisbon"))
            val away = Fuelio.parse(csv)
            assertEquals(0 to 0, away.countNew(home, vehicle))
            assertEquals(home, away.applyTo(home, vehicle))
            val legacy =
                home.copy(fills = home.fills.mapIndexed { i, f -> f.copy(id = "legacy-$i") })
            assertEquals(legacy, away.applyTo(legacy, vehicle))
            // A single visit with two purchases does not establish a time-zone offset.
            val single = legacy.copy(fills = legacy.fills.filter { it.date == "2026-03-15" })
            assertEquals(3 to 0, away.countNew(single, vehicle))
            val conflicting =
                legacy.copy(
                    fills =
                        legacy.fills.map {
                            if (it.date == "2026-03-10") it.copy(at = it.at!! + 3_600_000L) else it
                        }
                )
            assertEquals(2 to 0, away.countNew(conflicting, vehicle))
        } finally {
            TimeZone.setDefault(previous)
        }
    }

    @Test
    fun aLegacyImportSurvivesDifferentDaylightSavingRulesAndARealNewPurchase() {
        val prior = TimeZone.getDefault()
        val year = csv + "\n2026-07-12 13:15,2000,29,1,55,201,"
        try {
            for ((from, to) in
                listOf(
                    "Europe/Rome" to "America/New_York",
                    "Europe/Rome" to "Asia/Tokyo",
                    "Europe/London" to "UTC",
                    "Australia/Sydney" to "Europe/Rome",
                )) {
                TimeZone.setDefault(TimeZone.getTimeZone(from))
                val book = Fuelio.parse(year).applyTo(Book())
                val target = book.vehicles.single()
                val old =
                    book.copy(
                        fills =
                            book.fills.mapIndexed { i, f ->
                                f.copy(id = "legacy-$i", note = "Saved note $i")
                            }
                    )
                TimeZone.setDefault(TimeZone.getTimeZone(to))
                val incoming = Fuelio.parse(year)
                assertEquals("$from to $to", 0 to 0, incoming.countNew(old, target))
                assertEquals(old, incoming.applyTo(old, target))
                val next = Fuelio.parse(year + "\n2026-10-12 17:12,2599,37,1,72,201,")
                assertEquals(1 to 0, next.countNew(old, target))
                val result = next.applyTo(old, target)
                assertEquals(5, result.fills.size)
                assertTrue(result.fills.containsAll(old.fills))
            }
        } finally {
            TimeZone.setDefault(prior)
        }
    }

    @Test
    fun aClockDisagreementWithinOneStopDoesNotProveAZone() {
        val prior = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Rome"))
            val home = Fuelio.parse(csv).applyTo(Book())
            val vehicle = home.vehicles.single()
            val old =
                home.copy(
                    fills =
                        home.fills.mapIndexed { i, f ->
                            f.copy(id = "legacy-$i", at = f.at!! + if (i == 2) 3_600_000L else 0L)
                        }
                )
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))
            assertEquals(3 to 0, Fuelio.parse(csv).countNew(old, vehicle))
        } finally {
            TimeZone.setDefault(prior)
        }
    }

    @Test
    fun aNativeExportDoesNotInventMissingAmountsOrReimportAnExistingEntry() {
        val record = first.copy(cents = null, pricePerLiter = 1.80)
        val original = Book(vehicles = listOf(car), fills = listOf(record)).checked()
        val migration = Fuelio.parse(Fuelio.export(car, original.summary(car.id)))
        assertEquals(0 to 0, migration.countNew(original, car))
        assertNull(migration.fills.single().cents)
    }

    @Test
    fun confirmedBackdatedPurchasesRemainDistinctAfterExport() {
        val second =
            first.copy(
                id = "b",
                date = "2026-03-15",
                km = 1500.0,
                liters = 10.0,
                cents = 1800,
                full = false,
                note = "Prima erogazione",
            )
        val third = second.copy(id = "c", full = true, note = "Seconda erogazione")
        val original = Book(vehicles = listOf(car), fills = listOf(first, second, third)).checked()
        val csv = Fuelio.export(car, original.summary(car.id))
        val roundtrip = Fuelio.parse(csv).applyTo(Book())
        val s = roundtrip.summary(roundtrip.vehicles.single().id)
        assertEquals(20.0, s.cycles.single().volume, 1e-6)
        assertEquals(10800L, s.fuelSpent)
        assertEquals(3, s.fills.size)
    }

    @Test
    fun twoActualTransactionsRemainDistinctEvenWhenImportedInAnotherTimeZone() {
        val previous = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Rome"))
            val text =
                csv.lines().take(6).joinToString("\n") +
                    "\n2026-03-15 09:00,1500,10,0,18,201," +
                    "\n2026-03-15 09:03,1500,10,1,18,201,"
            val home = Fuelio.parse(text).applyTo(Book())
            val target = home.vehicles.single()
            assertEquals(3, home.fills.size)
            assertEquals(20.0, home.summary(target.id).cycles.single().volume, 1e-6)
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Lisbon"))
            val extension = text + "\n2026-03-15 09:08,1500,10,0,18,201,"
            val incoming = Fuelio.parse(extension)
            assertEquals(1 to 0, incoming.countNew(home, target))
        } finally {
            TimeZone.setDefault(previous)
        }
    }
}
