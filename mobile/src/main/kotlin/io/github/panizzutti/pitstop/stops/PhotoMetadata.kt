package io.github.panizzutti.pitstop.stops

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import io.github.panizzutti.pitstop.GarageApp
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.europe.Atlas
import io.github.panizzutti.pitstop.europe.PumpQuery
import io.github.panizzutti.pitstop.journal.traceKey
import java.util.UUID
import kotlinx.coroutines.*

internal fun CameraPhoto.uri(): Uri =
    picked?.let(Uri::parse)
        ?: ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)

internal fun GarageApp.canReadGeotags(): Boolean =
    Build.VERSION.SDK_INT < 29 ||
        checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

/** Read metadata without decoding a bitmap or giving any pixels to the recogniser. */
private fun GarageApp.metadata(uri: Uri): ExifInterface? =
    try {
        contentResolver.openInputStream(uri)?.use { ExifInterface(it) }
    } catch (_: Exception) {
        null
    }

internal fun GarageApp.captureInstant(uri: Uri): Long? =
    metadata(uri)?.let { exif ->
        Scanner.captureTime(
            exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL),
            exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL),
        )
    }

/**
 * A media scan may use the file's modification time (whole seconds) as DATE_TAKEN. Copies then
 * appear simultaneous or even in reverse order. Keep precise MediaStore times, including subsecond
 * burst IDs, and check the shutter timestamp for coarse ones.
 */
internal fun GarageApp.captureOrIndex(uri: Uri, indexed: Long): Long {
    if (indexed <= 0L || indexed % 1_000 != 0L) return indexed
    return captureInstant(uri) ?: indexed
}

private fun ExifInterface.fix(at: Long): Fix? {
    val xy = latLong ?: return null
    if (xy[0] == 0.0 && xy[1] == 0.0) return null
    return Fix(at, xy[0], xy[1], 20f, null).takeIf { it.usable() }
}

internal fun GarageApp.geotag(photo: CameraPhoto): Fix? {
    if (!canReadGeotags() && photo.picked == null) return null
    val uri = photo.uri()
    val original =
        if (Build.VERSION.SDK_INT >= 29 && photo.picked == null) MediaStore.setRequireOriginal(uri)
        else uri
    return metadata(original)?.fix(photo.at)
}

internal fun GarageApp.pickedAt(uri: Uri, now: Long): Long? {
    val date = MediaStore.Images.Media.DATE_TAKEN
    return runCatching {
        contentResolver.query(uri, arrayOf(date), null, null, null)?.use { c ->
            val column = c.getColumnIndex(date)
            if (column >= 0 && c.moveToFirst()) c.getLong(column).takeIf { it in 1..now + 60_000 }
            else null
        }
    }
        .getOrNull()
        ?.let { captureOrIndex(uri, it) }
}

/** Picker URIs are opaque capabilities. Do not construct a MediaStore URI from their path. */
internal fun GarageApp.pickedPhotos(uris: List<Uri>, now: Long): List<CameraPhoto> {
    val selection = uris.distinct()
    require(
        selection.size in 1..PICK_LIMIT &&
            selection.all {
                it.scheme == ContentResolver.SCHEME_CONTENT && !it.authority.isNullOrEmpty()
            }
    )
    val times = selection.map { uri ->
        pickedAt(uri, now) ?: captureInstant(uri)
    }
    // A provider can omit all dates. Keep the driver's undated selection together, but
    // never attach it to a station by inventing the phone's present location.
    val fallback =
        times.filterNotNull().distinct().singleOrNull()
            ?: times
                .filterNotNull()
                .takeIf { it.isNotEmpty() && it.max() - it.min() <= WINDOW }
                ?.firstOrNull()
            ?: now
    val photos = selection.mapIndexed { i, uri ->
        val key =
            UUID.nameUUIDFromBytes(uri.toString().encodeToByteArray()).mostSignificantBits or
                Long.MIN_VALUE
        CameraPhoto(key, times[i] ?: fallback, uri.toString(), times[i] != null)
    }
    // A provider can issue an opaque/redacted URI even for a photo already in the camera roll.
    // Resolve only exact, unique captures we are separately authorized to read. A second-level
    // timestamp also requires a matching file name and size. Neither is stored in the inbox.
    val dated = photos.filter { it.dated && it.at in 1..now }
    if (dated.isEmpty() || !watch.canReadPhotos()) return photos
    val camera =
        try {
            dated
                .groupBy { it.at / 3600000 }
                .values
                .flatMap { hour ->
                    watch.camera(hour.minOf { it.at }, hour.maxOf { it.at })
                }
                .filter { it.dated }
                .groupBy { it.at }
        } catch (_: RuntimeException) {
            return photos
        }
    val grouped = dated.groupBy { it.at }
    return photos.map { shot ->
        val original = camera[shot.at]?.singleOrNull() ?: return@map shot
        if (!shot.dated || grouped[shot.at]?.size != 1) return@map shot
        if (shot.at % 1000L == 0L && original.uri() != shot.uri()) {
            val label = fingerprint(shot.uri()) ?: return@map shot
            if (label != fingerprint(original.uri())) return@map shot
        }
        shot.copy(id = original.id)
    }
}

private fun GarageApp.fingerprint(uri: Uri): Pair<String, Long>? {
    val fields =
        arrayOf(
            android.provider.OpenableColumns.DISPLAY_NAME,
            android.provider.OpenableColumns.SIZE,
        )
    return try {
        contentResolver.query(uri, fields, null, null, null)?.use { c ->
            if (!c.moveToFirst() || c.getString(0).isNullOrBlank() || c.getLong(1) <= 0) null
            else c.getString(0) to c.getLong(1)
        }
    } catch (_: RuntimeException) {
        null
    }
}

internal fun GarageApp.keepPickerAccess(photo: CameraPhoto) {
    val uri = photo.picked?.let(Uri::parse) ?: return
    try {
        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    } catch (_: RuntimeException) {
        // Some providers offer a temporary grant only. It can still be used during this run.
    }
}

internal fun GarageApp.releasePickerAccess(uri: String) {
    try {
        contentResolver.releasePersistableUriPermission(
            Uri.parse(uri),
            Intent.FLAG_GRANT_READ_URI_PERMISSION,
        )
    } catch (_: RuntimeException) {
        // Already revoked, or the document provider granted only temporary access.
    }
}

internal fun Inbox.pickedUris(): Set<String> = buildSet {
    scan?.photos?.mapNotNullTo(this) { it.picked }
    for (batch in pending) batch.hits.mapNotNullTo(this) { it.source?.picked }
}

/** Date added alone could be the date of a download or restore. Never use it to pick a day. */
internal fun GarageApp.dayCamera(day: DayRequest, until: Long): List<CameraPhoto> {
    val end = minOf(day.end, until)
    if (day.start > end) return emptyList()
    return watch
        .camera(day.start, end)
        .mapNotNull { shot ->
            val dated =
                if (shot.dated) shot
                else {
                    val captured = captureInstant(shot.uri()) ?: return@mapNotNull null
                    shot.copy(at = captured, dated = true)
                }
            dated.takeIf { it.at in day.start..end }
        }
        .distinct()
}

/** An image's own coordinates always outrank vehicle history. The directory is searched locally. */
internal class PhotoMetadata(private val app: GarageApp) {
    private val watch = app.watch
    private val atlas = Atlas(app)
    private val areas = mutableListOf<Pair<Fix, Stations>>()

    private fun european(f: Fix): List<Station> {
        if (!atlas.available()) return emptyList()
        val nearby =
            areas.firstOrNull { (p, _) -> meters(p.lat, p.lon, f.lat, f.lon) <= 1800 }?.second
                ?: runCatching {
                    val rows = atlas.search(PumpQuery(f.lat, f.lon, "", 2.0))
                    Stations("", rows.map { it.station }).also { areas += f to it }
                }
                    .getOrNull()
        return nearby?.nearby(f.lat, f.lon).orEmpty()
    }

    suspend fun locate(
        shots: List<CameraPhoto>,
        car: String,
        log: Summary,
        inbox: Inbox,
        now: Long,
        handoff: StopBatch? = null,
        day: DayRequest? = null,
    ): List<LocatedShot> {
        if (shots.isEmpty()) return emptyList()
        val from = shots.minOf { it.at } - 180_000
        val to = minOf(shots.maxOf { it.at } + 180_000, now)
        val windows = inbox.windows.filter { it.car == car && now - it.end in 0..DAY_MS }
        val route =
            if (app.settings.getBoolean(traceKey(car), false))
                log.records
                    .asSequence()
                    .filter {
                        it.source == "GPS" &&
                            it.samples.isNotEmpty() &&
                            it.end >= from &&
                            it.start <= to
                    }
                    .toList()
                    .flatMap { drive ->
                        app.journal.trace(car, drive.id, from, to)
                    }
                    .sortedBy { it.at }
            else emptyList()
        var stations: Stations? = null
        var fetched = false
        suspend fun directory(): Stations? {
            if (fetched) return stations
            fetched = true
            stations = watch.directory.snapshot()
            if (stations == null) {
                try {
                    stations = watch.directory.index()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    /* Include private stations and the offline European index. */
                }
            }
            return stations
        }
        val previous = (inbox.pending + listOfNotNull(inbox.active)).filter { it.car == car }
        val known =
            (inbox.places + handoff?.stations.orEmpty() + previous.flatMap { it.stations })
                .associateBy { it.id }
        suspend fun station(id: String) =
            known[id]
                ?: if (id.firstOrNull()?.isDigit() == true) directory()?.all?.find { it.id == id }
                else null
        // A precisely timed fill or a pending batch can recover an untagged shot. An
        // entry with only a calendar date is never enough to link a gallery image.
        val anchors =
            if (day == null) emptyList()
            else
                log.fills.filter {
                    it.date == day.date && it.stationId.isNotBlank() && it.at != null
                }
        suspend fun historical(shot: CameraPhoto): List<Station> {
            if (day == null || !shot.dated) return emptyList()
            val candidates =
                previous
                    .filter { p ->
                        p.date == day.date &&
                            (p.hits.any { h -> h.source?.sameShot(shot) == true } ||
                                shot.at in
                                    (p.started - 60_000)..minOf(p.photoEnd, p.started + 5 * 60_000))
                    }
                    .flatMap { it.stations }
            val ids =
                anchors
                    .filter { kotlin.math.abs(shot.at - it.at!!) <= 3 * 60_000 }
                    .map { it.stationId }
                    .distinct()
            return (candidates + ids.mapNotNull { station(it) }).distinctBy { it.id }
        }
        return shots.map { shot ->
            currentCoroutineContext().ensureActive()
            val tag =
                app.geotag(shot)
                    ?: if (shot.picked != null && shot.id > 0 && watch.canReadPhotos())
                        app.geotag(shot.copy(picked = null))
                    else null
            val hereNow = handoff?.takeIf {
                shot.dated && shot.at in (it.started - 999)..it.photoEnd
            }
            val window =
                if (tag == null && shot.dated) windows.singleOrNull { shot.at in it.start..it.end }
                else null
            val point =
                tag
                    ?: if (window == null && hereNow == null && shot.dated)
                        traceAtStop(route, shot.at)
                    else null
            val nearby =
                when {
                    point != null -> {
                        val here =
                            watch.nearbyPlaces(point.lat, point.lon) +
                                known.values.filter {
                                    it.distance(point.lat, point.lon) <= 125.0
                                }
                        val listed =
                            if (point.lat in 35.0..48.0 && point.lon in 6.0..19.0)
                                directory()?.nearby(point.lat, point.lon).orEmpty()
                            else emptyList()
                        (here + listed)
                            .ifEmpty { european(point) }
                            .distinctBy { it.id }
                            .sortedBy { it.distance(point.lat, point.lon) }
                    }
                    hereNow != null -> hereNow.stations
                    window != null -> window.sites.mapNotNull { station(it) }
                    else -> historical(shot)
                }
            // A second station across a large forecourt does not create an ambiguity
            // when the EXIF point is right at one pump and far outside the other's area.
            val sites =
                if (
                    tag != null &&
                        nearby.size > 1 &&
                        nearby.first().distance(tag.lat, tag.lon) < 35.0 &&
                        nearby[1].distance(tag.lat, tag.lon) > 90.0
                )
                    nearby.take(1)
                else nearby
            val estimate =
                sites
                    .firstOrNull()
                    ?.takeIf { watch.adaptive }
                    ?.let { watch.habits(it.id, now).expected }
            LocatedShot(shot, sites, point, estimate ?: WINDOW, fromTrace = tag == null)
        }
    }
}
