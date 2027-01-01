package io.github.panizzutti.pitstop

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*
import io.github.panizzutti.pitstop.ui.*
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "en-rGB-w392dp-h824dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReviewUiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun capture(file: String, dialog: Boolean = false) {
        val dir = System.getenv("PITSTOP_SCREENSHOTS") ?: return
        ui.waitForIdle()
        val image =
            ui.runOnIdle {
                val view =
                    if (dialog) ShadowDialog.getLatestDialog()?.window?.decorView
                    else ui.activity.window.decorView
                if (view == null || view.width == 0 || view.height == 0) null
                else
                    Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also {
                        view.draw(Canvas(it))
                    }
            } ?: return
        File(dir, "$file.png").outputStream().use {
            image.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun inspect(text: String) =
        ui.onNodeWithText(text).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)

    private fun setup(
        ambiguous: Boolean,
        manual: Boolean = false,
        samePrice: Boolean = false,
        photos: Boolean = false,
        onlyCar: Boolean = false,
    ): GarageUi {
        ui.waitUntil(20000) {
            ui.onAllNodesWithText("Explore demo").fetchSemanticsNodes().isNotEmpty()
        }
        inspect("Add a vehicle")
        ui.onAllNodes(hasSetTextAction())[0].performTextInput("Grandland X")
        inspect("Save vehicle")
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[GarageUi::class.java] }
        ui.waitUntil(20000) {
            // Let the main thread deliver the StateFlow event from the database writer.
            ui.waitForIdle()
            model.car != null && !model.busy
        }
        ui.runOnIdle { model.language(true) }
        if (onlyCar) return model
        val app = model.app
        val now = System.currentTimeMillis()
        val day = LocalDate.now().toString()
        val station =
            Station(
                "900101",
                "Aurora · Torino",
                "Via Roma 18",
                45.0,
                12.0,
                listOf(
                    Price("Gasolio", 2099, true),
                    Price("HVOlution", if (samePrice) 2099 else 2079, true),
                ),
                day,
            )
        val options =
            if (ambiguous) listOf(station, station.copy(id = "900102", address = "Via Milano 42"))
            else listOf(station)
        runBlocking {
            val watch = app.watch
            watch.begin(now, options)
            val batch =
                requireNotNull(watch.inbox.value.active)
                    .copy(
                        auto = !manual,
                        date = day,
                        hits =
                            listOf(
                                if (samePrice)
                                    PhotoHit(Receipt(quantity = 28.0, total = 58.77, price = 2.099))
                                else
                                    PhotoHit(
                                        Receipt(quantity = 20.0, total = 41.98, price = 2.099)
                                    ),
                                if (samePrice)
                                    PhotoHit(Receipt(quantity = 12.0, total = 25.19, price = 2.099))
                                else
                                    PhotoHit(
                                        Receipt(quantity = 20.0, total = 41.58, price = 2.079)
                                    ),
                                PhotoHit(Receipt(odometer = 85394.0, distanceUnit = "km"), true),
                            ),
                    )
            watch.update(
                if (photos)
                    batch.copy(
                        hits =
                            batch.hits.mapIndexed { i, h ->
                                h.copy(
                                    source =
                                        io.github.panizzutti.pitstop.stops.CameraPhoto(
                                            i + 1L,
                                            now + i,
                                        ),
                                    engine = io.github.panizzutti.pitstop.data.Engine.GEMMA,
                                )
                            },
                        seen = listOf(1L, 2L, 3L),
                        photoMatch = io.github.panizzutti.pitstop.stops.PhotoMatch.GPS,
                    )
                else batch
            )
            Assert.assertEquals("review", watch.finish(false))
        }
        ui.mainClock.advanceTimeBy(6000)
        ui.waitForIdle()
        ui.runOnIdle {
            Assert.assertEquals("Private inbox", 1, app.watch.inbox.value.pending.size)
            Assert.assertEquals("UI inbox", 1, model.inbox.pending.size)
        }
        return model
    }

    @Test
    fun ambiguousLocationRequiresAChoiceBeforeSavingAllProducts() {
        val model = setup(true)
        ui.runOnIdle { model.reviewOnOpen = true }
        ui.onNodeWithText("Controlla questa sosta").assertExists()
        ui.onNodeWithText("Via Roma 18").assertExists()
        ui.onNodeWithText("Via Milano 42").assertExists()
        ui.mainClock.advanceTimeBy(500)
        capture("matches-it", true)
        ui.onNodeWithText("Più tardi").performClick()
        ui.onNodeWithText("Controlla questa sosta").assertDoesNotExist()
        Assert.assertTrue(model.book.fills.isEmpty())
        ui.runOnIdle { model.reviewOnOpen = true }
        ui.onNodeWithText("Verifica corrispondenze").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Scegli dall’indirizzo. Nessun impianto è preselezionato.").assertExists()
        capture("stations-review-it")
        inspect("Conferma e salva")
        ui.onNodeWithText("Seleziona l’impianto o scegli l’inserimento manuale.").assertExists()
        Assert.assertTrue(model.book.fills.isEmpty())
        inspect("Via Milano 42")
        ui.onNodeWithContentDescription("Selezionato").assertExists()
        inspect("Conferma e salva")
        ui.waitUntil(20000) {
            ui.onAllNodesWithText("MIMIT · 900102").fetchSemanticsNodes().size == 1 &&
                model.book.fills.size == 2 &&
                model.inbox.pending.isEmpty()
        }
        val rows = model.book.fills
        Assert.assertEquals(listOf("900102", "900102"), rows.map { it.stationId })
        Assert.assertEquals(listOf("Gasolio", "HVOlution"), rows.map { it.fuel })
        Assert.assertEquals(listOf(false, true), rows.map { it.full })
        Assert.assertEquals(8356L, rows.sumOf { it.cents!! })
        Assert.assertEquals(1, rows.map { it.stop }.distinct().size)
        ui.mainClock.advanceTimeBy(5500)
        capture("confirmed-it")
        ui.onAllNodesWithText("MIMIT · 900102").assertCountEquals(1)
        ui.onNodeWithText("Gasolio + HVOlution").assertExists().performClick()
        ui.onNodeWithText("Gasolio").assertExists()
        ui.onNodeWithText("HVOlution").assertExists()
        ui.runOnIdle { model.go(Page.FILL, rows.first().id) }
        ui.onNodeWithText("MIMIT · 900102").performScrollTo().assertExists()
    }

    @Test
    fun theUserCanPickEitherPhotoAtTheSamePriceWithoutChangingTheLitres() {
        val model = setup(ambiguous = false, samePrice = true)
        ui.runOnIdle { model.reviewOnOpen = true }
        ui.onNodeWithText("Più carburanti hanno lo stesso prezzo. Scegli il prodotto.")
            .assertExists()
        ui.onNodeWithText("Verifica corrispondenze").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Quale foto è dell’HVO?").performScrollTo().assertExists()
        // The list price "Gasolio" and the localized "Diesel" identify one chip per purchase.
        ui.onAllNodes(hasText("Gasolio") and hasClickAction() and !hasSetTextAction())
            .assertCountEquals(2)
        ui.onNodeWithText("Stima dai litri", substring = true).assertExists()
        ui.onAllNodes(hasSetTextAction() and hasText("Gasolio")).assertCountEquals(1)
        ui.onAllNodes(hasSetTextAction() and hasText("HVOlution")).assertCountEquals(1)
        Assert.assertTrue(model.book.fills.isEmpty())
        inspect("Foto 2 · 12 L")
        inspect("Foto 1 · 28 L")
        ui.onNodeWithText("Quale foto è dell’HVO?").performScrollTo()
        ui.mainClock.advanceTimeBy(600)
        capture("equal-price-it")
        inspect("Conferma e salva")
        ui.waitUntil(20000) {
            ui.onAllNodesWithText("MIMIT · 900101").fetchSemanticsNodes().size == 1 &&
                model.book.fills.size == 2 &&
                model.inbox.pending.isEmpty()
        }
        val rows = model.book.fills
        Assert.assertEquals(listOf("HVOlution", "Gasolio"), rows.map { it.fuel })
        Assert.assertEquals(listOf(28.0, 12.0), rows.map { it.liters })
        Assert.assertEquals(listOf(5877L, 2519L), rows.map { it.cents })
        Assert.assertEquals(1, rows.count { it.full })
    }

    @Test
    fun manualReviewIsOptionalAndOneTapWhenAllChecksPass() {
        val model = setup(false, true)
        ui.runOnIdle {
            model.app.settings.edit().putBoolean("reviewOnOpen", false).apply()
            model.reviewOnOpen = true
        }
        ui.waitForIdle()
        ui.onNodeWithText("Confermi la sosta?").assertDoesNotExist()
        ui.runOnIdle {
            model.app.settings.edit().putBoolean("reviewOnOpen", true).apply()
            model.go(Page.FILL)
            model.reviewOnOpen = true
        }
        ui.waitForIdle()
        ui.onNodeWithText("Confermi la sosta?").assertDoesNotExist()
        ui.runOnIdle {
            model.back()
            model.reviewOnOpen = true
        }
        ui.onNodeWithText("Confermi la sosta?").assertExists()
        ui.mainClock.advanceTimeBy(500)
        capture("confirm-it", true)
        ui.onNodeWithText("Conferma e salva").performClick()
        ui.waitUntil(20000) {
            ui.onAllNodesWithText("MIMIT · 900101").fetchSemanticsNodes().size == 1 &&
                model.book.fills.size == 2 &&
                model.inbox.pending.isEmpty()
        }
        Assert.assertTrue(model.book.fills.all { it.stationId == "900101" })
        Assert.assertEquals(1, model.book.fills.count { it.full })
        ui.runOnIdle { model.reviewOnOpen = true }
        ui.onNodeWithText("Confermi la sosta?").assertDoesNotExist()
    }

    @Test
    fun twoPumpPhotosAndOneOdometerAreOneConfirmationAndOneLogItem() {
        val model = setup(false, manual = true, samePrice = true, photos = true)
        ui.runOnIdle {
            model.reviewOnOpen = true
            val flag = android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            Assert.assertTrue(ui.activity.window.attributes.flags and flag != 0)
        }
        ui.mainClock.advanceTimeBy(600)
        capture("stop-bundle-it", true)
        ui.onNodeWithText("Salva rifornimento").assertExists()
        ui.onNodeWithText("40 L").assertExists()
        ui.onNodeWithText("85.394 km").assertExists()
        ui.onNodeWithText("Pieno completo").assertExists()
        ui.onNodeWithText("Stima dai litri", substring = true).assertExists()
        ui.onNodeWithText("Scambia gasolio e HVO").assertExists()
        capture("stop-bundle-it", true)
        inspect("Salva rifornimento")
        ui.waitUntil(20000) {
            ui.waitForIdle()
            model.book.fills.size == 2 && model.inbox.pending.isEmpty() && !model.busy
        }
        ui.onAllNodesWithText("MIMIT · 900101").assertCountEquals(1)
        val rows = model.book.fills
        Assert.assertEquals(1, rows.map { it.stop }.distinct().size)
        Assert.assertEquals(1, rows.count { it.full })
        Assert.assertEquals(28.0, rows.single { it.fuel == "Gasolio" }.liters, 0.0)
        Assert.assertEquals(12.0, rows.single { it.fuel == "HVOlution" }.liters, 0.0)
        capture("stop-log-it")
        ui.onNodeWithText("Gasolio + HVOlution").performClick()
        ui.waitForIdle()
        capture("stop-log-expanded-it")
    }

    @Test
    fun reviewDayKeepsExistingRowsUntilOneAcceptAndSupportsOneUndo() {
        val model = setup(false, onlyCar = true)
        val example = DayExample()
        val app = model.app
        val car = model.car!!
        val original =
            example.broken.copy(
                vehicles = listOf(car.copy(seedL100 = 6.0, capacityL = 60.0)),
                fills = example.broken.fills.map { it.copy(car = car.id) },
            )
        val run = example.run(owner = car.id)
        val read = run.dayRead(null)
        runBlocking {
            app.store.edit { original }
            app.watch.saveRun(run)
            app.watch.completeDay(run, read)
        }
        ui.runOnIdle { model.switch(Page.LOG) }
        ui.waitUntil(20000) {
            ui.waitForIdle()
            model.inbox.day == read && model.book == original
        }
        inspect("Rianalizza giornata")
        ui.onNodeWithText("Soste della giornata").assertExists()
        capture("day-choose-it", true)
        ui.onNodeWithText("Ultima analisi ·", substring = true).performScrollTo().performClick()
        ui.onNode(hasText("Stazione Aurora") and hasAnyAncestor(isDialog())).assertExists()
        ui.onNodeWithText("Area Lago").assertExists()
        ui.onNodeWithText("68 L").assertExists()
        ui.onNodeWithText("Soste selezionate · 2").assertExists()
        capture("day-review-it", true)
        ui.onNodeWithText("Area Lago").performScrollTo().performClick()
        ui.onNodeWithText("Soste selezionate · 1").assertExists()
        ui.onNode(hasText("40 L") and hasAnyAncestor(isDialog())).assertExists()
        ui.onNodeWithText("Area Lago").performClick()
        ui.onAllNodesWithText("Rileggi sosta").assertCountEquals(2)
        ui.onAllNodesWithText("Rileggi sosta")[1].performScrollTo()
        capture("day-review-bottom-it", true)
        ui.onNodeWithText("3 foto").performScrollTo().performClick()
        ui.onNodeWithText("Foto della sosta").assertExists()
        ui.onNodeWithText("Correggi lettura").performClick()
        ui.onNodeWithText("Applica").performScrollTo().performClick()
        ui.onNodeWithText("Ripristina lettura").assertExists().performClick()
        ui.onNodeWithText("Escludi foto").performClick()
        ui.onNodeWithText("Esclusa da questa sosta").assertExists()
        ui.onNodeWithText("Ripristina lettura").performClick()
        ui.onNodeWithText("1 / 3").assertExists()
        ui.onNodeWithContentDescription("Foto successiva").performClick()
        ui.onNodeWithText("2 / 3").assertExists()
        ui.onNodeWithContentDescription("Foto precedente").performClick()
        ui.onNodeWithText("1 / 3").assertExists()
        ui.onAllNodesWithContentDescription("Chiudi").onLast().performClick()
        ui.onNodeWithText("Foto della sosta").assertDoesNotExist()
        Assert.assertEquals(original, app.store.state.value.book)
        ui.onNodeWithText("Accetta giornata").performClick()
        ui.waitUntil(20000) {
            ui.waitForIdle()
            model.book.fills.size == 5 && model.photoDay.isBlank() && !model.busy
        }
        Assert.assertEquals(4, model.book.fills.visits().size)
        inspect("Annulla modifiche alla giornata")
        ui.onNodeWithText("Ripristina voci precedenti").performClick()
        ui.waitUntil(20000) {
            ui.waitForIdle()
            model.book == original && !model.busy
        }
        ui.runOnIdle {
            model.language(false)
            model.openDay(example.day.date)
        }
        ui.onNodeWithText("Accept day").assertExists()
        capture("day-review-en", true)
    }

    @Test
    fun compareAnImpossibleUnitPriceThenApplyTheRecommendationWithoutLosingTheOriginalId() {
        val model = setup(false, onlyCar = true)
        val example = DayExample()
        val app = model.app
        val car = model.car!!
        val misread = example.fragments.first().copy(pricePerLiter = 2099.0)
        val original =
            example.book.copy(
                vehicles = listOf(car.copy(seedL100 = 6.0, capacityL = 60.0)),
                fills = (example.book.fills + misread).map { it.copy(car = car.id) },
            )
        val run = example.run(receipts = listOf(example.morning), owner = car.id)
        val read = run.dayRead(null)
        runBlocking {
            app.store.edit { original }
            app.watch.saveRun(run)
            app.watch.completeDay(run, read)
        }
        ui.runOnIdle { model.openDay(example.day.date) }
        ui.waitUntil(20000) {
            ui.waitForIdle()
            model.inbox.day == read && model.book == original
        }
        ui.onNodeWithText("Consigliato").assertExists()
        ui.onNodeWithText("Accetta giornata").assertDoesNotExist()
        ui.onNodeWithText("2.099,000 €/L").assertExists()
        ui.onNodeWithText("2,099 €/L").assertExists()
        capture("day-merge-it", true)
        ui.runOnIdle { model.language(false) }
        ui.onNodeWithText("Recommended").assertExists()
        capture("day-merge-en", true)
        inspect("Use recommendations")
        Assert.assertEquals(original, app.store.state.value.book)
        ui.onNodeWithText("Accept day").performClick()
        ui.waitUntil(20000) {
            ui.waitForIdle()
            model.book.fills.size == 4 && model.photoDay.isBlank() && !model.busy
        }
        val fixed = model.book.fills.single { it.id == misread.id }
        Assert.assertEquals(2.099, fixed.pricePerLiter!!, .0001)
        Assert.assertEquals(misread.note, fixed.note)
        Assert.assertEquals(
            40.0,
            model.book.fills.filter { it.date == example.day.date }.sumOf { it.liters },
            .001,
        )
        Assert.assertEquals(original, app.store.correction.value!!.restored(model.book))
    }
}
