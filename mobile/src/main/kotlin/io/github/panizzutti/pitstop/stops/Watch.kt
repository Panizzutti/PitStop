package io.github.panizzutti.pitstop.stops

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.MediaStore
import android.util.AtomicFile
import androidx.core.content.edit
import io.github.panizzutti.pitstop.GarageApp
import io.github.panizzutti.pitstop.data.*
import java.io.*
import java.time.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*
import kotlinx.serialization.*

@kotlinx.serialization.Serializable
data class Inbox(
    val active: StopBatch? = null,
    val pending: List<StopBatch> = emptyList(),
    val places: List<Station> = emptyList(),
    val visits: List<Visit> = emptyList(),
    val reviewedPhotos: List<CameraPhoto> = emptyList(),
    val unmatchedOdometers: List<CameraPhoto> = emptyList(),
    val awaitingGemma: List<CameraPhoto> = emptyList(),
    val windows: List<PhotoWindow> = emptyList(),
    val scan: PhotoRun? = null,
    val day: DayRead? = null,
)

@kotlinx.serialization.Serializable
data class CameraPhoto(
    val id: Long,
    val at: Long,
    val picked: String? = null,
    val dated: Boolean = true,
)

class Watch(private val app: GarageApp) {
    private val lock = Mutex()
    private val file = AtomicFile(File(app.noBackupFilesDir, "inbox.json"))
    private val _inbox = MutableStateFlow(Inbox())
    val inbox = _inbox.asStateFlow()
    // null until the driver answers the one-time setup on the first real dashboard.
    private val _enabled =
        MutableStateFlow(
            if (app.settings.contains("watchEnabled"))
                app.settings.getBoolean("watchEnabled", false)
            else null
        )
    val enabled = _enabled.asStateFlow()

    fun enable(value: Boolean) {
        app.settings.edit { putBoolean("watchEnabled", value) }
        _enabled.value = value
    }

    private val _onOpen = MutableStateFlow(app.settings.getBoolean("photosOnOpen", true))
    val onOpen = _onOpen.asStateFlow()

    fun photosOnOpen(enabled: Boolean) {
        app.settings.edit { putBoolean("photosOnOpen", enabled) }
        _onOpen.value = enabled
    }

    @Volatile internal var visible = false
    val running = MutableStateFlow(false)
    val status = MutableStateFlow("")
    internal val reading = MutableStateFlow<ScanProgress?>(null)
    val directory = Directory(app)

    suspend fun open() =
        withContext(Dispatchers.IO) {
            lock.withLock {
                if (file.baseFile.exists() || File(file.baseFile.path + ".bak").exists())
                    _inbox.value = codec.decodeFromString<Inbox>(file.readFully().decodeToString())
            }
        }

    private suspend fun change(block: (Inbox) -> Inbox) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val current = _inbox.value
                val next = block(current)
                if (next != current) {
                    val out = file.startWrite()
                    try {
                        out.write(codec.encodeToString(next).toByteArray())
                        file.finishWrite(out)
                    } catch (e: Exception) {
                        file.failWrite(out)
                        throw e
                    }
                    _inbox.value = next
                    // Picker permissions are retained only for an outstanding job or review.
                    (current.pickedUris() - next.pickedUris()).forEach {
                        app.releasePickerAccess(it)
                    }
                }
            }
        }

    internal suspend fun saveRun(run: PhotoRun) {
        change { old ->
            check(old.scan == null || old.scan.id == run.id)
            check(app.store.state.value.car?.id == run.car)
            old.copy(scan = run)
        }
    }

    /** Publish the comparison in one write. No log or ordinary review state changes on scan. */
    internal suspend fun completeDay(run: PhotoRun, result: DayRead) = change { old ->
        check(old.scan?.id == run.id && run.mode == PhotoMode.DAY && result.car == run.car)
        check(app.store.state.value.car?.id == run.car)
        if (run.day?.focus != null)
            check(old.day?.visits?.any { it.batch.id == run.day.focus } == true)
        old.copy(day = result, scan = null)
    }

    internal suspend fun acceptDay(shown: DayPreview, choices: Map<String, DayChoice>) {
        val read = shown.read
        app.store.correctDay(read.car, read.date) { book ->
            val latest = inbox.value
            check(latest.day == read && latest.scan == null) { "stale" }
            val verified = read.preview(book, choices, latest.active)
            check(shown == verified) { "stale" }
            if (verified.selected.isEmpty()) {
                check(latest.pending.any(verified::covers)) { "stale" }
                book
            } else verified.applyTo(book)
        }
        // If Android stops here, the comparison is replay-safe. A second review now
        // finds the same purchases in the ledger instead of inserting them again.
        change { old ->
            val refs = shown.confirmed.flatMap { it.visit.set.photos }
            old.copy(
                pending = old.pending.filterNot(shown::covers),
                reviewedPhotos = old.remembered(refs),
                awaitingGemma = old.awaitingGemma.filterNot { shot -> refs.any(shot::sameShot) },
                unmatchedOdometers =
                    old.unmatchedOdometers.filterNot { shot -> refs.any(shot::sameShot) },
            )
        }
    }

    internal suspend fun dropRun(id: String) = change { old ->
        if (old.scan?.id != id) old else old.copy(scan = null)
    }

    // Private stations live with the local stop queue, outside backups and sync.
    suspend fun addPlace(name: String, lat: Double, lon: Double) = change { old ->
        val label = name.trim()
        require(label.length in 1..80 && lat in -90.0..90.0 && lon in -180.0..180.0)
        val station = Station("local-" + uuid(), label, "", lat, lon)
        old.copy(places = listOf(station) + old.places)
    }

    suspend fun removePlace(id: String) = change { old ->
        old.copy(
            places = old.places.filterNot { it.id == id },
            visits = old.visits.filterNot { it.site == id },
            windows = old.windows.filterNot { id in it.sites },
        )
    }

    fun nearbyPlaces(lat: Double, lon: Double) = Stations("", inbox.value.places).nearby(lat, lon)

    val adaptive
        get() = app.settings.getBoolean("adaptiveStops", true)

    internal fun habits(site: String, now: Long): Habits {
        val garage = app.store.state.value
        val car = garage.car?.id ?: return Habits()
        val since = app.settings.getLong("visitReset.$car", 0L)
        val previous =
            garage.book.fills
                .asSequence()
                .filter {
                    it.car == car && it.stationId == site && (since == 0L || (it.at ?: 0L) > since)
                }
                .map { it.stop.ifEmpty { it.id } }
                .distinct()
                .take(2)
                .count()
        return Habits.from(inbox.value.visits.recent(car, now), site, previous)
    }

    private fun Inbox.record(visit: Visit?) =
        if (visit == null || !adaptive) visits
        else visits.remember(visit, System.currentTimeMillis())

    /** The ledger never contains camera IDs. Short-lived references stay in the local inbox. */
    private fun Inbox.remembered(refs: List<CameraPhoto>, now: Long = System.currentTimeMillis()) =
        (refs + reviewedPhotos)
            .filter { it.id > 0 }
            .map { if (it.picked == null) it else it.copy(picked = null) }
            .distinct()
            .filter { now - it.at in -2000..DAY_MS }
            .take(160)

    internal suspend fun recover(
        proposals: List<StopBatch>,
        checked: List<CameraPhoto>,
        car: String,
        initial: Inbox = _inbox.value,
        unmatched: List<CameraPhoto> = emptyList(),
        awaitingGemma: List<CameraPhoto> = emptyList(),
        rechecks: List<PhotoHit> = emptyList(),
        runId: String? = null,
    ): List<StopBatch> {
        val fresh = mutableListOf<StopBatch>()
        app.store.withVehicle(car) { book ->
            change { old ->
                if (
                    app.store.state.value.car?.id != car || (runId != null && old.scan?.id != runId)
                )
                    return@change old
                val active = old.active
                fun inWindow(photo: CameraPhoto) =
                    active != null && photo.at in (active.started - 180_000)..(active.end + 180_000)
                val held = old.pending.toMutableList()
                val retry = mutableSetOf<CameraPhoto>()
                val prior = book.summary(car).fills
                // Only improve unresolved entries. A background stop already has its
                // station, timing, manual edits and ID. Never turn it into a second draft.
                for (batch in initial.pending) {
                    if (batch.car != car || batch !in held || rechecks.isEmpty()) continue
                    val next = batch.refine(rechecks.filter { it.source?.let(::inWindow) == false })
                    if (next != batch) {
                        held.remove(batch)
                        held.add(next)
                        fresh += next
                    }
                }
                for (batch in proposals) {
                    if (
                        batch.car != car ||
                            !batch.recovered ||
                            batch.auto ||
                            batch.purchases.isEmpty()
                    )
                        continue
                    val refs = batch.hits.mapNotNull { it.source }.toSet()
                    if (refs.isEmpty()) continue
                    val original =
                        initial.pending
                            .firstOrNull { it.id == batch.id }
                            ?.refine(rechecks.filter { it.source?.let(::inWindow) == false })
                    val current = held.firstOrNull { it.id == batch.id }
                    if (
                        original != current ||
                            current != null &&
                                (!current.recovered ||
                                    current.car != car ||
                                    current.hits.any { it !in batch.hits })
                    )
                        continue
                    if ((current == null && held.size >= 40) || refs.any(::inWindow)) {
                        retry += refs
                        continue
                    }
                    if (
                        held.any { other ->
                            other != current &&
                                other.hits.any { h -> refs.any { h.source?.sameShot(it) == true } }
                        }
                    )
                        continue
                    val verified =
                        PhotoGroup(refs.map { LocatedShot(it) }.sortedBy { it.photo.at })
                            .proposal(car, batch.hits, batch.full, prior) ?: continue
                    if (verified.hits != batch.hits) {
                        retry += refs
                        continue
                    }
                    if (current != null) {
                        held.remove(current)
                        fresh.remove(current)
                    }
                    fresh += batch
                    held.add(batch)
                }
                val remembered = old.remembered(checked.filter { !inWindow(it) && it !in retry })
                val linked = fresh.flatMap { it.hits }.mapNotNull { it.source }.toSet()
                old.copy(
                    scan = if (old.scan?.id == runId) null else old.scan,
                    pending = fresh + held.filterNot { it in fresh },
                    reviewedPhotos = remembered,
                    awaitingGemma =
                        (awaitingGemma + old.awaitingGemma.filterNot { it in checked })
                            .distinct()
                            .filter { it in remembered && it !in linked && it !in retry }
                            .take(50),
                    unmatchedOdometers =
                        (unmatched + old.unmatchedOdometers)
                            .distinct()
                            .filter { it in remembered && it !in linked }
                            .take(8),
                )
            }
        }
        return fresh
    }

    suspend fun dismiss(id: String, savedAt: String? = null) = change { old ->
        val batch = old.pending.firstOrNull { it.id == id }
        val visit = if (savedAt == null) null else batch?.visit(System.currentTimeMillis(), savedAt)
        old.copy(
            pending = old.pending.filterNot { it.id == id },
            visits = old.record(visit),
            awaitingGemma =
                old.awaitingGemma.filterNot { photo ->
                    batch?.hits?.any { it.source == photo } == true
                },
            reviewedPhotos = old.remembered(batch?.hits?.mapNotNull { it.source }.orEmpty()),
        )
    }

    suspend fun skip(id: String, now: Long) = change { old ->
        val stop = old.active?.takeIf { it.id == id } ?: return@change old
        val t = stop.timing
        val visit =
            if (t != null && t.remember && stop.stations.size == 1)
                Visit(
                    stop.car,
                    t.site,
                    stop.started / DAY_MS,
                    ((now - stop.started).coerceIn(0, MAX_MANUAL) / 1000).toInt(),
                    0,
                    t.offset,
                    false,
                )
            else null
        old.copy(
            active = null,
            visits = old.record(visit),
            reviewedPhotos = old.remembered(stop.hits.mapNotNull { it.source }),
        )
    }

    suspend fun forget(car: String) = change { old ->
        app.settings.edit { putLong("visitReset.$car", System.currentTimeMillis()) }
        fun StopBatch.forgetVisit() =
            if (this.car == car) copy(timing = timing?.copy(remember = false)) else this
        old.copy(
            visits = old.visits.filterNot { it.car == car },
            windows = old.windows.filterNot { it.car == car },
            active = old.active?.forgetVisit(),
            pending = old.pending.map { it.forgetVisit() },
        )
    }

    suspend fun prune(cars: Set<String>) = change { old ->
        val day = System.currentTimeMillis() / DAY_MS
        val recent = old.remembered(emptyList())
        old.copy(
            visits = old.visits.filter { it.car in cars && day - it.day in 0L until 90L },
            windows =
                old.windows.filter {
                    it.car in cars && System.currentTimeMillis() - it.end in 0..DAY_MS
                },
            scan = old.scan?.takeIf { it.car in cars && it.valid(System.currentTimeMillis()) },
            day =
                old.day?.takeIf {
                    it.car in cars && System.currentTimeMillis() - it.at in -2000..DAY_MS
                },
            reviewedPhotos = recent,
            awaitingGemma = old.awaitingGemma.filter { it in recent },
            unmatchedOdometers = old.unmatchedOdometers.filter { it in recent },
        )
    }

    suspend fun begin(
        time: Long,
        stations: List<Station>,
        timing: StopTiming? = null,
        expectedCar: String? = app.store.state.value.car?.id,
    ) {
        val car = expectedCar ?: return
        app.store.withVehicle(car) { book ->
            val prefs = app.settings
            val active =
                StopBatch(
                    car = car,
                    started = time,
                    date =
                        Instant.ofEpochMilli(time)
                            .atZone(ZoneId.systemDefault())
                            .toLocalDate()
                            .toString(),
                    stations = stations,
                    timing =
                        timing?.copy(
                            expectedProducts =
                                book.fills.expectedProducts(
                                    car,
                                    timing.site,
                                    time,
                                    prefs.getLong("visitReset.$car", 0L),
                                )
                        ),
                    limit = prefs.getInt("limit", 10).coerceIn(2, 50),
                    full = prefs.getBoolean("autoFull", true),
                    auto = prefs.getBoolean("autoSave", true),
                )
            change {
                if (it.active == null && app.store.state.value.car?.id == car)
                    it.copy(active = active)
                else it
            }
        }
    }

    // A window can lose permission to save automatically, never gain it mid-visit.
    private fun StopBatch.restricted(previous: StopBatch = this) =
        copy(
            interrupted =
                interrupted || previous.interrupted || car != app.store.state.value.car?.id,
            full = full && previous.full && app.settings.getBoolean("autoFull", true),
            auto = auto && previous.auto && app.settings.getBoolean("autoSave", true),
        )

    suspend fun update(active: StopBatch) = change {
        if (it.active?.id != active.id) it
        else {
            val next =
                if (it.active.timing?.remember == false)
                    active.copy(timing = active.timing?.copy(remember = false))
                else active
            it.copy(active = next.restricted(it.active))
        }
    }

    /**
     * A manual selection from the same visit takes ownership atomically, retaining any readings
     * already on disk. A selection from a different day must leave it running.
     */
    internal suspend fun handoff(car: String, shots: List<CameraPhoto>): StopBatch? {
        var owned: StopBatch? = null
        app.store.withVehicle(car) { book ->
            change { old ->
                val stop = old.active?.takeIf { it.car == car } ?: return@change old
                if (
                    book.fills.any { it.car == car && it.stop == stop.id } ||
                        shots.none { it.dated && it.at in (stop.started - 999)..stop.photoEnd }
                )
                    return@change old
                val draft =
                    stop
                        .closeWindow()
                        .copy(auto = false, recovered = true, photoMatch = PhotoMatch.STOP)
                owned = draft
                old.copy(
                    active = null,
                    windows = old.withWindow(stop, System.currentTimeMillis()),
                    pending = if (draft.hasContent()) listOf(draft) + old.pending else old.pending,
                )
            }
        }
        return owned
    }

    suspend fun finish(reviewOnly: Boolean): String {
        var batch = _inbox.value.active?.closeWindow()?.restricted() ?: return ""
        var saved = false
        if (!reviewOnly && !batch.interrupted && batch.hasContent()) {
            app.store.edit { book ->
                batch = batch.restricted()
                if (_inbox.value.active?.id != batch.id) book
                else if (book.fills.any { it.car == batch.car && it.stop == batch.id }) {
                    saved = true
                    book
                } else {
                    val entries = batch.build(book)
                    if (entries == null) book
                    else {
                        saved = true
                        book.copy(fills = book.fills + entries)
                    }
                }
            }
        }
        change { old ->
            if (old.active?.id != batch.id) old
            else
                old.copy(
                    active = null,
                    reviewedPhotos = old.remembered(batch.hits.mapNotNull { it.source }),
                    windows =
                        if (saved) old.windows
                        else old.withWindow(batch, System.currentTimeMillis()),
                    awaitingGemma =
                        if (saved) old.awaitingGemma.filterNot { it.id in batch.seen }
                        else
                            (batch.hits.filter { it.needsModel() }.mapNotNull { it.source } +
                                    old.awaitingGemma)
                                .distinct()
                                .take(50),
                    visits =
                        if (reviewOnly || batch.interrupted) old.visits
                        else
                            old.record(
                                old.active.visit(
                                    System.currentTimeMillis(),
                                    if (saved) batch.matchingStation()?.id else null,
                                )
                            ),
                    pending =
                        if (!saved && batch.hasContent())
                            listOf(
                                old.active
                                    .closeWindow()
                                    .restricted(batch)
                                    .copy(
                                        interrupted = reviewOnly || batch.interrupted,
                                        // Once an observed window closes, a later photo can
                                        // complete
                                        // that review without turning it into another automatic
                                        // write.
                                        auto = batch.auto && batch.hits.none { it.source != null },
                                        recovered =
                                            batch.recovered ||
                                                (!reviewOnly &&
                                                    batch.hits.any { it.source != null }),
                                        photoMatch =
                                            batch.photoMatch
                                                ?: PhotoMatch.STOP.takeIf {
                                                    batch.stations.isNotEmpty() &&
                                                        batch.hits.any { h -> h.source != null }
                                                },
                                    )
                            ) + old.pending
                        else old.pending,
                )
        }
        return if (!batch.hasContent()) "" else if (saved) "saved" else "review"
    }

    private fun Inbox.withWindow(batch: StopBatch, now: Long): List<PhotoWindow> {
        val recent = windows.filter { now - it.end in 0..DAY_MS }
        if (
            batch.stations.isEmpty() ||
                batch.interrupted ||
                batch.timing?.remember == false ||
                batch.started > now ||
                now - batch.started > DAY_MS + MAX_MANUAL
        )
            return recent
        val window =
            PhotoWindow(
                batch.car,
                batch.started,
                minOf(batch.photoEnd, now),
                batch.stations.map { it.id },
            )
        return (listOf(window) + recent).distinct().take(24)
    }

    fun photoPermissions(): List<String> = buildList {
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.READ_MEDIA_IMAGES)
        else add(Manifest.permission.READ_EXTERNAL_STORAGE)
        if (Build.VERSION.SDK_INT >= 34) add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
    }

    fun allPhotos() =
        app.checkSelfPermission(photoPermissions().first()) == PackageManager.PERMISSION_GRANTED

    fun canReadPhotos() =
        photoPermissions().any {
            app.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
        }

    fun permissions(): List<String> = buildList {
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        addAll(photoPermissions())
        if (Build.VERSION.SDK_INT >= 29) add(Manifest.permission.ACCESS_MEDIA_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }

    fun allowed() =
        permissions()
            .filterNot {
                it == "android.permission.READ_MEDIA_VISUAL_USER_SELECTED" ||
                    it == "android.permission.ACCESS_MEDIA_LOCATION"
            }
            .all { app.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    /**
     * Query only recent local camera photos. Images, OCR text, media URIs and per-image location
     * data never enter the synchronized log.
     */
    internal fun photos(stop: StopBatch): List<CameraPhoto> {
        if (stop.seen.size >= stop.limit) return emptyList()
        return camera(stop.started, stop.photoEnd)
            .asSequence()
            .filterNot { it.id in stop.seen }
            .filter { photo ->
                // Within an observed stop a missing geotag is fine, an opposing geotag is not.
                val point = if (stop.stations.isEmpty()) null else app.geotag(photo)
                point == null || stop.stations.any { it.distance(point.lat, point.lon) <= 125.0 }
            }
            .take(stop.limit - stop.seen.size)
            .toList()
            .asReversed()
    }

    /** Query timestamps first. Only station-matched images consume the inference budget. */
    internal fun camera(start: Long, end: Long): List<CameraPhoto> {
        val media = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val id = MediaStore.Images.Media._ID
        val taken = MediaStore.Images.Media.DATE_TAKEN
        val added = MediaStore.Images.Media.DATE_ADDED
        @Suppress("DEPRECATION")
        val dir =
            if (Build.VERSION.SDK_INT >= 29) MediaStore.Images.Media.RELATIVE_PATH
            else MediaStore.Images.Media.DATA
        val args =
            arrayOf(
                start.toString(),
                end.toString(),
                (start / 1000).toString(),
                (end / 1000).toString(),
            )
        val pending = if (Build.VERSION.SDK_INT >= 29) " AND is_pending=0" else ""
        val fields = arrayOf(id, taken, added, dir)
        val found = mutableListOf<CameraPhoto>()
        app.contentResolver
            .query(
                media,
                fields,
                "(($taken >= ? AND $taken <= ?) OR (($taken IS NULL OR $taken <= 0) AND $added >= ? AND $added <= ?))$pending",
                args,
                "$taken DESC, $id DESC",
            )
            ?.use { cursor ->
                while (cursor.moveToNext()) {
                    val path = "/" + cursor.getString(3).orEmpty().lowercase()
                    val camera =
                        "/dcim/camera" in path ||
                            "/pictures/camera" in path ||
                            ("/dcim/" in path && "screen" !in path && "thumbnail" !in path)
                    if (!camera) continue
                    val at = cursor.getLong(1).takeIf { it > 0 } ?: cursor.getLong(2) * 1000
                    if (at < start - 999 || at > end || at > System.currentTimeMillis() + 2000)
                        continue
                    found += CameraPhoto(cursor.getLong(0), at, dated = cursor.getLong(1) > 0)
                }
            }
        // Release the provider cursor before opening metadata streams. In particular
        // never pull a photo from another day into a stop just because it was copied.
        return found
            .distinct()
            .mapNotNull { shot ->
                if (!shot.dated) return@mapNotNull shot
                val at = app.captureOrIndex(shot.uri(), shot.at)
                if (at == shot.at) shot else if (at in start..end) shot.copy(at = at) else null
            }
            .sortedByDescending { it.at }
    }

    // Only the specific hit being reviewed can open its source. A removed gallery
    // item or reused MediaStore ID must not reveal a different photo.
    suspend fun source(stopId: String, hit: PhotoHit): android.graphics.Bitmap? =
        withContext(Dispatchers.IO) {
            val stop =
                inbox.value.pending.singleOrNull { it.id == stopId } ?: return@withContext null
            val ref = hit.source ?: return@withContext null
            if (
                hit !in stop.hits ||
                    ref.id !in stop.seen ||
                    ref.at !in stop.started - 999..stop.photoEnd
            )
                return@withContext null
            original(ref)
        }

    internal suspend fun daySource(visitId: String, ref: CameraPhoto): android.graphics.Bitmap? =
        withContext(Dispatchers.IO) {
            val read = inbox.value.day ?: return@withContext null
            if (
                read.car != app.store.state.value.car?.id ||
                    !canReadPhotos() ||
                    ref.picked != null ||
                    read.visits.none { it.batch.id == visitId && ref in it.set.photos }
            )
                return@withContext null
            original(ref)
        }

    private suspend fun original(ref: CameraPhoto): android.graphics.Bitmap? {
        val uri = ref.uri()
        if (ref.picked != null) {
            val at = app.pickedAt(uri, System.currentTimeMillis())
            if (ref.dated && at != null && at != ref.at) return null
            return Scanner.photo(app.contentResolver, uri)
        }
        val resolver = app.contentResolver
        val columns =
            arrayOf(MediaStore.Images.Media.DATE_TAKEN, MediaStore.Images.Media.DATE_ADDED)
        val times =
            resolver.query(uri, columns, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) to cursor.getLong(1) else null
            } ?: return null
        val timestamp =
            if (times.first > 0) app.captureOrIndex(uri, times.first)
            else if (ref.dated) app.captureInstant(uri) else times.second * 1000
        if (ref.at != timestamp) return null
        return Scanner.photo(resolver, uri)
    }

    /**
     * The live stop uses the same three-image reader as a gallery selection. An already started
     * scan continues through screen lock and checkpoints every hit.
     */
    internal suspend fun readStop(
        current: StopBatch,
        photos: List<CameraPhoto>,
        lastPass: Boolean,
        stopping: () -> Boolean,
    ): StopBatch {
        if (photos.isEmpty()) return current
        var batch = current
        val state = app.store.state.value
        val vehicle = state.car?.takeIf { it.id == batch.car } ?: return current
        val context = PhotoContext.from(state.book.summary(vehicle.id), vehicle, batch.started)
        val model =
            when {
                visible && app.gemma.ready -> Engine.GEMMA
                visible &&
                    Scanner.status() == com.google.mlkit.genai.common.FeatureStatus.AVAILABLE ->
                    Engine.NANO
                else -> null
            }
        var completed = 0
        fun progress(engine: Engine?) {
            reading.value =
                ScanProgress(
                    completed,
                    photos.size,
                    engine,
                    PhotoMatch.STOP,
                    batch.stations.singleOrNull()?.name,
                )
        }
        val cpu =
            app.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PitStop:scan")
        cpu.acquire(20 * 60_000L)
        try {
            progress(model)
            for (group in photos.chunked(3)) {
                if (stopping() || !allowed() || inbox.value.active?.id != batch.id) break
                RecentPhotos(app).inspect(group, context, model, ::progress) { outcome ->
                    if (stopping() || !allowed() || inbox.value.active?.id != batch.id)
                        return@inspect
                    completed++
                    if (!outcome.read && !lastPass) return@inspect
                    if (!outcome.read) batch = batch.copy(needsReview = true)
                    val photo = outcome.photo
                    // A generative guess can pre-fill review, never authorize unattended saving.
                    val hit =
                        outcome.hit?.let {
                            if (
                                it.engine in listOf(Engine.GEMMA, Engine.NANO) &&
                                    it.receipt.odometer != null
                            )
                                it.copy(verifiedOdo = false)
                            else it
                        }
                    batch = batch.scanned(photo.id, photo.at, hit)
                    update(batch)
                    progress(model)
                }
            }
        } finally {
            reading.value = null
            if (cpu.isHeld) cpu.release()
        }
        return batch
    }
}
