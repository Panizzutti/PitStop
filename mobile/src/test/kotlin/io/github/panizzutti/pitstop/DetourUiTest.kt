package io.github.panizzutti.pitstop

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.europe.*
import io.github.panizzutti.pitstop.i18n.Language
import io.github.panizzutti.pitstop.stops.*
import io.github.panizzutti.pitstop.ui.*
import java.io.File
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "en-rGB-w392dp-h824dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DetourUiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun capture(file: String, dialog: Boolean = false) {
        val dir = System.getenv("PITSTOP_SCREENSHOTS") ?: return
        ui.waitForIdle()
        val bitmap = ui.runOnIdle {
            val view =
                if (dialog) requireNotNull(ShadowDialog.getLatestDialog()?.window?.decorView)
                else ui.activity.window.decorView
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also {
                view.draw(Canvas(it))
            }
        }
        File(dir, "$file.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun start(lang: Language, demo: Boolean = true): GarageUi {
        ui.waitUntil(20_000) {
            ui.onAllNodesWithText("Explore demo").fetchSemanticsNodes().isNotEmpty()
        }
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        if (!demo) {
            runBlocking { model.app.store.edit { Book(vehicles = listOf(Vehicle(name = "Test"))) } }
            ui.waitUntil(10_000) {
                ui.waitForIdle()
                model.car != null
            }
        }
        ui.runOnIdle {
            model.language(lang)
            if (demo) model.demo(true)
            model.go(Page.DETOUR)
        }
        ui.waitForIdle()
        return model
    }

    private fun tap(text: String) {
        ui.onAllNodesWithText(text).onFirst().performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun exercise(language: Language) {
        val u = start(language)
        val t = u.t
        val code = language.code
        ui.onNodeWithText(t(R.string.d_balance), ignoreCase = true).assertIsDisplayed()
        capture("detour-$code")
        tap(t(R.string.d_link))
        ui.waitForIdle()
        capture("europe-$code")
        tap(t(R.string.d_get_prices))
        val first = sampleStations().all.first()
        ui.waitUntil(12000) {
            ui.waitForIdle()
            ui.onAllNodesWithText(first.name).fetchSemanticsNodes().isNotEmpty()
        }
        capture("stations-$code")
        tap(first.name)
        capture("station-offer-$code", true)
        tap(t(R.string.d_pick_alt))
        ui.onNodeWithText(t(R.string.d_fields)).assertExists()
        ui.onNodeWithText(t(R.string.d_extra)).performScrollTo()
        ui.onNode(hasSetTextAction() and hasText(t(R.string.d_extra))).performTextReplacement("2")
        ui.onNodeWithText(t(R.string.d_balance), ignoreCase = true).assertExists()
        ui.onNodeWithText(t(R.string.d_via_help)).performScrollTo()
        capture("road-$code")
        tap(t(R.string.d_destination))
        ui.onNodeWithText(t(R.string.d_lat)).assertExists()
        capture("point-$code", true)
    }

    @Test fun italian() = exercise(Language.IT)

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h644dp-xhdpi")
    fun smallEnglish() = exercise(Language.EN)

    @Test
    fun manualValuesAndRegionChangesCannotReuseStaleRatesOrDistances() {
        val u = start(Language.IT, false)
        val car = u.car!!
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val state = DetourState(u, car, u.book.summary(car.id), scope)
        state.volume = "40"
        state.use = "5,5"
        state.ref = "1.85"
        state.other = "1,68"
        state.distance = "5"
        val expected = comparePumps(1.85, 1.68, 40.0, 5.5, 5.0)!!
        assertEquals(expected, state.savings())
        state.foreign = "CHF"
        assertNull(state.savings())
        state.fx = "0,91"
        assertNotNull(state.savings())
        state.waypoint(Waypoint.START, Pin(45.073, 7.684))
        assertTrue(state.distance.isEmpty())
        state.product("HVO")
        assertTrue(state.fx.isEmpty())
        assertNull(state.savings())
        state.searchCountry("AT")
        assertTrue(state.atlasMode)
        assertFalse(state.supported)
        assertEquals("EUR", state.region.currency)
        assertEquals(Pin(45.073, 7.684), state.start)
        ui.runOnIdle {
            u.switch(Page.HOME)
            u.go(Page.DETOUR, "find")
        }
        ui.onNodeWithText(u.t(R.string.d_all)).assertExists()
        tap(u.t(R.string.d_all))
        ui.onNodeWithText(u.t(R.string.d_download)).assertExists()
        capture("atlas-it")
        scope.cancel()
    }
}
