package io.github.panizzutti.pitstop

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*
import io.github.panizzutti.pitstop.ui.*
import java.time.LocalDate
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
class GarageUpdateUiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val car = Vehicle(name = "Grandland")
    private val original = Book(vehicles = listOf(car))

    private fun start(): GarageUi {
        ui.waitUntil(20_000) {
            ui.onAllNodesWithText("Explore demo").fetchSemanticsNodes().isNotEmpty()
        }
        val u = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        runBlocking { u.app.store.restore(original) }
        ui.waitUntil(12_000) {
            ui.waitForIdle()
            u.car == car
        }
        ui.runOnIdle { u.go(Page.CAR, car.id) }
        ui.onNodeWithText("Delete vehicle").assertIsEnabled()
        return u
    }

    private fun tap(text: String) {
        ui.onNodeWithText(text).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun newStop(u: GarageUi, review: Boolean) {
        val station =
            Station(
                "900101",
                "Aurora",
                "Demo",
                45.0,
                12.0,
                listOf(Price("Gasolio", 2099, true)),
                LocalDate.now().toString(),
            )
        runBlocking {
            val watch = u.app.watch
            watch.begin(System.currentTimeMillis(), listOf(station))
            val batch =
                requireNotNull(watch.inbox.value.active)
                    .copy(
                        hits =
                            listOf(
                                PhotoHit(
                                    Receipt(
                                        quantity = 20.0,
                                        total = 41.98,
                                        price = 2.099,
                                        currency = "EUR",
                                    )
                                ),
                                PhotoHit(Receipt(odometer = 85394.0, distanceUnit = "km"), true),
                            )
                    )
            watch.update(batch)
            assertEquals(if (review) "review" else "saved", watch.finish(review))
        }
        ui.waitUntil(12_000) {
            ui.waitForIdle()
            if (review) u.inbox.pending.size == 1 else u.book.fills.size == 1
        }
    }

    @Test
    fun aStopAwaitingReviewInvalidatesAnAlreadyOpenDeletionDialog() {
        val u = start()
        tap("Delete vehicle")
        ui.onNodeWithText("Delete").assertExists()
        newStop(u, review = true)
        ui.onNodeWithText("Delete vehicle").assertIsNotEnabled()
        val delete = ui.onAllNodesWithText("Delete").fetchSemanticsNodes()
        if (
            delete.isNotEmpty() &&
                ui.onAllNodes(hasText("Delete") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        ) {
            ui.onNodeWithText("Delete").performClick()
            ui.waitUntil(12_000) {
                ui.waitForIdle()
                !u.busy
            }
        }
        assertEquals(1, u.inbox.pending.size)
        assertEquals(original, u.app.store.state.value.book)
    }

    @Test
    fun anAutomaticFirstFillCannotBeRelabelledByAnOldCurrencyDraft() {
        val u = start()
        ui.onNode(hasText("Currency") and hasSetTextAction())
            .performScrollTo()
            .performTextReplacement("CHF")
        ui.onNodeWithText("CHF").assertExists()
        newStop(u, review = false)
        ui.onNodeWithText("Currency stays fixed after the first entry.").assertExists()
        if (
            ui.onAllNodes(hasText("Save vehicle") and isEnabled())
                .fetchSemanticsNodes()
                .isNotEmpty()
        )
            tap("Save vehicle")
        ui.waitUntil(12_000) {
            ui.waitForIdle()
            !u.busy
        }
        val saved = u.app.store.state.value.book
        assertEquals(4198L, saved.fills.single().cents)
        assertEquals("EUR", saved.vehicles.single().currency)
    }

    @Test
    fun aFirstPurchaseWhileTypingCurrencyCannotLockOutOtherChanges() {
        val u = start()
        ui.onNode(hasText("Vehicle name") and hasSetTextAction())
            .performScrollTo()
            .performTextReplacement("Grandland X")
        ui.onNode(hasText("Currency") and hasSetTextAction())
            .performScrollTo()
            .performTextReplacement("CH")
        newStop(u, review = false)
        ui.onNodeWithText("Currency stays fixed after the first entry.").assertExists()
        tap("Save vehicle")
        ui.waitUntil(12_000) {
            ui.waitForIdle()
            !u.busy
        }
        val saved = u.app.store.state.value.book
        assertEquals(4198L, saved.fills.single().cents)
        assertEquals("EUR", saved.vehicles.single().currency)
        assertEquals("Grandland X", saved.vehicles.single().name)
    }
}
