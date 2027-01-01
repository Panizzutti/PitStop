package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*
import io.github.panizzutti.pitstop.ui.visits
import java.time.*
import org.junit.Assert.*
import org.junit.Test

internal class DayExample {
    val car = Vehicle("v1", "Aurora GT", capacityL = 60.0, seedL100 = 6.0)
    val date = LocalDate.of(2026, 6, 16)
    val day = DayRequest.create(date)
    val a = Station("local-a", "Stazione Aurora", "Viale del Sole", 50.85, 4.35)
    val b = Station("local-b", "Area Lago", "Via dei Tigli", 50.95, 4.35)
    val first = day.start + (8 * 60L + 10) * 60_000
    val second = day.start + (14 * 60L + 50) * 60_000
    val start = Fill("prior", car.id, "2026-06-13", 39350.0, 39.0, at = first - 3 * DAY_MS)
    val next =
        start.copy(id = "future", date = "2026-09-10", km = 45500.0, at = first + 86 * DAY_MS)
    val book = Book(vehicles = listOf(car), fills = listOf(start, next))
    val small = Receipt(quantity = 12.0, total = 25.19, price = 2.099)
    val big = Receipt(quantity = 28.0, total = 58.77, price = 2.099)
    val meter = Receipt(odometer = 40000.0, distanceUnit = "km")
    val morning = listOf(small, meter, big)
    val evening = listOf(big, meter.copy(odometer = 40400.0))
    val fragments =
        listOf(
            Fill(
                "first",
                car.id,
                day.date,
                40000.0,
                28.0,
                5877,
                true,
                fuel = "Diesel",
                station = a.name,
                stationId = a.id,
                at = first,
                stop = "one",
                note = "test",
                pricePerLiter = 2.099,
            ),
            Fill(
                "second",
                car.id,
                day.date,
                40000.0,
                12.0,
                2519,
                true,
                fuel = "HVO",
                station = a.name,
                stationId = a.id,
                at = first + 30_000,
                stop = "two",
                pricePerLiter = 2.099,
            ),
        )
    val broken = book.copy(fills = book.fills + fragments)

    fun run(
        stations: List<Station> = listOf(a, b),
        receipts: List<List<Receipt>> = listOf(morning, evening),
        request: DayRequest = day,
        owner: String = car.id,
    ): PhotoRun {
        val done = mutableListOf<PhotoOutcome>()
        val sets = receipts.mapIndexed { i, items ->
            val start = if (i == 0) first else second
            val shots = items.mapIndexed { j, r ->
                val p = CameraPhoto(100L * (i + 1) + j, start + j * 30_000L)
                val match = PhotoHit(r, r.odometer != null, source = p, engine = Engine.GEMMA)
                done += PhotoOutcome(p, match)
                p
            }
            PhotoSet(shots, listOf(stations[i]), PhotoMatch.GPS)
        }
        return PhotoRun(
            owner,
            PhotoMode.DAY,
            sets,
            System.currentTimeMillis(),
            true,
            done = done,
            day = request,
        )
    }
}

class DayReviewTest {
    private val sample = DayExample()

    @Test
    fun previousAndNextReadingsAnchorTheSelectedDateInsteadOfTheCurrentOdometer() =
        with(sample) {
            val read = run().dayRead(null)
            val view = read.preview(broken)
            assertEquals(listOf(DayChange.JOIN, DayChange.NEW), view.items.map { it.change })
            assertEquals(2, view.selected.size)
            assertTrue(view.untouched.isEmpty())
            assertEquals(4, broken.fills.size)
            val after = view.applyTo(broken)
            assertEquals(5, after.fills.size)
            assertEquals(listOf(start, next), after.fills.take(2))
            val stops = after.fills.filter { it.date == day.date }.visits()
            assertEquals(2, stops.size)
            val pair = stops.single { it.size == 2 }
            assertEquals(1, pair.count { it.full })
            assertEquals("test", pair.single { it.id == "first" }.note)
            assertEquals(setOf("first", "second"), pair.map { it.id }.toSet())
            assertEquals(40.0, pair.sumOf { it.liters }, 0.01)
            assertEquals(a.id, pair.first().stationId)
            val later = stops.single { it.size == 1 }.single()
            assertEquals(b.id, later.stationId)
            assertEquals("Diesel", later.fuel)
            assertTrue(later.full)
            assertEquals(40400.0, later.km, 0.0)
            val again = run().dayRead(null).preview(after)
            assertTrue(again.items.all { it.change == DayChange.SAME })
            assertTrue(again.selected.isEmpty())
            assertTrue(read.preview(after).selected.isEmpty())
            assertTrue(runCatching { view.applyTo(after) }.isFailure)
            val undo = broken.dayCorrection(after, car.id, day.date)
            assertEquals(broken, undo.restored(after))
            val edited =
                after.copy(
                    fills = after.fills.map { if (it.id == "first") it.copy(note = "edit") else it }
                )
            assertFalse(undo.current(edited))
        }

    @Test
    fun dailyUndoCanRemoveOnlyTheNewLinesAndKeepsLaterPurchases() =
        with(sample) {
            val after = run().dayRead(null).preview(book).applyTo(book)
            val undo = book.dayCorrection(after, car.id, day.date)
            assertTrue(undo.before.isEmpty())
            val extra = next.copy(id = "extra", km = 46010.0)
            assertEquals(
                book.copy(fills = book.fills + extra),
                undo.restored(after.copy(fills = after.fills + extra)),
            )
            assertNull(book.newCorrection(after))
        }

    @Test
    fun aVisitAtTheSameStationHoursLaterDoesNotEraseTheFirstOrUnmatchedPurchases() =
        with(sample) {
            val other =
                fragments
                    .first()
                    .copy(
                        id = "keep",
                        stop = "keep",
                        stationId = "local-c",
                        km = 40200.0,
                        liters = 6.0,
                        cents = 1150,
                        pricePerLiter = null,
                        at = first + 2 * 3600000,
                        full = false,
                    )
            val old = broken.copy(fills = broken.fills + other)
            val read = run(stations = listOf(a, a)).dayRead(null)
            val key = read.visits.first().batch.id
            val choice = mapOf(key to DayChoice(include = false))
            val preview = read.preview(old, choice)
            assertEquals(listOf(other), preview.untouched)
            assertEquals(1, preview.selected.size)
            val saved = preview.applyTo(old)
            assertTrue(saved.fills.containsAll(old.fills))
            assertEquals(a.id, saved.fills.last().stationId)
            assertEquals(
                3,
                saved.fills.filter { it.date == day.date && it.stationId == a.id }.visits().size,
            )
            val both = read.preview(saved)
            assertEquals(listOf(DayChange.JOIN, DayChange.SAME), both.items.map { it.change })
            assertEquals(1, both.selected.size)
            val combined = both.applyTo(saved)
            assertEquals(saved.fills.size, combined.fills.size)
            assertTrue(other in combined.fills)
        }

    @Test
    fun guessedChangesToPreviouslySavedReadingsMustBeExplicit() =
        with(sample) {
            val wrong = fragments.map { it.copy(km = 39600.0) }
            val existing = book.copy(fills = book.fills + wrong)
            val read = run().dayRead(null)
            val check = read.preview(existing)
            assertEquals(DayChange.CORRECT, check.items.first().change)
            assertFalse(check.items.first() in check.selected)
            val difference = check.items.first().differences.single()
            assertTrue(check.items.first().unresolved)
            assertFalse(check.items.first().enabled)
            val approved =
                mapOf(
                    check.items.first().id to
                        DayChoice(
                            include = true,
                            full = false,
                            picks = mapOf(difference.key to MergeSource.PHOTO),
                        )
                )
            val fresh = read.preview(existing, approved).applyTo(existing)
            assertTrue(
                fresh.fills
                    .filter { it.id in setOf("first", "second") }
                    .all { !it.full && it.km == 40000.0 }
            )
            assertEquals(existing, existing.dayCorrection(fresh, car.id, day.date).restored(fresh))
            val clash =
                broken.copy(
                    fills = broken.fills + fragments.first().copy(id = "copy", stop = "copy")
                )
            val unclear = read.preview(clash)
            assertEquals(DayChange.CONFLICT, unclear.items.first().change)
            assertTrue(unclear.applyTo(clash).fills.containsAll(clash.fills))
        }

    @Test
    fun twoClaimsOnTheSameMileageAreExcludedAndAnActiveStopStaysOut() =
        with(sample) {
            val repeated = run(receipts = listOf(morning, morning)).dayRead(null)
            assertTrue(repeated.preview(book).items.all { it.change == DayChange.CONFLICT })
            val normal = run().dayRead(null)
            val live = normal.preview(book, active = normal.visits.first().batch)
            assertEquals(DayChange.ACTIVE, live.items.first().change)
            assertTrue(live.selected.none { it.change == DayChange.ACTIVE })
            val invalid =
                run(receipts = listOf(listOf(big, meter.copy(odometer = 960.0)))).dayRead(null)
            assertEquals(DayChange.UNCLEAR, invalid.preview(book).items.single().change)
            val missing = run(receipts = listOf(listOf(small))).dayRead(null)
            val key = missing.visits.single().batch.id
            val manual =
                missing.preview(book, mapOf(key to DayChoice(odometerKm = 40000.0, include = true)))
            assertEquals(1, manual.selected.size)
            assertEquals(39.0, manual.items.single().plan!!.expectedL!!, .001)
        }

    @Test
    fun olderGalleryIdsNeverEnterTheBookAndSingleVisitRetriesOnlyReplaceTheirOwnResult() =
        with(sample) {
            val original = run().dayRead(null)
            val prior = original.visits.last()
            val key = original.visits.first().batch.id
            val retry = run(receipts = listOf(listOf(big, meter)), request = day.copy(focus = key))
            val fresh = retry.dayRead(original)
            assertEquals(prior, fresh.visits.last())
            assertEquals(key, fresh.visits.first().batch.id)
            assertEquals(1, fresh.visits.first().batch.purchases.size)
            assertTrue(runCatching { retry.dayRead(null) }.isFailure)
            val similar = prior.batch.copy(hits = prior.batch.hits.take(1))
            val preview = original.preview(book)
            assertTrue(preview.covers(similar))
            assertFalse(preview.covers(similar.copy(car = "other")))
            assertFalse(
                preview.covers(
                    similar.copy(
                        hits = similar.hits + PhotoHit(big, source = CameraPhoto(9999L, second))
                    )
                )
            )
            assertFalse(preview.covers(similar.copy(stations = listOf(a))))
        }

    @Test
    fun entireDayIncludesTheTwoDstBoundariesAndHasNoPerStopQuota() =
        with(sample) {
            val zone = ZoneId.of("Europe/Zurich")
            for ((date, hours) in listOf("2026-03-29" to 23L, "2026-10-25" to 25L)) {
                val request = DayRequest.create(LocalDate.parse(date), zone = zone)
                assertEquals(hours * 3600000, request.end + 1 - request.start)
                assertEquals(
                    request.end + 1,
                    DayRequest.create(LocalDate.parse(date).plusDays(1), zone = zone).start,
                )
            }
            val all =
                List(58) { i -> LocatedShot(CameraPhoto(i + 1L, first + i * 1000), listOf(a)) } +
                    LocatedShot(CameraPhoto(100L, second), listOf(b))
            val groups =
                planPhotos(
                    all,
                    all.map { it.photo }.toSet(),
                    car.id,
                    emptyList(),
                    PhotoMode.DAY,
                    3,
                    second,
                )
            assertEquals(listOf(58, 1), groups.map { it.photos.size })
            assertEquals(listOf(a, b), groups.flatMap { it.stations })
        }
}
