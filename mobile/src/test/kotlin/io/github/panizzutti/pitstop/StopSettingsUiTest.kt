package io.github.panizzutti.pitstop

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.europe.*
import io.github.panizzutti.pitstop.i18n.Language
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
class StopSettingsUiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val car = Vehicle(id = "car", name = "Grandland", fuel = "Diesel")
    private val station =
        Station(
            "101",
            "Aurora · Torino",
            "Via Roma 10",
            45.0,
            7.6,
            listOf(Price("Gasolio", 1899, true), Price("HVO", 1799, true)),
            LocalDate.now().toString(),
        )

    private fun start(demo: Boolean = false): GarageUi {
        ui.waitUntil(20_000) {
            ui.onAllNodesWithText("Explore demo").fetchSemanticsNodes().isNotEmpty()
        }
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        if (!demo) {
            runBlocking { model.app.store.edit { Book(vehicles = listOf(car)) } }
            ui.waitUntil(10_000) {
                ui.waitForIdle()
                model.car != null
            }
        }
        ui.runOnIdle {
            model.language(Language.EN)
            if (demo) model.demo(true)
        }
        ui.waitForIdle()
        return model
    }

    private fun active(u: GarageUi): Watch {
        val watch = u.app.watch
        runBlocking {
            watch.begin(System.currentTimeMillis(), listOf(station))
            val batch =
                requireNotNull(watch.inbox.value.active)
                    .copy(
                        hits =
                            listOf(
                                PhotoHit(Receipt(quantity = 20.0, price = 1.899, total = 37.98)),
                                PhotoHit(Receipt(odometer = 85394.0, distanceUnit = "km"), true),
                            )
                    )
            watch.update(batch)
        }
        return watch
    }

    private fun press(label: String) {
        ui.onNodeWithText(label).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
    }

    @Test
    fun firstDashboardOffersPhotosWithoutForcingLocationOrASecondPrompt() {
        val u = start()
        val watch = u.app.watch
        ui.onNodeWithText(u.t(R.string.stop_grant)).assertExists()
        ui.onNodeWithText(u.t(R.string.photo_only)).assertExists()
        press(u.t(R.string.stop_off))
        ui.waitForIdle()
        assertEquals(false, watch.enabled.value)
        assertFalse(watch.onOpen.value)
        ui.runOnIdle { u.photoVisit++ }
        ui.onNodeWithText(u.t(R.string.stop_grant)).assertDoesNotExist()
        ui.onNodeWithText(u.t(R.string.photo_recent)).performScrollTo().assertIsDisplayed()
        ui.runOnIdle { u.go(Page.FILL) }
        ui.onNodeWithText(u.t(R.string.photo_recent)).assertExists()
        ui.runOnIdle { u.go(Page.WATCH) }
        ui.onNodeWithText(u.t(R.string.photo_open)).performScrollTo().assertIsDisplayed()
        assertFalse(watch.running.value)
    }

    @Test
    fun newPhotosMustNotSilentlyGoToThePreviouslySelectedCar() {
        val u = start()
        val second = car.copy(id = "car-2", name = "Clio")
        val watch = u.app.watch
        runBlocking {
            u.app.store.edit { it.copy(vehicles = it.vehicles + second) }
            watch.begin(System.currentTimeMillis(), listOf(station))
        }
        val arrival = requireNotNull(watch.inbox.value.active)
        assertEquals(car.id, arrival.car)
        ui.runOnIdle { u.go(Page.GARAGE) }
        press("Clio")
        ui.waitUntil(10000) {
            ui.waitForIdle()
            u.car?.id == second.id
        }
        ui.runOnIdle { u.go(Page.WATCH) }
        ui.onAllNodesWithText("Clio").onFirst().assertExists()
        runBlocking {
            watch.update(
                arrival.copy(
                    hits =
                        listOf(
                            PhotoHit(Receipt(quantity = 20.0, price = 1.899, total = 37.98)),
                            PhotoHit(Receipt(odometer = 85394.0, distanceUnit = "km"), true),
                        )
                )
            )
            val action = watch.finish(false)
            assertFalse(
                "After changing to Clio, the saved photos were silently assigned to Grandland",
                action == "saved" && u.app.store.state.value.book.fills.any { it.car == car.id },
            )
        }
    }

    @Test
    fun disablingAutosaveWhileAPhotoIsBeingReviewedMustBeHonoured() {
        val u = start()
        val watch = active(u)
        ui.runOnIdle { u.go(Page.WATCH) }
        press("Save verified stops")
        assertFalse(u.app.settings.getBoolean("autoSave", true))
        assertEquals("review", runBlocking { watch.finish(false) })
        assertTrue(u.app.store.state.value.book.fills.isEmpty())
    }

    @Test
    fun disablingFullTankAtThePumpMustNotCreateAFullTank() {
        val u = start()
        val watch = active(u)
        ui.runOnIdle { u.go(Page.WATCH) }
        press("Assume full tank")
        assertFalse(u.app.settings.getBoolean("autoFull", true))
        val action = runBlocking { watch.finish(false) }
        if (action == "saved") assertFalse(u.app.store.state.value.book.fills.single().full)
        else assertEquals("review", action)
    }

    @Test
    fun editingTheDetourSurvivesActivityRecreation() {
        val u = start()
        ui.runOnIdle { u.go(Page.DETOUR) }
        val input = hasSetTextAction() and hasText(u.t(R.string.d_extra))
        ui.onNode(input).performScrollTo().performTextReplacement("14.2")
        ui.onNode(input).assert(hasText("14.2"))
        ui.activityRule.scenario.recreate()
        ui.waitForIdle()
        ui.onNode(input).assert(hasText("14.2"))
    }

    @Test
    fun myLocationInEuropeanSearchMustNotOverwriteAnExplicitRouteOrigin() {
        val u = start(demo = true)
        val c = u.car!!
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        try {
            val state = DetourState(u, c, u.book.summary(c.id), scope)
            val origin = Pin(45.33, 7.62)
            ui.runOnIdle {
                state.waypoint(Waypoint.START, origin)
                state.distance = "6.2"
                state.locate(Waypoint.AREA)
            }
            ui.waitForIdle()
            assertFalse(state.busy)
            assertEquals(
                "The search area is independent of your starting point.",
                origin,
                state.start,
            )
            assertEquals("6.2", state.distance)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun aSingleOfferMustNotResetTheSavedMixtureWhenSwitchingToBoth() {
        val u = start()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        try {
            u.app.settings.edit().putInt("ratio.car.1", 50).apply()
            val offer = StationBoard(listOf(station)).filter("", "Diesel", false, 50).single()
            ui.runOnIdle { u.compare(offer, null) }
            val state = DetourState(u, car, u.book.summary(car.id), scope)
            state.product(BOTH)
            assertEquals(50, state.ratio)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun aNonStandardProductCannotBecomeADieselQuote() {
        val u = start()
        val special = station.copy(prices = listOf(Price("Blu Super +", 2099, true)))
        val offer = StationBoard(listOf(special)).filter("", "Blu Super +", false, 30).single()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        try {
            ui.runOnIdle { u.compare(offer, null) }
            val state = DetourState(u, car, u.book.summary(car.id), scope)
            assertTrue(state.candidatePrice == null || state.candidatePrice!!.fuel == state.fuel)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun bothTheEuropeanListAndTheItalianMapRoundMixedQuotesTheSameWay() {
        val u = start()
        val errors = mutableListOf<String>()
        for (hvo in 1660..1700 step 5) {
            val prices = listOf(Price("Gasolio", 1790, true), Price("HVO", hvo, true))
            val place = station.copy(prices = prices)
            val offer = StationBoard(listOf(place)).filter("", BOTH, false, 30).single()
            val expected = offer.mapPrice(false)
            val pump = offer.forComparison()
            val got = u.t.priceLabel(pump.cheapest!!).substringBefore(' ')
            if (expected != got) errors += "$hvo: $expected map vs $got list"
        }
        assertTrue(errors.toString(), errors.isEmpty())
    }
}
