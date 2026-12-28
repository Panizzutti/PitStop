package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*
import java.io.File
import java.time.LocalDate
import javax.imageio.ImageIO
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class StopsTest {
    private val whenDay = LocalDate.of(2026, 6, 6)
    private val station =
        Station(
            "1",
            "Example",
            "Street",
            44.0,
            12.0,
            listOf(
                Price("Gasolio", 2099, true),
                Price("HVOlution", 1839, true),
                Price("Benzina", 1859, true),
                Price("Metano", 1559, true),
                Price("GPL", 899, true),
            ),
            whenDay.toString(),
        )
    private val r = Receipt(quantity = 32.48, price = 1.839, total = 59.73)
    private val car = Vehicle("one", "Car", capacityL = 60.0)
    private val book = Book(vehicles = listOf(car))
    private val odo = PhotoHit(Receipt(odometer = 128456.0, distanceUnit = "km"), true)
    private val batch =
        StopBatch(
            car = car.id,
            started = 1000L,
            date = whenDay.toString(),
            stations = listOf(station),
            limit = 10,
            full = true,
            auto = true,
            hits = listOf(PhotoHit(r), odo),
        )

    @Test
    fun exactMatchesForDifferentFuels() {
        assertEquals("HVO", matches(listOf(station), r, whenDay).single().price.kind)
        assertEquals(
            "Diesel",
            matches(listOf(station), r.copy(price = 2.099), whenDay).single().price.kind,
        )
        assertEquals(
            "Benzina",
            matches(listOf(station), r.copy(price = 1.859), whenDay).single().price.kind,
        )
        assertEquals(
            "GPL",
            matches(listOf(station), r.copy(price = .899), whenDay).single().price.kind,
        )
        assertEquals(
            "kg",
            matches(listOf(station), r.copy(price = 1.559), whenDay).single().price.unit,
        )
        assertTrue(matches(listOf(station), r.copy(price = 1.559, unit = "L"), whenDay).isEmpty())
        assertTrue(matches(listOf(station), r.copy(currency = "USD"), whenDay).isEmpty())
        assertEquals("HVO", fuelKind("Diesel HVO"))
        assertEquals("HVO", fuelKind("BCHVO"))
        assertEquals("HVO", fuelKind("HVO100"))
        assertEquals("Diesel", fuelKind("Gasolio artico"))
        assertEquals("GNL", fuelKind("GNL"))
    }

    @Test
    fun stationIndexSupportsNationalFormats() {
        val lines =
            "Estrazione del 2026-06-06\nidImpianto|Gestore|Bandiera|Tipo Impianto|Nome Impianto|Indirizzo|Comune|Provincia|Latitudine|Longitudine\n1|Test|Example|Street|Test|Test Road|Town|MI|44.000|12.000"
        val prices =
            "Estrazione del 2026-06-06\nidImpianto|descCarburante|prezzo|isSelf|dtComu\n1|HVO|1.839|1|06/06/2026"
        for (sep in listOf('|', ';')) {
            val parsed = Stations.parse(lines.replace('|', sep), prices.replace('|', sep))
            assertEquals(1, parsed.all.size)
            assertEquals(1839, parsed.nearby(44.0001, 12.00001).single().prices.single().mills)
            assertEquals(0, parsed.nearby(45.0, 12.1).size)
        }
    }

    @Test
    fun stopNeedsDwellAndDoesNotTriggerAgainBeforeDeparture() {
        val gate = StopGate()
        val f = Fix(1000L, 44.0, 12.0, 12f, .1f)
        assertNull(gate.observe(f.copy(speed = 12f), true))
        assertNull(gate.observe(f.copy(accuracy = 100f), true))
        assertNull(gate.observe(f, true))
        assertNull(gate.observe(f.copy(at = 15000), true))
        assertEquals(1000L, gate.observe(f.copy(at = 22000), true))
        assertNull(gate.observe(f.copy(at = 40000), true))
        assertNull(gate.observe(f.copy(at = 62000), true))
        assertNull(gate.observe(f.copy(at = 70000, lat = 44.01), false))
        assertNull(gate.observe(f.copy(at = 80000), true))
        assertEquals(80000L, gate.observe(f.copy(at = 104000), true))
        assertEquals(20 * 60_000L, batch.end - batch.started)
    }

    @Test
    fun doesNotGuessAtAmbiguityOrStalePrices() {
        val ambiguous = station.copy(prices = station.prices + Price("Diesel", 1839, false))
        assertNull(batch.copy(stations = listOf(ambiguous)).build(book))
        assertNull(
            batch
                .copy(stations = listOf(station.copy(asOf = whenDay.minusDays(2).toString())))
                .build(book)
        )
        assertNull(batch.copy(hits = listOf(PhotoHit(r))).build(book))
        assertNull(batch.copy(hits = listOf(PhotoHit(r.copy(total = 41.0)), odo)).build(book))
        assertNull(
            batch.copy(hits = listOf(PhotoHit(r), odo.copy(verifiedOdo = false))).build(book)
        )
        assertNull(batch.copy(hits = batch.hits + PhotoHit(r)).build(book))
        assertNull(batch.copy(auto = false).build(book))
        val older = book.copy(fills = listOf(batch.build(book)!!.first().copy(km = 130000.0)))
        assertNull(batch.build(older))
    }

    @Test
    fun allProductsAtOneStopMayIdentifyTheStationTogether() {
        val other = station.copy(id = "other", prices = listOf(Price("HVO", 1839, true)))
        val nearby = batch.copy(stations = listOf(other, station))
        assertNull(nearby.build(book))
        val diesel = PhotoHit(Receipt(quantity = 10.0, price = 2.099, total = 20.99))
        val both = nearby.copy(hits = nearby.hits + diesel)
        assertEquals(station, both.matchingStation())
        assertEquals(listOf("1", "1"), both.build(book)!!.map { it.stationId })
        assertNull(
            nearby
                .copy(
                    stations = listOf(station),
                    hits =
                        listOf(
                            odo,
                            PhotoHit(r.copy(date = whenDay.minusDays(1).toString())),
                        ),
                )
                .build(book)
        )
        assertEquals("HVO", ReceiptParser.parse("Gasolio Bio HVO 100").fuel)
        assertEquals("HVO", ReceiptParser.parse("REHVO").fuel)
    }

    @Test
    fun dieselAndHvoShareOdometerAndConsumption() {
        val more = PhotoHit(Receipt(quantity = 10.0, price = 2.099, total = 20.99))
        val rows = batch.copy(hits = batch.hits + more).build(book)!!
        assertEquals(listOf("HVOlution", "Gasolio"), rows.map { it.fuel })
        assertEquals(listOf(false, true), rows.map { it.full })
        assertEquals(rows[0].km, rows[1].km, .0001)
        val start = Fill(car = car.id, date = "2026-06-01", km = 127956.0, liters = 40.0)
        val interval = intervals(rows.reversed() + start).single()
        assertEquals(42.48, interval.volume, .0001)
        assertEquals(8.496, interval.efficiency(Units.METRIC), .0001)
    }

    @Test
    fun drivingAwayBeforeAutoSaveKeepsThePumpOdometerAndCountsTheNewTrip() {
        val time =
            whenDay
                .atTime(12, 0)
                .atZone(java.time.ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        val stop = batch.copy(started = time)
        val trip =
            Drive(
                car = car.id,
                source = "WIFI",
                samples =
                    listOf(
                        Reading(at = time - 30_000, odometer = 128455.9),
                        Reading(at = time + 2 * 60_000, odometer = 128456.0),
                        Reading(at = time + 14 * 60_000, odometer = 128468.6),
                    ),
            )
        val droveAway = book.copy(drives = listOf(trip))
        val fill = requireNotNull(stop.build(droveAway)).single()
        assertEquals(128456.0, fill.km, .001)
        assertEquals(time, fill.at)
        val after = droveAway.copy(fills = listOf(fill)).summary(car.id)
        assertEquals(12.6, after.progress(car).distance!!, .001)
    }

    @Test
    fun impossibleOdometerChangesDuringPhotoReviewStillNeedConfirmation() {
        fun candidate(at: Long, km: Double, source: String = "WIFI"): List<Fill>? {
            val trip =
                Drive(
                    car = car.id,
                    source = source,
                    samples = listOf(Reading(at = batch.started + at, odometer = km)),
                )
            return batch.build(book.copy(drives = listOf(trip)))
        }
        assertNull(candidate(-10, 128462.0))
        assertNull(candidate(-100, 127440.0))
        assertNull(candidate(60_000, 128412.0))
        assertNull(candidate(15_000, 128506.0))
        assertNull(candidate(0, 128470.0, "ODO"))
        assertNull(candidate(4 * 60_000, 128000.0, "ODO"))
        assertNotNull(candidate(13 * 60_000, 128472.0, "ODO"))
        assertNotNull(candidate(4_000, 128456.6))
    }

    private fun displayDigits(
        total: String,
        quantity: String,
        price: String,
    ): List<Segments.NumberRow> {
        val w = 480
        val h = 480
        val pixels = IntArray(w * h)
        fun rect(x: Int, y: Int, dx: Int, dy: Int) {
            for (j in y until y + dy) for (i in x until x + dx) pixels[j * w + i] =
                0xffeeeeee.toInt()
        }
        fun digits(row: Int, s: String, point: Int) {
            val masks = listOf(63, 6, 91, 79, 102, 109, 125, 7, 127, 111)
            s.forEachIndexed { index, c ->
                val x = 60 + index * 80
                val y = 25 + row * 145
                val mask = masks[c.digitToInt()]
                if (mask and 1 > 0) rect(x + 5, y, 47, 10)
                if (mask and 2 > 0) rect(x + 48, y + 11, 10, 42)
                if (mask and 4 > 0) rect(x + 48, y + 65, 10, 42)
                if (mask and 8 > 0) rect(x + 5, y + 108, 47, 10)
                if (mask and 16 > 0) rect(x, y + 65, 10, 42)
                if (mask and 32 > 0) rect(x, y + 11, 10, 42)
                if (mask and 64 > 0) rect(x + 5, y + 54, 47, 10)
                if (index == point) rect(x + 63, y + 108, 9, 9)
            }
        }
        digits(0, total, 1)
        digits(1, quantity, 1)
        digits(2, price, 0)
        return Segments.detect(pixels, w, h, false)
    }

    @Test
    fun everyPairOfDigitsBeforeTheDecimalPoint() {
        for (i in 0..99) {
            val text = i.toString().padStart(2, '0') + "58"
            val rows = displayDigits(text, "", "")
            assertTrue(text, rows.any { it.digits == text && it.decimals == 2 })
        }
    }

    @Test
    fun sevenSegmentDisplay() {
        val result = Segments.pump(displayDigits("5973", "3248", "1839"))
        assertArrayEquals(doubleArrayOf(59.73, 32.48, 1.839), result, .0001)
        assertArrayEquals(
            doubleArrayOf(41.98, 20.0, 2.099),
            Segments.pump(displayDigits("4198", "2000", "2099")),
            .0001,
        )
        assertArrayEquals(
            doubleArrayOf(41.58, 20.0, 2.079),
            Segments.pump(displayDigits("4158", "2000", "2079")),
            .0001,
        )
        assertNull(Segments.pump(emptyList()))
    }

    @Test
    fun externalFixturesWhenProvided() {
        val dir = System.getenv("PITSTOP_FIXTURES")
        assumeTrue(dir != null)
        val img = ImageIO.read(File(dir, "pump-test.png"))
        val w = img.width
        val h = img.height
        assertArrayEquals(
            File(dir, "pump-values.csv")
                .readText()
                .trim()
                .split(",")
                .map { it.toDouble() }
                .toDoubleArray(),
            Segments.pump(Segments.detect(img.getRGB(0, 0, w, h, null, 0, w), w, h, false)),
            .00001,
        )
        val m = Fuelio.parse(File(dir, "sample-file.csv").readText())
        assertTrue(m.fills.size > 20 && m.costs.size == 1)
        assertTrue(m.rejected.isEmpty())
        val idx =
            Stations.parse(
                File(dir, "anagrafica_impianti_attivi.csv").readText(),
                File(dir, "prezzo_alle_8.csv").readText(),
            )
        assertTrue(idx.all.size > 20000)
        val real =
            idx.all.first { s ->
                s.prices.any { it.kind == "HVO" } && s.prices.any { it.kind == "Diesel" }
            }
        assertTrue(idx.nearby(real.lat, real.lon).any { it.id == real.id })
        // Recompute the map's price independently for every national offer. The
        // directory changes daily, so the expected result cannot be a fixed count.
        for (self in listOf(false, true)) {
            val expected = buildMap {
                for (s in idx.all) {
                    val offers = s.prices.filter { !self || it.self }
                    val hvo =
                        offers.filter { it.kind == "HVO" }.minOfOrNull { it.mills } ?: continue
                    val diesel =
                        offers.filter { it.kind == "Diesel" }.minOfOrNull { it.mills } ?: continue
                    put(s.id, (3 * hvo + 7 * diesel + 5) / 10)
                }
            }
            val mixed = idx.board.filter("", BOTH, self, 30)
            assertEquals(expected.size, mixed.size)
            assertEquals(expected, mixed.associate { it.station.id to it.displayMills })
        }
    }
}
