package io.github.panizzutti.pitstop

import android.content.ContentProvider
import android.content.ContentValues
import android.database.MatrixCursor
import android.net.Uri
import android.provider.MediaStore
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*
import java.io.File
import java.time.*
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class RecentRecoveryTest {
    private val app
        get() = RuntimeEnvironment.getApplication() as GarageApp

    private val car = Vehicle("v1", "Garage test", capacityL = 60.0)
    private val now = System.currentTimeMillis()
    private val a = CameraPhoto(301, now - 90_000)
    private val b = CameraPhoto(302, now - 60_000)
    private val c = CameraPhoto(303, now - 30_000)
    private val first =
        PhotoHit(
            Receipt(quantity = 20.0, total = 41.98, price = 2.099),
            source = a,
            engine = Engine.GEMMA,
        )
    private val second = PhotoHit(Receipt(quantity = 8.0, total = 16.48, price = 2.06), source = b)
    private val odo = PhotoHit(Receipt(odometer = 82784.0, distanceUnit = "km"), true, source = c)
    private val draft
        get() =
            PhotoGroup(listOf(LocatedShot(a))).proposal(car.id, listOf(first), true, emptyList())!!

    private val watch
        get() = app.watch

    @Before
    fun init() = runBlocking {
        app.store.open()
        app.store.edit { Book(vehicles = listOf(car)) }
        app.store.select(car.id)
    }

    @Test
    fun extendingADraftIsAtomicAndNeverCopiesGalleryRefsIntoTheBook() = runBlocking {
        val batch = draft
        assertEquals(listOf(batch), watch.recover(listOf(batch), listOf(a), car.id))
        val before = watch.inbox.value
        val later = PhotoGroup(listOf(LocatedShot(b), LocatedShot(c)))
        val updated = later.draft(car.id, listOf(second, odo), true, emptyList(), batch)!!
        assertEquals(listOf(updated), watch.recover(listOf(updated), listOf(b, c), car.id, before))
        val saved = Watch(app)
        saved.open()
        assertEquals(listOf(updated), saved.inbox.value.pending)
        assertEquals(listOf(a, b, c).toSet(), saved.inbox.value.reviewedPhotos.toSet())
        assertEquals(2, updated.purchases.size)
        assertTrue(watch.recover(listOf(batch), listOf(a), car.id, before).isEmpty())
        assertTrue(
            watch.recover(listOf(updated.copy(id = "other")), listOf(a, b, c), car.id).isEmpty()
        )
        assertTrue(app.store.state.value.book.fills.isEmpty())
        val backup = codec.encodeToString(app.store.state.value.book)
        assertFalse(
            "reviewedPhotos" in backup || "GEMMA" in backup || "unmatchedOdometers" in backup
        )
        watch.dismiss(batch.id)
        assertTrue(watch.recover(listOf(updated), listOf(b, c), car.id, before).isEmpty())
        assertTrue(watch.inbox.value.pending.isEmpty())
    }

    @Test
    fun modelRetryKeepsAnUnresolvedBackgroundStopAndCannotBringBackADismissedOne() = runBlocking {
        watch.begin(now - 120_000, emptyList())
        val original = watch.inbox.value.active!!
        val incomplete =
            first.copy(receipt = Receipt(quantity = 40.0, fuel = "Diesel"), engine = Engine.OCR)
        watch.update(original.scanned(a.id, a.at, incomplete))
        watch.finish(true)
        val before = watch.inbox.value
        assertEquals(listOf(a), before.awaitingGemma)
        val improved =
            watch.recover(emptyList(), listOf(a), car.id, before, rechecks = listOf(first)).single()
        assertEquals(original.id, improved.id)
        assertEquals("Diesel", improved.purchases.single().fuel)
        assertEquals(20.0, improved.purchases.single().quantity!!, 0.0)
        assertEquals(original.started, improved.started)
        assertTrue(improved.needsReview)
        assertFalse(improved.auto)
        assertTrue(watch.inbox.value.awaitingGemma.isEmpty())
        assertEquals(improved, watch.inbox.value.pending.single())
        assertTrue(app.store.state.value.book.fills.isEmpty())
        watch.dismiss(original.id)
        assertTrue(
            watch
                .recover(emptyList(), listOf(a), car.id, before, rechecks = listOf(first))
                .isEmpty()
        )
        assertTrue(watch.inbox.value.pending.isEmpty())
    }

    @Test
    fun failedCameraReadsCanBeRetriedOnceWhenWeightsAreInstalled() = runBlocking {
        watch.recover(emptyList(), listOf(a, b), car.id, awaitingGemma = listOf(a))
        assertEquals(listOf(a), watch.inbox.value.awaitingGemma)
        watch.recover(emptyList(), listOf(a), car.id)
        assertTrue(watch.inbox.value.awaitingGemma.isEmpty())
        assertEquals(setOf(a, b), watch.inbox.value.reviewedPhotos.toSet())
    }

    @Test
    fun activeStopOwnsItsPicturesAndRecheckingTheSameIdReplacesItsRead() = runBlocking {
        watch.begin(now - 120_000, emptyList())
        val current = watch.inbox.value.active!!
        assertTrue(watch.recover(listOf(draft), listOf(a), car.id).isEmpty())
        assertTrue(watch.inbox.value.reviewedPhotos.isEmpty())
        val previous = current.scanned(a.id, a.at, null)
        val reread = previous.scanned(a.id, a.at, first).scanned(a.id, a.at, first)
        assertEquals(listOf(a.id), reread.seen)
        assertEquals(listOf(first), reread.hits)
        watch.update(reread)
        watch.skip(reread.id, now)
        assertEquals(listOf(a), watch.inbox.value.reviewedPhotos)
    }

    @Test
    fun aNewFillOrChangeOfVehicleDuringInferenceCannotSilentlyDuplicateRecords() = runBlocking {
        val date =
            Instant.ofEpochMilli(a.at).atZone(ZoneId.systemDefault()).toLocalDate().toString()
        app.store.edit {
            it.copy(
                fills =
                    listOf(
                        Fill(car = car.id, date = date, km = 82784.0, liters = 20.0, cents = 4198L)
                    )
            )
        }
        assertTrue(watch.recover(listOf(draft), listOf(a), car.id).isEmpty())
        app.store.edit {
            it.copy(vehicles = listOf(car, Vehicle("other", "Second")), fills = emptyList())
        }
        app.store.select("other")
        assertTrue(watch.recover(listOf(draft), listOf(a), car.id).isEmpty())
        assertTrue(watch.inbox.value.pending.isEmpty())
    }

    private fun camera(vararg rows: Array<Any>) {
        val provider =
            object : ContentProvider() {
                override fun onCreate() = true

                override fun query(
                    uri: Uri,
                    projection: Array<out String>?,
                    selection: String?,
                    selectionArgs: Array<out String>?,
                    sortOrder: String?,
                ) = MatrixCursor(requireNotNull(projection)).apply { rows.forEach { addRow(it) } }

                override fun insert(uri: Uri, values: ContentValues?) = null

                override fun getType(uri: Uri) = "image/png"

                override fun delete(
                    uri: Uri,
                    selection: String?,
                    selectionArgs: Array<out String>?,
                ) = 0

                override fun update(
                    uri: Uri,
                    values: ContentValues?,
                    selection: String?,
                    selectionArgs: Array<out String>?,
                ) = 0
            }
        provider.attachInfo(
            app,
            android.content.pm.ProviderInfo().apply { authority = MediaStore.AUTHORITY },
        )
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, provider)
    }

    @Test
    fun recentCameraOnlyWithExplicitLimitAndSkipControls() = runBlocking {
        val range =
            StopBatch(
                car = car.id,
                started = now - DAY_MS,
                date = LocalDate.now().toString(),
                stations = emptyList(),
                limit = 2,
                auto = false,
                full = false,
                extendedTo = now,
            )
        fun row(p: CameraPhoto, path: String = "DCIM/Camera/") =
            arrayOf<Any>(p.id, p.at, p.at / 1000, path)
        camera(
            row(c, "DCIM/Screenshots/"),
            row(c, "Pictures/Downloads/"),
            row(c.copy(at = now + 4_000)),
            row(c.copy(at = now - 2 * DAY_MS)),
            row(c),
            row(b),
            row(a),
        )
        assertEquals(listOf(b, c), watch.photos(range))
        watch.enable(false)
        watch.photosOnOpen(true)
        assertEquals(false, Watch(app).enabled.value)
        assertEquals(true, Watch(app).onOpen.value)
        watch.photosOnOpen(false)
        assertEquals(false, Watch(app).onOpen.value)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun offlinePhotoThroughTheRecentCameraPathWhenAvailable() {
        val fixtures = System.getenv("PITSTOP_FIXTURES")
        Assume.assumeTrue(fixtures != null)
        val row = arrayOf<Any>(a.id, a.at, a.at / 1000, "DCIM/Camera/")
        camera(row)
        val resolver = shadowOf(app.contentResolver)
        resolver.registerInputStreamSupplier(a.uri()) {
            File(fixtures, "pump-test.png").inputStream()
        }
        val progress = mutableListOf<ScanProgress>()
        val report = runBlocking { RecentPhotos(app).find(car, false) { progress.add(it) } }
        assertEquals(1, report.count)
        assertEquals(0, report.errors)
        assertEquals(Engine.DISPLAY, report.drafts.single().hits.single().engine)
        assertEquals(1, progress.last().current)
        assertTrue(app.store.state.value.book.fills.isEmpty())
        camera(row)
        val again = runBlocking { RecentPhotos(app).find(car, false) {} }
        assertEquals(0, again.count)
        assertTrue(again.drafts.isEmpty())
        assertEquals(1, watch.inbox.value.pending.size)
    }

    @Test
    fun validateFileBeforeModelActivation() = runBlocking {
        val file = File(app.cacheDir, "test-weights").apply { writeText("abc") }
        val known = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        assertTrue(GemmaWeights.verified(file, known))
        file.appendText("truncated")
        assertFalse(GemmaWeights.verified(file, known))
    }
}
