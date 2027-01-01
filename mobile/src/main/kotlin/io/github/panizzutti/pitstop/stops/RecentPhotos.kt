package io.github.panizzutti.pitstop.stops

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import io.github.panizzutti.pitstop.GarageApp
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.journal.traceKey
import java.time.*
import kotlin.math.*
import kotlinx.coroutines.*

internal data class ScanProgress(val current: Int, val total: Int, val engine: Engine? = null)

internal data class ScanReport(val drafts: List<StopBatch>, val count: Int, val errors: Int)

internal fun CameraPhoto.uri() =
    ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)

internal class RecentPhotos(private val app: GarageApp) {
    private val watch = app.watch

    private fun allowed(name: String) =
        app.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun recentLocation(now: Long): Fix? {
        if (!allowed(Manifest.permission.ACCESS_FINE_LOCATION)) return null
        val locations = app.getSystemService(LocationManager::class.java)
        return listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .mapNotNull { provider ->
                val p =
                    runCatching { locations.getLastKnownLocation(provider) }.getOrNull()
                        ?: return@mapNotNull null
                val at = p.phoneTimeIfFresh(180_000, nowMs = now) ?: return@mapNotNull null
                if (p.accuracy !in .1f..65f || p.hasSpeed() && p.speed > 2.5f)
                    return@mapNotNull null
                Fix(at, p.latitude, p.longitude, p.accuracy, null)
            }
            .maxByOrNull { it.at }
    }

    private fun position(shot: CameraPhoto): Fix? {
        if (!allowed(Manifest.permission.ACCESS_FINE_LOCATION)) return null
        val original =
            if (Build.VERSION.SDK_INT < 29) shot.uri()
            else if (allowed(Manifest.permission.ACCESS_MEDIA_LOCATION))
                MediaStore.setRequireOriginal(shot.uri())
            else return null
        return try {
            val coordinates =
                app.contentResolver.openInputStream(original)?.use { ExifInterface(it).latLong }
                    ?: return null
            Fix(shot.at, coordinates[0], coordinates[1], 20f, null).takeIf { it.usable() }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun rank(
        shots: List<CameraPhoto>,
        car: String,
        log: Summary,
        now: Long,
    ): List<PhotoGroup> {
        val here = recentLocation(now)
        val route =
            if (app.settings.getBoolean(traceKey(car), false))
                log.records
                    .asSequence()
                    .filter {
                        it.source == "GPS" &&
                            it.samples.isNotEmpty() &&
                            it.end >= now - DAY_MS - 180_000
                    }
                    .take(32)
                    .toList()
                    .flatMap { drive ->
                        app.journal.trace(car, drive.id, now - DAY_MS - 180_000, now)
                    }
            else emptyList()
        var stations = watch.directory.snapshot()
        var refreshed = false
        val located = shots.map { shot ->
            currentCoroutineContext().ensureActive()
            val f =
                position(shot)
                    ?: route
                        .minByOrNull { abs(shot.at - it.at) }
                        ?.takeIf { abs(shot.at - it.at) <= 150_000 }
                        ?.let { Fix(it.at, it.lat, it.lon, 45f, null) }
                    ?: here?.takeIf { abs(it.at - shot.at) <= 180_000 }
            if (f != null && f.lat in 35.0..48.0 && f.lon in 6.0..19.0 && !refreshed) {
                refreshed = true
                try {
                    stations = watch.directory.index()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    /* Private stations and cached prices still work. */
                }
            }
            val nearby =
                if (f == null) emptyList()
                else
                    (watch.nearbyPlaces(f.lat, f.lon) + stations?.nearby(f.lat, f.lon).orEmpty())
                        .distinctBy { it.id }
                        .sortedBy { it.distance(f.lat, f.lon) }
            val timing =
                nearby
                    .firstOrNull()
                    ?.takeIf { watch.adaptive }
                    ?.let { watch.habits(it.id, now).expected }
            LocatedShot(shot, nearby, f, timing ?: WINDOW)
        }
        return clusterPhotos(located, now)
    }

    private suspend fun inspect(
        group: PhotoGroup,
        context: PhotoContext,
        engine: Engine?,
        report: (Engine?) -> Unit,
        checked: MutableList<CameraPhoto>,
    ): List<PhotoHit> {
        val evidence = mutableListOf<PhotoHit>()
        for (batch in group.ranked().chunked(if (engine != null) 3 else 1)) {
            val open = mutableListOf<Pair<CameraPhoto, VisionInput>>()
            try {
                for (shot in batch) {
                    currentCoroutineContext().ensureActive()
                    try {
                        val image = Scanner.photo(app.contentResolver, shot.photo.uri())
                        open.add(shot.photo to VisionInput(image, context, shot.photo.uri()))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        /* A photo may still be writing. Retry next time. */
                    }
                }
                if (open.isEmpty()) continue
                report(engine)
                val model =
                    if (engine == null) emptyList()
                    else PhotoVision.read(app, open.map { it.second }, PhotoTask.STOP)
                for ((i, pair) in open.withIndex()) {
                    currentCoroutineContext().ensureActive()
                    val (photo, input) = pair
                    val result = model.getOrNull(i)
                    val value = result?.receipt
                    if (value != null) {
                        val odo = value.odometer
                        val confirmed =
                            odo != null && (context.beforeKm != null || context.afterKm != null)
                        evidence.add(
                            PhotoHit(value, confirmed, source = photo, engine = result.engine)
                        )
                    } else {
                        report(Engine.OCR)
                        try {
                            Scanner.inspectStop(input.bitmap, context)?.let { local ->
                                evidence.add(
                                    PhotoHit(
                                        local.receipt,
                                        local.verifiedOdo,
                                        local.choices.map { it.value },
                                        photo,
                                        local.engine,
                                    )
                                )
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            continue
                        }
                    }
                    checked.add(photo)
                    report(engine)
                }
            } finally {
                open.forEach { it.second.bitmap.recycle() }
            }
        }
        return evidence
    }

    suspend fun find(car: Vehicle, manual: Boolean, report: (ScanProgress) -> Unit): ScanReport =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val inbox = watch.inbox.value
            val limit = app.settings.getInt("limit", 10).coerceIn(2, 50)
            val range =
                StopBatch(
                    car = car.id,
                    started = now - DAY_MS,
                    date = LocalDate.now().toString(),
                    stations = emptyList(),
                    limit = limit,
                    auto = false,
                    full = false,
                    extendedTo = now,
                )
            val pending = inbox.pending.flatMap { it.hits }.mapNotNull { it.source }.toSet()
            val retry =
                inbox.pending
                    .filter { it.car == car.id }
                    .flatMap { it.hits }
                    .filter { it.needsModel() }
                    .mapNotNull { it.source }
                    .toSet()
            val camera = watch.photos(range)
            val new = camera.filter { shot ->
                (shot !in pending || shot in retry) &&
                    (manual ||
                        shot !in inbox.reviewedPhotos ||
                        (app.gemma.ready && shot in inbox.awaitingGemma)) &&
                    inbox.active?.let { shot.at !in (it.started - 180_000)..(it.end + 180_000) } !=
                        false
            }
            if (new.isEmpty()) return@withContext ScanReport(emptyList(), 0, 0)
            val shots = camera.filter { shot ->
                shot in new ||
                    (shot in inbox.unmatchedOdometers && new.any { abs(it.at - shot.at) <= WINDOW })
            }
            report(ScanProgress(0, shots.size))
            val log = app.store.state.value.book.summary(car.id)
            val groups = rank(shots, car.id, log, now)
            val model =
                when {
                    app.gemma.ready -> Engine.GEMMA
                    Scanner.status() == com.google.mlkit.genai.common.FeatureStatus.AVAILABLE ->
                        Engine.NANO
                    else -> null
                }
            val checked = mutableListOf<CameraPhoto>()
            val proposals = mutableListOf<StopBatch>()
            val unmatched = mutableListOf<CameraPhoto>()
            val revisit = mutableListOf<CameraPhoto>()
            val rechecks = mutableListOf<PhotoHit>()
            val full = app.settings.getBoolean("autoFull", true)
            for (group in groups) {
                ensureActive()
                val context = PhotoContext.from(log, car, group.latest)
                val reads =
                    inspect(
                        group,
                        context,
                        model,
                        { report(ScanProgress(checked.size, shots.size, it)) },
                        checked,
                    )
                rechecks += reads.filter { it.source in retry }
                if (model != Engine.GEMMA) {
                    val good = reads.filterNot { it.needsModel() }.mapNotNull { it.source }
                    revisit +=
                        group.shots
                            .map { it.photo }
                            .filter { it in checked && it !in good && it !in retry }
                }
                val evidence = reads.filterNot { it.source in retry }
                val related = group.adjacent(car.id, inbox.pending)
                val proposal = group.draft(car.id, evidence, full, log.fills, related)
                if (proposal != null) proposals.add(proposal)
                else
                    unmatched +=
                        evidence.filter { it.receipt.odometer != null }.mapNotNull { it.source }
            }
            ensureActive()
            val drafts =
                watch.recover(proposals, checked, car.id, inbox, unmatched, revisit, rechecks)
            ScanReport(drafts, shots.size, shots.size - checked.size)
        }
}
