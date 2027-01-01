package io.github.panizzutti.pitstop

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*
import io.github.panizzutti.pitstop.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "en-rUS-w392dp-h824dp-xxhdpi")
class GarageSafetyTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val car = Vehicle("first", "First")
    private val second = Vehicle("second", "Second")
    private val book = Book(vehicles = listOf(car, second))

    private fun start(): GarageUi {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        runBlocking {
            model.app.store.open()
            model.app.store.restore(book)
        }
        ui.waitUntil(20_000) {
            ui.waitForIdle()
            model.car == car
        }
        return model
    }

    private fun openDelete(u: GarageUi) {
        ui.runOnIdle { u.go(Page.CAR, car.id) }
        ui.onNodeWithText("Delete vehicle")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("Delete vehicle?").assertExists()
    }

    @Test
    fun deletingAnAutoIsCancelledWhenGpsStartsBeforeConfirmation() {
        val u = start()
        openDelete(u)
        ui.runOnIdle { u.app.gps.value = GpsStatus(car.id) }
        ui.waitForIdle()
        ui.onNodeWithText("Delete vehicle?").assertDoesNotExist()
        ui.onNodeWithText("Delete vehicle").assertIsNotEnabled()
        ui.runOnIdle { u.app.gps.value = GpsStatus() }
        ui.waitForIdle()
        ui.onNodeWithText("Delete vehicle?").assertDoesNotExist()
        assertEquals(book, u.app.store.state.value.book)
    }

    @Test
    fun aNewPhotoWindowCancelsDeletionWhileTheDialogIsOpen() {
        val u = start()
        openDelete(u)
        runBlocking { u.app.watch.begin(System.currentTimeMillis(), emptyList()) }
        ui.waitUntil(10_000) {
            ui.waitForIdle()
            u.inbox.active != null
        }
        ui.onNodeWithText("Delete vehicle?").assertDoesNotExist()
        ui.onNodeWithText("Delete vehicle").assertIsNotEnabled()
    }

    @Test
    fun modifyingAnImportedGarageDoesNotChangeTheDefaultCarAfterARestart() {
        val u = start()
        val a =
            Fill(
                id = "one",
                car = car.id,
                date = "2026-03-19",
                km = 10.0,
                liters = 9.0,
                full = false,
                stop = "onevisit",
            )
        val b = a.copy(id = "two", liters = 10.0, fuel = "HVO")
        runBlocking {
            u.app.store.edit { it.copy(fills = listOf(a, b)) }
            u.app.store.edit {
                it.copy(
                    vehicles = listOf(car.copy(note = "Updated"), second),
                    fills = listOf(a.copy(note = "Receipt"), b),
                )
            }
            Store(u.app).use { other ->
                other.open()
                val saved = other.state.value
                assertEquals(car.id, saved.car?.id)
                assertEquals(listOf("one", "two"), saved.book.summary(car.id).fills.map { it.id })
            }
        }
    }
}
