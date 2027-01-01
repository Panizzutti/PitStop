package io.github.panizzutti.pitstop

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Some customised Android systems have the Documents provider disabled. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "en-rGB-w392dp-h824dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DocumentPickerUiTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val app
        get() = ApplicationProvider.getApplicationContext<GarageApp>()

    private val garage = Book(vehicles = listOf(Vehicle(name = "Grandland")))
    private val attempted = mutableListOf<String?>()
    private val unavailable =
        object : ActivityResultRegistryOwner {
            override val activityResultRegistry =
                object : ActivityResultRegistry() {
                    override fun <I, O> onLaunch(
                        requestCode: Int,
                        contract: ActivityResultContract<I, O>,
                        input: I,
                        options: ActivityOptionsCompat?,
                    ) {
                        attempted += contract.createIntent(app, input).action
                        throw ActivityNotFoundException("No document picker installed")
                    }
                }
        }

    private fun start(book: Book, route: Page): GarageUi {
        runBlocking {
            app.store.open()
            app.store.restore(book)
        }
        val model = ui.runOnIdle {
            GarageUi(app).also { if (route != Page.HOME) it.go(route) }
        }
        ui.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides unavailable) {
                PitStopTheme { GarageRoot(model) }
            }
        }
        ui.waitUntil(20_000) {
            ui.waitForIdle()
            model.local.ready && model.book == book
        }
        return model
    }

    private fun tap(text: String) {
        ui.onNodeWithText(text).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
    }

    @Test
    fun welcomeFuelioImportSurvivesUnavailableDocumentPicker() {
        val u = start(Book(), Page.HOME)
        tap("Import from Fuelio")
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, attempted.single())
        assertNull(u.csv)
        ui.onNodeWithText("Add a vehicle").assertIsEnabled()
    }

    @Test
    fun garageBackupSurvivesUnavailableDocumentPicker() {
        val u = start(garage, Page.TRANSFER)
        tap("Save a backup")
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, attempted.single())
        assertEquals(garage, u.book)
        assertFalse(u.busy)
        tap("Save a backup")
        assertEquals(2, attempted.size)
    }

    @Test
    fun pumpScannerSurvivesUnavailableDocumentPicker() {
        val u = start(garage, Page.FILL)
        tap("Pump / receipt")
        tap("Choose a photo")
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, attempted.single())
        assertEquals(Page.FILL, u.current.page)
        ui.onNodeWithText("Cannot open file manager.").assertExists()
        ui.onNodeWithText("Take photo").assertIsEnabled()
    }
}
