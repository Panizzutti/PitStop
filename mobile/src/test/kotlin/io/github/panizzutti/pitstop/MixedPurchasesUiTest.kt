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
class MixedPurchasesUiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val car = Vehicle("v", "Grandland", capacityL = 53.0, seedL100 = 6.0)
    private val first = Fill("a", "v", "2026-03-10", 1000.0, 40.0, 7200, fuel = "Diesel")
    private val day = "2026-03-15"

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
    fun firstProductEditCannotInvalidateAnotherProductsLevel() {
        val rows =
            blendEntries(
                car,
                1,
                day,
                1500.0,
                9.0,
                21.0,
                null,
                null,
                "Pompa",
                false,
                tankAfterL = 33.0,
            )
        val model = start(Book(vehicles = listOf(car), fills = listOf(first) + rows))
        ui.runOnIdle { model.go(Page.FILL, rows.first().id) }
        ui.onNodeWithText("9").performScrollTo().performTextReplacement("20")
        ui.onNodeWithText("Salva rifornimento").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun secondaryTankIsNotLimitedByCapacityOfTankOne() {
        val other = first.copy(id = "aux", tank = 2)
        val model = start(Book(vehicles = listOf(car), fills = listOf(first, other)))
        ui.runOnIdle { model.go(Page.BLEND, "2") }
        ui.onAllNodes(hasSetTextAction()).onFirst().performScrollTo().performTextReplacement("60")
        ui.onNodeWithText("Verifica rifornimento").performScrollTo().assertIsEnabled()
        tap("Verifica rifornimento")
        ui.onAllNodes(hasSetTextAction()).onFirst().performScrollTo().performTextReplacement("1750")
        tap("Controlla le voci")
        ui.onNodeWithText("Salva").assertExists()
    }

    @Test
    fun correctingMixedVisitMileagePersistsAsOneVisit() {
        val rows = blendEntries(car, 1, day, 1500.0, 9.0, 21.0, null, null, "Pompa", true)
        val model = start(Book(vehicles = listOf(car), fills = listOf(first) + rows))
        ui.runOnIdle { model.go(Page.FILL, rows.first().id) }
        ui.onNodeWithText("1500").performScrollTo().performTextReplacement("1501")
        tap("Salva rifornimento")
        ui.waitUntil(15000) {
            ui.onAllNodesWithText("Salva rifornimento").fetchSemanticsNodes().isEmpty()
        }
        Store(model.app).use { db ->
            runBlocking { db.open() }
            val log = db.state.value.book.summary(car.id)
            assertEquals(30.0, log.cycles.single().volume, 1e-6)
            assertEquals(501.0, log.cycles.single().distance, 1e-6)
            assertEquals(0.0, log.progress(car).topUps, 1e-6)
        }
    }
}
