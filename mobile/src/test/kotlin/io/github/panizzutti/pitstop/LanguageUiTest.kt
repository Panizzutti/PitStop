package io.github.panizzutti.pitstop

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.ViewModelProvider
import io.github.panizzutti.pitstop.adr.Plate
import io.github.panizzutti.pitstop.i18n.Language
import io.github.panizzutti.pitstop.ui.*
import java.io.File
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "en-rUS-w360dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LanguageUiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val clipped = mutableListOf<String>()

    private fun start(): GarageUi {
        ui.waitUntil(20000) {
            ui.onAllNodesWithText("Explore demo").fetchSemanticsNodes().isNotEmpty()
        }
        return ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
    }

    private fun capture(file: String) {
        val folder = System.getenv("PITSTOP_SCREENSHOTS") ?: return
        ui.waitForIdle()
        val bitmap = ui.runOnIdle {
            val view = ui.activity.window.decorView
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also {
                view.draw(Canvas(it))
            }
        }
        File(folder, "$file.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun checkText(name: String) {
        ui.waitForIdle()
        val nodes =
            ui.onAllNodes(
                    SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult),
                    useUnmergedTree = true,
                )
                .fetchSemanticsNodes()
        assertTrue(name, nodes.isNotEmpty())
        ui.runOnIdle {
            nodes.forEach { n ->
                val layouts = mutableListOf<TextLayoutResult>()
                if (n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts) != true)
                    return@forEach
                for (layout in layouts) {
                    // The ceiling of a fractional glyph advance can exceed width by one pixel.
                    val ellipsis = (0 until layout.lineCount).any(layout::isLineEllipsized)
                    val cut =
                        layout.multiParagraph.didExceedMaxLines ||
                            layout.multiParagraph.height > layout.size.height + 1f
                    if (ellipsis || cut)
                        clipped.add(
                            name +
                                " · " +
                                layout.layoutInput.text.text.take(72) +
                                " (" +
                                layout.lineCount +
                                " lines, " +
                                layout.size +
                                ")"
                        )
                }
            }
        }
        capture(name)
    }

    private fun done() {
        val folder = System.getenv("PITSTOP_SCREENSHOTS")
        if (folder != null)
            File(folder, "overflows-" + ui.activity.resources.configuration.screenWidthDp + ".txt")
                .writeText(clipped.joinToString("\n"))
        assertTrue(clipped.joinToString("\n"), clipped.isEmpty())
    }

    @Test
    fun noMandatoryLanguageScreenAndImmediateChangeInBothSettings() {
        val u = start()
        ui.onNodeWithText("English").assertDoesNotExist()
        ui.onNodeWithContentDescription("Settings").performClick()
        ui.onNodeWithText("Français").assertDoesNotExist()
        ui.onNodeWithText("Deutsch").assertDoesNotExist()
        ui.onNodeWithText("Italiano").performClick()
        ui.onNodeWithText("Chiudi").performClick()
        ui.onNodeWithText("Codici ONU").assertExists()
        assertEquals(Language.IT, Language.current(ui.activity))
        checkText("welcome-it")
        ui.runOnIdle {
            u.demo(true)
            u.switch(Page.MORE)
        }
        ui.onNodeWithText("English").performScrollTo().performClick()
        ui.onNodeWithText("English").assertIsSelected()
        assertEquals(Language.EN, Language.current(ui.activity))
        checkText("language-en")
        ui.runOnIdle { u.switch(Page.HOME) }
        checkText("dashboard-en")
        ui.runOnIdle { u.switch(Page.MORE) }
        ui.onNodeWithText("Italiano").performScrollTo().performClick()
        assertEquals(Language.IT, Language.current(ui.activity))
        // The text above the choices grows after switching languages. Recenter both selectors.
        ui.onNodeWithText("Manrope", substring = true).performScrollTo()
        ui.onNodeWithText("Italiano").assertIsSelected().assertIsDisplayed()
        ui.onNodeWithText("English").assertIsDisplayed()
        checkText("language-it")
        done()
    }

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi")
    fun denseScreensFitInBothLanguages() {
        val u = start()
        ui.runOnIdle { u.demo(true) }
        for (lang in Language.entries) {
            val code = lang.code
            ui.runOnIdle {
                u.switch(Page.HOME)
                u.language(lang)
            }
            checkText("compact-dashboard-$code")
            ui.runOnIdle { u.go(Page.FILL) }
            checkText("compact-refuel-$code")
            ui.runOnIdle {
                u.back()
                u.go(Page.PLATES)
            }
            ui.waitUntil(18000) {
                ui.waitForIdle()
                u.spotter.ready
            }
            val t = u.t
            ui.onNodeWithText(t(R.string.ps_enter_code)).assertIsDisplayed()
            checkText("compact-un-$code")
            ui.onNodeWithText(t(R.string.ps_enter_code)).performClick()
            ui.onNodeWithText("0").assertIsDisplayed()
            checkText("compact-digits-$code")
            ui.runOnIdle { u.spotter.view(Plate("1203", "33")) }
            ui.onNodeWithText(u.spotter.catalog!!["1203"]!!.name(lang)).assertIsDisplayed()
            ui.onNodeWithText(t(R.string.ps_listen)).assertIsDisplayed()
            checkText("compact-1203-$code")
            ui.onNodeWithText(t(R.string.ps_can_it_explode)).performScrollTo().assertIsDisplayed()
        }
        done()
    }

    @Test
    @Config(qualifiers = "en-rGB-w412dp-h892dp-xxhdpi")
    fun translatedInstrumentPanelAndCollection() {
        val u = start()
        ui.runOnIdle { u.demo(true) }
        for (lang in Language.entries) {
            val code = lang.code
            ui.runOnIdle {
                u.switch(Page.HOME)
                u.language(lang)
            }
            checkText("home-$code")
            ui.runOnIdle { u.switch(Page.LOG) }
            checkText("log-$code")
            ui.runOnIdle { u.switch(Page.OBD) }
            checkText("obd-$code")
            ui.runOnIdle { u.go(Page.FILTER) }
            checkText("filter-$code")
            ui.runOnIdle {
                u.back()
                u.go(Page.BLEND)
            }
            checkText("blend-$code")
            ui.runOnIdle {
                u.back()
                u.go(Page.PLATES)
            }
            ui.waitUntil(18000) {
                ui.waitForIdle()
                u.spotter.ready
            }
            checkText("un-new-$code")
            ui.runOnIdle { u.spotter.view(Plate("1203", "33")) }
            checkText("un-1203-$code")
            ui.runOnIdle { u.spotter.view(Plate("1402", "X423")) }
            checkText("un-1402-$code")
        }
        done()
    }
}
