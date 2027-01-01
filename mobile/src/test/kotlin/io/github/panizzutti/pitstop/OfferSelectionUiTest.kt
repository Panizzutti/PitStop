package io.github.panizzutti.pitstop

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*
import io.github.panizzutti.pitstop.ui.*
import java.time.LocalDate
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "en-rGB-w392dp-h824dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OfferSelectionUiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val car = Vehicle(id = "car", name = "Grandland", fuel = "Diesel")
    private val station =
        Station(
            "101",
            "Aurora · Torino",
            "Via Roma 10",
            45.0,
            7.6,
            listOf(
                Price("Gasolio", 1899, true),
                Price("HVO", 1799, true),
                Price("Metano", 1559, true),
            ),
            LocalDate.now().toString(),
        )

    private fun review(receipt: Receipt, site: Station = station): GarageUi {
        ui.waitUntil(20_000) {
            ui.onAllNodesWithText("Explore demo").fetchSemanticsNodes().isNotEmpty()
        }
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        val watch = model.app.watch
        runBlocking {
            model.app.store.edit { Book(vehicles = listOf(car)) }
            watch.begin(System.currentTimeMillis(), listOf(site))
            val batch =
                requireNotNull(watch.inbox.value.active)
                    .copy(
                        hits =
                            listOf(
                                PhotoHit(receipt),
                                PhotoHit(Receipt(odometer = 85394.0, distanceUnit = "km"), true),
                            ),
                        auto = false,
                    )
            watch.update(batch)
            assertEquals("review", watch.finish(false))
        }
        ui.waitUntil(15000) {
            ui.waitForIdle()
            model.car != null && model.inbox.pending.size == 1
        }
        ui.runOnIdle { model.reviewStop(model.inbox.pending.single()) }
        ui.waitForIdle()
        return model
    }

    private fun press(label: String) {
        ui.onNodeWithText(label).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun correctedPrice(value: String, total: Double): List<Fill> {
        val u =
            review(
                Receipt(
                    quantity = 20.0,
                    price = 1.899,
                    total = total,
                    fuel = "Gasolio",
                    unit = "L",
                    currency = "EUR",
                )
            )
        ui.onNode(hasSetTextAction() and hasText("Gasolio")).assertExists()
        ui.onAllNodes(hasText("Diesel") and hasClickAction()).assertCountEquals(1)
        ui.onNode(hasSetTextAction() and hasText("1.899"))
            .performScrollTo()
            .performTextReplacement(value)
        ui.onNodeWithText(u.t(R.string.ps_receipt_price_conflict)).assertExists()
        press(u.t(R.string.ps_confirm_and_save))
        ui.waitUntil(15000) {
            ui.waitForIdle()
            !u.busy
        }
        return u.app.store.state.value.book.fills
    }

    @Test
    fun priceCorrectionAloneCannotConvertLitresToKg() {
        val saved = correctedPrice("1.559", 31.18)
        assertEquals("Gasolio", saved.single().fuel)
        assertEquals("L", saved.single().measure)
        assertFalse(
            "Explicit Gasolio/L changed by editing just the price: $saved",
            saved.any { it.measure == "kg" || it.fuel == "Metano" },
        )
    }

    @Test
    fun priceCorrectionDoesNotOverrideExplicitDieselWithHvo() {
        val saved = correctedPrice("1.799", 35.98)
        assertEquals("Gasolio", saved.single().fuel)
        assertEquals("L", saved.single().measure)
        assertFalse(
            "Explicit Gasolio changed by editing just the price: $saved",
            saved.any { it.fuel == "HVO" },
        )
    }

    @Test
    fun tappingAnExplicitHvoOfferOnTheMapResolvesTheSingleSharedPricePurchase() {
        val site =
            station.copy(prices = listOf(Price("Gasolio", 1899, true), Price("HVO", 1899, true)))
        val u = review(Receipt(quantity = 20.0, price = 1.899, total = 37.98, unit = "L"), site)
        // Supply just this station to the real list and prevent a refresh in this offline test.
        val directory = u.app.watch.directory
        directory.javaClass
            .getDeclaredField("stations")
            .apply { isAccessible = true }
            .set(directory, Stations(site.asOf, listOf(site)))
        directory.javaClass
            .getDeclaredField("nextRefresh")
            .apply { isAccessible = true }
            .setLong(directory, Long.MAX_VALUE)
        press(u.t(R.string.ps_find_on_the_map))
        val row = hasText(site.name) and hasClickAction() and hasAnyAncestor(isDialog())
        ui.waitUntil(15000) {
            ui.waitForIdle()
            ui.onAllNodes(row).fetchSemanticsNodes().size == 1
        }
        ui.onNode(row).performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText(u.t(R.string.ps_confirm_prices_at_the_pump_tap_a)).assertExists()
        val hvo = hasText("HVO") and hasText("1.899 €/L") and hasClickAction()
        ui.onNode(hvo).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForIdle()
        ui.onAllNodes(isDialog()).assertCountEquals(0)
        ui.onNode(hasSetTextAction() and hasText("HVO")).assertExists()
    }
}
