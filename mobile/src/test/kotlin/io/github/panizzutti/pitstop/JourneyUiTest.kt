package io.github.panizzutti.pitstop

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.i18n.Language
import io.github.panizzutti.pitstop.obd.Link
import io.github.panizzutti.pitstop.obd.LinkPhase
import io.github.panizzutti.pitstop.ui.*
import java.io.File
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
class JourneyUiTest {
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

    private fun start(language: Language, demo: Boolean = true): GarageUi {
        ui.waitUntil(20_000) {
            ui.onAllNodesWithText("Explore demo").fetchSemanticsNodes().isNotEmpty()
        }
        val u = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        ui.runOnIdle {
            u.language(language)
            if (demo) u.demo(true)
        }
        ui.waitForIdle()
        assertEquals(Page.HOME, u.current.page)
        assertFalse(u.spotter.quick)
        return u
    }

    private fun wait(text: String) {
        ui.waitUntil(15_000) {
            ui.waitForIdle()
            ui.onAllNodesWithText(text, ignoreCase = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun click(text: String) =
        ui.onAllNodesWithText(text).onFirst().performSemanticsAction(SemanticsActions.OnClick)

    private fun run(language: Language, tag: String) {
        val u = start(language)
        val t = u.t
        capture("home-journeys-$tag")
        ui.onNodeWithText(t(R.string.j_title))
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        wait(t(R.string.j_latest))
        capture("trips-$tag")
        click(t(R.string.j_replay))
        wait(t(R.string.j_map))
        capture("replay-$tag")
        ui.onNodeWithContentDescription(t(R.string.j_play)).performClick()
        ui.onNodeWithContentDescription(t(R.string.j_pause)).performClick()
        ui.runOnIdle { u.back() }
        wait(t(R.string.j_latest))
        click(t(R.string.j_trends))
        wait(t(R.string.j_dpf))
        capture("trends-$tag")
        click(t(R.string.j_lab))
        wait(t(R.string.j_hvo_how))
        capture("lab-$tag")
        click(t(R.string.j_moments))
        wait(t(R.string.j_how))
        capture("moments-$tag")
        ui.onAllNodesWithText(
                t.time(u.book.summary(u.car!!.id).drives.first().start + 22 * 15_000L)
            )
            .onFirst()
            .performSemanticsAction(SemanticsActions.OnClick)
        wait(t(R.string.j_share))
        capture("moment-$tag")
        ui.runOnIdle { u.back() }
        assertEquals(1, u.journeyTab)
    }

    @Test fun italian() = run(Language.IT, "it")

    @Test fun english() = run(Language.EN, "en")

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h644dp-xhdpi")
    fun smallItalian() = run(Language.IT, "compact-it")

    @Test
    fun firstQuickPlateWaitsForCatalogueAndIsRecordedOnce() {
        val s = start(Language.EN, false).spotter
        ui.runOnIdle {
            s.enter(quickVoice = true)
            s.listen = false
            s.autoRead(false)
            assertTrue(s.canDictate)
            assertNull(s.catalog)
            s.startCommand()
            val choices = mutableListOf("thirty three slash twelve oh three")
            s.interpret(choices)
            choices.clear()
            assertFalse(s.canDictate)
        }
        ui.waitUntil(15000) {
            ui.waitForIdle()
            s.ready && !s.writing && s.journal.history.isNotEmpty()
        }
        val event = s.journal.history.single()
        assertTrue(s.canDictate)
        assertEquals("1203", event.plate.un)
        assertEquals("33", event.plate.hin)
        ui.runOnIdle { s.closeQuick() }
    }

    private fun identify(s: Spotter, code: String) {
        ui.runOnIdle {
            if (!s.quick) s.enter(quickVoice = true)
            s.listen = false
            s.autoRead(false)
            s.startCommand()
            s.interpret(listOf(code))
        }
        ui.waitUntil(15_000) {
            ui.waitForIdle()
            !s.writing && s.selected?.un == code
        }
    }

    @Test
    fun dashboardDisplaysTheMatchingRarityForEachSighting() {
        val s = start(Language.IT).spotter
        val samples =
            listOf(
                "1203" to "Comune",
                "1011" to "Non comune",
                "1006" to "Raro",
                "1044" to "Epico",
                "1845" to "Leggendario",
            )
        for ((code, rank) in samples) {
            identify(s, code)
            ui.onNodeWithText(rank).assertIsDisplayed()
            capture("un-rank-$code")
        }
    }

    @Test
    @Config(qualifiers = "en-rGB-w784dp-h362dp-land-xhdpi")
    fun landscapeMatchLeavesTheLeftTwoThirdsOfTheDashboardClear() {
        val u = start(Language.IT)
        ui.runOnIdle { u.go(Page.COCKPIT) }
        identify(u.spotter, "1203")
        val name = ui.onNodeWithText("Benzina").assertIsDisplayed().fetchSemanticsNode()
        val screen = ui.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue(name.boundsInRoot.left >= screen.width * 2f / 3)
        ui.onNodeWithContentDescription("Ascolta").assertIsDisplayed()
        capture("un-quick-land-it")
    }

    @Test
    fun dashboardMatchStaysForFiveSecondsAndNextMatchResetsTimer() {
        val u = start(Language.IT)
        val s = u.spotter
        identify(s, "1203")
        ui.onNodeWithText("Benzina").assertIsDisplayed()
        ui.onNodeWithContentDescription("Ascolta").assertIsDisplayed()
        ui.onNodeWithText("Detta").assertIsDisplayed()
        val screen = ui.onRoot().fetchSemanticsNode().boundsInRoot
        val name = ui.onNodeWithText("Benzina").fetchSemanticsNode()
        // The dashboard reserves the bottom navigation bar below the card.
        assertTrue(name.boundsInRoot.top > screen.height * .57f)
        capture("un-quick-it")
        ui.mainClock.advanceTimeBy(4_000)
        assertTrue(s.quick)
        identify(s, "1202")
        ui.mainClock.advanceTimeBy(4_000)
        assertTrue(s.quick)
        ui.mainClock.advanceTimeBy(1_200)
        ui.waitForIdle()
        assertFalse(s.quick)
        assertEquals(Page.HOME, u.current.page)
    }

    @Test
    fun closingQuickVoiceWhileLookingUpACodeDiscardsTheResult() {
        val s = start(Language.IT, false).spotter
        ui.runOnIdle {
            s.enter(quickVoice = true)
            s.listen = false
            s.startCommand()
            s.interpret(listOf("30 barra 1202"))
            assertFalse(s.canDictate)
            s.closeQuick()
        }
        ui.waitUntil(15000) {
            ui.waitForIdle()
            s.ready
        }
        assertFalse(s.quick)
        assertFalse(s.writing)
        assertNull(s.toRead)
        assertTrue(s.journal.history.isEmpty())
    }

    @Test
    fun dashboardAndQuickVoiceMarkWithoutUnEntry() {
        val u = start(Language.IT, false)
        val c = Vehicle(name = "Test")
        val app = u.app
        runBlocking { app.store.edit { Book(vehicles = listOf(c)) } }
        ui.waitUntil(8_000) {
            ui.waitForIdle()
            u.car?.id == c.id
        }
        val now = System.currentTimeMillis()
        val p = Reading(now, rpm = 1800.0, speed = 50.0, coolant = 86.0, volts = 14.0, rate = 4.0)
        app.journal.moments.push(c.id, "session", null, p)
        ui.runOnIdle {
            app.link.value = Link(LinkPhase.READING, c.id, null, p, "session")
            u.go(Page.COCKPIT)
        }
        ui.waitForIdle()
        ui.onNodeWithContentDescription(u.t(R.string.j_mark)).assertIsDisplayed()
        capture("cockpit-mark-it")
        val s = u.spotter
        ui.runOnIdle {
            s.enter(quickVoice = true)
            s.listen = false
        }
        ui.runOnIdle {
            assertTrue(s.canDictate)
            assertFalse(s.ready)
            val captureAt = System.currentTimeMillis()
            app.journal.moments.push(c.id, "session", null, p.copy(at = captureAt))
            s.startCommand()
            s.interpret(listOf("Pit Stop, segna questo momento!", "1203"))
        }
        assertFalse(s.quick)
        assertNull(s.catalog)
        assertTrue(s.journal.history.isEmpty())
        assertEquals(Page.COCKPIT, u.current.page)
        runBlocking {
            app.journal.moments.finish("session")
            app.journal.flush()
            assertEquals(1, app.journal.cards(c.id).size)
        }
    }
}
