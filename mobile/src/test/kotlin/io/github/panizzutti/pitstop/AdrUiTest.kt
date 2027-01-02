package io.github.panizzutti.pitstop

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.panizzutti.pitstop.adr.*
import io.github.panizzutti.pitstop.data.ModelPhase
import io.github.panizzutti.pitstop.data.ModelState
import io.github.panizzutti.pitstop.ui.*
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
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
class AdrUiTest {
    // The global download indicator queries voice support as soon as the activity starts.
    @get:Rule(order = 0)
    val armDevice =
        object : org.junit.rules.ExternalResource() {
            override fun before() {
                org.robolectric.shadows.ShadowVMRuntime.setIs64Bit(true)
                org.robolectric.shadows.ShadowBuild.setSupportedAbis(arrayOf("arm64-v8a"))
            }
        }

    @get:Rule(order = 1) val ui = createAndroidComposeRule<MainActivity>()

    private fun capture(file: String, dialog: Boolean = false) {
        val dir = System.getenv("PITSTOP_SCREENSHOTS") ?: return
        ui.waitForIdle()
        val bitmap = ui.runOnIdle {
            val view =
                if (dialog) requireNotNull(ShadowDialog.getLatestDialog()?.window?.decorView)
                else ui.activity.window.decorView
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also {
                view.draw(Canvas(it))
            }
        }
        File(dir, "$file.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun tap(text: String) = ui.onNodeWithText(text).performClick()

    private fun hit(label: String) = ui.onNodeWithContentDescription(label).performClick()

    private fun start(demo: Boolean = false, italian: Boolean = true): GarageUi {
        ui.waitUntil(20000) {
            ui.onAllNodesWithText("Explore demo").fetchSemanticsNodes().isNotEmpty()
        }
        val u = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        ui.runOnIdle {
            u.language(italian)
            if (demo) u.demo(true)
        }
        ui.onNodeWithText(if (italian) "Codici ONU" else "UN numbers")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForIdle()
        assertEquals(Page.PLATES, u.current.page)
        ui.waitUntil(8000) {
            ui.waitForIdle()
            u.spotter.ready || u.spotter.failed
        }
        assertFalse("Packaged assets or journal could not be opened", u.spotter.failed)
        ui.waitForIdle()
        return u
    }

    private fun digits(input: String) {
        input.forEach { tap(it.toString()) }
    }

    private fun waitForSave(s: Spotter) {
        ui.waitUntil(10000) {
            ui.waitForIdle()
            !s.writing && s.page == PlatePage.DETAIL
        }
        ui.waitForIdle()
    }

    @Test
    fun firstUseKeypadLookupAndUndo() {
        val u = start()
        val s = u.spotter
        capture("un-empty-it")
        tap("Vedi l’esempio senza salvarlo")
        ui.onAllNodesWithText("Benzina").onFirst().assertIsDisplayed()
        assertTrue(s.journal.history.isEmpty())
        hit("Indietro")
        tap("Inserisci")
        digits("9999")
        assertTrue(s.issue.isEmpty())
        ui.onNodeWithText("Numero non trovato", substring = true).assertExists()
        assertTrue(s.journal.history.isEmpty())
        digits("120")
        capture("un-pad-it")
        tap("3")
        waitForSave(s)
        assertEquals(Plate("1203"), s.journal.history.single().plate)
        capture("un-saved-it")
        tap("Annulla")
        ui.waitUntil(10000) {
            ui.waitForIdle()
            s.journal.history.isEmpty() && !s.writing
        }
        tap("Inserisci")
        tap("Riga sopra · facoltativa")
        tap("X")
        digits("423")
        hit("Conferma riga sopra")
        digits("1202")
        ui.onNodeWithText("Le due righe", substring = true).assertExists()
        assertTrue(s.journal.history.isEmpty())
        digits("1402")
        waitForSave(s)
        assertEquals(Plate("1402", "X423"), s.journal.history.single().plate)
        capture("un-carbide-it")
        hit("Indietro")
        tap("Storico")
        tap("Carburo di calcio")
        hit("Correggi avvistamento")
        tap("Kemler   X423")
        tap("Salta")
        digits("0004")
        tap("Salva modifiche")
        waitForSave(s)
        assertEquals("0004", s.journal.history.single().plate.un)
        hit("Elimina avvistamento")
        tap("Elimina")
        ui.waitUntil(15000) {
            ui.waitForIdle()
            s.journal.history.isEmpty() && !s.writing
        }
    }

    @Test
    fun collectionIsFirstCatalogueIsBrowseOnlyAndDictationUsesFirstValidMatch() {
        val u = start(demo = true)
        val s = u.spotter
        capture("un-shelf-it")
        assertEquals(Shelf.SEEN, s.shelf)
        assertEquals(7, s.journal.seen.size)
        assertEquals(9, s.journal.history.size)
        tap("Viaggiatore  ·  Livello 2")
        ui.onNodeWithText("MEDAGLIE").assertExists()
        capture("un-progress-it", dialog = true)
        hit("Chiudi")
        ui.waitForIdle()
        tap("Benzina")
        capture("un-petrol-it")
        ui.onNodeWithText("Può esplodere?").performScrollTo()
        capture("un-risks-it")
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Wikimedia Commons"))
        ui.onNodeWithText("Wikimedia Commons").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Wikipedia").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Leggi l’introduzione offline").performScrollTo().assertIsDisplayed()
        capture("un-wiki-it")
        tap("Leggi l’introduzione offline")
        ui.waitUntil(20000) {
            ui.waitForIdle()
            ui.onAllNodesWithText("Voce originale").fetchSemanticsNodes().isNotEmpty()
        }
        capture("un-intro-it", dialog = true)
        ui.onNodeWithText("Contributori di Wikipedia  ·  CC BY-SA 4.0")
            .performScrollTo()
            .assertIsDisplayed()
        ui.onNodeWithText("Licenza del testo").performScrollTo().assertIsDisplayed()
        hit("Chiudi")
        ui.waitForIdle()
        tap("Wikimedia Commons")
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Immagine originale"))
        ui.onNodeWithText("Immagine originale").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Licenza").assertIsDisplayed()
        capture("un-license-it")
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Fonti della scheda"))
        ui.onNodeWithText("Fonti della scheda").performScrollTo().performClick()
        ui.onNodeWithText("ERG 2024  ·  Guida 128").assertExists()
        capture("un-sources-it", dialog = true)
        ui.onNodeWithText("DESTINATION 2015", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
        hit("Chiudi")
        ui.waitForIdle()
        hit("Indietro")
        tap("Storico")
        capture("un-history-it")
        tap("Catalogo")
        capture("un-catalogue-it")
        ui.onNode(hasSetTextAction()).performTextInput("33/1203")
        tap("Benzina")
        assertEquals(Plate("1203", "33"), s.selected)
        assertEquals(9, s.journal.history.size)
        hit("Indietro")
        assertEquals(Shelf.ALL, s.shelf)
        ui.onNode(hasSetTextAction()).performTextReplacement("HVO")
        ui.onNodeWithText("Gasolio per", substring = true).assertExists()
        hit("Chiudi ricerca")
        hit("Filtra catalogo")
        ui.onAllNodesWithText("Raro").onLast().performClick()
        capture("un-filter-it")
        hit("Indietro")
        ui.runOnIdle {
            s.autoRead(false)
            s.interpret(listOf("uno due zero due", "1203"))
        }
        waitForSave(s)
        ui.onAllNodes(isDialog()).assertCountEquals(0)
        assertEquals(10, s.journal.history.size)
        assertEquals(Plate("1202"), s.selected)
        ui.runOnIdle { s.interpret(listOf("uno due zero due")) }
        assertTrue(s.justRepeated)
        assertEquals(10, s.journal.history.size)
        tap("Registra un altro passaggio")
        waitForSave(s)
        assertEquals(11, s.journal.history.size)
        ui.runOnIdle {
            u.demo(false)
            u.go(Page.PLATES)
        }
        ui.waitUntil(10000) {
            ui.waitForIdle()
            s.ready
        }
        assertTrue(s.journal.history.isEmpty())
        assertTrue(s.readAloud)
    }

    @Test
    fun collectionMedalsAndDieselSourceInEnglish() {
        val u = start(demo = true, italian = false)
        val s = u.spotter
        capture("un-shelf-en")
        tap("Traveller  ·  Level 2")
        capture("un-progress-en", dialog = true)
        hit("Close")
        ui.waitForIdle()
        val diesel = "Diesel or light heating oil"
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(diesel))
        tap(diesel)
        capture("un-diesel-en")
        val sources = "Sources for this card"
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(sources))
        ui.onNodeWithText(sources).performScrollTo().performClick()
        ui.onNodeWithText("ADR 2027  ·  681  ·  EN 15940").assertHasClickAction()
        ui.onNodeWithText("paraffinic diesel", substring = true).assertExists()
        capture("un-diesel-sources-en", dialog = true)
        assertEquals(9, s.journal.history.size)
    }

    @Test
    fun chooseNaturalVoiceForEachLanguageAndReturnToTheSameCard() {
        val s = start().spotter
        ui.runOnIdle { s.view(Plate("1977")) }
        ui.onNodeWithText("Industria alimentare").performScrollTo().assertIsDisplayed()
        capture("un-industry-it")
        hit("Scegli la voce")
        assertEquals(PlatePage.SETTINGS, s.page)
        assertEquals("", s.style)
        ui.onNodeWithText("M4").performScrollTo().performClick()
        ui.onNodeWithContentDescription("Ascolta M4").assertExists()
        ui.onNodeWithText("Scarica le voci · 400 MB").performScrollTo().assertIsEnabled()
        assertEquals("M4", s.style)
        assertFalse(s.voicePack.ready)
        capture("un-natural-it")
        ui.onNodeWithText("English").performScrollTo().performClick()
        assertEquals("", s.style)
        ui.onNodeWithText("F1").performScrollTo().performClick()
        assertEquals("F1", s.style)
        ui.onNodeWithText("Italiano").performScrollTo().performClick()
        assertEquals("M4", s.style)
        ui.runOnIdle { s.back() }
        assertEquals(PlatePage.DETAIL, s.page)
        assertEquals("1977", s.selected?.un)
        assertTrue(s.journal.history.isEmpty())
    }

    @Test
    fun finishingVoiceDownloadKeepsAndroidUntilANaturalVoiceIsChosen() {
        val s = start().spotter
        hit("Impostazioni voce e registro")
        // Emulate the transfer finishing in the background without any model or network access.
        @Suppress("UNCHECKED_CAST")
        val progress =
            s.voicePack.javaClass
                .getDeclaredField("progress")
                .apply { isAccessible = true }
                .get(s.voicePack) as MutableStateFlow<ModelState>
        ui.runOnIdle { progress.value = ModelState(ModelPhase.GETTING, 8_000_000) }
        ui.onNodeWithText("Pausa download").assertExists()
        ui.runOnIdle { progress.value = ModelState(ModelPhase.READY, s.voicePack.total) }
        ui.onNodeWithText("Attiva · M1").assertDoesNotExist()
        ui.onNodeWithText("Voce Android", ignoreCase = true).assertExists()
        ui.onAllNodesWithText("Prova la voce").assertCountEquals(1)
        // The download-complete snackbar temporarily covers the first voice row.
        ui.mainClock.advanceTimeBy(5_000)
        ui.waitForIdle()
        ui.onNodeWithText("Pausa download").assertDoesNotExist()
        ui.onNodeWithText("M1").performScrollTo().assertIsDisplayed().performClick()
        ui.onNodeWithText("M1").assertIsSelected()
        ui.onNodeWithText("Attiva · M1").assertExists()
        ui.onAllNodesWithText("Prova la voce").assertCountEquals(1)
        ui.onNodeWithText("Prova la voce").performScrollTo().assertIsDisplayed()
        capture("un-natural-ready-it")
        ui.onNodeWithText("Usa la voce Android").performScrollTo().performClick()
        ui.onNodeWithText("Attiva · M1").assertDoesNotExist()
        ui.onNodeWithText("Voce Android", ignoreCase = true).assertExists()
        ui.onNodeWithText("M4").performScrollTo().performClick()
        ui.onNodeWithText("Attiva · M4").assertExists()
        ui.onNodeWithText("Usa la voce Android").performScrollTo().performClick()
        ui.onNodeWithText("Attiva · M4").assertDoesNotExist()
        ui.onNodeWithText("Usa la voce Android").performScrollTo().performClick()
        ui.onNodeWithText("Attiva · M4").assertExists()
        ui.onNodeWithText("Voce Android", ignoreCase = true).assertDoesNotExist()
        ui.onAllNodesWithText("Prova la voce").assertCountEquals(1)
        ui.runOnIdle { progress.value = ModelState(ModelPhase.ABSENT) }
        ui.onNodeWithText("Scarica le voci · 400 MB").assertExists()
        ui.onNodeWithText("Voce Android", ignoreCase = true).assertExists()
        assertTrue(s.journal.history.isEmpty())
    }

    @Test
    fun voiceOptionsAndEnglishLookup() {
        val u = start(italian = false)
        val s = u.spotter
        hit("Voice and log settings")
        tap("Italiano")
        tap("Relaxed")
        tap("Read after dictation")
        assertFalse(s.readAloud)
        assertEquals(io.github.panizzutti.pitstop.i18n.Language.IT, s.readingLanguage)
        assertEquals(.86f, s.speed)
        capture("un-settings-en")
        hit("Back")
        ui.runOnIdle {
            s.interpret(listOf("thirty three slash twelve oh three"))
        }
        waitForSave(s)
        assertEquals(Plate("1203", "33"), s.selected)
        assertNull(s.toRead)
        capture("un-detail-en")
        hit("Back")
        hit("How it works")
        capture("un-help-en")
        hit("Back")
        ui.runOnIdle {
            u.back()
            u.go(Page.PLATES)
        }
        assertEquals(1, s.journal.history.size)
    }

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi")
    fun compactPhone() {
        val u = start(demo = true)
        capture("un-small-it")
        tap("Inserisci")
        digits("120")
        ui.onNodeWithText("0").assertIsDisplayed()
        capture("un-small-pad-it")
        tap("2")
        waitForSave(u.spotter)
        capture("un-small-diesel-it")
    }

    @Test
    @Config(qualifiers = "en-rGB-w784dp-h362dp-land-xhdpi")
    fun landscapePhoneAndOverlay() {
        val u = start(demo = true)
        val s = u.spotter
        capture("un-landscape-it")
        tap("Inserisci")
        digits("120")
        capture("un-wide-pad-it")
        tap("3")
        waitForSave(s)
        ui.runOnIdle {
            u.switch(Page.HOME)
            u.go(Page.COCKPIT)
            s.enter(quickVoice = true)
            s.listen = false
            s.autoRead(false)
            s.interpret(listOf("30 barra 1202"))
        }
        waitForSave(s)
        capture("un-wide-quick-it")
        hit("Chiudi pannello vocale")
        assertFalse(s.quick)
        assertEquals(Page.COCKPIT, u.current.page)
    }
}
