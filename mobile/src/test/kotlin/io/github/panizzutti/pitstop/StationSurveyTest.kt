package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*
import java.io.File
import java.time.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Optional independent check using the two public daily files, without user photos. Generate
 * exactly one unlabelled reading per offer, plus a two-product stop at each eligible station. Check
 * the decision against the source row, including tied prices. This only exercises station and
 * product matching, not GPS reliability or OCR accuracy.
 */
class StationSurveyTest {
    private val books = mutableMapOf<String, Book>()
    private val odo = PhotoHit(Receipt(odometer = 85434.0, distanceUnit = "km"), verifiedOdo = true)

    private class Count {
        var total = 0
        var saved = 0

        fun record(safe: Boolean) {
            total++
            if (safe) saved++
        }

        override fun toString() = "offers=$total, accepted=$saved, held=" + (total - saved)
    }

    private fun evaluate(batch: StopBatch, station: Station, products: List<Price>): Boolean {
        val key = products.singleOrNull()?.kind ?: "Diesel"
        val book =
            books.getOrPut(key) { Book(vehicles = listOf(Vehicle("test", "Test", fuel = key))) }
        val receipts = products.map { offer ->
            val litres = if (products.size == 1) 20 else if (offer.kind == "HVO") 12 else 28
            // Compute from the published integer price, without using the app's money helpers.
            val cents = (offer.mills.toLong() * litres + 5) / 10
            PhotoHit(
                Receipt(
                    quantity = litres.toDouble(),
                    price = offer.mills / 1000.0,
                    total = cents / 100.0,
                )
            )
        }
        val result = batch.copy(hits = receipts + odo).check(book)
        if (!result.safe) {
            assertTrue(result.reasons.isNotEmpty())
            return false
        }
        assertEquals(products.size, result.entries.size)
        for ((i, entry) in result.entries.withIndex()) {
            assertEquals(station.id, entry.stationId)
            assertEquals(products[i].label.lowercase(), entry.fuel.lowercase())
            assertEquals(products[i].unit, entry.measure)
        }
        // Unlabelled photos cannot distinguish two products sold for the same amount.
        for (p in products) assertEquals(
            1,
            station.prices
                .filter { it.mills == p.mills }
                .map { it.label.lowercase() }
                .distinct()
                .size,
        )
        val compatible =
            batch.stations.filter { candidate ->
                products.all { p -> candidate.prices.any { it.mills == p.mills } }
            }
        assertEquals(listOf(station.id), compatible.map { it.id })
        return true
    }

    @Test
    fun verifyUnlabelledPurchasesAtEveryListedStation() {
        val root = System.getenv("PITSTOP_MIMIT") ?: System.getenv("PITSTOP_FIXTURES")
        assumeTrue(root != null)
        val directory =
            Stations.parse(
                File(root, "anagrafica_impianti_attivi.csv").readText(),
                File(root, "prezzo_alle_8.csv").readText(),
            )
        val at =
            LocalDate.parse(directory.day).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        // Prefilter by a wide latitude band. Stations.nearby still handles bounds,
        // distances, ordering and the candidate cap exactly as on the phone.
        val bands = directory.all.groupBy { (it.lat * 100).toInt() }
        val cache = mutableMapOf<Int, Stations>()
        for (north in listOf(0, 45, 100)) {
            val singles = Count()
            val mixed = Count()
            var nearby = 0
            for (s in directory.all) {
                val lat = s.lat + north / 111195.0
                val band = (lat * 100).toInt()
                val section =
                    cache.getOrPut(band) {
                        Stations(
                            directory.day,
                            ((band - 1)..(band + 1)).flatMap { bands[it].orEmpty() },
                        )
                    }
                val options = section.nearby(lat, s.lon)
                assertTrue("Source station " + s.id, options.any { it.id == s.id })
                if (options.size > 1) nearby++
                val closest = options.first()
                val timing =
                    StopTiming.start(closest.id, at, closest.distance(lat, s.lon), Habits(), 20_000)
                val visit =
                    StopBatch(
                        id = "visit",
                        car = "test",
                        started = at,
                        date = directory.day,
                        stations = options,
                        limit = 10,
                        full = true,
                        auto = true,
                        timing = timing,
                    )
                for (p in s.prices.filter { it.mills > 0 }) singles.record(
                    evaluate(visit, s, listOf(p))
                )
                val pair =
                    listOf("Diesel", "HVO").mapNotNull { kind ->
                        s.prices.filter { it.mills > 0 && it.kind == kind }.minByOrNull { it.mills }
                    }
                if (pair.size == 2) mixed.record(evaluate(visit, s, pair))
            }
            println(
                "MIMIT ${directory.day}, north=${north}m, stations=${directory.all.size}, multiple candidates=$nearby"
            )
            println("Individual $singles")
            println("Diesel and HVO $mixed")
            assertTrue(singles.total > 0 && mixed.total > 0)
            if (north == 0) assertTrue(singles.saved > 0)
            if (north == 100) assertEquals(0, singles.saved + mixed.saved)
        }
    }
}
