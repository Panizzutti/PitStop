package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*
import io.github.panizzutti.pitstop.ui.editedPump
import io.github.panizzutti.pitstop.ui.visits
import org.junit.Assert.*
import org.junit.Test

class DayMergeTest {
    private val sample = DayExample()

    private fun DayItem.pick(side: MergeSource) =
        mapOf(id to DayChoice(picks = differences.associate { it.key to side }))

    @Test
    fun anObviousDecimalErrorHasAnExplanationAndRequiresAcceptance() =
        with(sample) {
            val old = fragments.first()
            val read = run(receipts = listOf(morning)).dayRead(null)
            for (error in
                listOf(
                    old.copy(liters = 280.0),
                    old.copy(liters = 2.8),
                    old.copy(cents = 58770),
                    old.copy(pricePerLiter = 2099.0),
                    old.copy(liters = 280.0, cents = 58770),
                )) {
                val ledger = book.copy(fills = book.fills + error)
                val preview = read.preview(ledger)
                val item = preview.items.single()
                assertEquals(DayChange.CORRECT, item.change)
                val delta = item.differences.single()
                assertEquals(MergeField.PURCHASE, delta.field)
                assertEquals(Advice.DECIMAL, delta.reason)
                assertEquals(MergeSource.PHOTO, delta.recommended)
                assertTrue(preview.selected.isEmpty())
                val chosen = read.preview(ledger, item.pick(MergeSource.PHOTO))
                val saved = chosen.applyTo(ledger)
                val diesel = saved.fills.single { it.id == old.id }
                assertEquals(28.0, diesel.liters, 0.0)
                assertEquals(5877L, diesel.cents)
                assertEquals(2.099, diesel.pricePerLiter!!, 0.0)
                assertEquals("test", diesel.note)
                assertEquals(12.0, saved.fills.last().liters, 0.0)
                assertEquals(ledger, ledger.dayCorrection(saved, car.id, day.date).restored(saved))
                val repeat = run(receipts = listOf(morning)).dayRead(null).preview(saved)
                assertTrue(repeat.selected.isEmpty())
                assertEquals(DayChange.SAME, repeat.items.single().change)
            }
        }

    @Test
    fun plausibleAmountsRequireAChoiceAndCannotMixTheTwoTriples() =
        with(sample) {
            val old = fragments.first().copy(liters = 30.0, cents = 6210L, pricePerLiter = 2.07)
            val ledger = book.copy(fills = book.fills + old)
            val read = run(receipts = listOf(morning)).dayRead(null)
            val item = read.preview(ledger).items.single()
            assertTrue(item.unresolved)
            assertFalse(item.enabled)
            assertNull(item.differences.single().selection)
            assertTrue(
                read.preview(ledger, mapOf(item.id to DayChoice(include = true))).selected.isEmpty()
            )
            for (side in MergeSource.entries) {
                val saved = read.preview(ledger, item.pick(side)).applyTo(ledger)
                val row = saved.fills.single { it.id == old.id }
                val chosen = if (side == MergeSource.PHOTO) fragments.first() else old
                assertEquals(
                    Triple(chosen.liters, chosen.cents, chosen.pricePerLiter),
                    Triple(row.liters, row.cents, row.pricePerLiter),
                )
                assertEquals(1, saved.fills.count { it.date == day.date && it.full })
                assertEquals(2, saved.fills.count { it.date == day.date })
            }
            val newer = book.copy(fills = book.fills + old.copy(note = "external"))
            val obsolete = read.preview(newer, item.pick(MergeSource.PHOTO))
            assertTrue(obsolete.items.single().unresolved)
            assertTrue(obsolete.selected.isEmpty())
        }

    @Test
    fun combinedCostBecomesTwoLinesWithoutAddingItTwice() =
        with(sample) {
            val old = fragments.first().copy(liters = 40.0, cents = 8396L)
            val ledger = book.copy(fills = book.fills + old)
            val read = run(receipts = listOf(morning)).dayRead(null)
            val item = read.preview(ledger).items.single()
            assertEquals(MergeField.BREAKDOWN, item.differences.single().field)
            assertEquals(Advice.BREAKDOWN, item.differences.single().reason)
            val keep = read.preview(ledger, item.pick(MergeSource.LOG))
            assertTrue(keep.selected.isEmpty())
            assertEquals(DayChange.SAME, keep.items.single().change)
            val saved = read.preview(ledger, item.pick(MergeSource.PHOTO)).applyTo(ledger)
            val rows = saved.fills.filter { it.date == day.date }
            assertEquals(2, rows.size)
            assertEquals(1, rows.visits().size)
            assertEquals(40.0, rows.sumOf { it.liters }, 0.001)
            assertEquals(8396L, rows.sumOf { it.cents!! })
            assertEquals("test", rows.single { it.fuel == "Diesel" }.note)
            val reduced =
                run(receipts = listOf(listOf(big.copy(quantity = 40.0, total = 83.96), meter)))
                    .dayRead(null)
            assertEquals(DayChange.SAME, reduced.preview(saved).items.single().change)
        }

    @Test
    fun stationMileageAndPaymentCanComeFromDifferentSourcesAndNeverLoseTheNote() =
        with(sample) {
            val old =
                fragments
                    .first()
                    .copy(stationId = b.id, station = b.name, km = 960.0, pricePerLiter = 2099.0)
            val ledger = book.copy(fills = book.fills + old)
            val read = run(receipts = listOf(morning)).dayRead(null)
            val item = read.preview(ledger).items.single()
            assertEquals(
                setOf(Advice.MILEAGE, Advice.POSITION, Advice.DECIMAL),
                item.differences.map { it.reason }.toSet(),
            )
            val choose =
                DayChoice(
                    picks =
                        item.differences.associate {
                            it.key to
                                if (it.field == MergeField.STATION) MergeSource.LOG
                                else MergeSource.PHOTO
                        }
                )
            val result = read.preview(ledger, mapOf(item.id to choose)).applyTo(ledger)
            val rows = result.fills.filter { it.date == day.date }
            assertTrue(
                rows.all { it.stationId == b.id && it.station == b.name && it.km == 40000.0 }
            )
            assertEquals(old.note, rows.single { it.id == old.id }.note)
            assertEquals(40.0, rows.sumOf { it.liters }, 0.01)
            assertEquals(2.099, rows.single { it.id == old.id }.pricePerLiter!!, 0.0)
        }

    @Test
    fun unphotographedSecondPumpIsRetainedAndIdenticalRecordsDoNotMultiply() =
        with(sample) {
            val read = run(receipts = listOf(listOf(meter, big))).dayRead(null)
            val before = read.preview(broken)
            val item = before.items.single()
            assertEquals(DayChange.JOIN, item.change)
            assertEquals("HVO", item.retained.single().fuel)
            val result = before.applyTo(broken)
            assertEquals(2, result.fills.filter { it.date == day.date }.size)
            assertEquals(
                setOf("first", "second"),
                result.fills.filter { it.date == day.date }.map { it.id }.toSet(),
            )
            assertTrue(read.preview(result).selected.isEmpty())
            val clash =
                broken.copy(
                    fills =
                        book.fills +
                            fragments.first() +
                            fragments.first().copy(id = "extra", stop = "x")
                )
            assertEquals(DayChange.CONFLICT, read.preview(clash).items.single().change)
        }

    @Test
    fun matchingIsIndependentOfPhotoOrderAndNeverCreatesAnAdditionalIdOnARetry() =
        with(sample) {
            val read = run(receipts = listOf(listOf(big, meter))).dayRead(null)
            val firstPass = read.preview(book).applyTo(book)
            val visit = read.visits.single()
            val fresh =
                run(receipts = listOf(morning), request = day.copy(focus = visit.batch.id))
                    .dayRead(read)
            val saved = fresh.preview(firstPass).applyTo(firstPass)
            val pair = saved.fills.filter { it.date == day.date }
            assertEquals(2, pair.distinctBy { it.id }.size)
            assertEquals(firstPass.fills.last().id, pair.single { it.fuel == "Diesel" }.id)
            assertEquals(
                DayChange.SAME,
                run(receipts = listOf(morning.reversed()))
                    .dayRead(null)
                    .preview(saved)
                    .items
                    .single()
                    .change,
            )
        }

    @Test
    fun secondPumpMustBeExplicitWhenOnlyOnePhotoRemains() =
        with(sample) {
            val old = fragments.first()
            val ledger = book.copy(fills = book.fills + old)
            val read = run(receipts = listOf(listOf(small, meter))).dayRead(null)
            val initial = read.preview(ledger)
            val item = initial.items.single()
            assertTrue(initial.selected.isEmpty())
            assertEquals(old, item.otherPayment)
            val decision = mapOf(item.id to DayChoice(combineWith = old))
            val preview = read.preview(ledger, decision)
            val after = preview.applyTo(ledger)
            val rows = after.fills.filter { it.date == day.date }
            assertEquals(2, rows.size)
            assertEquals(1, rows.visits().size)
            assertEquals(40.0, rows.sumOf { it.liters }, 0.001)
            assertEquals(12.0, rows.single { it.fuel == "HVO" }.liters, 0.001)
            assertEquals(old.note, rows.single { it.id == old.id }.note)
            assertTrue(read.preview(after).selected.isEmpty())
            val changed = ledger.copy(fills = book.fills + old.copy(note = "external"))
            assertTrue(read.preview(changed, decision).selected.isEmpty())
            assertNull(
                run(receipts = listOf(listOf(big, meter)))
                    .dayRead(null)
                    .preview(ledger)
                    .items
                    .single()
                    .otherPayment
            )
            val wrong = ledger.copy(fills = book.fills + old.copy(pricePerLiter = 2099.0))
            assertNull(read.preview(wrong).items.single().otherPayment)
        }

    @Test
    fun aFragmentAtAWrongStationCanBeReunitedOnlyWithMatchingPayments() =
        with(sample) {
            val old = fragments.last().copy(stationId = b.id, station = b.name)
            val ledger = book.copy(fills = book.fills + old + fragments.first())
            val read = run(receipts = listOf(morning)).dayRead(null)
            val initial = read.preview(ledger)
            val item = initial.items.single()
            assertTrue(initial.selected.isEmpty())
            assertEquals(MergeField.STATION, item.differences.single().field)
            val combined = read.preview(ledger, item.pick(MergeSource.PHOTO)).applyTo(ledger)
            assertEquals(1, combined.fills.filter { it.date == day.date }.visits().size)
            assertTrue(combined.fills.filter { it.date == day.date }.all { it.stationId == a.id })
            val unrelated =
                ledger.copy(fills = book.fills + old.copy(liters = 19.0) + fragments.first())
            assertEquals(DayChange.CONFLICT, read.preview(unrelated).items.single().change)
        }

    @Test
    fun whenThePhotoHasTheDecimalErrorPreferTheLedgerEvenIfTheLowPriceBalances() =
        with(sample) {
            val old = fragments.first()
            val ledger = book.copy(fills = book.fills + old)
            val bad = big.copy(price = .2099, total = 5.88)
            val read = run(receipts = listOf(listOf(bad, meter, small))).dayRead(null)
            val preview = read.preview(ledger)
            val item = preview.items.single()
            assertTrue(preview.selected.isEmpty())
            val delta = item.differences.single()
            assertEquals(Advice.DECIMAL, delta.reason)
            assertEquals(MergeSource.LOG, delta.recommended)
            val saved = read.preview(ledger, item.pick(MergeSource.LOG)).applyTo(ledger)
            assertEquals(8396L, saved.fills.filter { it.date == day.date }.sumOf { it.cents!! })
            assertEquals(2.099, saved.fills.single { it.id == old.id }.price!!, .0001)

            val legacy = old.copy(pricePerLiter = null, cents = 588)
            val proposal =
                run(receipts = listOf(morning))
                    .dayRead(null)
                    .preview(book.copy(fills = book.fills + legacy))
            assertEquals(
                MergeSource.PHOTO,
                proposal.items.single().differences.single().recommended,
            )
        }

    @Test
    fun aTenfoldMileageErrorCanBeOnEitherSideOfTheComparison() =
        with(sample) {
            for (inLog in listOf(true, false)) {
                val old = fragments.first().copy(km = if (inLog) 400000.0 else 40000.0)
                val ledger = book.copy(fills = listOf(start, old))
                val photographed = meter.copy(odometer = if (inLog) 40000.0 else 400000.0)
                val read = run(receipts = listOf(listOf(big, photographed, small))).dayRead(null)
                val preview = read.preview(ledger)
                val item = preview.items.single()
                val delta = item.differences.single()
                assertEquals(Advice.MILEAGE, delta.reason)
                assertEquals(if (inLog) MergeSource.PHOTO else MergeSource.LOG, delta.recommended)
                assertEquals(40000.0, item.km!!, 0.0)
                assertTrue(preview.selected.isEmpty())
            }
        }

    @Test
    fun aMissingThirdReadingCanBeCorrectedOrExcludedWithoutLosingTheOriginalScan() =
        with(sample) {
            val all = run(receipts = listOf(morning))
            val photo = all.done.first().photo
            for (failed in listOf(false, true)) {
                val read =
                    all.copy(done = listOf(PhotoOutcome(photo, null, !failed)) + all.done.drop(1))
                        .dayRead(null)
                val visit = read.visits.single()
                val preview = read.preview(book)
                assertTrue(preview.selected.isEmpty())
                assertTrue(preview.items.single().checkPhotos)
                val pump = editedPump(car, "12", "2,099", "", null)
                assertEquals(25.19, pump!!.total!!, .0001)
                val choice = DayChoice().edit(photo, pump)
                val fixed = read.preview(book, mapOf(visit.batch.id to choice))
                assertEquals(fixed, read.preview(book, mapOf(visit.batch.id to choice)))
                val result = fixed.applyTo(book)
                val selected = result.fills.filter { it.date == day.date }
                assertEquals(40.0, selected.sumOf { it.liters }, .001)
                assertEquals(1, selected.visits().size)
                assertEquals(12.0, selected.single { it.fuel == "HVO" }.liters, .001)
                val removed = choice.edit(photo, null)
                val skipped = read.preview(book, mapOf(visit.batch.id to removed)).items.single()
                assertFalse(skipped.checkPhotos)
                assertEquals(28.0, skipped.after.single().liters, .001)
                val restored = removed.edit(photo, null, restore = true)
                assertEquals(preview, read.preview(book, mapOf(visit.batch.id to restored)))
            }
            assertNull(editedPump(car, "280", "2.099", "", null))
            assertNull(editedPump(car, "28", "2099", "", null))
            assertNull(editedPump(car, "28", "2.099", "5877", null))
            assertNull(editedPump(car, "28", "2.099", "58.771", null))
            assertNull(editedPump(car, "28", "2.099", "0", null))
            assertNotNull(editedPump(car, "28", "2,099", "58,77", null))
        }
}
