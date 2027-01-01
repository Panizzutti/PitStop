package io.github.panizzutti.pitstop

import android.app.Activity
import android.app.DatePickerDialog
import android.content.DialogInterface
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.panizzutti.pitstop.adr.*
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.ui.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "en-rGB-w392dp-h824dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TransferLifecycleUiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun start(): GarageUi {
        ui.waitUntil(20_000) {
            ui.onAllNodesWithText("Explore demo").fetchSemanticsNodes().isNotEmpty()
        }
        val u = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        runBlocking { u.app.store.restore(Book(vehicles = listOf(Vehicle(name = "Grandland")))) }
        ui.waitUntil(12_000) {
            ui.waitForIdle()
            u.car != null
        }
        return u
    }

    private fun tap(text: String) {
        ui.onNode(hasText(text) and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun request(action: String): Int {
        ui.waitForIdle()
        return ui.runOnIdle {
            val launch = requireNotNull(shadowOf(ui.activity).nextStartedActivityForResult)
            assertEquals(action, launch.intent.action)
            launch.requestCode
        }
    }

    private fun deliver(request: Int, result: Intent) {
        ui.runOnIdle {
            assertTrue(
                ui.activity.activityResultRegistry.dispatchResult(
                    request,
                    Activity.RESULT_OK,
                    result,
                )
            )
        }
        ui.waitForIdle()
    }

    @Test
    fun pumpImageSurvivesRotationOnBothSidesOfPickerThenClearsOnClose() {
        val u = start()
        ui.runOnIdle { u.go(Page.FILL) }
        tap("Pump / receipt")
        ui.onNode(hasText(u.t(R.string.photo_select)) and hasAnyAncestor(isDialog()))
            .performSemanticsAction(SemanticsActions.OnClick)
        val key = request(android.provider.MediaStore.ACTION_PICK_IMAGES)
        ui.activityRule.scenario.recreate()
        val uri = Uri.parse("content://example.test/receipt.jpg")
        shadowOf(u.app.contentResolver)
            .registerInputStream(uri, File("../docs/samples/receipt.jpg").inputStream())
        deliver(key, Intent().setData(uri))
        ui.waitUntil(12_000) {
            ui.onAllNodesWithContentDescription("Selected image").fetchSemanticsNodes().isNotEmpty()
        }
        ui.activityRule.scenario.recreate()
        ui.onNodeWithContentDescription("Selected image").assertExists()
        ui.onNodeWithContentDescription("Close").performClick()
        ui.waitForIdle()
        tap("Pump / receipt")
        ui.onNodeWithContentDescription("Selected image").assertDoesNotExist()
        ui.onNode(hasText(u.t(R.string.photo_select)) and hasAnyAncestor(isDialog())).assertExists()
    }

    @Test
    fun dashboardDictationSavesFirstValidNumberWithoutDialogAndSupportsUndo() {
        val u = start()
        val s = u.spotter
        ui.runOnIdle { s.autoRead(false) }
        ui.onNodeWithText("UN").assertIsDisplayed().performClick()
        val key = request(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        ui.activityRule.scenario.recreate()
        deliver(
            key,
            Intent()
                .putStringArrayListExtra(
                    RecognizerIntent.EXTRA_RESULTS,
                    arrayListOf(
                        "unreadable",
                        "one two zero three",
                        "1202",
                    ),
                )
                .putExtra(RecognizerIntent.EXTRA_CONFIDENCE_SCORES, floatArrayOf(.15f, .12f, .1f)),
        )
        ui.waitUntil(15000) {
            ui.waitForIdle()
            !s.writing && s.selected != null
        }
        assertEquals(Page.HOME, u.current.page)
        assertEquals(Plate("1203"), s.journal.history.single().plate)
        assertTrue(s.quick)
        ui.onAllNodes(isDialog()).assertCountEquals(0)
        ui.onNodeWithText("Petrol (gasoline)").assertIsDisplayed()
        tap("Undo")
        ui.waitUntil(10000) {
            ui.waitForIdle()
            !s.quick && !s.writing
        }
        assertTrue(runBlocking { u.app.roadLog.open() }.history.isEmpty())
    }

    @Test
    fun dictatingACorrectionThroughRotationEditsOnceAndKeepsTheOriginalTime() {
        val u = start()
        val old = freshSighting(Plate("1203", "33"), 1600000000000L)
        runBlocking { u.app.roadLog.add(old, AdrTest.catalog) }
        ui.runOnIdle { u.go(Page.PLATES) }
        ui.waitUntil(15_000) {
            ui.waitForIdle()
            u.spotter.ready
        }
        ui.runOnIdle {
            u.spotter.autoRead(false)
        }
        tap("Log")
        tap("Petrol (gasoline)")
        ui.onNodeWithContentDescription("Edit sighting").performClick()
        ui.onNodeWithContentDescription("Dictate").performClick()
        val key = request(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        ui.activityRule.scenario.recreate()
        deliver(
            key,
            Intent()
                .putStringArrayListExtra(
                    RecognizerIntent.EXTRA_RESULTS,
                    arrayListOf("one nine nine three", "1203"),
                )
                .putExtra(RecognizerIntent.EXTRA_CONFIDENCE_SCORES, floatArrayOf(.23f, .22f)),
        )
        ui.onNodeWithText("Which number?").assertDoesNotExist()
        ui.waitUntil(12_000) {
            ui.waitForIdle()
            !u.spotter.writing
        }
        assertEquals(
            old.copy(plate = Plate("1993", "33")),
            runBlocking { u.app.roadLog.open() }.history.single(),
        )
    }

    @Test
    fun dateChosenForAnOlderReceiptIsNotResetWhenTheCalendarRotates() {
        val u = start()
        val chosen = LocalDate.now().minusMonths(2).withDayOfMonth(12)
        ui.runOnIdle { u.go(Page.FILL) }
        tap("Date")
        ui.runOnIdle {
            val picker = ShadowDialog.getLatestDialog() as DatePickerDialog
            picker.updateDate(chosen.year, chosen.monthValue - 1, chosen.dayOfMonth)
            assertEquals(chosen.dayOfMonth, picker.datePicker.dayOfMonth)
            assertEquals(chosen.monthValue - 1, picker.datePicker.month)
        }
        ui.activityRule.scenario.recreate()
        ui.runOnIdle {
            val resumed = ShadowDialog.getLatestDialog() as DatePickerDialog
            assertTrue(resumed.isShowing)
            val date = resumed.datePicker
            assertEquals(chosen, LocalDate.of(date.year, date.month + 1, date.dayOfMonth))
            resumed.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        }
        ui.waitForIdle()
        ui.onNodeWithText(u.t.date(chosen.toString())).assertExists()
    }

    @Test
    fun exportKeepsTheOriginalVehicleAcrossRotationAndASelectionChange() {
        val u = start()
        val car = u.car!!
        val other = Vehicle(name = "Second vehicle")
        val first = Fill(car = car.id, date = "2026-03-07", km = 100.0, liters = 21.0)
        val second = first.copy(id = "other", car = other.id, liters = 10.0)
        runBlocking {
            u.app.store.edit { Book(vehicles = listOf(car, other), fills = listOf(first, second)) }
        }
        ui.waitUntil(12_000) {
            ui.waitForIdle()
            u.book.fills.size == 2
        }
        ui.runOnIdle { u.go(Page.TRANSFER) }
        val bytes = ByteArrayOutputStream()
        val uri = Uri.parse("content://example.test/first-vehicle.csv")
        shadowOf(u.app.contentResolver).registerOutputStream(uri, bytes)
        tap("Fuel and costs CSV")
        val key = request(Intent.ACTION_CREATE_DOCUMENT)
        ui.activityRule.scenario.recreate()
        ui.runOnIdle { u.select(other.id) }
        ui.waitUntil(12_000) {
            ui.waitForIdle()
            u.car == other
        }
        deliver(key, Intent().setData(uri))
        ui.waitUntil(12_000) {
            ui.waitForIdle()
            !u.busy
        }
        val exported = Fuelio.parse(bytes.toString("UTF-8"))
        assertEquals(car.name, exported.vehicle.name)
        assertEquals(first.liters, exported.fills.single().liters, .00001)
    }

    @Test
    fun aSingleBackupSucceedsOnTheSameDocumentProvider() {
        val u = start()
        ui.runOnIdle { u.go(Page.TRANSFER) }
        val bytes = ByteArrayOutputStream()
        val uri = Uri.parse("content://example.test/backup.json")
        shadowOf(u.app.contentResolver).registerOutputStream(uri, bytes)
        tap("Save a backup")
        deliver(request(Intent.ACTION_CREATE_DOCUMENT), Intent().setData(uri))
        ui.waitUntil(12_000) {
            ui.waitForIdle()
            !u.busy
        }
        assertEquals(u.book, codec.decodeFromString<Book>(bytes.toString("UTF-8")))
    }

    @Test
    fun aBackupRequestedWhileAnotherTransferRunsCannotSilentlyLeaveAnEmptyFile() {
        val u = start()
        ui.runOnIdle { u.go(Page.TRANSFER) }
        // Emulate a slow cloud-backed document provider for the first backup.
        val started = CountDownLatch(1)
        val gate = CountDownLatch(1)
        val first =
            object : ByteArrayOutputStream() {
                override fun write(buffer: ByteArray, offset: Int, length: Int) {
                    started.countDown()
                    check(gate.await(20, TimeUnit.SECONDS))
                    super.write(buffer, offset, length)
                }
            }
        val original = Uri.parse("content://example.test/first.json")
        shadowOf(u.app.contentResolver).registerOutputStream(original, first)
        val bytes = ByteArrayOutputStream()
        val uri = Uri.parse("content://example.test/backup.json")
        shadowOf(u.app.contentResolver).registerOutputStream(uri, bytes)
        var pickerCreatedFile = false
        try {
            tap("Save a backup")
            deliver(request(Intent.ACTION_CREATE_DOCUMENT), Intent().setData(original))
            ui.waitUntil(10_000) { started.count == 0L }
            assertTrue(u.busy)
            if (
                ui.onAllNodes(hasText("Save a backup") and isEnabled())
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            ) {
                tap("Save a backup")
                val launch = ui.runOnIdle { shadowOf(ui.activity).nextStartedActivityForResult }
                if (launch != null) {
                    assertEquals(Intent.ACTION_CREATE_DOCUMENT, launch.intent.action)
                    deliver(launch.requestCode, Intent().setData(uri))
                    pickerCreatedFile = true
                }
            }
        } finally {
            gate.countDown()
        }
        ui.waitUntil(12_000) {
            ui.waitForIdle()
            !u.busy
        }
        assertEquals(u.book, codec.decodeFromString<Book>(first.toString("UTF-8")))
        if (pickerCreatedFile) {
            assertTrue("The picker created a document but no backup was written", bytes.size() > 0)
            assertEquals(u.book, codec.decodeFromString<Book>(bytes.toString("UTF-8")))
        }
    }
}
