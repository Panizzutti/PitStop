package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*
import java.time.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class PhotoLogicTest {
    private val car = Vehicle("v", "Demo car", capacityL = 55.0)
    private val context =
        PhotoContext(currency = "EUR", capacityL = 55.0, beforeKm = 82305.0, estimatedKm = 82600.0)
    private val date = LocalDate.of(2026, 1, 7)
    private val now = date.atTime(11, 10).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val pump = Receipt(quantity = 20.0, total = 41.98, price = 2.099)
    private val small = Receipt(quantity = 8.0, total = 16.48, price = 2.06)
    private val place =
        Station(
            "901",
            "Demo",
            "",
            45.0,
            10.0,
            listOf(Price("Gasolio", 2099, true), Price("HVO", 2060, true)),
            date.toString(),
        )

    private fun read(raw: String, task: PhotoTask = PhotoTask.FUEL) =
        PhotoResult.rows(raw, 1)?.singleOrNull()?.let { PhotoResult.receipt(it, task, context) }

    @Test
    fun lostDecimalNeedsIndependentEvidenceAndFitsTank() {
        for (price in listOf(2099.0, 20.99, 209.9)) assertEquals(
            pump,
            context.pump(pump.copy(price = price)),
        )
        val incomplete = context.pump(pump.copy(price = 2099.0, total = null, quantity = 87.0))
        assertEquals(2.099, incomplete.price!!, .00001)
        assertNull(incomplete.quantity)
        assertFalse(PumpValues.complete(incomplete))
        assertFalse(PumpValues.complete(context.pump(pump.copy(quantity = 200.0, price = 2099.0))))
        assertFalse(PumpValues.complete(context.pump(pump.copy(total = 400.0, price = 20.0))))
        val huf = pump.copy(price = 601.0, currency = "HUF", total = 12020.0)
        assertEquals(huf, context.pump(huf))
        val charge = pump.copy(price = 12.0, unit = "KWH", total = 240.0)
        assertEquals(charge, context.pump(charge))
    }

    @Test
    fun onlyOneMissingDecimalSupportedByTwoValuesAndTankCapacityIsRepaired() {
        assertEquals(pump, context.pump(pump.copy(price = .2099)))
        // Preserve a sound cheap purchase and do not guess if the smaller total is possible.
        val cheap = pump.copy(price = .2099, total = 4.20)
        assertEquals(cheap, context.pump(cheap))
        assertFalse(PumpValues.complete(context.pump(cheap.copy(total = 42.00))))
        assertEquals(pump, context.pump(pump.copy(quantity = 200.0)))
        assertEquals(pump, context.pump(pump.copy(quantity = 2000.0)))
        assertEquals(pump, context.pump(pump.copy(total = 4198.0)))
        assertFalse(PumpValues.complete(context.pump(pump.copy(quantity = 2000.0, price = 2099.0))))
        assertFalse(PumpValues.complete(context.pump(pump.copy(quantity = 200.0, total = 40.0))))
        assertFalse(
            PumpValues.complete(context.copy(capacityL = null).pump(pump.copy(quantity = 200.0)))
        )
        assertFalse(PumpValues.complete(context.pump(pump.copy(quantity = 2.0))))
        assertFalse(
            PumpValues.complete(context.pump(pump.copy(quantity = 200.0, currency = "HUF")))
        )
        assertFalse(PumpValues.complete(context.pump(pump.copy(quantity = 200.0, unit = "KG"))))
    }

    @Test
    fun pumpOcrRequiresThreeRowsAndCanMoveDecimalOnlyWhereConsistent() {
        for (text in
            listOf(
                "41,98 €\n20,0 L\n2099 €/L",
                "41.98 €\n2000 L\n2099 €/L",
                "41.98 €\n20.00 L\n2.099 €/L",
            )) {
            val r = context.pump(ReceiptParser.parse(text))
            assertEquals(text, 41.98, r.total ?: 0.0, 1e-6)
            assertEquals(text, 20.0, r.quantity ?: 0.0, 1e-6)
            assertEquals(text, 2.099, r.price ?: 0.0, 1e-6)
        }
        val uncertain = context.pump(ReceiptParser.parse("87 L\n2099 €/L"))
        assertNull(uncertain.quantity)
        assertFalse(PumpValues.complete(uncertain))
        assertTrue((uncertain.price ?: 0.0) < 10)
    }

    @Test
    fun strictPerImageValidationAndBoundedRounding() {
        val valid = """{"total":41.98,"quantity":20.0,"price":2.099}"""
        assertEquals(pump, read(valid))
        assertEquals(pump, read("""{"type":"pump","total":41.98,"quantity":20,"price":2099}"""))
        assertEquals(
            pump,
            read("""{"classification":"fuel pump","total":41.98,"quantity":20,"price":2099}"""),
        )
        assertNull(read("""{"total":41.98,"quantity":20}"""))
        assertNull(read("""{"total":41.98,"quantity":20,"price":2.25}"""))
        assertNull(read("""{"total":41.98,"quantity":20,"price":2.099,"code":9}"""))
        assertNull(read("""{"total":41.98,"quantity":20,"price":2.099,"odometer":83000}"""))
        assertNull(read("""{"total":41.98,"quantity":20,"price":2.099,"unit":"mL"}"""))
        assertNull(read("Here you go: " + valid))
        assertNull(read(valid, PhotoTask.MILEAGE))
        assertNull(PhotoResult.rows("[$valid]", 2))
        assertNull(PhotoResult.rows("[{},$valid]", 1))
        val rows = PhotoResult.rows("[{},$valid]", 2)!!
        assertTrue(rows[0]!!.isEmpty())
        assertEquals(pump, PhotoResult.receipt(rows[1]!!, PhotoTask.STOP, context))
        assertTrue(PumpValues.agrees(40.04, 20.0, 2.0))
        assertFalse(PumpValues.agrees(40.12, 20.0, 2.0))
        assertFalse(PumpValues.agrees(Double.NaN, 20.0, 2.0))
    }

    @Test
    fun localModelWrapperCannotMoveValuesBetweenImagesOrTypes() {
        val wrapped =
            """{"fuel":{"total":41.98,"quantity":20,"price":2.099,"station":"N/A","unit":"L"},"unit":"L"}"""
        assertEquals(pump.copy(unit = "L"), read(wrapped))
        val mileage = """{"total odometer":{"odometer":83000,"distanceUnit":"km"}}"""
        assertEquals(83000.0, read(mileage, PhotoTask.STOP)!!.odometer!!, .001)
        assertNull(read(mileage))
        assertNull(
            read("""{"fuel":{"total":41.98,"quantity":20,"price":2.099,"unit":"L"},"unit":"KG"}""")
        )
        assertNull(
            read("""{"classification":"unrelated","total":41.98,"quantity":20,"price":2.099}""")
        )
        assertNull(read("""{"total":41.98,"quantity":"20","price":2.099}"""))
        assertNull(
            read(
                """{"fuel":{"total":41.98,"quantity":20,"price":2.099},"odometer":{"odometer":83000}}"""
            )
        )
    }

    @Test
    fun aRoundedVolumeRequiresTheSameTwoIndependentlyReadRows() {
        val display = Receipt(total = 52.50, price = 2.099, quantity = 25.01)
        val rounded = display.copy(quantity = 25.0)
        assertTrue(PumpValues.morePrecise(rounded, display))
        assertFalse(PumpValues.morePrecise(rounded, display.copy(total = 52.51)))
        assertFalse(PumpValues.morePrecise(rounded, display.copy(price = 2.098)))
        assertFalse(PumpValues.morePrecise(display, rounded))
    }

    @Test
    fun galleryPhotoUsesCaptureTimestampOnlyWhenTrustworthy() {
        val expected = Instant.parse("2025-03-16T11:37:31Z").toEpochMilli()
        assertEquals(expected, Scanner.captureTime("2025:03:16 12:37:31", "+01:00", ZoneOffset.UTC))
        assertEquals(expected, Scanner.captureTime("2025:03:16 11:37:31", null, ZoneOffset.UTC))
        assertNull(Scanner.captureTime("2025:02:30 14:02:22", null))
        assertNull(Scanner.captureTime("2999:11:12 11:12:13", null))
        assertNull(Scanner.captureTime(null, null))
    }

    @Test
    fun mileageUsesHistoryAndUnitRatherThanTheFirstNumber() {
        assertNull(read("""{"odometer":865,"distanceUnit":"km"}""", PhotoTask.STOP))
        assertNull(read("""{"odometer":82784,"distanceUnit":"km"}"""))
        val miles = read("""{"odometer":51422,"distanceUnit":"mi"}""", PhotoTask.MILEAGE)!!
        assertEquals(51422.0, miles.odometer!!, 0.0)
        val actual = OdoChoice(82784.0, "km", 7)
        val trip = OdoChoice(865.0, "km", 10)
        val high = OdoChoice(182784.0, "km", 10)
        assertEquals(listOf(actual), context.choose(listOf(high, trip, actual)))
        assertEquals(listOf(high), context.choose(listOf(high, trip)))
        assertTrue(context.copy(afterKm = 82775.0).choose(listOf(high, trip, actual)).isEmpty())
        val fills =
            listOf(
                Fill(
                    car = car.id,
                    date = date.minusDays(1).toString(),
                    km = 81500.0,
                    liters = 20.0,
                    at = now - 80_000,
                ),
                Fill(
                    car = car.id,
                    date = date.toString(),
                    km = 83000.0,
                    liters = 20.0,
                    at = now + 100_000,
                ),
            )
        val hist =
            PhotoContext.from(Book(vehicles = listOf(car), fills = fills).summary(car.id), car, now)
        assertEquals(81500.0, hist.beforeKm!!, 0.0)
        assertEquals(83000.0, hist.afterKm!!, 0.0)
        assertEquals(listOf(actual), hist.choose(listOf(high, trip, actual)))
    }

    private fun group(vararg refs: CameraPhoto) = PhotoGroup(refs.map { LocatedShot(it) })

    private val a = CameraPhoto(1, now - 170_000)
    private val b = CameraPhoto(2, now - 70_000)
    private val c = CameraPhoto(3, now)
    private val first = PhotoHit(pump, source = a, engine = Engine.GEMMA)
    private val second = PhotoHit(small, source = b)
    private val odo = PhotoHit(Receipt(odometer = 82784.0, distanceUnit = "km"), true, source = c)

    @Test
    fun twoProductsSuggestByVolumeOnlyWithoutStrongerEvidence() {
        val draft = group(a, b, c).proposal(car.id, listOf(second, first, odo), true, emptyList())!!
        assertFalse(draft.auto)
        assertTrue(draft.recovered)
        assertEquals(listOf("Diesel", "HVO"), draft.blendByVolume(car, null))
        assertEquals(
            listOf("HVO", "Diesel"),
            draft.copy(hits = listOf(second, first)).blendByVolume(car, null),
        )
        assertNull(draft.blendByVolume(car.copy(fuel = "Petrol"), null))
        assertNull(draft.blendByVolume(car, place))
        assertNull(draft.blendByVolume(car, place.copy(prices = place.prices.take(1))))
        assertNull(
            draft
                .copy(hits = listOf(first, second.copy(receipt = small.copy(fuel = "Diesel"))))
                .blendByVolume(car, null)
        )
        assertNull(
            draft.copy(hits = listOf(first, second.copy(receipt = pump))).blendByVolume(car, null)
        )
        assertNull(draft.build(Book(vehicles = listOf(car))))
    }

    @Test
    fun splitAcrossOpensRetainsOneDraftAndSeparatesOtherStations() {
        val partial = group(a).draft(car.id, listOf(first), true, emptyList(), null)!!
        val later = group(b, c)
        val adjacent = later.adjacent(car.id, listOf(partial))!!
        assertNull(later.adjacent("other", listOf(partial)))
        val updated = later.draft(car.id, listOf(second, odo), true, emptyList(), adjacent)!!
        assertEquals(partial.id, updated.id)
        assertEquals(listOf(pump, small), updated.purchases)
        assertEquals(listOf(odo), updated.odometers)
        assertNull(later.adjacent(car.id, listOf(partial, partial.copy(id = "other"))))
        val other = place.copy(id = "902")
        val unrelated = PhotoGroup(listOf(LocatedShot(b, listOf(other))))
        assertNull(unrelated.adjacent(car.id, listOf(partial.copy(stations = listOf(place)))))
        assertNull(group(a).proposal(car.id, listOf(odo), true, emptyList()))
        assertNull(
            group(a)
                .proposal(
                    car.id,
                    listOf(first),
                    true,
                    listOf(
                        Fill(
                            car = car.id,
                            date = date.toString(),
                            km = 82784.0,
                            liters = 20.0,
                            cents = 4198L,
                        )
                    ),
                )
        )
        assertEquals(
            1,
            group(a, b)
                .proposal(car.id, listOf(first, first.copy(source = b)), true, emptyList())!!
                .purchases
                .size,
        )
    }

    @Test
    fun historicDurationSpatialBoundariesAndPriorityMatter() {
        val longAgo = a.copy(at = now - 27 * 60_000)
        val atSite = LocatedShot(longAgo, listOf(place), expected = 32 * 60_000)
        val recent = LocatedShot(c, listOf(place))
        assertEquals(1, clusterPhotos(listOf(recent, atSite), now).size)
        assertEquals(2, clusterPhotos(listOf(recent, atSite.copy(expected = WINDOW)), now).size)
        val far = LocatedShot(b, listOf(place.copy(id = "903")))
        assertEquals(2, clusterPhotos(listOf(recent, far), now).size)
        val grouped =
            clusterPhotos(
                listOf(recent.copy(stations = emptyList()), atSite.copy(expected = WINDOW)),
                now,
            )
        assertEquals(longAgo, grouped.first().shots.single().photo)
        val fix = Fix(now, 45.0, 10.0, 20f, null)
        assertEquals(
            2,
            clusterPhotos(
                    listOf(LocatedShot(b, fix = fix), LocatedShot(c, fix = fix.copy(lon = 11.0))),
                    now,
                )
                .size,
        )
    }
}
