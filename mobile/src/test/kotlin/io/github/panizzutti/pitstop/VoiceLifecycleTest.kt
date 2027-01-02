package io.github.panizzutti.pitstop

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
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
    fun upgradeRestoresAndroidAndOnlyExplicitChoicesSurviveRestartPerLanguage() {
        val u = start()
        ui.runOnIdle {
            u.app.settings
                .edit()
                .putBoolean("unAndroid.it", false)
                .putString("unStyle.it", "M4")
                .putString("unVoice.it", "saved-android-it")
                .putBoolean("unAndroid.en", false)
                .putString("unStyle.en", "F1")
                .apply()
            fun reopen() = Spotter(u, u.app.scope)
            val upgraded = reopen()
            assertEquals("", upgraded.style)
            upgraded.language(2)
            assertEquals("", upgraded.style)
            assertEquals("saved-android-it", upgraded.preferredVoice)
            assertEquals("M4", upgraded.naturalStyle)
            upgraded.style("M4")
            val next = reopen()
            assertEquals("M4", next.style)
            next.language(1)
            assertEquals("", next.style)
            assertEquals("F1", next.naturalStyle)
            next.language(2)
            next.style("")
            assertEquals("", reopen().style)
            assertEquals("M4", reopen().naturalStyle)
        }
    }

    @Test
    fun moreSharesTheSavedJingleSettingAndDemoKeepsItPrivate() {
        val u = start()
        ui.runOnIdle {
            val book = sampleBook()
            u.local =
                io.github.panizzutti.pitstop.data.Local(
                    book = book,
                    selected = book.vehicles.single().id,
                    ready = true,
                )
            u.switch(Page.MORE)
        }
        ui.onNodeWithText(u.t(R.string.jingle_none)).assertIsSelected()
        tap(u.t(R.string.jingle_simple))
        ui.runOnIdle {
            assertEquals(JingleMode.SIMPLE, u.spotter.jingle)
            assertEquals(JingleMode.SIMPLE, Spotter(u, u.app.scope).jingle)
            u.demo(true)
            u.spotter.setJingle(JingleMode.MELODY)
            assertEquals(JingleMode.MELODY, u.spotter.jingle)
            u.demo(false)
            assertEquals(JingleMode.SIMPLE, u.spotter.jingle)
            u.spotter.setJingle(JingleMode.MELODY)
            assertEquals(JingleMode.MELODY, Spotter(u, u.app.scope).jingle)
            u.spotter.setJingle(JingleMode.NONE)
            assertEquals(JingleMode.NONE, Spotter(u, u.app.scope).jingle)
        }
    }

    @Test
    fun upgradeDoesNotPlayAnIntroEvenIfTheOldSwitchWasOn() {
        val u = start()
        ui.runOnIdle {
            u.app.settings.edit().putBoolean("unChimes", true).apply()
            assertEquals(JingleMode.NONE, Spotter(u, u.app.scope).jingle)
            u.app.settings.edit().putString("unJingleMode", "unknown").apply()
            assertEquals(JingleMode.NONE, Spotter(u, u.app.scope).jingle)
        }
    }

    @Test
    fun musicGetsTransientFocusLossUntilTheReaderStops() {
        val u = start()
        ui.runOnIdle {
            val manager = shadowOf(u.app.getSystemService(android.media.AudioManager::class.java))
            val reader = PlateAudio(u.app, u.app.scope)
            reader.preview("sample", R.raw.cue_common)
            val request = requireNotNull(manager.lastAudioFocusRequest.audioFocusRequest)
            assertEquals(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT, request.focusGain)
            reader.close()
            assertSame(request, manager.lastAbandonedAudioFocusRequest)
        }
    }

    @Test
    fun onlyMaterialReadingsCarryTheCurrentRarityWhenChimesAreEnabled() {
        val s = start().spotter
        ui.runOnIdle {
            val plate = Plate("1203")
            val good = requireNotNull(s.catalog?.get(plate.un))
            s.announce(plate)
            val reading = requireNotNull(s.toRead)
            assertTrue(reading.text.startsWith("Petrol. "))
            assertNull(reading.cue)
            assertEquals(Rarity.COMMON, s.journal.rank(good))
            s.setJingle(JingleMode.SIMPLE)
            s.announce(plate)
            assertEquals(R.raw.cue_simple_common, s.toRead?.cue)
            s.setJingle(JingleMode.MELODY)
            s.announce(plate)
            assertEquals(R.raw.cue_common, s.toRead?.cue)

            val error = "Please repeat the four digits one at a time."
            s.read(error)
            assertEquals(error, s.toRead?.text)
            assertNull(s.toRead?.cue)

            s.setJingle(JingleMode.NONE)
            s.announce(plate)
            assertEquals(reading.text, s.toRead?.text)
            assertNull(s.toRead?.cue)
            s.toRead = null
        }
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
            assertTrue(s.issue, s.issue.startsWith("Android speech"))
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
        val u = start()
        val s = u.spotter
        tap("Enter code")
        tap("Top row · optional")
        tap("3")
        tap("3")
        ui.onNodeWithContentDescription("Confirm top row").performClick()
        ui.onNodeWithContentDescription("Dictate").performClick()
        val request = requireNotNull(shadowOf(ui.activity).nextStartedActivityForResult)
        assertEquals(RecognizerIntent.ACTION_RECOGNIZE_SPEECH, request.intent.action)
        assertFalse(request.intent.hasExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE))
        ui.onNodeWithContentDescription("Back").performClick()
        ui.waitForIdle()
        assertEquals(PlatePage.SHELVES, s.page)
        val result =
            Intent()
                .putStringArrayListExtra(
                    RecognizerIntent.EXTRA_RESULTS,
                    arrayListOf("one two zero two"),
                )
        ui.runOnIdle {
            ui.activity.activityResultRegistry.dispatchResult(
                request.requestCode,
                Activity.RESULT_OK,
                result,
            )
        }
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
