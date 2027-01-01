package io.github.panizzutti.pitstop

import android.bluetooth.*
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.ViewModelProvider
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.stops.*
import io.github.panizzutti.pitstop.ui.*
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "en-rGB-w392dp-h824dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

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

    private fun waitForApp() {
        ui.waitUntil(20000) {
            ui.onAllNodesWithText("Explore demo").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun dashboardFixture(): GarageUi {
        waitForApp()
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        ui.runOnIdle {
            val book = sampleBook()
            val car = book.vehicles.single()
            val drive = book.drives.last()
            val now = System.currentTimeMillis()
            model.language(true)
            model.local = Local(book = book, selected = car.id, ready = true)
            model.link =
                Link(
                    LinkPhase.READING,
                    car.id,
                    drive,
                    drive.samples[38].copy(
                        at = now,
                        speed = 83.0,
                        rpm = 1872.0,
                        rate = 4.65,
                        motion = Motion(28.0, 28.0, 1.65),
                        odometer = 59208.0,
                        filter =
                            FilterReading(
                                inletC = 367.0,
                                outletC = 342.0,
                                sootG = 12.4,
                                pressureMbar = 32.0,
                                running = false,
                                sinceKm = 218.0,
                            ),
                    ),
                )
            model.gps = GpsStatus(car.id, 28.0, true, linked = true, lastFix = now, speed = 82.0)
        }
        return model
    }

    @Suppress("UNCHECKED_CAST")
    private fun modelProgress(model: ModelTransfer): MutableStateFlow<ModelState> =
        model.javaClass
            .getDeclaredField(if (model is VoicePack) "progress" else "_state")
            .apply { isAccessible = true }
            .get(model) as MutableStateFlow<ModelState>

    private fun parkedForSetup(): GarageUi {
        val u = dashboardFixture()
        ui.runOnIdle {
            u.link = Link()
            u.gps = GpsStatus()
            modelProgress(u.app.gemma).value = ModelState(ModelPhase.ABSENT)
            modelProgress(u.app.voices).value = ModelState(ModelPhase.ABSENT)
        }
        return u
    }

    private val fakeElm = "02:00:00:00:07:81"
    private val fakeStereo = "02:00:00:00:07:82"

    @Suppress("DEPRECATION")
    private fun pairedList(app: GarageApp) {
        shadowOf(app).grantPermissions(*connectionPermissions("BT").toTypedArray())
        val bt = app.getSystemService(BluetoothManager::class.java).adapter
        shadowOf(bt).setEnabled(true)
        val devices =
            mapOf(
                    fakeStereo to "Head unit",
                    "02:00:00:00:07:83" to "Audio 1",
                    "02:00:00:00:07:84" to "Audio 2",
                    "02:00:00:00:07:85" to "Headset",
                    fakeElm to "OBDLink LX",
                )
                .map { (address, label) ->
                    bt.getRemoteDevice(address).also {
                        shadowOf(it).setType(BluetoothDevice.DEVICE_TYPE_CLASSIC)
                        shadowOf(it).setBondState(BluetoothDevice.BOND_BONDED)
                        shadowOf(it).setName(label)
                    }
                }
        shadowOf(bt).setBondedDevices(devices.toSet())
    }

    @Test
    fun startupTapOnPairedElmStartsImmediatelyWithoutScrolling() {
        val u = parkedForSetup()
        ui.runOnIdle { pairedList(u.app) }
        ui.onNodeWithText("Collega adattatore").performClick()
        ui.onNodeWithText("OBDLink LX").assertIsDisplayed()
        ui.onNodeWithText("Collega e registra").assertDoesNotExist()
        ui.onNodeWithText("Headset").assertDoesNotExist()
        capture("pair-it")
        ui.onNodeWithText("OBDLink LX").performClick()
        ui.runOnIdle {
            val car = u.car!!.id
            val choice = u.app.adapters.saved.value.getValue(car)
            Assert.assertEquals(fakeElm, choice.endpoint.address)
            Assert.assertTrue(choice.canResume)
            Assert.assertEquals(LinkPhase.CONNECTING, u.app.link.value.phase)
            Assert.assertEquals(car, u.app.link.value.car)
            Assert.assertTrue(u.app.gps.value.car.isEmpty())
        }
        ui.onNodeWithText("Audio 1").assertDoesNotExist()
        ui.onNodeWithText("Connessione automatica").assertIsDisplayed()
    }

    @Test
    fun startupSavedAdapterOpensStereoPromptWithoutSettingsAndExcludesTheElm() {
        val u = parkedForSetup()
        ui.runOnIdle {
            pairedList(u.app)
            modelProgress(u.app.gemma).value = ModelState(ModelPhase.READY, GEMMA_BYTES)
            u.app.adapters.remember(u.car!!.id, Endpoint("BT", fakeElm), "OBDLink LX")
        }
        ui.onNodeWithText("OBD · AUTO").assertIsDisplayed()
        ui.onNodeWithText("OBDLink LX").assertIsDisplayed()
        ui.onNodeWithText("Scegli Bluetooth auto").assertIsDisplayed()
        capture("auto-home-it")
        ui.onNodeWithText("Scegli Bluetooth auto").performClick()
        ui.onNodeWithText("Head unit").assertIsDisplayed()
        ui.onNodeWithText(fakeElm).assertDoesNotExist()
        capture("autoradio-it", true)
        ui.onNodeWithText("Annulla").performClick()
        ui.onNodeWithContentDescription("Adattatore OBD").performClick()
        ui.onNodeWithText("Connetti ora").assertIsDisplayed()
        capture("paired-it")
        ui.onNodeWithText("Connessione automatica").performClick()
        ui.runOnIdle {
            Assert.assertFalse(u.app.adapters.saved.value.getValue(u.car!!.id).canResume)
            u.back()
        }
        ui.onNodeWithText("OBD · OFF").assertIsDisplayed()
        ui.onNodeWithText("Connetti").performClick()
        ui.runOnIdle {
            Assert.assertEquals(Page.HOME, u.current.page)
            Assert.assertTrue(u.app.link.value.active)
        }
    }

    @Test
    fun startupGemmaIsOneTapAndDownloadRowsStayOnOtherScreens() {
        val u = parkedForSetup()
        ui.onNodeWithText("Scarica Gemma 4").assertIsDisplayed()
        capture("welcome-model-it")
        ui.onNodeWithText("Vedi tutto").performClick()
        ui.onAllNodesWithText("Configura PitStop").onLast().assertIsDisplayed()
        ui.onAllNodesWithText("Scarica Gemma 4", useUnmergedTree = true).assertCountEquals(2)
        capture("quick-setup-it", true)
        ui.onNodeWithContentDescription("Chiudi").performClick()
        ui.runOnIdle {
            modelProgress(u.app.gemma).value = ModelState(ModelPhase.GETTING, GEMMA_BYTES * 2 / 5)
        }
        ui.onNodeWithText("Scarica le voci").assertIsDisplayed()
        ui.onNodeWithContentDescription("Ascolta prima").performClick()
        ui.onNodeWithText("M1").assertIsDisplayed()
        ui.onNodeWithText("F4").assertExists()
        capture("voice-choice-it", true)
        ui.onNodeWithText("Chiudi").performScrollTo().performClick()
        ui.runOnIdle {
            modelProgress(u.app.voices).value =
                ModelState(ModelPhase.GETTING, u.app.voices.total / 4)
        }
        ui.onNodeWithText("40%").assertIsDisplayed()
        ui.onNodeWithText("25%").assertIsDisplayed()
        ui.onNodeWithContentDescription("Metti in pausa Gemma 4 · Foto").assertIsDisplayed()
        ui.onNodeWithContentDescription("Metti in pausa Voci ONU").assertIsDisplayed()
        capture("progress-it")
        ui.runOnIdle {
            u.switch(Page.MORE)
            modelProgress(u.app.gemma).value = ModelState(ModelPhase.PAUSED, GEMMA_BYTES * 2 / 5)
        }
        ui.onNodeWithContentDescription("Riprendi Gemma 4 · Foto").assertIsDisplayed()
        ui.onNodeWithContentDescription("Metti in pausa Voci ONU").assertIsDisplayed()
        capture("progress-paused-it")
        ui.runOnIdle { u.language(false) }
        ui.onNodeWithContentDescription("Resume Gemma 4 · Photos").assertIsDisplayed()
        ui.onNodeWithContentDescription("Pause UN voices").assertIsDisplayed()
        ui.onNodeWithContentDescription("Hide Gemma 4 · Photos").performClick()
        ui.onNodeWithText("40%").assertDoesNotExist()
        ui.onNodeWithText("25%").assertIsDisplayed()
        ui.runOnIdle {
            modelProgress(u.app.voices).value = ModelState(ModelPhase.READY, u.app.voices.total)
        }
        ui.onNodeWithText("25%").assertDoesNotExist()
    }

    @Test
    fun startupSkippedSuggestionsStayDismissedAndNeverInterruptDriving() {
        val u = parkedForSetup()
        ui.onNodeWithContentDescription("Nascondi suggerimento").performClick()
        ui.onNodeWithText("Scarica le voci").assertIsDisplayed()
        ui.onNodeWithContentDescription("Nascondi suggerimento").performClick()
        ui.runOnIdle { u.switch(Page.MORE) }
        ui.runOnIdle { u.switch(Page.HOME) }
        ui.onNodeWithText("Scarica Gemma 4").assertDoesNotExist()
        ui.onNodeWithText("Scarica le voci").assertDoesNotExist()
        ui.onNodeWithText("Configura PitStop").performScrollTo().assertIsDisplayed()
        ui.runOnIdle { u.link = Link(LinkPhase.READING, u.car!!.id) }
        ui.onNodeWithText("Configura PitStop").assertDoesNotExist()
        ui.onNodeWithText("Vedi tutto").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi")
    fun startupCompactAndLargeTextKeepDownloadActionsVisible() {
        waitForApp()
        ui.runOnIdle { org.robolectric.RuntimeEnvironment.setFontScale(1.45f) }
        ui.activityRule.scenario.recreate()
        val u = parkedForSetup()
        ui.onNodeWithText("Scarica Gemma 4").assertIsDisplayed()
        capture("setup-large-it")
        ui.runOnIdle {
            u.language(false)
            modelProgress(u.app.gemma).value = ModelState(ModelPhase.GETTING, GEMMA_BYTES * 7 / 10)
            modelProgress(u.app.voices).value = ModelState(ModelPhase.FAILED, 72_000_000L)
        }
        ui.onNodeWithContentDescription("Resume UN voices").assertIsDisplayed()
        ui.onNodeWithContentDescription("Pause Gemma 4 · Photos").assertIsDisplayed()
        capture("progress-large-en")
    }

    @Test
    fun manualGpsShowsRealSpeedAndDistanceWithoutDisconnectedEngineReadings() {
        val model = dashboardFixture()
        ui.runOnIdle {
            model.link = Link()
            model.gps = model.gps.copy(linked = false)
        }
        ui.onNodeWithText("GPS · REC").assertIsDisplayed()
        ui.onNodeWithText("28,00 km", useUnmergedTree = true).assertIsDisplayed()
        ui.onNodeWithText("Interrompi GPS").assertIsDisplayed()
        ui.onNodeWithText("giri/min", useUnmergedTree = true).assertDoesNotExist()
        ui.onNodeWithText("DPF e fuliggine").assertDoesNotExist()
        capture("gps-drive-it")
    }

    @Test
    fun missingSootShowsTheRefusalAndCopiesOnlyTheDiagnosticSummary() {
        val model = dashboardFixture()
        ui.runOnIdle {
            model.app.settings.edit().putBoolean("grandland." + model.link.car, true).apply()
            model.link =
                model.link.copy(
                    live = model.link.live!!.copy(filter = FilterReading(pressureMbar = 45.0)),
                    profile =
                        ProfileReport(ProfilePhase.POLLING, flowControl = true)
                            .withStandard(0x7A, "009\r0: 41 7A 01 01 C2 00\r1: 00 00 00")
                            .withReply("D526", false, "688 03 7F 22 31\rprivate-string")
                            .withReply("D520", false, "NO DATA"),
                )
        }
        ui.onNodeWithText("DPF e fuliggine").performClick()
        ui.onNodeWithText("ΔP · OBD-II 01 7A", substring = true).assertIsDisplayed()
        ui.onNodeWithText("Risposta ECU").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Dettagli").performScrollTo().performClick()
        ui.onNodeWithText("NRC 31").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Copia esito").performScrollTo().assertIsDisplayed()
        capture("dpf-response-it")
        ui.onNodeWithText("Copia esito").performClick()
        ui.runOnIdle {
            val text =
                ui.activity
                    .getSystemService(android.content.ClipboardManager::class.java)
                    .primaryClip!!
                    .getItemAt(0)
                    .text
                    .toString()
            Assert.assertTrue(text.contains("ATFCSM1 → ATFCSM0"))
            Assert.assertTrue(text.contains("22D526 NRC 31"))
            Assert.assertTrue(text.contains("22D520 NO DATA"))
            Assert.assertTrue(text.contains("017A OK"))
            for (value in listOf("private-string", "7F 22", "Aurora", model.link.car)) Assert
                .assertFalse(text.contains(value))
        }
    }

    @Test
    fun densityDoesNotBecomeMassWhenTheEcuOnlySendsSootPerLitre() {
        val model = dashboardFixture()
        ui.runOnIdle {
            model.link =
                model.link.copy(
                    live =
                        model.link.live!!.copy(
                            filter = FilterReading(openGL = 1.36, closedGL = 2.25)
                        )
                )
            model.go(Page.FILTER)
        }
        ui.onNodeWithText("2,25").assertIsDisplayed()
        ui.onNodeWithText("g/L").assertIsDisplayed()
        ui.onNodeWithText("g").assertDoesNotExist()
        ui.runOnIdle {
            model.link =
                model.link.copy(
                    live = model.link.live!!.copy(filter = FilterReading(openGL = 1.36))
                )
        }
        ui.onNodeWithText("1,36").assertIsDisplayed()
        ui.onNodeWithText("g/L").assertIsDisplayed()
    }

    @Test
    fun extendedModeNeedsASeparateConfirmationAndResetsWithProfile() {
        val model = dashboardFixture()
        val id = model.link.car
        val pref = model.app.settings
        ui.runOnIdle {
            model.gps = GpsStatus()
            model.link = Link()
            model.go(Page.CONNECT)
        }
        fun tap(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()
        fun enabled() = pref.getBoolean("md1Session." + id, false)
        val profile = "Grandland X · 1.5 BlueHDi"
        val setting = "Sessione DPF estesa"
        tap(profile)
        ui.onNodeWithText("Attiva").performClick()
        tap(setting)
        ui.onNodeWithText("Annulla").performClick()
        ui.runOnIdle { Assert.assertFalse(enabled()) }
        tap(setting)
        ui.onNodeWithText("Attiva").performClick()
        ui.runOnIdle { Assert.assertTrue(enabled()) }
        tap(profile)
        ui.runOnIdle {
            Assert.assertFalse(enabled())
            Assert.assertFalse(pref.getBoolean("grandland." + id, false))
        }
        ui.onNodeWithText(setting).assertDoesNotExist()
    }

    @Test
    fun exhaustLocationsStayDistinctOnTheDashAndInFilterDetails() {
        val model = dashboardFixture()
        ui.runOnIdle {
            val p = model.link.live!!
            val f =
                FilterReading(
                    sootG = 12.5,
                    pressureMbar = 39.0,
                    preCatInC = 514.0,
                    preCatOutC = 469.0,
                    egt1C = 549.0,
                    egt3C = 363.0,
                    deNoxC = 349.0,
                    sootLittleEndian = false,
                )
            model.link = model.link.copy(live = p.copy(at = System.currentTimeMillis(), filter = f))
            model.go(Page.COCKPIT)
        }
        for (text in listOf("Cat. entr.", "Cat. usc.", "514", "469")) ui.onNodeWithText(
                text,
                useUnmergedTree = true,
            )
            .performScrollTo()
            .assertIsDisplayed()
        assertInstrumentsFit()
        ui.runOnIdle {
            val p = model.link.live!!
            model.link =
                model.link.copy(
                    live =
                        p.copy(
                            at = System.currentTimeMillis(),
                            filter = p.filter!!.copy(inletC = 455.0, outletC = 420.0),
                        )
                )
            model.go(Page.FILTER)
        }
        ui.onNodeWithText("Temperature di scarico", substring = true, ignoreCase = true)
            .performScrollTo()
            .assertIsDisplayed()
        for (text in
            listOf("455°", "420°", "514°", "469°", "D52E · D555", "01 7C", "EGT 1", "EGT 3")) ui
            .onNodeWithText(text, useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
        capture("exhaust-locations-it")
    }

    @Test
    fun activeRegenerationIsVisibleAlongsideSpeedFuelAndRange() {
        val model = dashboardFixture()
        ui.runOnIdle {
            val current = model.link.live!!
            model.link =
                model.link.copy(live = current.copy(filter = current.filter!!.copy(running = true)))
            model.go(Page.COCKPIT)
        }
        for (text in listOf("83", "Portata OBD", "Autonomia ≈", "Rigenerazione attiva", "12,4")) {
            ui.onNodeWithText(text, useUnmergedTree = true).assertIsDisplayed()
        }
        capture("driving-regen-it")
        assertInstrumentsFit()
        ui.onAllNodesWithText("1,65", useUnmergedTree = true)[0].assertIsDisplayed()
        ui.onNodeWithText("Viaggio", useUnmergedTree = true).assertIsDisplayed()
        ui.onNodeWithText("Oggi", useUnmergedTree = true).assertIsDisplayed()
        ui.onNodeWithText("Oggi").performClick()
        ui.onNodeWithText("Carburante consumato").assertIsDisplayed()
        capture("used-it", dialog = true)
    }

    @Test
    fun dashboardSwitchesBetweenEcuEstimateAndOfflineWithoutMixingSessions() {
        val model = dashboardFixture()
        ui.onNodeWithText("1872", useUnmergedTree = true).assertIsDisplayed()
        ui.onNodeWithText("Portata OBD", useUnmergedTree = true).assertIsDisplayed()
        ui.onNodeWithText("GPS · REC auto").assertIsDisplayed()
        ui.onNodeWithText("DPF e fuliggine").assertIsDisplayed()
        ui.onNodeWithText("Autonomia ≈", useUnmergedTree = true).assertIsDisplayed()
        capture("live-it")
        ui.onNodeWithContentDescription("Modalità guida").performClick()
        ui.onNodeWithContentDescription("Esci dalla modalità guida").assertIsDisplayed()
        ui.runOnIdle {
            model.link =
                model.link.copy(
                    live = model.link.live!!.copy(rate = null, speed = null, motion = Motion(28.0))
                )
        }
        ui.onNodeWithText("Stima", useUnmergedTree = true).assertIsDisplayed()
        ui.onNodeWithText("km/h · GPS", useUnmergedTree = true).assertIsDisplayed()
        ui.onNodeWithText("Autonomia ≈", useUnmergedTree = true).assertIsDisplayed()
        capture("driving-estimate-it")
        ui.runOnIdle {
            model.gps = GpsStatus()
            model.link = model.link.copy(phase = LinkPhase.DONE, live = null)
        }
        ui.onNodeWithText("1872", useUnmergedTree = true).assertDoesNotExist()
        ui.onNodeWithText("GPS · OFF").assertExists()
        ui.onNodeWithContentDescription("Esci dalla modalità guida").performClick()
        ui.onNodeWithText("Collega adattatore").assertIsDisplayed()
        capture("parked-it")
        ui.onNodeWithText("Collega adattatore").performClick()
        ui.onNodeWithText("Avvia GPS con OBD").performScrollTo().assertExists()
        ui.onNodeWithText("Salva i giri nello storico").performScrollTo().assertExists()
    }

    @Test
    @Config(qualifiers = "en-rGB-w800dp-h360dp-land-xhdpi")
    fun dashboardLandscape() {
        val model = dashboardFixture()
        ui.runOnIdle { model.go(Page.COCKPIT) }
        ui.onNodeWithText("Autonomia ≈", useUnmergedTree = true).assertIsDisplayed()
        ui.onNodeWithText("Oggi", useUnmergedTree = true).assertIsDisplayed()
        capture("driving-wide-it")
        assertInstrumentsFit()
        ui.onNodeWithText("1872", useUnmergedTree = true).assertIsDisplayed()
        ui.onNodeWithText("Portata OBD", useUnmergedTree = true).assertIsDisplayed()
        ui.onNodeWithText("DPF e fuliggine").assertIsDisplayed()
        ui.onNodeWithText("218", useUnmergedTree = true).assertIsDisplayed()
    }

    private fun assertInstrumentsFit() {
        val fields =
            ui.onAllNodes(
                    SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult),
                    useUnmergedTree = true,
                )
                .fetchSemanticsNodes()
        Assert.assertTrue(fields.size > 20)
        val clipped = ui.runOnIdle {
            fields.flatMap { node ->
                val layouts = mutableListOf<TextLayoutResult>()
                if (
                    node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts) !=
                        true
                )
                    return@flatMap emptyList()
                layouts
                    .filter { result ->
                        result.multiParagraph.didExceedMaxLines ||
                            result.multiParagraph.height > result.size.height + 1f ||
                            (0 until result.lineCount).any { line ->
                                result.isLineEllipsized(line) ||
                                    result.getLineLeft(line) < -1f ||
                                    result.getLineRight(line) > result.size.width + 1f
                            }
                    }
                    .map { it.layoutInput.text.text }
            }
        }
        Assert.assertTrue("Clipped instruments: $clipped", clipped.isEmpty())
    }

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi")
    fun dashboardWithLargeTextPrioritisesCaptionsAndUnitsOverSymbols() {
        waitForApp()
        ui.runOnIdle { org.robolectric.RuntimeEnvironment.setFontScale(1.7f) }
        ui.activityRule.scenario.recreate()
        Assert.assertTrue(ui.activity.resources.configuration.fontScale > 1.5f)
        val model = dashboardFixture()
        ui.runOnIdle { model.go(Page.COCKPIT) }
        capture("driving-large-text-it")
        ui.onNodeWithText("4,65", useUnmergedTree = true).assertIsDisplayed()
        ui.onNodeWithText("Autonomia ≈", useUnmergedTree = true).assertIsDisplayed()
        assertInstrumentsFit()
        ui.runOnIdle { model.language(false) }
        capture("driving-large-text-en")
        assertInstrumentsFit()
    }

    @Test
    @Config(qualifiers = "en-rGB-w320dp-h640dp-xhdpi")
    fun dashboardCompactPhone() {
        val model = dashboardFixture()
        ui.runOnIdle { model.go(Page.COCKPIT) }
        capture("driving-small-it")
        assertInstrumentsFit()
        for (text in listOf("OBD · LIVE", "GPS · REC auto")) {
            ui.onNodeWithText(text).assertIsDisplayed().assertHasClickAction()
        }
        for (text in listOf("OBD · LIVE", "GPS · REC auto", "ONU", "Autonomia ≈", "Portata OBD")) {
            val node = ui.onNodeWithText(text, useUnmergedTree = true).assertIsDisplayed()
            val layouts = mutableListOf<TextLayoutResult>()
            node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                Assert.assertTrue(it(layouts))
            }
            Assert.assertFalse(
                "$text truncated on the compact cockpit",
                layouts.single().hasVisualOverflow,
            )
        }
        ui.onNodeWithText("1872", useUnmergedTree = true).assertIsDisplayed()
        ui.onNodeWithText("4,65", useUnmergedTree = true).assertIsDisplayed()
        ui.onNodeWithText("DPF e fuliggine").assertIsDisplayed()
        ui.onNodeWithText("0 DTC").assertIsDisplayed()
    }

    @Test
    fun demoUsesSeparateDataAndSupportsComponentSelection() {
        waitForApp()
        capture("welcome-en")
        val languageModel = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        ui.onNodeWithText("EN").assertDoesNotExist()
        ui.runOnIdle { languageModel.language(true) }
        ui.onNodeWithText("Importa da Fuelio").assertExists()
        capture("welcome-it")
        ui.runOnIdle { languageModel.language(false) }
        ui.onNodeWithText("Explore demo")
            .performScrollTo()
            .assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("Aurora GT").assertExists()
        capture("dashboard-en")
        ui.onNodeWithContentDescription("OBD-II").performClick()
        ui.onNodeWithText("rpm").assertExists()
        ui.onNodeWithText("Car diagram").performClick()
        ui.onNodeWithText("Engine speed").assertExists()
        ui.onNodeWithContentDescription("Fuel level", substring = true).performClick()
        ui.onNodeWithText("Fuel level").assertExists()
        capture("diagnostics-en")
        ui.onNodeWithText("Log").performClick()
        ui.onNodeWithText("Logbook").assertExists()
        capture("log-en")
        ui.onNodeWithText("Charts").performClick()
        ui.onNodeWithText("Statistics").assertExists()
        capture("statistics-en")
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithContentDescription("New fill-up").performClick()
        ui.onNodeWithText("Pump / receipt").assertExists()
        capture("fill-en")
        ui.onNodeWithText("Pump / receipt").performClick()
        ui.onNodeWithText("Take photo").assertExists()
        ui.onNodeWithContentDescription("Close").performClick()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("Exit", substring = true).performClick()
        ui.onNodeWithText("Explore demo").assertExists()
        Assert.assertTrue(
            (ui.activity.application as GarageApp).store.state.value.book.vehicles.isEmpty()
        )
    }

    @Test
    fun tripBlendAndFilter() {
        waitForApp()
        ui.onNodeWithText("Explore demo")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        ui.runOnIdle { model.language(true) }
        capture("dashboard-it")
        ui.onNodeWithText("Aggiorna km")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("Da reintegrare", substring = true).assertExists()
        capture("trip-it")
        ui.onNodeWithText("HVO e gasolio")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("HVO  30%").assertExists()
        capture("blend-it")
        ui.onAllNodes(hasSetTextAction()).onFirst().performScrollTo().performTextReplacement("40")
        ui.onNodeWithText("12,00 L").assertExists()
        ui.onNodeWithText("28,00 L").assertExists()
        ui.onNodeWithText("Verifica rifornimento")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("Controlla le voci")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("Salva").performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForIdle()
        ui.runOnIdle {
            val rows = model.book.fills.takeLast(2)
            Assert.assertEquals(1, rows.map { it.stop }.distinct().size)
            Assert.assertEquals(listOf(false, true), rows.map { it.full })
            Assert.assertEquals(40.0, rows.sumOf { it.liters }, 0.0)
            Assert.assertTrue(model.local.book.vehicles.isEmpty())
        }
        ui.onNodeWithContentDescription("OBD-II").performClick()
        ui.onNodeWithText("DPF e fuliggine")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onAllNodesWithText("Fuliggine").onFirst().assertExists()
        ui.mainClock.advanceTimeBy(6000)
        ui.waitForIdle()
        capture("filter-it")
        ui.onNodeWithText("Sessioni registrate", ignoreCase = true).performScrollTo()
        capture("filter-history-it")
    }

    @Test
    fun blendCanTakeTwoPricesFromOneStation() {
        waitForApp()
        ui.onNodeWithText("Explore demo")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        ui.onNodeWithText("HVO & diesel")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onAllNodes(hasSetTextAction()).onFirst().performScrollTo().performTextReplacement("40")
        ui.onNodeWithText("Find a station")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.waitUntil(20000) {
            ui.onAllNodesWithContentDescription("Show on map").fetchSemanticsNodes().isNotEmpty()
        }
        // Native tiles are optional. The same selection works in the fallback list.
        ui.onAllNodesWithText("Nord · Torino")
            .onFirst()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("Use both prices")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("Estimated cost", substring = true).assertExists()
        ui.onNodeWithText("12.00 L").assertExists()
        ui.onNodeWithText("Review fill-up")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("Check entries")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("Save").performSemanticsAction(SemanticsActions.OnClick)
        ui.runOnIdle {
            val stop = model.book.fills.takeLast(2)
            Assert.assertEquals(1, stop.map { it.stationId }.distinct().size)
            Assert.assertEquals("demo-0", stop.first().stationId)
            Assert.assertEquals(listOf(1.779, 1.689), stop.map { it.pricePerLiter })
            Assert.assertEquals(40.0, stop.sumOf { it.liters }, 0.0)
        }
    }

    @Test
    fun smartStopShowsLongBreakDepartureAndLocalHistory() {
        waitForApp()
        ui.onNodeWithText("Add a vehicle")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onAllNodes(hasSetTextAction())[0].performTextInput("Aurora GT")
        ui.onNodeWithText("Save vehicle")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        ui.waitUntil(20000) {
            // Let the main thread deliver the StateFlow event from the database writer.
            ui.waitForIdle()
            model.car != null
        }
        val time = System.currentTimeMillis()
        val vehicle = requireNotNull(model.car).id
        val history =
            listOf(390, 270, 120, 380, 710, 430, 325, 107, 300, 550, 480, 330).mapIndexed { i, sec
                ->
                Visit(vehicle, "1", time / DAY_MS - i, sec, sec - 40, 25, i != 2 && i != 7)
            }
        val label = Station("1", "Aurora · Torino", "", 45.0, 7.63)
        val begin = time - 25 * 60_000
        val policy =
            StopTiming.start("1", begin, 22.0, Habits.from(history, "1"), 12_000)
                .copy(nearAt = time, deadline = time + 8 * 60_000, extended = true)
        val batch =
            StopBatch(
                car = vehicle,
                started = begin,
                date = "2026-03-10",
                stations = listOf(label),
                limit = 10,
                full = true,
                auto = true,
                timing = policy,
                seen = listOf(1, 2),
            )
        ui.runOnIdle {
            model.language(true)
            model.app.watch.running.value = true
            model.app.watch.status.value = "window"
            model.inbox = Inbox(active = batch, visits = history)
            model.go(Page.WATCH)
        }
        ui.mainClock.advanceTimeBy(7500)
        ui.onNodeWithText("Sosta lunga", ignoreCase = true).assertExists()
        ui.onNodeWithText("+ 10 min").assertExists()
        capture("smart-long-it")
        ui.runOnIdle {
            model.inbox =
                model.inbox.copy(
                    active =
                        batch.copy(
                            timing =
                                policy.copy(
                                    outsideAt = time - 30_000,
                                    departure = time - 30_000,
                                    deadline = time + 65_000,
                                )
                        )
                )
        }
        ui.onNodeWithText("Ripartenza rilevata", ignoreCase = true).assertExists()
        ui.onNodeWithText("Salta sosta").performClick()
        ui.onNodeWithText("Saltare questa sosta?").assertExists()
        ui.onNodeWithText("Annulla").performClick()
        ui.runOnIdle {
            model.app.watch.running.value = false
            model.app.watch.status.value = ""
            model.inbox = Inbox(visits = history)
        }
        ui.onNodeWithText("Cancella storico soste").performScrollTo().assertExists()
        capture("smart-history-it")
        ui.onNodeWithText("Cancella storico soste").performClick()
        ui.onNodeWithText("Cancellare lo storico soste?").assertExists()
    }

    @Test
    fun fuelioImportAndEditPartial() {
        waitForApp()
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        val csv = File(ui.activity.cacheDir, "example.csv")
        csv.writeText(
            """
            |## Vehicle
            |Name,Tank1Type,Tank1Capacity,ImportCSVDateFormat
            |Aurora GT,200,50.0,yyyy-MM-dd
            |## Log
            |Data,Odo (km),Fuel (litres),Full,Price (optional),FuelType,Notes (optional),TankCalc
            |2026-03-19 11:08,1500,20,2,40,220,HVO,37
            |2026-03-15 17:59,1000,30,1,55,201,,0
            """
                .trimMargin()
        )
        fun open() {
            val uri = android.net.Uri.parse("content://example.test/vehicle.csv")
            val resolver = model.app.contentResolver
            val shadow = org.robolectric.Shadows.shadowOf(resolver)
            shadow.registerInputStream(uri, csv.inputStream())
            ui.runOnIdle { model.importFile(uri, "csv") }
            ui.waitUntil(20000) {
                ui.onAllNodesWithText("Review import").fetchSemanticsNodes().isNotEmpty()
            }
            ui.onNodeWithText("Visits in file · 2", substring = true).assertExists()
        }
        fun tap(text: String) =
            ui.onNodeWithText(text)
                .performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick)
        open()
        ui.runOnIdle { model.language(true) }
        capture("fuelio-preview-it", true)
        ui.runOnIdle { model.language(false) }
        ui.onNodeWithText("HVO").performScrollTo().performTextReplacement("HVO100")
        tap("Import 2")
        ui.waitUntil(20000) {
            ui.onAllNodesWithText("In tank · 37 L / 50 L").fetchSemanticsNodes().isNotEmpty()
        }
        val partial = model.book.fills.single { !it.full }
        Assert.assertEquals("HVO100", partial.fuel)
        Assert.assertEquals(37.0, partial.tankAfterL)
        ui.onNodeWithText("In tank · 37 L / 50 L").assertExists()
        ui.runOnIdle { model.go(Page.FILL, partial.id) }
        tap("Before")
        ui.onNodeWithText("37").performScrollTo().performTextReplacement("32")
        ui.onNodeWithText("Tank capacity exceeded", substring = true).assertExists()
        ui.onNodeWithText("Save fill-up").assertIsNotEnabled()
        ui.onNodeWithText("32").performTextReplacement("8")
        ui.onNodeWithText("After filling · 28 L", substring = true).assertExists()
        ui.runOnIdle { model.language(true) }
        ui.onNodeWithText("Residuo prima del rabbocco").assertExists()
        ui.onNodeWithText("Salva rifornimento").performScrollTo()
        ui.mainClock.advanceTimeBy(6000)
        capture("tank-before-it")
        ui.runOnIdle { model.language(false) }
        tap("Save fill-up")
        ui.waitUntil(20000) {
            ui.onAllNodesWithText("In tank · 28 L / 50 L").fetchSemanticsNodes().isNotEmpty()
        }
        Assert.assertEquals(28.0, model.book.fills.single { !it.full }.tankAfterL)
        ui.onNodeWithText("In tank · 28 L / 50 L").assertExists()
        ui.mainClock.advanceTimeBy(6000)
        capture("tank-saved-en")
        ui.runOnIdle { model.language(true) }
        capture("tank-saved-it")
        ui.runOnIdle { model.language(false) }
        open()
        ui.onNodeWithText("Import 0").assertIsNotEnabled()
        ui.onNodeWithText("Duplicates ignored · 2").assertExists()
    }

    @Test
    fun debugBuildKeepsOfflineManualUpdateEntryPoints() {
        waitForApp()
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        Assert.assertFalse(model.app.updates.automatic)
        Assert.assertEquals(0L, model.app.updates.checkedAt)
        ui.onNodeWithText("App updates")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("Check for updates").assertIsEnabled()
        ui.onNodeWithText("Check on launch").assertExists()
        ui.runOnIdle { model.language(true) }
        ui.onNodeWithText("Controlla aggiornamenti").assertExists()
        capture("updates-it")
        ui.onNodeWithContentDescription("Indietro").performClick()
        ui.onNodeWithText("Prova la demo")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.runOnIdle { model.switch(Page.MORE) }
        ui.onNodeWithText("Aggiornamenti")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("Controlla aggiornamenti").assertIsEnabled()
        Assert.assertFalse(model.app.updates.automatic)
        Assert.assertEquals(0L, model.app.updates.checkedAt)
    }

    @Test
    fun createVehicleAndFill() {
        waitForApp()
        ui.onNodeWithText("Add a vehicle")
            .performScrollTo()
            .assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.onAllNodes(hasSetTextAction())[0].performTextInput("Aurora GT")
        ui.onNodeWithText("Save vehicle")
            .performScrollTo()
            .assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        // The name is already present in the editor while the database write is pending.
        ui.waitUntil(15000) {
            ui.onAllNodesWithContentDescription("New fill-up").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText("Aurora GT").assertExists()
        ui.onNodeWithContentDescription("New fill-up").performClick()
        val inputs = ui.onAllNodes(hasSetTextAction())
        inputs[0].performTextInput("84000")
        ui.onNodeWithText("84000").assertExists()
        inputs[2].performScrollTo().performTextInput("32.48")
        inputs[3].performScrollTo().performTextInput("1.839")
        ui.onNodeWithText("59.73").assertExists()
        ui.onNodeWithText("Save fill-up")
            .performScrollTo()
            .assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForIdle()
        val store = (ui.activity.application as GarageApp).store
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        Assert.assertSame(store, model.app.store)
        ui.waitUntil(15000) {
            ui.onAllNodesWithContentDescription("New fill-up").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText("32.48 L", substring = true).assertExists()
        val fill = store.state.value.book.fills.single()
        Assert.assertEquals(5973L, fill.cents)
        Assert.assertEquals(84000.0, fill.km, 0.0)
        ui.onNodeWithContentDescription("More").performClick()
        ui.onNodeWithText("Fuel stop detection").performScrollTo().performClick()
        ui.mainClock.advanceTimeBy(6000)
        capture("stops-en")
        ui.onNodeWithText("Adaptive window").performClick()
        ui.onNodeWithText("Fixed 20 minutes", substring = true).assertExists()
        Assert.assertFalse(model.app.watch.adaptive)
        ui.onNodeWithText("Adaptive window").performClick()
        Assert.assertTrue(model.app.watch.adaptive)
        ui.onNodeWithText("Detect fuel stops").performClick()
        ui.onNodeWithText("Enable detection?").assertExists()
        ui.onNodeWithText("Cancel").performClick()
        ui.onNodeWithText("Location detection is off").assertExists()
        ui.onNodeWithText("Add at my location").performScrollTo().assertIsEnabled()
        Assert.assertFalse(model.app.watch.running.value)
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithContentDescription("OBD-II").performClick()
        ui.onNodeWithText("Connect adapter").performScrollTo().performClick()
        ui.onNodeWithText("Allow Bluetooth").assertIsDisplayed()
        ui.runOnIdle {
            pairedList(model.app)
            shadowOf(model.app).grantPermissions(*connectionPermissions("BLE", true).toTypedArray())
        }
        ui.onNodeWithText("BLE").performClick()
        ui.onNodeWithText("Scan nearby").assertExists()
        ui.onNodeWithText("Wi-Fi").performClick()
        ui.onNodeWithText("35000").assertExists()
        ui.runOnIdle { model.language(true) }
        ui.onNodeWithText("Indirizzo").assertExists()
    }
}
