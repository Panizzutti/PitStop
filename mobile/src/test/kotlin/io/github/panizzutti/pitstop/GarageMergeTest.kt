package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.data.*
import org.junit.Assert.*
import org.junit.Test

class GarageMergeTest {
    private val car = Vehicle("v1", "Car")
    private val fill = Fill("f1", car.id, "2026-03-03", 200.0, 12.0)
    private val cost = Cost("c1", car.id, "2026-03-04", "Oil", "Maintenance", 4000)
    private val drive = Drive("d1", car.id, "BT", listOf(Reading(1500L, speed = 5.0)))
    private val base =
        Book(
            vehicles = listOf(car),
            fills = listOf(fill),
            costs = listOf(cost),
            drives = listOf(drive),
        )
    private val hashes = base.hashes()

    private fun assertChoice(kept: Book) {
        for (onPhone in listOf(true, false)) {
            val phone = if (onPhone) kept else Book()
            val cloud = if (onPhone) Book() else kept
            val preserve = merge(phone, cloud, hashes, onPhone)
            val delete = merge(phone, cloud, hashes, !onPhone)
            assertEquals(1, preserve.conflicts)
            assertEquals(preserve.conflicts, delete.conflicts)
            assertEquals(kept, preserve.combined)
            assertEquals(0, preserve.deletions)
            assertEquals(Book(), delete.combined)
            assertEquals(kept.all().size, delete.deletions)
        }
    }

    @Test
    fun restoringACarWithANewPurchaseKeepsItsWholeHistory() {
        assertChoice(base.copy(fills = listOf(fill, fill.copy(id = "f2", km = 350.0))))
    }

    @Test
    fun editingACostOnOneDeviceAndRemovingTheCarOnAnotherIsOneConflictOnBoth() {
        assertChoice(base.copy(costs = listOf(cost.copy(cents = 4500))))
    }

    @Test
    fun keepingARenamedCarRetainsItsExpensesAndTrips() {
        assertChoice(base.copy(vehicles = listOf(car.copy(name = "New name"))))
    }

    @Test
    fun uncontestedCarAndRecordDeletionsStillPropagate() {
        val deleted = merge(Book(), base, hashes, false)
        assertEquals(0, deleted.conflicts)
        assertEquals(Book(), deleted.combined)
        val withoutExpense = base.copy(costs = emptyList())
        val removedCost = merge(withoutExpense, base, hashes, false)
        assertEquals(0, removedCost.conflicts)
        assertEquals(withoutExpense, removedCost.combined)
    }

    @Test
    fun anotherVehicleIsMergedIndependently() {
        val second = Vehicle("v2", "Second")
        val previous = base.copy(vehicles = listOf(car, second))
        val local = Book(vehicles = listOf(second.copy(name = "Changed")))
        val cloud = previous.copy(fills = listOf(fill.copy(liters = 15.0)))
        val out = merge(local, cloud, previous.hashes(), false)
        assertEquals(1, out.conflicts)
        assertEquals((local.vehicles + car).toSet(), out.combined.vehicles.toSet())
        assertEquals(cloud.fills, out.combined.fills)
        assertEquals(cloud.drives, out.combined.drives)
        assertEquals(cloud.costs, out.combined.costs)
    }
}
