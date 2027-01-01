package io.github.panizzutti.pitstop

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.i18n.Language
import io.github.panizzutti.pitstop.stops.GpsStatus
import io.github.panizzutti.pitstop.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "en-rUS-w392dp-h824dp-xxhdpi")
class GarageTransferUiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val current = Book(vehicles = listOf(Vehicle("car", "Daily driver")))
    private val replacement = Book(vehicles = listOf(Vehicle("other", "Other car")))

    private fun start(): GarageUi {
        val app = ui.activity.application as GarageApp
        runBlocking {
            app.store.open()
            app.store.restore(current)
        }
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        ui.waitUntil(20_000) {
            ui.waitForIdle()
            model.car?.id == "car"
        }
        ui.runOnIdle { model.language(Language.EN) }
        return model
    }

    private fun gps(model: GarageUi, value: GpsStatus) {
        ui.runOnIdle { model.app.gps.value = value }
        ui.waitForIdle()
    }

    @Test
    fun gpsOnlyRecordingBlocksRestoreUntilItsLastBatchIsSaved() {
        val model = start()
        gps(model, GpsStatus(car = "car"))
        ui.runOnIdle { model.restore = replacement }
        ui.onNodeWithText("Restore").assertIsNotEnabled()
        gps(model, GpsStatus())
        ui.onNodeWithText("Restore").assertIsEnabled()
    }

    @Test
    fun startingARecordingInvalidatesAnOpenReplacementConfirmation() {
        val model = start()
        ui.runOnIdle { model.restore = replacement }
        ui.onNodeWithText("Restore")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("Replace").assertExists()
        gps(model, GpsStatus(car = "car"))
        ui.onNodeWithText("Replace").assertDoesNotExist()
        gps(model, GpsStatus())
        ui.onNodeWithText("Replace").assertDoesNotExist()
        assertEquals(current, model.app.store.state.value.book)
    }

    @Test
    fun syncCannotStartDuringGpsStartupOrWhileWaitingForAFix() {
        val model = start()
        model.app
            .getSharedPreferences("connection", Context.MODE_PRIVATE)
            .edit()
            .putString("url", "https://example.invalid/")
            .putString("grant", "")
            .apply()
        gps(model, GpsStatus(awaitingForeground = true))
        ui.runOnIdle { model.go(Page.SYNC) }
        ui.onNodeWithText("Preview sync").assertIsNotEnabled()
        gps(model, GpsStatus(car = "car", fix = false))
        ui.onNodeWithText("Preview sync").assertIsNotEnabled()
        gps(model, GpsStatus())
        ui.onNodeWithText("Preview sync").assertIsEnabled()
    }
}
