package io.github.panizzutti.pitstop

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ApplicationProvider
import io.github.panizzutti.pitstop.data.Local
import io.github.panizzutti.pitstop.i18n.Language
import io.github.panizzutti.pitstop.obd.Link
import io.github.panizzutti.pitstop.obd.LinkPhase
import io.github.panizzutti.pitstop.stops.GpsStatus
import io.github.panizzutti.pitstop.ui.*
import io.github.panizzutti.pitstop.updates.*
import java.io.File
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Use the signed build's package name and a freshly checked fixture. No HTTP or package installs.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "it-rIT-w392dp-h824dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UpdateUiTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private val app
        get() = ApplicationProvider.getApplicationContext<GarageApp>()

    private val next =
        Release(
            OFFICIAL_PACKAGE,
            BuildConfig.VERSION_CODE + 1,
            "1.6.2",
            26,
            42_800_000L,
            "a".repeat(64),
        )

    private fun seed(release: Release = next) {
        val now = System.currentTimeMillis()
        app.settings
            .edit()
            .putString("updates.release", Json.encodeToString(release))
            .putLong("updates.lastAttempt", now)
            .putLong("updates.checked", now)
            .apply()
    }

    private fun capture(activity: ComponentActivity, name: String = "update-offer-it") {
        val dir = System.getenv("PITSTOP_SCREENSHOTS") ?: return
        val bitmap = ui.runOnIdle {
            val view = activity.window.decorView
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also {
                view.draw(Canvas(it))
            }
        }
        File(dir, "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test
    fun aPreviousOptOutIncompatibleDeviceOrInstalledVersionNeverPrompts() {
        seed()
        val updates = Updates(app, OFFICIAL_PACKAGE)
        assertTrue(updates.automatic)
        assertEquals(next, updates.offer)
        updates.enable(false)
        val restored = Updates(app, OFFICIAL_PACKAGE)
        assertFalse(restored.automatic)
        assertNull(restored.offer)
        assertEquals(next, restored.release)
        restored.enable(true)
        assertEquals(next, restored.offer)
        seed(next.copy(minSdk = 38))
        assertNull(Updates(app, OFFICIAL_PACKAGE).offer)
        seed(next.copy(versionCode = BuildConfig.VERSION_CODE))
        assertNull(Updates(app, OFFICIAL_PACKAGE).offer)
    }

    @Test
    fun aDismissalSurvivesRestartButNotANewBuild() {
        seed()
        val initial = Updates(app, OFFICIAL_PACKAGE)
        initial.later(next)
        assertNull(Updates(app, OFFICIAL_PACKAGE).offer)
        seed(next.copy(versionCode = next.versionCode + 1))
        assertEquals(next.versionCode + 1, Updates(app, OFFICIAL_PACKAGE).offer?.versionCode)
        seed()
        app.settings
            .edit()
            .putLong("updates.laterAt", System.currentTimeMillis() - 86400_001L)
            .apply()
        assertEquals(next, Updates(app, OFFICIAL_PACKAGE).offer)
    }

    private fun start(): GarageUi {
        val activity = ui.activity
        val model = ui.runOnIdle {
            val factory = viewModelFactory {
                initializer { GarageUi(app, Updates(app, OFFICIAL_PACKAGE)) }
            }
            ViewModelProvider(activity, factory)[GarageUi::class.java].also {
                it.language(Language.IT)
                it.updates.onOpen()
            }
        }
        ui.setContent { PitStopTheme { GarageRoot(model) } }
        ui.waitUntil(20_000) {
            ui.waitForIdle()
            model.local.ready
        }
        return model
    }

    private fun readable(text: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        ui.onNodeWithText(text, useUnmergedTree = true).assertIsDisplayed().performSemanticsAction(
            SemanticsActions.GetTextLayoutResult
        ) {
            it(layouts)
        }
        val layout = layouts.single()
        assertFalse(text, layout.multiParagraph.didExceedMaxLines)
        assertFalse(text, (0 until layout.lineCount).any(layout::isLineEllipsized))
        assertTrue(text, layout.multiParagraph.height <= layout.size.height + 1f)
    }

    @Test
    @Config(qualifiers = "fr-rFR-w320dp-h640dp-xhdpi")
    fun aCompactPhoneShowsBothActionsAndMatchingReleaseNotesInEachLanguage() {
        val release =
            next.copy(en = "Read the UN guide offline.", it = "Consulta i codici ONU offline.")
        val translations =
            ReleaseNotes(
                release.sha256,
                "Consulte les numéros ONU hors ligne.",
                "UN-Nummern offline nachschlagen.",
            )
        seed(release)
        app.settings.edit().putString("updates.notes", Json.encodeToString(translations)).apply()
        val model = start()
        for (language in Language.entries) {
            val t = ui.runOnIdle {
                model.language(language)
                model.t
            }
            readable(t(R.string.ps_update_available))
            readable(t(R.string.ps_later))
            readable(t(R.string.ps_update_action))
            capture(ui.activity, "compact-offer-" + language.code)
            ui.onNodeWithText(t(R.string.ps_update_action)).performClick()
            readable(release.summary(language, translations))
            ui.onNodeWithText(t(R.string.ps_download_update)).performScrollTo()
            readable(t(R.string.ps_download_update))
            assertEquals(UpdatePhase.AVAILABLE, model.updates.phase)
            ui.runOnIdle { model.back() }
        }
    }

    @Test
    fun offerWorksWithAnEmptyGarageAndStaysOutOfTheWayWhenRecording() {
        seed()
        val activity = ui.activity
        val model = start()
        val action = ui.onNodeWithText("Aggiorna")
        action.assertIsDisplayed().performClick()
        ui.onNodeWithText("PitStop " + next.versionName).assertExists()
        assertEquals(Page.UPDATES, model.current.page)
        assertEquals(UpdatePhase.AVAILABLE, model.updates.phase)
        ui.runOnIdle {
            model.back()
            val book = sampleBook()
            val id = book.vehicles.first().id
            model.local = Local(book = book, selected = id, ready = true)
            model.gps = GpsStatus(id, 28.0, true)
        }
        action.assertDoesNotExist()
        ui.runOnIdle {
            model.gps = GpsStatus()
            model.link = Link(LinkPhase.READING, model.car!!.id)
        }
        action.assertDoesNotExist()
        ui.runOnIdle { model.link = Link() }
        action.assertIsDisplayed()
        capture(activity)
        ui.runOnIdle { model.language(Language.DE) }
        ui.onNodeWithText("Aktualisieren").assertIsDisplayed()
        ui.runOnIdle { model.language(Language.FR) }
        ui.onNodeWithText("Mettre à jour").assertIsDisplayed()
        ui.runOnIdle { model.language(Language.EN) }
        ui.onNodeWithText("Update").assertIsDisplayed()
        ui.onNodeWithText("Later").performClick()
        ui.onNodeWithText("Update").assertDoesNotExist()
        assertNull(model.updates.offer)
        assertEquals(next, model.updates.release)
        assertEquals(UpdatePhase.AVAILABLE, model.updates.phase)
    }
}
