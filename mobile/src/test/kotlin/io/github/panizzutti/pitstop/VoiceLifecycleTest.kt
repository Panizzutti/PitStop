package io.github.panizzutti.pitstop

import android.Manifest
import android.os.Bundle
import android.speech.SpeechRecognizer
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.panizzutti.pitstop.adr.*
import io.github.panizzutti.pitstop.i18n.Language
import io.github.panizzutti.pitstop.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSpeechRecognizer

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "en-rGB-w392dp-h824dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VoiceLifecycleTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun start(): GarageUi {
        ui.waitUntil(20000) {
            ui.onAllNodesWithText("Explore demo").fetchSemanticsNodes().isNotEmpty()
        }
        val u = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        ui.runOnIdle { u.go(Page.PLATES) }
        ui.waitUntil(15000) {
            ui.waitForIdle()
            u.spotter.ready
        }
        ui.runOnIdle { u.spotter.autoRead(false) }
        return u
    }

    private fun tap(text: String) {
        ui.onNode(hasText(text) and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
    }

    @Test
    fun voiceChoiceChangesPromptsButNotUiErrorMessages() {
        val u = start()
        val s = u.spotter
        ui.runOnIdle {
            assertEquals(Language.EN, u.t.language)
            s.language(2)
            assertEquals(Language.IT, s.readingLanguage)
            DigitMic(s, u.app).unavailable()
            assertTrue(s.issue, s.issue.startsWith("On-device input"))
        }
    }

    @Test
    fun duplicateGuardChecksSamePanelWhenTwoHazardNumbersShareAUn() {
        val u = start()
        val s = u.spotter
        for (hazard in listOf("30", "33", "30")) {
            ui.runOnIdle { s.interpret(listOf("$hazard / 1993")) }
            ui.waitUntil(10000) {
                ui.waitForIdle()
                !s.writing
            }
            ui.runOnIdle { u.back() }
        }
        assertEquals(2, s.journal.history.size)
        assertEquals(2, runBlocking { u.app.roadLog.open() }.history.size)
    }

    @Test
    fun staleSpeechResultCannotBeSavedAfterLeavingKeypad() {
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
        val u = start()
        shadowOf(u.app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val s = u.spotter
        tap("Enter code")
        tap("Top row · optional")
        tap("3")
        tap("3")
        ui.onNodeWithContentDescription("Confirm top row").performClick()
        ui.onNodeWithContentDescription("Dictate").performClick()
        ui.onNodeWithContentDescription("Cancel dictation").assertExists()
        val recognizer = ShadowSpeechRecognizer.getLatestSpeechRecognizer()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.waitForIdle()
        assertEquals(PlatePage.SHELVES, s.page)
        val result =
            Bundle().apply {
                putStringArrayList(
                    SpeechRecognizer.RESULTS_RECOGNITION,
                    arrayListOf("one two zero two"),
                )
            }
        ui.runOnIdle { shadowOf(recognizer).triggerOnResults(result) }
        ui.waitUntil(10000) {
            ui.waitForIdle()
            !s.writing
        }
        assertTrue(
            "Recognition result leaked into journal after Back: ${s.journal.history}",
            s.journal.history.isEmpty(),
        )
        assertEquals(PlatePage.SHELVES, s.page)
    }

    @Test
    fun correctingAnInvalidCodeByVoiceShowsCurrentDictationStatus() {
        val u = start()
        tap("Enter code")
        repeat(4) { tap("9") }
        ui.onNodeWithText("Unknown number. Check the four digits.").assertExists()
        ui.onNodeWithContentDescription("Dictate").performClick()
        ui.runOnIdle { u.spotter.interpret(emptyList()) }
        assertTrue(u.spotter.issue.startsWith("Please repeat"))
        ui.onNodeWithText(u.spotter.issue).assertExists()
        ui.onNodeWithText("Unknown number. Check the four digits.").assertDoesNotExist()
    }
}
