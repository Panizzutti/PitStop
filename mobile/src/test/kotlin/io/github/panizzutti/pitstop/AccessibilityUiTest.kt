package io.github.panizzutti.pitstop

import android.app.DatePickerDialog
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.panizzutti.pitstop.adr.*
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.i18n.Language
import io.github.panizzutti.pitstop.ui.*
import kotlinx.coroutines.runBlocking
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
class AccessibilityUiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun start(): GarageUi {
        ui.waitUntil(20000) {
            ui.onAllNodesWithText("Explore demo").fetchSemanticsNodes().isNotEmpty()
        }
        val u = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        runBlocking { u.app.store.edit { Book(vehicles = listOf(Vehicle(name = "Grandland"))) } }
        ui.waitUntil(12000) {
            ui.waitForIdle()
            u.book.vehicles.size == 1
        }
        return u
    }

    private fun tap(text: String) {
        ui.onNodeWithText(text).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
    }

    @Test
    fun receiptPickerStaysOpenAfterActivityRecreation() {
        val u = start()
        ui.runOnIdle { u.go(Page.FILL) }
        tap("Pump / receipt")
        ui.onNode(hasText(u.t(R.string.photo_select)) and hasAnyAncestor(isDialog())).assertExists()
        ui.activityRule.scenario.recreate()
        assertEquals(Page.FILL, u.current.page)
        ui.onNode(hasText(u.t(R.string.photo_select)) and hasAnyAncestor(isDialog())).assertExists()
    }

    @Test
    fun odometerPickerStaysOpenAfterActivityRecreation() {
        val u = start()
        ui.runOnIdle { u.go(Page.TRIP) }
        tap("Scan odometer")
        ui.onNodeWithText("Read odometer").assertExists()
        ui.activityRule.scenario.recreate()
        assertEquals(Page.TRIP, u.current.page)
        ui.onNodeWithText("Read odometer").assertExists()
    }

    @Test
    fun userSelectedItalianAlsoAppliesToAndroidDatePicker() {
        val u = start()
        ui.runOnIdle {
            u.language(Language.IT)
            u.go(Page.FILL)
        }
        tap("Data")
        ui.waitForIdle()
        ui.runOnIdle {
            val dialog = ShadowDialog.getLatestDialog() as DatePickerDialog
            assertEquals("it", dialog.context.resources.configuration.locales[0].language)
            dialog.dismiss()
        }
    }

    @Test
    fun currentDashboardTabIsIdentifiableByTalkback() {
        start()
        ui.onNodeWithContentDescription("Home").assertIsSelected()
    }

    @Test
    fun chosenFuelIsIdentifiableByTalkback() {
        val u = start()
        ui.runOnIdle { u.go(Page.CAR) }
        tap("HVO")
        ui.onNode(hasText("HVO") and hasClickAction() and !hasSetTextAction()).assertIsSelected()
    }
}
