package io.github.panizzutti.pitstop

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.panizzutti.pitstop.ui.*
import java.io.File
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "en-rGB-w392dp-h824dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun capture(file: String) {
        val dir = System.getenv("PITSTOP_SCREENSHOTS") ?: return
        ui.waitForIdle()
        val bitmap = ui.runOnIdle {
            val view = ui.activity.window.decorView
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also {
                view.draw(Canvas(it))
            }
        }
        File(dir, "$file.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun waitForApp() {
        ui.waitUntil(20000) {
            ui.onAllNodesWithText("Explore demo").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun demoUsesSeparateDataAndSupportsComponentSelection() {
        waitForApp()
        capture("welcome-en")
        ui.onNodeWithText("EN").performClick()
        ui.onNodeWithText("Importa da Fuelio").assertExists()
        capture("welcome-it")
        ui.onNodeWithText("IT").performClick()
        ui.onNodeWithText("Explore demo")
            .performScrollTo()
            .assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("Aurora GT").assertExists()
        capture("dashboard-en")
        ui.onNodeWithContentDescription("OBD-II").performClick()
        ui.onNodeWithText("Engine speed").assertExists()
        ui.onNodeWithContentDescription("Fuel level", substring = true).performClick()
        ui.onNodeWithText("Fuel level").assertExists()
        capture("diagnostics-en")
        ui.onNodeWithText("Log").performClick()
        ui.onNodeWithText("Logbook").assertExists()
        capture("log-en")
        ui.onNodeWithText("Charts").performClick()
        ui.onNodeWithText("Statistics").assertExists()
        capture("statistics-en")
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithContentDescription("New fill-up").performClick()
        ui.onNodeWithText("Pump / receipt").assertExists()
        capture("fill-en")
        ui.onNodeWithText("Pump / receipt").performClick()
        ui.onNodeWithText("Take photo").assertExists()
        ui.onNodeWithContentDescription("Close").performClick()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("Exit", substring = true).performClick()
        ui.onNodeWithText("Explore demo").assertExists()
        Assert.assertTrue(
            (ui.activity.application as GarageApp).store.state.value.book.vehicles.isEmpty()
        )
    }

    @Test
    fun tripBlendAndFilter() {
        waitForApp()
        ui.onNodeWithText("Explore demo")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        ui.runOnIdle { model.language(true) }
        capture("dashboard-it")
        ui.onNodeWithText("Aggiorna km")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("Da reintegrare", substring = true).assertExists()
        capture("trip-it")
        ui.onNodeWithText("HVO e gasolio")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("HVO  30%").assertExists()
        capture("blend-it")
        ui.onAllNodes(hasSetTextAction()).onFirst().performScrollTo().performTextReplacement("40")
        ui.onNodeWithText("12,00 L").assertExists()
        ui.onNodeWithText("28,00 L").assertExists()
        ui.onNodeWithText("Verifica rifornimento")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("Controlla le voci")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("Salva").performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForIdle()
        ui.runOnIdle {
            val rows = model.book.fills.takeLast(2)
            Assert.assertEquals(1, rows.map { it.stop }.distinct().size)
            Assert.assertEquals(listOf(false, true), rows.map { it.full })
            Assert.assertEquals(40.0, rows.sumOf { it.liters }, 0.0)
            Assert.assertTrue(model.local.book.vehicles.isEmpty())
        }
        ui.onNodeWithContentDescription("OBD-II").performClick()
        ui.onNodeWithText("DPF e fuliggine")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onAllNodesWithText("Fuliggine").onFirst().assertExists()
        ui.mainClock.advanceTimeBy(6000)
        ui.waitForIdle()
        capture("filter-it")
        ui.onNodeWithText("Sessioni registrate", ignoreCase = true).performScrollTo()
        capture("filter-history-it")
    }

    @Test
    fun blendCanTakeTwoPricesFromOneStation() {
        waitForApp()
        ui.onNodeWithText("Explore demo")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        ui.onNodeWithText("HVO & diesel")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onAllNodes(hasSetTextAction()).onFirst().performScrollTo().performTextReplacement("40")
        ui.onNodeWithText("Find a station")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.waitUntil(20000) {
            ui.onAllNodesWithContentDescription("Show on map").fetchSemanticsNodes().isNotEmpty()
        }
        // Native tiles are optional. The same selection works in the fallback list.
        ui.onAllNodesWithText("Nord · Torino")
            .onFirst()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("Use both prices")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("Estimated cost", substring = true).assertExists()
        ui.onNodeWithText("12.00 L").assertExists()
        ui.onNodeWithText("Review fill-up")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("Check entries")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("Save").performSemanticsAction(SemanticsActions.OnClick)
        ui.runOnIdle {
            val stop = model.book.fills.takeLast(2)
            Assert.assertEquals(1, stop.map { it.stationId }.distinct().size)
            Assert.assertEquals("demo-0", stop.first().stationId)
            Assert.assertEquals(listOf(1.779, 1.689), stop.map { it.pricePerLiter })
            Assert.assertEquals(40.0, stop.sumOf { it.liters }, 0.0)
        }
    }

    @Test
    fun createVehicleAndFill() {
        waitForApp()
        ui.onNodeWithText("Add a vehicle")
            .performScrollTo()
            .assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onAllNodes(hasSetTextAction())[0].performTextInput("Aurora GT")
        ui.onNodeWithText("Save vehicle")
            .performScrollTo()
            .assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        // The name is already present in the editor while the database write is pending.
        ui.waitUntil(15000) {
            ui.onAllNodesWithContentDescription("New fill-up").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText("Aurora GT").assertExists()
        ui.onNodeWithContentDescription("New fill-up").performClick()
        val inputs = ui.onAllNodes(hasSetTextAction())
        inputs[0].performTextInput("84000")
        ui.onNodeWithText("84000").assertExists()
        inputs[2].performScrollTo().performTextInput("32.48")
        inputs[3].performScrollTo().performTextInput("1.839")
        ui.onNodeWithText("59.73").assertExists()
        ui.onNodeWithText("Save fill-up")
            .performScrollTo()
            .assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForIdle()
        val store = (ui.activity.application as GarageApp).store
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        Assert.assertSame(store, model.app.store)
        ui.waitUntil(15000) {
            ui.onAllNodesWithContentDescription("New fill-up").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText("32.48 L", substring = true).assertExists()
        val fill = store.state.value.book.fills.single()
        Assert.assertEquals(5973L, fill.cents)
        Assert.assertEquals(84000.0, fill.km, 0.0)
        ui.onNodeWithContentDescription("More").performClick()
        ui.onNodeWithText("Fuel stop detection").performScrollTo().performClick()
        ui.mainClock.advanceTimeBy(6000)
        capture("stops-en")
        ui.onNodeWithText("Detect fuel stops").performClick()
        ui.onNodeWithText("Enable detection?").assertExists()
        ui.onNodeWithText("Cancel").performClick()
        ui.onNodeWithText("Off · no location or gallery monitoring").assertExists()
        ui.onNodeWithText("Add at my location").performScrollTo().assertIsEnabled()
        Assert.assertFalse(model.app.watch.running.value)
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithContentDescription("OBD-II").performClick()
        ui.onNodeWithText("Connect adapter").performScrollTo().performClick()
        ui.onNodeWithText("Paired devices").assertExists()
        ui.onNodeWithText("BLE").performClick()
        ui.onNodeWithText("Scan nearby").assertExists()
        ui.onNodeWithText("Wi-Fi").performClick()
        ui.onNodeWithText("35000").assertExists()
        ui.runOnIdle { model.language(true) }
        ui.onNodeWithText("Indirizzo").assertExists()
    }
}
