package io.github.panizzutti.pitstop

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.panizzutti.pitstop.adr.*
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.i18n.Language
import io.github.panizzutti.pitstop.ui.*
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "en-rGB-w392dp-h824dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImportAndSearchUiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun start(): GarageUi {
        ui.waitUntil(20000) {
            ui.onAllNodesWithText("Explore demo").fetchSemanticsNodes().isNotEmpty()
        }
        return ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
    }

    private fun tap(text: String) {
        ui.onNode(hasText(text) and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun preview(u: GarageUi) {
        val document = Fuelio.parse(File("../docs/samples/fuelio.csv").readText())
        ui.runOnIdle { u.csv = document }
        ui.onNodeWithText("Review import").assertExists()
    }

    private fun confirmImport(u: GarageUi): Book {
        ui.onNodeWithText("Import 4")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.waitUntil(15000) {
            ui.waitForIdle()
            u.csv == null && !u.busy
        }
        return u.app.store.state.value.book
    }

    @Test
    fun fuelioNewCarKeepsEditedNameCurrencyAndFuelThroughRecreation() {
        val u = start()
        preview(u)
        ui.onNodeWithText("HVO").performScrollTo().performTextReplacement("XTL")
        ui.onNode(hasText("Name") and hasSetTextAction())
            .performScrollTo()
            .performTextReplacement("My Opel")
        ui.onNode(hasText("Currency") and hasSetTextAction())
            .performScrollTo()
            .performTextReplacement("CHF")
        ui.onNodeWithText("XTL").assertExists()
        ui.onNodeWithText("My Opel").assertExists()
        ui.onNodeWithText("CHF").assertExists()
        ui.activityRule.scenario.recreate()
        val book = confirmImport(u)
        assertEquals(
            listOf("My Opel", "CHF", "XTL"),
            listOf(
                book.vehicles.single().name,
                book.vehicles.single().currency,
                book.fills.first { it.fuelioType == 220 }.fuel,
            ),
        )
    }

    @Test
    fun fuelioTargetSurvivesRecreationEvenWithAnotherSameNamedVehicle() {
        val u = start()
        val other = Vehicle(name = "Demo Fuelio")
        val chosen = Vehicle(name = "Grandland")
        runBlocking { u.app.store.edit { Book(vehicles = listOf(other, chosen)) } }
        ui.waitUntil(12000) {
            ui.waitForIdle()
            u.book.vehicles.size == 2
        }
        preview(u)
        ui.onNodeWithText("Grandland")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("Grandland · EUR", substring = true).assertExists()
        ui.activityRule.scenario.recreate()
        val book = confirmImport(u)
        assertEquals(
            "All four purchases should be linked to Grandland",
            4,
            book.fills.count { it.car == chosen.id },
        )
        assertTrue(book.fills.none { it.car == other.id })
    }

    @Test
    fun exactPanelSearchMatchesTheObservedTopRowInLog() {
        val u = start()
        val a = freshSighting(Plate("1993", "30"), 100000L)
        val b = freshSighting(Plate("1993", "33"), 200000L)
        val c = freshSighting(Plate("1993"), 300000L)
        runBlocking { u.app.roadLog.merge(listOf(a, b, c), AdrTest.catalog) }
        ui.runOnIdle { u.go(Page.PLATES) }
        ui.waitUntil(18000) {
            ui.waitForIdle()
            u.spotter.ready
        }
        tap("Log")
        ui.onNodeWithContentDescription("Find in sightings").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("1993")
        ui.onNodeWithText("Results · 3").assertExists()
        ui.onNode(hasSetTextAction()).performTextReplacement("30 / 1993")
        ui.onNodeWithText("Results · 1").assertExists()
        ui.onNodeWithContentDescription("Kemler 30. UN 1993").assertExists()
        ui.onNodeWithContentDescription("Kemler 33. UN 1993").assertDoesNotExist()
    }

    @Test
    fun languageAndPartialPlateSurviveActivityRecreation() {
        val u = start()
        ui.onNodeWithContentDescription("Settings").performClick()
        tap("Italiano")
        tap("Chiudi")
        ui.onNodeWithText("Codici ONU")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.waitUntil(18000) {
            ui.waitForIdle()
            u.spotter.ready
        }
        tap("Inserisci")
        tap("Riga sopra · facoltativa")
        tap("3")
        tap("3")
        ui.onNodeWithContentDescription("Conferma riga sopra").performClick()
        tap("1")
        tap("2")
        ui.activityRule.scenario.recreate()
        assertEquals(Language.IT, Language.current(ui.activity))
        tap("0")
        tap("3")
        ui.waitUntil(10000) {
            ui.waitForIdle()
            !u.spotter.writing
        }
        assertEquals(Plate("1203", "33"), u.spotter.journal.history.single().plate)
    }

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h480dp-xhdpi")
    fun shorterPhoneCanStillReachOwnCollection() {
        val u = start()
        ui.runOnIdle {
            u.demo(true)
            u.language(true)
            u.go(Page.PLATES)
        }
        ui.waitUntil(18000) {
            ui.waitForIdle()
            u.spotter.ready
        }
        ui.onNodeWithText("Benzina").performScrollTo().assertIsDisplayed()
    }
}
