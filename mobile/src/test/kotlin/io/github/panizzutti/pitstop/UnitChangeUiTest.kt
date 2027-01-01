package io.github.panizzutti.pitstop

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "en-rGB-w392dp-h824dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UnitChangeUiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val car = Vehicle("v", "Grandland", capacityL = 53.0, seedL100 = 6.0)
    private val first = Fill("a", "v", "2026-03-10", 1000.0, 40.0, 7200, fuel = "Diesel")

    private fun start(book: Book): GarageUi {
        ui.waitUntil(20000) {
            ui.onAllNodesWithText("Explore demo").fetchSemanticsNodes().isNotEmpty()
        }
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        runBlocking { model.app.store.restore(book.checked()) }
        ui.waitUntil(20000) {
            ui.onAllNodesWithContentDescription("New fill-up").fetchSemanticsNodes().isNotEmpty()
        }
        ui.runOnIdle { model.language(true) }
        return model
    }

    private fun tap(text: String) =
        ui.onNodeWithText(text).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)

    @Test
    fun editingOnlyANoteAfterSwitchingToGallonsDoesNotDuplicateThePurchase() {
        val vehicle = car.copy(units = Units.US)
        val record =
            first.copy(
                km = 85394.0,
                liters = 26.91,
                pricePerLiter = 2.079,
                cents = 5595,
                full = false,
                tankAfterL = 37.0,
            )
        val book = Book(vehicles = listOf(vehicle), fills = listOf(record))
        val export = Fuelio.export(vehicle, book.summary(vehicle.id))
        val model = start(book)
        ui.runOnIdle { model.go(Page.FILL, record.id) }
        ui.onAllNodes(hasSetTextAction())
            .onLast()
            .performScrollTo()
            .performTextReplacement("Pompa 2")
        tap("Salva rifornimento")
        ui.waitUntil(15000) {
            ui.onAllNodesWithText("Salva rifornimento").fetchSemanticsNodes().isEmpty()
        }
        Store(model.app).use { db ->
            runBlocking { db.open() }
            val saved = db.state.value.book
            val edited = saved.fills.single()
            assertEquals("Pompa 2", edited.note)
            assertEquals(0 to 0, Fuelio.parse(export).countNew(saved, vehicle))
            assertEquals(record.copy(note = edited.note), edited)
        }
    }

    @Test
    fun importedPartialFromEmptyRemainsEditableAfterSwitchingToGallons() {
        val vehicle = car.copy(units = Units.US)
        val record =
            first.copy(
                liters = 10.0,
                cents = 1800,
                full = false,
                tankAfterL = 10.0,
            )
        val model = start(Book(vehicles = listOf(vehicle), fills = listOf(record)))
        ui.runOnIdle { model.go(Page.FILL, record.id) }
        ui.onNodeWithText("Salva rifornimento").performScrollTo().assertIsEnabled()
    }

    @Test
    fun importPreviewDisclosesExplicitSourceCurrencyWhenVehicleNamesMatch() {
        val foreign = car.copy(id = "ch", currency = "CHF")
        val book = Book(vehicles = listOf(foreign), fills = listOf(first.copy(car = foreign.id)))
        val source = Fuelio.parse(Fuelio.export(foreign, book.summary(foreign.id)))
        assertEquals("CHF", source.vehicle.currency)
        val model = start(Book(vehicles = listOf(car)))
        ui.runOnIdle { model.csv = source }
        ui.onAllNodesWithText("CHF", substring = true).onFirst().assertExists()
    }

    @Test
    fun aCarWithMetanoSelectedByDefaultStartsWithKilograms() {
        val vehicle = car.copy(fuel = "Metano")
        val model = start(Book(vehicles = listOf(vehicle)))
        ui.runOnIdle { model.go(Page.FILL) }
        val fields = ui.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("85394")
        fields[2].performScrollTo().performTextInput("12,5")
        fields[3].performScrollTo().performTextInput("1,4")
        tap("Salva rifornimento")
        ui.waitUntil(15000) {
            ui.onAllNodesWithText("Salva rifornimento").fetchSemanticsNodes().isEmpty()
        }
        val entry = model.app.store.state.value.book.fills.single()
        assertEquals("Metano", entry.fuel)
        assertEquals(1750L, entry.cents)
        assertEquals("kg", entry.measure)
    }

    @Test
    fun clearedTotalDoesNotReappearAsANewEntryAfterCsvExport() {
        val model = start(Book(vehicles = listOf(car)))
        ui.runOnIdle { model.go(Page.FILL) }
        val fields = ui.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("85394")
        fields[2].performScrollTo().performTextInput("20")
        fields[3].performScrollTo().performTextInput("1,8")
        fields[4].performScrollTo().performTextReplacement("")
        tap("Salva rifornimento")
        ui.waitUntil(15000) {
            ui.onAllNodesWithText("Salva rifornimento").fetchSemanticsNodes().isEmpty()
        }
        val saved = model.app.store.state.value.book
        val migration = Fuelio.parse(Fuelio.export(car, saved.summary(car.id)))
        assertEquals(0 to 0, migration.countNew(saved, car))
    }
}
