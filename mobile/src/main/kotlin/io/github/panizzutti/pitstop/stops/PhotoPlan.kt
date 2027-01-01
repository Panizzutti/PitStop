package io.github.panizzutti.pitstop.stops

import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.journal.TracePoint
import kotlin.math.*
import kotlinx.serialization.Serializable

internal const val PICK_LIMIT = 50

/**
 * Keep only the station references and the time actually spent there, never the phone's GPS fix.
 */
@Serializable
data class PhotoWindow(
    val car: String,
    val start: Long,
    val end: Long,
    val sites: List<String>,
)

@Serializable
enum class PhotoMode {
    AUTO,
    RECENT,
    PICKED,
    DAY,
}

@Serializable
enum class PhotoMatch {
    GPS,
    STOP,
    SELECTION,
}

@Serializable
data class PhotoSet(
    val photos: List<CameraPhoto>,
    val stations: List<Station>,
    val match: PhotoMatch,
    val extend: String? = null,
) {
    internal fun group() = PhotoGroup(photos.sortedBy { it.at }.map { LocatedShot(it, stations) })
}

/** A null hit with read=true is a completed negative, not an instruction to scan it again. */
@Serializable
data class PhotoOutcome(val photo: CameraPhoto, val hit: PhotoHit? = null, val read: Boolean = true)

@Serializable
data class PhotoRun(
    val car: String,
    val mode: PhotoMode,
    val groups: List<PhotoSet>,
    val at: Long,
    val full: Boolean,
    val retry: List<CameraPhoto> = emptyList(),
    val done: List<PhotoOutcome> = emptyList(),
    val id: String = uuid(),
    val saveVerified: Boolean = false,
    val day: DayRequest? = null,
) {
    val photos
        get() = groups.flatMap { it.photos }

    val total
        get() = groups.sumOf { it.photos.size }

    fun valid(now: Long) =
        now - at in -2_000..DAY_MS &&
            if (mode == PhotoMode.DAY) day != null && total > 0
            else day == null && total in 1..PICK_LIMIT

    internal fun progress(group: PhotoSet? = null, engine: Engine? = null) =
        ScanProgress(done.size, total, engine, group?.match, group?.stations?.singleOrNull()?.name)
}

internal fun CameraPhoto.sameShot(other: CameraPhoto): Boolean =
    this == other ||
        (id > 0 && id == other.id && at == other.at) ||
        (picked != null && picked == other.picked && (!dated || !other.dated || at == other.at))

/** A timestamp alone cannot turn a point on a moving trip into a fuel stop. */
internal fun traceAtStop(points: List<TracePoint>, at: Long): Fix? {
    if (points.size < 2) return null
    val before = points.lastOrNull { it.at <= at && at - it.at <= 90_000 } ?: return null
    val after = points.firstOrNull { it.at > at && it.at - at <= 90_000 } ?: return null
    if (after.start || meters(before.lat, before.lon, after.lat, after.lon) > 40.0) return null
    val anchor = if (at - before.at <= after.at - at) before else after
    val still = points.any {
        abs(it.at - anchor.at) in 16_000L..90_000L &&
            meters(anchor.lat, anchor.lon, it.lat, it.lon) <= 35.0 &&
            points.none { p ->
                p.at > min(it.at, anchor.at) &&
                    p.at <= max(it.at, anchor.at) &&
                    (p.start || meters(anchor.lat, anchor.lon, p.lat, p.lon) > 50.0)
            }
    }
    return if (still) Fix(at, anchor.lat, anchor.lon, 45f, null) else null
}

/**
 * A geotag outside the forecourt vetoes a clock match. An untagged dashboard photo may belong to an
 * observed stop or a tight burst around a geotagged pump, never to a chain of other guesses. An
 * explicit selection is the only way to bypass this gate.
 */
internal fun planPhotos(
    located: List<LocatedShot>,
    candidates: Set<CameraPhoto>,
    car: String,
    pending: List<StopBatch>,
    mode: PhotoMode,
    limit: Int,
    now: Long,
): List<PhotoSet> {
    val picked = mode == PhotoMode.PICKED
    val tagged = located.filter { it.stations.isNotEmpty() && it.fix != null }
    val linked = located.mapNotNull { item ->
        if (item.photo !in candidates) return@mapNotNull null
        if (item.stations.isNotEmpty()) return@mapNotNull item
        if (item.fix != null || !item.photo.dated) return@mapNotNull item.takeIf { picked }
        val close = tagged.filter {
            val distance = abs(item.photo.at - it.photo.at)
            distance <= (it.expected / 8).coerceIn(45_000L, 180_000L) &&
                located.none { between ->
                    between.fix != null &&
                        between.stations.isEmpty() &&
                        between.photo.at in
                            min(item.photo.at, it.photo.at)..max(item.photo.at, it.photo.at)
                }
        }
        val ids =
            close
                .map { s -> s.stations.map { it.id }.toSet() }
                .reduceOrNull { a, b -> a intersect b }
        if (ids.isNullOrEmpty()) return@mapNotNull item.takeIf { picked }
        val nearest = close.minBy { abs(item.photo.at - it.photo.at) }
        item.copy(stations = nearest.stations.filter { it.id in ids }, expected = nearest.expected)
    }
    // A user-requested day covers every matched visit, even when the per-stop budget is low.
    val perVisit =
        when (mode) {
            PhotoMode.DAY -> Int.MAX_VALUE
            PhotoMode.PICKED -> PICK_LIMIT
            else -> limit.coerceIn(2, PICK_LIMIT)
        }
    var left = if (mode == PhotoMode.DAY) Int.MAX_VALUE else PICK_LIMIT
    val result = mutableListOf<PhotoSet>()
    for (group in clusterPhotos(linked, now)) {
        if (left == 0) break
        val shots = group.ranked().take(perVisit)
        if (shots.size > left) continue
        if (shots.isEmpty()) continue
        val owners = shots.filter { it.stations.isNotEmpty() }
        val sites = owners.flatMap { it.stations }.distinctBy { it.id }
        val shared = sites.filter { site ->
            owners.all { s -> s.stations.any { it.id == site.id } }
        }
        val match =
            when {
                owners.isEmpty() -> PhotoMatch.SELECTION
                owners.any { it.fix != null && !it.fromTrace } -> PhotoMatch.GPS
                else -> PhotoMatch.STOP
            }
        if (!picked && sites.isEmpty()) continue
        val existing =
            group.adjacent(car, pending)?.takeIf { old ->
                // Never merge two independent selections just because the driver picked them
                // a few seconds apart. A known station or a shared original is required.
                !picked ||
                    old.stations.any { station -> sites.any { it.id == station.id } } ||
                    old.hits.any { h -> located.any { h.source?.sameShot(it.photo) == true } }
            }
        result += PhotoSet(shots.map { it.photo }, shared.ifEmpty { sites }, match, existing?.id)
        left -= shots.size
    }
    return if (mode == PhotoMode.DAY) result.sortedBy { set -> set.photos.minOf { it.at } }
    else result
}
