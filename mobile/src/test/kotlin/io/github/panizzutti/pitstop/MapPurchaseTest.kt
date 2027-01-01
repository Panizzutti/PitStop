package io.github.panizzutti.pitstop

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.ui.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "en-rGB-w392dp-h824dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MapPurchaseTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun chooseHvo(currency: String): GarageUi {
        ui.waitUntil(20_000) {
            ui.onAllNodesWithText("Explore demo").fetchSemanticsNodes().isNotEmpty()
        }
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        ui.runOnIdle {
            model.demo(true)
            model.edit("", after = {}) { b ->
                b.copy(vehicles = b.vehicles.map { it.copy(currency = currency) })
            }
        }
        ui.waitUntil(15_000) {
            ui.waitForIdle()
            !model.busy
        }
        assertEquals(currency, model.car!!.currency)
        ui.runOnIdle { model.go(Page.MAP) }
        ui.waitUntil(20_000) {
            ui.onAllNodesWithContentDescription("Show on map").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onAllNodesWithText("Nord · Torino")
            .onFirst()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("1.779 €/L")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForIdle()
        assertEquals(Page.FILL, model.current.page)
        assertEquals("demo-0", model.fillPreset!!.station.id)
        return model
    }

    @Test
    fun pickingHvoInEuroCarriesTheLabelAndPrice() {
        val u = chooseHvo("EUR")
        assertEquals(1.779, u.fillPreset!!.amount ?: 0.0, .0001)
        assertEquals("HVO", u.fillPreset!!.label)
        ui.onNode(hasSetTextAction() and hasText("HVO")).assertExists()
    }

    @Test
    fun pickingHvoInForeignCurrencyMustStillCarryTheLabel() {
        val u = chooseHvo("CHF")
        assertNull(u.fillPreset!!.amount)
        assertEquals("HVO", u.fillPreset!!.label)
        ui.onNode(hasSetTextAction() and hasText("HVO")).assertExists()
    }
}
