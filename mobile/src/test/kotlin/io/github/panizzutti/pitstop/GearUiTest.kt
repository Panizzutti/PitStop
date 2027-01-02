package io.github.panizzutti.pitstop

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.ui.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "en-rGB-w320dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GearUiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test
    fun onlyFreshConfirmedRegenerationAppearsAboveTheDials() {
        ui.waitUntil(20000) {
            ui.onAllNodesWithText("Explore demo").fetchSemanticsNodes().isNotEmpty()
        }
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        val book = sampleBook()
        val car = book.vehicles.single()
        fun show(running: Boolean?, age: Long = 0L) {
            model.link =
                Link(
                    LinkPhase.READING,
                    car.id,
                    live =
                        Reading(
                            at = System.currentTimeMillis() - age,
                            speed = 70.0,
                            rpm = 1900.0,
                            filter =
                                FilterReading(requested = true, allowed = true, running = running),
                        ),
                )
        }
        ui.runOnIdle {
            model.local = Local(book = book, selected = car.id, ready = true)
            show(null)
        }
        val banner = ui.onNodeWithText("DPF regeneration in progress")
        banner.assertDoesNotExist()
        ui.runOnIdle { show(true) }
        banner.assertIsDisplayed()
        ui.runOnIdle { show(false) }
        banner.assertDoesNotExist()
        ui.runOnIdle {
            model.language(true)
            model.go(Page.COCKPIT)
            show(true)
        }
        val it = ui.onNodeWithText("Rigenerazione DPF in corso")
        it.assertIsDisplayed()
        ui.runOnIdle { show(true, 10_000) }
        it.assertDoesNotExist()
    }

    @Test
    fun shiftHintsShareTheDialsAndDisappearWithTheLiveSignal() {
        ui.waitUntil(20000) {
            ui.onAllNodesWithText("Explore demo").fetchSemanticsNodes().isNotEmpty()
        }
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        val book = sampleBook()
        val car = book.vehicles.single()
        fun show(current: Int, target: Int, age: Long = 0L) {
            val now = System.currentTimeMillis()
            model.link =
                Link(
                    LinkPhase.READING,
                    car.id,
                    live = Reading(at = now, speed = 80.0, rpm = 2500.0),
                    gear = GearHint(current = current, target = target, at = now - age),
                )
        }
        ui.runOnIdle {
            model.local = Local(book = book, selected = car.id, ready = true)
            show(4, 5, age = 30_000L)
        }
        ui.onNodeWithContentDescription("Gear unavailable").assertIsDisplayed()
        ui.runOnIdle { show(4, 5) }
        ui.onNodeWithContentDescription("Estimated gear 4. Suggested upshift to 5.")
            .assertIsDisplayed()
        ui.onNodeWithText("2500", useUnmergedTree = true).assertIsDisplayed()
        ui.runOnIdle {
            model.language(true)
            model.go(Page.COCKPIT)
            show(5, 4)
        }
        ui.onNodeWithContentDescription("Marcia stimata 5. Consiglio di scalare in 4ª.")
            .assertIsDisplayed()
        ui.runOnIdle {
            model.link =
                model.link.copy(gear = GearHint(4, at = System.currentTimeMillis(), hold = true))
        }
        ui.onNodeWithContentDescription("Mantieni la 4ª marcia").assertIsDisplayed()
        ui.runOnIdle { model.link = model.link.copy(live = null) }
        ui.onNodeWithContentDescription("Marcia non disponibile").assertIsDisplayed()
        ui.runOnIdle { model.link = model.link.copy(gear = null) }
        ui.onNodeWithContentDescription("Marcia", substring = true).assertDoesNotExist()
    }
}
