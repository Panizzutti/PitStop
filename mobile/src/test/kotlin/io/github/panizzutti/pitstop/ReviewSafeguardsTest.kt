package io.github.panizzutti.pitstop

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.europe.*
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
class ReviewSafeguardsTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val car = Vehicle(id = "car", name = "Grandland", fuel = "Diesel")
    private val station =
        Station(
            "101",
            "Aurora · Torino",
            "Via Roma 10",
            45.0,
            7.6,
            listOf(Price("Gasolio", 1899, true), Price("HVO", 1899, true)),
            LocalDate.now().toString(),
        )

    private fun review(
        receipt: Receipt,
        history: List<Fill> = emptyList(),
        count: Int = 1,
    ): GarageUi {
        ui.waitUntil(20_000) {
            ui.onAllNodesWithText("Explore demo").fetchSemanticsNodes().isNotEmpty()
        }
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        val watch = model.app.watch
        runBlocking {
            model.app.store.edit { Book(vehicles = listOf(car), fills = history) }
            watch.begin(System.currentTimeMillis(), listOf(station))
            val batch =
                requireNotNull(watch.inbox.value.active)
                    .copy(
                        hits =
                            List(count) { PhotoHit(receipt) } +
                                listOf(
                                    PhotoHit(Receipt(odometer = 85394.0, distanceUnit = "km"), true)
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

    @Test
    fun correctingOneCopyOfADuplicateToTheEnglishWordDoesNotCreateTwoPurchases() {
        val u =
            review(
                Receipt(quantity = 20.0, price = 1.899, total = 37.98, fuel = "Diesel"),
                count = 2,
            )
        val fuels = ui.onAllNodes(hasSetTextAction() and hasText("Gasolio"))
        fuels.assertCountEquals(2)
        fuels[0].performScrollTo().performTextReplacement("Diesel")
        press("Confirm and save")
        ui.waitUntil(15000) {
            ui.waitForIdle()
            !u.busy
        }
        assertFalse(
            "Two photos of the same purchase must not become two fills just by language",
            u.app.store.state.value.book.fills.size > 1,
        )
    }

    @Test
    fun manualConfirmationCanKeepHvoWhenAnEqualVolumeOfDieselWasAlreadySaved() {
        val diesel =
            Fill(
                car = car.id,
                date = station.asOf,
                km = 85394.0,
                liters = 20.0,
                cents = 3798,
                fuel = "Gasolio",
                station = station.name,
                stationId = station.id,
                full = false,
            )
        val u =
            review(
                Receipt(quantity = 20.0, price = 1.899, total = 37.98, fuel = "HVO"),
                listOf(diesel),
            )
        ui.onNodeWithText(u.t(R.string.ps_review_selected_purchases)).assertExists()
        ui.onNodeWithText(u.t(R.string.ps_review_converted_gallons)).assertDoesNotExist()
        ui.onNode(hasSetTextAction() and hasText("HVO")).assertExists()
        press("Confirm and save")
        val duplicate = u.t(R.string.ps_a_purchase_is_already_in_your_log)
        ui.waitUntil(15000) {
            ui.waitForIdle()
            u.inbox.pending.isEmpty() ||
                ui.onAllNodesWithText(duplicate).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(listOf("Gasolio", "HVO"), u.book.fills.map { it.fuel })
    }

    @Test
    fun foreignGalAndUsdMustNotBeSavedAsLitresAndEuros() {
        val u =
            review(
                Receipt(
                    quantity = 10.0,
                    price = 3.9,
                    total = 39.0,
                    unit = "US_GAL",
                    currency = "USD",
                    fuel = "Diesel",
                )
            )
        ui.onNodeWithText(u.t(R.string.ps_review_converted_gallons)).assertExists()
        press(u.t(R.string.ps_enter_manually_or_skip_station))
        press(u.t(R.string.ps_confirm_and_save))
        ui.waitUntil(15000) {
            ui.waitForIdle()
            !u.busy
        }
        assertFalse(
            "Foreign 10 gal/39 USD must not become 10 L/39 EUR",
            u.app.store.state.value.book.fills.any { it.liters == 10.0 || it.cents == 3900L },
        )
    }

    @Test
    fun reconfirmingTheSamePointDoesNotDiscardThePumpAndItsPrice() {
        ui.waitUntil(20_000) {
            ui.onAllNodesWithText("Explore demo").fetchSemanticsNodes().isNotEmpty()
        }
        val u = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        ui.runOnIdle { u.demo(true) }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        try {
            val state = DetourState(u, car, Book().summary(car.id), scope)
            val site = Offer(station, station.prices.first()).forComparison()
            state.choose(site, site.cheapest, false)
            state.waypoint(Waypoint.STOP, site.pin)
            assertEquals(site, state.candidate)
            assertEquals(1.899, state.other.amount() ?: Double.NaN, .0001)
        } finally {
            scope.cancel()
        }
    }
}

class StationReceiptTest {
    @Test
    fun aTotalLineIsNotItselfAStation() {
        val r = ReceiptParser.parse("Diesel\n20.00 L\nPrice 1.899 EUR/L\nTOTAL 37.98 EUR")
        assertEquals(20.0, r.quantity ?: 0.0, 0.0)
        assertEquals(1.899, r.price ?: 0.0, 0.0)
        assertEquals(37.98, r.total ?: 0.0, 0.0)
        assertNull(r.station)
    }

    @Test
    fun fullTotalEnergiesBrandStillIdentifiesTheStation() {
        val r =
            ReceiptParser.parse(
                "TotalEnergies Lyon\nDiesel\n20.00 L\nPrice 1.899 EUR/L\nTOTAL 37.98 EUR"
            )
        assertEquals("TotalEnergies Lyon", r.station)
    }

    @Test
    fun swissFrancPurchaseCannotSilentlyLookLikeTheEuroPrice() {
        val r =
            ReceiptParser.parse(
                "Distributeur\nDiesel\n20,00 L\nPrix 1,899 CHF/L\nMontant 37,98 CHF"
            )
        assertEquals(20.0, r.quantity ?: 0.0, 0.0)
        assertEquals(1.899, r.price ?: 0.0, 0.0)
        assertEquals(37.98, r.total ?: 0.0, 0.0)
        assertEquals("CHF", r.currency)
    }
}
