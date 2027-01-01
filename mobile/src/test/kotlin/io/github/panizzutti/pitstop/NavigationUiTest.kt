package io.github.panizzutti.pitstop

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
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
class NavigationUiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun start(): GarageUi {
        ui.waitUntil(20000) {
            ui.onAllNodesWithText("Explore demo").fetchSemanticsNodes().isNotEmpty()
        }
        return ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
    }

    @Test
    fun openingACostAndGoingBackPreservesLogbookSearchAndFilter() {
        val u = start()
        ui.onNodeWithText("Explore demo")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithContentDescription("Log").performClick()
        ui.onNodeWithText("Costs").performClick()
        ui.onNodeWithContentDescription("Search").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("Oil")
        ui.onNodeWithText("Oil & filters").performClick()
        ui.waitForIdle()
        assertEquals(Page.COST, u.current.page)
        ui.onNodeWithContentDescription("Back").performClick()
        ui.waitForIdle()
        assertEquals(Page.LOG, u.current.page)
        ui.onNode(hasSetTextAction() and hasText("Oil")).assertExists()
        ui.onNodeWithText("Oil & filters").assertExists()
    }

    @Test
    fun doubleTapOnWelcomeCannotStackDuplicateVehicleEditors() {
        val u = start()
        val onClick =
            ui.onNodeWithText("Add a vehicle")
                .performScrollTo()
                .fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        ui.runOnIdle {
            assertTrue(onClick())
            assertTrue(onClick())
        }
        assertEquals(Page.CAR, u.current.page)
        ui.onNodeWithContentDescription("Back").performClick()
        ui.waitForIdle()
        assertTrue("A single Back should dismiss the only editor", u.root)
    }

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h480dp-xhdpi")
    fun unavailableMicDoesNotHideTheCollectionOnSmallScreens() {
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
        ui.runOnIdle { DigitMic(u.spotter, u.app).unavailable() }
        ui.waitForIdle()
        ui.onNodeWithText("Benzina").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h480dp-xhdpi")
    fun collectionRemainsReachableWhenTextSizeIsIncreased() {
        val u = start()
        ui.runOnIdle { org.robolectric.RuntimeEnvironment.setFontScale(1.7f) }
        ui.activityRule.scenario.recreate()
        ui.runOnIdle {
            u.demo(true)
            u.language(true)
            u.go(Page.PLATES)
        }
        ui.waitUntil(18000) {
            ui.waitForIdle()
            u.spotter.ready
        }
        assertTrue(ui.activity.resources.configuration.fontScale > 1.5f)
        ui.onNodeWithText("Benzina").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "en-rGB-w480dp-h320dp-land-xhdpi")
    fun compactLandscapeStillAllowsAccessToTheFirstCollectedPanel() {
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
