package io.github.panizzutti.pitstop

import android.Manifest
import android.content.ContentProvider
import android.content.ContentValues
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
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
                ) =
                    MatrixCursor(requireNotNull(projection)).apply {
                        if (
                            projection.size == 2 &&
                                projection.first() == MediaStore.Images.Media.DATE_TAKEN
                        ) {
                            val row = rows.singleOrNull {
                                it.first().toString() == uri.lastPathSegment
                            }
                            if (row != null) addRow(arrayOf(row[1], row[2]))
                        } else rows.forEach { addRow(it) }
                    }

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
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun copiedPicturesUseTheShutterTimeWithoutLosingPreciseCameraTimestamps() {
        val date = LocalDate.now().minusDays(2)
        val day = DayRequest.create(date)
        val copied = day.start + 14 * 3_600_000L
        val captures =
            listOf(day.start + 3_600_000L, day.start + 2 * 3_600_000L, day.start - 60_000)
        val shots = listOf(a, b, c)
        val precise = CameraPhoto(304, copied + 356)
        camera(
            *shots
                .map { p -> arrayOf<Any>(p.id, copied, copied / 1000, "DCIM/Camera/") }
                .toTypedArray(),
            arrayOf<Any>(precise.id, precise.at, copied / 1000, "DCIM/Camera/"),
        )
        for ((i, shot) in (shots + precise).withIndex()) {
            val file = File(app.cacheDir, "copy-" + shot.id + ".jpg")
            val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
            file.outputStream().use {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it))
            }
            bitmap.recycle()
            val captured =
                Instant.ofEpochMilli(captures.getOrElse(i) { day.start }).atZone(ZoneOffset.UTC)
            ExifInterface(file).apply {
                setAttribute(
                    ExifInterface.TAG_DATETIME_ORIGINAL,
                    captured.format(
                        java.time.format.DateTimeFormatter.ofPattern(
                            "uuuu:MM:dd HH:mm:ss",
                            java.util.Locale.ROOT,
                        )
                    ),
                )
                setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, "+00:00")
                saveAttributes()
            }
            shadowOf(app.contentResolver).registerInputStreamSupplier(shot.uri()) {
                file.inputStream()
            }
        }
        val ordered = listOf(precise, b.copy(at = captures[1]), a.copy(at = captures[0]))
        assertEquals(ordered, app.dayCamera(day, now))
        assertEquals(ordered, watch.camera(day.start, day.end))
        assertEquals(ordered, app.dayCamera(day, now))
    }

    @Test
    fun serviceBindsOnlyToTheCurrentScanAndPromotesBeforeReading() =
        runBlocking<Unit> {
            shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_IMAGES)
            camera()
            val scans = app.scans
            val run = DayRequest.create(LocalDate.now())
            assertTrue(scans.start(car, PhotoMode.DAY, request = run))
            val intent = shadowOf(app).nextStartedService
            val ticket = requireNotNull(scans.status.value)
            assertEquals(ticket.id, intent.getStringExtra("job"))
            val stale = Robolectric.buildService(PhotoScanService::class.java).create()
            try {
                stale
                    .get()
                    .onStartCommand(android.content.Intent(intent).putExtra("job", "old"), 0, 1)
                assertTrue(shadowOf(stale.get()).isStoppedBySelf)
                assertNull(shadowOf(stale.get()).lastForegroundNotification)
                assertEquals(ticket.id, scans.status.value?.id)
            } finally {
                stale.destroy()
            }
            val service = Robolectric.buildService(PhotoScanService::class.java).create()
            try {
                service.get().onStartCommand(intent, 0, 2)
                assertNotNull(shadowOf(service.get()).lastForegroundNotification)
                assertTrue(shadowOf(service.get()).isLastForegroundNotificationAttached)
                assertFalse(scans.start(car, PhotoMode.DAY, request = run))
                service.get().onStartCommand(android.content.Intent(intent).setAction("STOP"), 0, 3)
            } finally {
                service.destroy()
            }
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
        val outside = runBlocking { RecentPhotos(app).find(car, false) {} }
        assertTrue(outside.noStation)
        assertEquals(0, outside.count)
        assertTrue(watch.inbox.value.reviewedPhotos.isEmpty())
        runBlocking {
            watch.addPlace("Test station", 50.85, 4.35)
            watch.begin(now - 120_000, watch.inbox.value.places)
            watch.finish(false)
        }
        camera(row)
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
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun onlyImagesWhoseExifMatchesARealStationReachTheReader() = runBlocking {
        shadowOf(app)
            .grantPermissions(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.ACCESS_MEDIA_LOCATION,
            )
        watch.addPlace("Demo", 50.85, 4.35)
        val station = watch.inbox.value.places.single()
        fun jpeg(name: String, latitude: Double): File {
            val file = File(app.cacheDir, name)
            val bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
            file.outputStream().use {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it))
            }
            bitmap.recycle()
            ExifInterface(file).apply {
                setLatLong(latitude, 4.35)
                saveAttributes()
            }
            return file
        }
        val pump = jpeg("station-test.jpg", 50.85)
        val elsewhere = jpeg("unrelated-test.jpg", 51.10)
        val shots = listOf(a, b, c) + List(12) { CameraPhoto(400L + it, now - 21_000 + it * 1000L) }
        camera(
            *shots.map { p -> arrayOf<Any>(p.id, p.at, p.at / 1000, "DCIM/Camera/") }.toTypedArray()
        )
        for ((i, p) in shots.withIndex()) shadowOf(app.contentResolver).registerInputStreamSupplier(
            MediaStore.setRequireOriginal(p.uri())
        ) {
            (if (i < 3) pump else elsewhere).inputStream()
        }
        val calls = mutableListOf<List<CameraPhoto>>()
        val progress = mutableListOf<ScanProgress>()
        val scanner =
            RecentPhotos(app) { group, _, _, _, save ->
                calls += group
                for (p in group) save(
                    PhotoOutcome(p, listOf(first, second, odo).single { it.source == p })
                )
            }
        val result = scanner.find(car, false) { progress.add(it) }
        assertEquals(3, result.count)
        assertEquals(setOf(a, b, c), calls.single().toSet())
        assertEquals(listOf(0, 1, 2, 3), progress.map { it.current }.distinct())
        assertTrue(progress.all { it.total == 3 && it.station == station.name })
        val batch = result.drafts.single()
        assertEquals(PhotoMatch.GPS, batch.photoMatch)
        assertEquals(station, batch.photoStation())
        assertEquals(2, batch.purchases.size)
        assertEquals(1, batch.odometers.size)
        assertEquals(setOf(a, b, c), watch.inbox.value.reviewedPhotos.toSet())
        assertEquals(0, scanner.find(car, false) {}.count)
        assertEquals(1, calls.size)
        assertNull(watch.inbox.value.scan)
    }

    @Test
    fun interruptedJobRestartsFromThePersistedSubsetWithoutRepeatingCompletedPhotos() =
        runBlocking {
            watch.addPlace("Demo", 50.85, 4.35)
            watch.begin(now - 150_000, watch.inbox.value.places)
            watch.finish(false)
            val photos = listOf(a, b, c)
            fun media() =
                camera(
                    *photos
                        .map { arrayOf<Any>(it.id, it.at, it.at / 1000, "DCIM/Camera/") }
                        .toTypedArray()
                )
            media()
            val read = mutableListOf<CameraPhoto>()
            val scanner =
                RecentPhotos(app) { group, _, _, _, save ->
                    for (p in group) {
                        read.add(p)
                        save(PhotoOutcome(p, listOf(first, second, odo).single { it.source == p }))
                        if (read.size == 1) throw CancellationException("Simulated process death")
                    }
                }
            try {
                scanner.find(car, false) {}
                fail("expected interruption")
            } catch (_: CancellationException) {}
            val disk = Watch(app).apply { open() }.inbox.value
            assertEquals(1, disk.scan!!.done.size)
            assertTrue(disk.pending.isEmpty())
            assertEquals(3, disk.scan.total)
            watch.open()
            media()
            val progress = mutableListOf<ScanProgress>()
            val result = scanner.find(car, false) { progress.add(it) }
            assertEquals(1, progress.first().current)
            assertEquals(3, read.size)
            assertEquals(photos.toSet(), read.toSet())
            assertEquals(2, result.drafts.single().purchases.size)
            assertNull(Watch(app).apply { open() }.inbox.value.scan)
        }

    @Test
    fun explicitPickerKeepsOneVisitAcrossThreeDocumentsAndWorksWithoutGalleryPermission() =
        runBlocking {
            val uris =
                listOf("odometer", "small", "large").map {
                    Uri.parse("content://example.test/" + it)
                }
            val read = mutableListOf<CameraPhoto>()
            val scanner =
                RecentPhotos(app) { photos, _, _, _, save ->
                    for (photo in photos) {
                        read.add(photo)
                        val result =
                            when (photo.uri().lastPathSegment) {
                                "small" -> second
                                "large" -> first
                                else -> odo
                            }
                        save(PhotoOutcome(photo, result.copy(source = photo)))
                    }
                }
            val batch = scanner.find(car, PhotoMode.PICKED, uris + uris[0]) {}.drafts.single()
            assertEquals(3, read.size)
            assertEquals(1, watch.inbox.value.pending.size)
            assertEquals(PhotoMatch.SELECTION, batch.photoMatch)
            assertNull(batch.photoStation())
            val plan = batch.photoFill(app.store.state.value.book)!!
            assertEquals(20.0, plan.payments.single { it.fuel == "Diesel" }.liters, 0.0)
            assertEquals(8.0, plan.payments.single { it.fuel == "HVO" }.liters, 0.0)
            assertFalse(codec.encodeToString(app.store.state.value.book).contains("content://"))
            watch.dismiss(batch.id)
            assertTrue(watch.inbox.value.pickedUris().isEmpty())
        }

    @Test
    fun pickerHandoffRetainsTheOriginalStationAndCannotStealAnotherStop() = runBlocking {
        watch.addPlace("Test", 50.85, 4.35)
        watch.begin(now - 120_000, watch.inbox.value.places)
        val active = watch.inbox.value.active!!.scanned(a.id, a.at, first)
        watch.update(active)
        assertNull(watch.handoff(car.id, listOf(a.copy(at = now - DAY_MS))))
        assertNotNull(watch.inbox.value.active)
        val kept = watch.handoff(car.id, listOf(b, c))!!
        assertEquals(active.id, kept.id)
        assertEquals(active.hits, kept.hits)
        assertTrue(kept.recovered)
        assertFalse(kept.auto)
        assertNull(watch.inbox.value.active)
        assertEquals(kept, watch.inbox.value.pending.single())
        assertEquals(active.stations.map { it.id }, watch.inbox.value.windows.single().sites)
    }

    @Test
    fun validateFileBeforeModelActivation() = runBlocking {
        val file = File(app.cacheDir, "test-weights").apply { writeText("abc") }
        val known = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        assertTrue(GemmaWeights.verified(file, known))
        file.appendText("truncated")
        assertFalse(GemmaWeights.verified(file, known))
    }

    @Test
    fun lastLocalEditCanBeUndoneAfterRestartWithoutLosingLaterStopsOrExportingOldData() =
        runBlocking {
            val one =
                Fill(
                    car = car.id,
                    date = "2026-01-02",
                    km = 70000.0,
                    liters = 32.0,
                    fuel = "Diesel",
                    station = "Test A",
                    stop = "first",
                    note = "before correction",
                    full = false,
                )
            val two = one.copy(id = uuid(), liters = 11.0, fuel = "HVO", full = true, note = "")
            app.store.edit { it.copy(fills = listOf(one, two)) }
            assertNull(app.store.correction.value)
            app.store.edit {
                it.saveFillAtStation(
                    one.copy(station = "Test B", km = 70020.0, note = "after edit")
                )
            }
            val undo = app.store.correction.value!!
            assertEquals(2, undo.before.size)
            val new =
                one.copy(id = uuid(), date = "2026-01-22", km = 70500.0, stop = "later", note = "")
            app.store.edit { it.copy(fills = it.fills + new) }
            val disk = Store(app)
            try {
                disk.open()
                assertEquals(undo, disk.correction.value)
                val snapshot = disk.state.value.book
                assertEquals(listOf("Test B", "Test B"), snapshot.fills.take(2).map { it.station })
                assertFalse(codec.encodeToString(snapshot).contains("before correction"))
                disk.undoCorrection(undo)
                assertEquals(listOf(one, two, new), disk.state.value.book.fills)
                assertNull(disk.correction.value)
                disk.edit { it.copy(fills = it.fills.drop(1)) }
                assertNull(disk.correction.value)
                assertThrows(IllegalStateException::class.java) {
                    runBlocking { disk.undoCorrection(undo) }
                }
                assertEquals(listOf(two, new), disk.state.value.book.fills)
            } finally {
                disk.close()
            }
        }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun historicalReviewReadsOnlyStationPhotosAndNeverMutatesTheBookUntilAccepted() = runBlocking {
        shadowOf(app)
            .grantPermissions(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.ACCESS_MEDIA_LOCATION,
            )
        val example = DayExample()
        watch.addPlace("Demo north", example.a.lat, 4.35)
        watch.addPlace("Demo south", example.b.lat, 4.35)
        val stations = watch.inbox.value.places.sortedBy { it.lat }
        val run = example.run(stations)
        val request = run.day!!
        val original =
            example.broken.copy(
                fills =
                    example.broken.fills.map {
                        if (it.stationId == example.a.id)
                            it.copy(stationId = stations[0].id, station = stations[0].name)
                        else it
                    }
            )
        app.store.edit { original }
        val shots =
            run.photos +
                listOf(
                    CameraPhoto(919, example.first + 10_000),
                    CameraPhoto(920, request.end + 1),
                    CameraPhoto(921, request.start - 1),
                )
        camera(
            *shots.map { p -> arrayOf<Any>(p.id, p.at, p.at / 1000, "DCIM/Camera/") }.toTypedArray()
        )
        for (p in shots) {
            val file = File(app.cacheDir, "test-" + p.id + ".jpg")
            val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
            file.outputStream().use {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it))
            }
            bitmap.recycle()
            ExifInterface(file).apply {
                setLatLong(
                    if (p.id == 919L) 51.5
                    else if (p.at >= example.second) example.b.lat else example.a.lat,
                    4.35,
                )
                saveAttributes()
            }
            shadowOf(app.contentResolver).registerInputStreamSupplier(
                MediaStore.setRequireOriginal(p.uri())
            ) {
                file.inputStream()
            }
            shadowOf(app.contentResolver).registerInputStreamSupplier(p.uri()) {
                file.inputStream()
            }
        }
        val completed = mutableListOf<CameraPhoto>()
        var interrupt = true
        val scanner =
            RecentPhotos(app) { group, context, engine, _, save ->
                assertEquals(Engine.GEMMA, engine)
                assertEquals(39350.0, context.beforeKm!!, 0.0)
                assertEquals(45500.0, context.afterKm!!, 0.0)
                for (p in group) {
                    completed += p
                    save(run.done.single { it.photo == p })
                    if (interrupt) {
                        interrupt = false
                        throw CancellationException("Test")
                    }
                }
            }
        val failure = runCatching { scanner.find(car, PhotoMode.DAY, emptyList(), request) {} }
        assertTrue(failure.exceptionOrNull() is CancellationException)
        val fromDisk = Watch(app).apply { open() }.inbox.value
        assertEquals(1, fromDisk.scan!!.done.size)
        assertEquals(request, fromDisk.scan.day)
        assertNull(fromDisk.day)
        val report = scanner.find(car, PhotoMode.DAY, emptyList()) {}
        assertEquals(run.photos.toSet(), completed.toSet())
        assertEquals(5, completed.size)
        assertEquals(5, report.count)
        val day = report.day!!
        assertEquals(2, day.visits.size)
        assertEquals(day, Watch(app).apply { open() }.inbox.value.day)
        assertTrue(watch.inbox.value.pending.isEmpty())
        assertTrue(watch.inbox.value.reviewedPhotos.isEmpty())
        assertEquals(original, app.store.state.value.book)
        val visit = day.visits.last()
        val key = visit.batch.id
        val originalPhoto = visit.set.photos.first()
        val decoded = watch.daySource(key, originalPhoto)
        assertNotNull(decoded)
        decoded?.recycle()
        assertNull(watch.daySource(day.visits.first().batch.id, originalPhoto))
        assertNull(watch.daySource(key, shots.last()))
        assertNull(watch.daySource(key, originalPhoto.copy(at = originalPhoto.at + 1)))
        completed.clear()
        val focused =
            scanner.find(car, PhotoMode.DAY, emptyList(), request.copy(focus = key)) {}.day!!
        assertEquals(visit.set.photos.toSet(), completed.toSet())
        assertEquals(2, completed.size)
        assertEquals(day.visits.first(), focused.visits.first())
        assertEquals(key, focused.visits.last().batch.id)
        assertTrue(runCatching { watch.acceptDay(day.preview(original), emptyMap()) }.isFailure)
        val fragment = visit.batch.copy(hits = visit.batch.hits.take(1))
        watch.recover(listOf(fragment), listOf(fragment.hits.first().source!!), car.id)
        assertEquals(1, watch.inbox.value.pending.size)
        val preview = focused.preview(original)
        assertEquals(2, preview.selected.size)
        app.store.edit {
            it.copy(
                fills = it.fills.map { f -> if (f.id == "first") f.copy(note = "external") else f }
            )
        }
        assertTrue(runCatching { watch.acceptDay(preview, emptyMap()) }.isFailure)
        assertEquals(1, watch.inbox.value.pending.size)
        app.store.edit { original }
        watch.acceptDay(preview, emptyMap())
        val saved = app.store.state.value.book
        assertEquals(5, saved.fills.size)
        assertTrue(watch.inbox.value.pending.isEmpty())
        assertTrue(runCatching { watch.acceptDay(preview, emptyMap()) }.isFailure)
        assertEquals(saved, app.store.state.value.book)
        completed.clear()
        val again = scanner.find(car, PhotoMode.DAY, emptyList(), request) {}.day!!
        assertEquals(5, completed.size)
        assertTrue(again.preview(saved).items.all { it.change == DayChange.SAME })
        assertEquals(saved, app.store.state.value.book)
        val db = Store(app)
        try {
            db.open()
            val undo = db.correction.value!!
            assertEquals(request.date, undo.day)
            db.undoCorrection(undo)
            assertEquals(original, db.state.value.book)
        } finally {
            db.close()
        }
        assertFalse(codec.encodeToString(saved).contains("content://"))
    }

    @Test
    fun dayUsesRecordedStationTimesWithoutInferringFromACalendarDateAlone() = runBlocking {
        val example = DayExample()
        watch.addPlace("Recorded site", example.a.lat, 4.35)
        val station = watch.inbox.value.places.single()
        val entry = example.fragments.first().copy(stationId = station.id)
        val photo = CameraPhoto(57, example.first + 40_000)
        val other = CameraPhoto(70, example.second)
        val shots = listOf(photo, other)
        val log = example.book.copy(fills = listOf(entry, entry.copy(id = "other", at = null)))
        val located =
            PhotoMetadata(app)
                .locate(
                    shots,
                    car.id,
                    log.summary(car.id),
                    watch.inbox.value,
                    now,
                    day = example.day,
                )
        assertEquals(listOf(station), located.first().stations)
        assertTrue(located.last().stations.isEmpty())
        val planned =
            planPhotos(located, shots.toSet(), car.id, emptyList(), PhotoMode.DAY, 12, now)
        assertEquals(PhotoMatch.STOP, planned.single().match)
        assertEquals(listOf(photo), planned.single().photos)
    }
}
