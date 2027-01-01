package io.github.panizzutti.pitstop.stops

import io.github.panizzutti.pitstop.data.*
import java.time.*
import kotlin.math.*

/** Coordinates are transient. Only the chosen station and the private review references survive. */
internal data class LocatedShot(
    val photo: CameraPhoto,
    val stations: List<Station> = emptyList(),
    val fix: Fix? = null,
    val expected: Long = WINDOW,
    val fromTrace: Boolean = false,
)

internal data class PhotoGroup(val shots: List<LocatedShot>) {
    val latest = shots.last().photo.at
    val known = shots.any { it.stations.isNotEmpty() }

    // A pump and an odometer a few minutes apart are more likely than a lone picture.
    fun priority(now: Long): Long =
        latest - now + (if (known) 4 * WINDOW else 0L) + (if (shots.size in 2..6) WINDOW else 0L)

    fun ranked() =
        shots.sortedWith(
            compareByDescending<LocatedShot> { it.stations.isNotEmpty() }
                .thenByDescending { it.fix != null && !it.fromTrace }
                .thenByDescending { it.photo.at }
        )

    /**
     * Reopening between the two pumps should extend a single draft. Never join separate known
     * sites, different cars, or multiple equally plausible visits.
     */
    fun adjacent(car: String, pending: List<StopBatch>): StopBatch? {
        val window = shots.maxOf { it.expected }.coerceIn(5 * 60_000L, 45 * 60_000L)
        val sites = shots.flatMap { it.stations }.map { it.id }.toSet()
        return pending.singleOrNull { old ->
            val last = old.windowHits.maxOfOrNull { it.source?.at ?: old.started } ?: old.started
            old.car == car &&
                old.recovered &&
                !old.auto &&
                minOf(abs(old.started - latest), abs(last - shots.first().photo.at)) <= window &&
                maxOf(last, latest) - minOf(old.started, shots.first().photo.at) <=
                    window + 6 * 60_000 &&
                (sites.isEmpty() || old.stations.isEmpty() || old.stations.any { it.id in sites })
        }
    }

    fun draft(
        car: String,
        evidence: List<PhotoHit>,
        full: Boolean,
        prior: List<Fill>,
        related: StopBatch?,
    ): StopBatch? {
        if (evidence.isEmpty()) return null
        if (related == null) return proposal(car, evidence, full, prior)
        val previous =
            related.hits.mapNotNull {
                it.source?.let { photo -> LocatedShot(photo, related.stations) }
            }
        val group = PhotoGroup((shots + previous).distinctBy { it.photo }.sortedBy { it.photo.at })
        val next =
            group.proposal(car, related.hits + evidence, related.full && full, prior) ?: return null
        if (next.hits == related.hits) return null
        return next.copy(
            id = related.id,
            interrupted = related.interrupted,
            needsReview = related.needsReview,
        )
    }

    fun proposal(
        car: String,
        evidence: List<PhotoHit>,
        full: Boolean,
        prior: List<Fill>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): StopBatch? {
        val knownPhotos = shots.map { it.photo }.toSet()
        val byTime = evidence.filter { it.source in knownPhotos }.sortedBy { it.source?.at }
        val products =
            byTime
                .filter {
                    it.receipt.odometer == null &&
                        (PumpValues.complete(it.receipt) ||
                            it.receipt.quantity != null &&
                                it.receipt.fuel != null &&
                                it.receipt.total != null &&
                                it.receipt.price == null)
                }
                .groupBy { Triple(it.receipt.total, it.receipt.quantity, it.receipt.price) }
                .flatMap { (_, same) ->
                    val labels =
                        same
                            .filter { !it.receipt.fuel.isNullOrBlank() }
                            .distinctBy { fuelKind(it.receipt.fuel!!) }
                    labels.ifEmpty { listOf(same.first()) }
                }
                .sortedBy { it.source!!.at }
        if (products.isEmpty()) return null
        val firstPump = products.first().source!!.at
        val day = Instant.ofEpochMilli(firstPump).atZone(zone).toLocalDate().toString()
        // The user may already have typed the fill while the photo was still being processed.
        val fresh = products.filterNot { hit ->
            val r = hit.receipt
            prior.any { fill ->
                fill.car == car &&
                    fill.date == day &&
                    (fill.at == null || abs(fill.at - hit.source!!.at) < 2 * WINDOW) &&
                    abs(fill.liters - (r.quantity ?: -1.0)) < .005 &&
                    (r.total == null || fill.cents == (r.total * 100).roundToLong()) &&
                    (r.fuel == null ||
                        fill.fuel.isBlank() ||
                        fuelKind(r.fuel) == fuelKind(fill.fuel))
            }
        }
        if (fresh.isEmpty()) return null
        val odometers =
            byTime
                .filter { it.receipt.odometer != null }
                .sortedByDescending { it.verifiedOdo }
                .distinctBy { it.receipt.odometer to it.receipt.distanceUnit }
        val hits = (fresh + odometers).sortedBy { it.source!!.at }
        val start = hits.first().source!!.at
        val stationPhotos =
            shots.filter { s -> products.any { it.source == s.photo } }.flatMap { it.stations }
        val stations = stationPhotos.ifEmpty { shots.flatMap { it.stations } }.distinctBy { it.id }
        return StopBatch(
            car = car,
            started = start,
            date = day,
            stations = stations,
            limit = shots.size,
            full = full,
            auto = false,
            seen = hits.map { it.source!!.id },
            hits = hits,
            extendedTo = max(start + WINDOW, hits.last().source!!.at),
            recovered = true,
            photoMatch =
                when {
                    shots.any { it.stations.isNotEmpty() && it.fix != null && !it.fromTrace } ->
                        PhotoMatch.GPS
                    stations.isNotEmpty() -> PhotoMatch.STOP
                    else -> PhotoMatch.SELECTION
                },
        )
    }
}

/**
 * Keep one visit together, including adjacent pictures just before arrival or after departure. Do
 * not chain a whole day's photos together through several short gaps.
 */
internal fun clusterPhotos(input: List<LocatedShot>, now: Long): List<PhotoGroup> {
    val groups = mutableListOf<MutableList<LocatedShot>>()
    for (shot in input.distinctBy { it.photo }.sortedBy { it.photo.at }) {
        val group = groups.lastOrNull()
        val join =
            if (group.isNullOrEmpty()) false
            else {
                val window =
                    max(shot.expected, group.maxOf { it.expected })
                        .coerceIn(5 * 60_000L, 45 * 60_000L)
                val previous = group.last()
                val anchor = group.firstOrNull { it.fix != null }?.fix
                val sites =
                    group
                        .filter { it.stations.isNotEmpty() }
                        .map { item -> item.stations.map { it.id }.toSet() }
                        .reduceOrNull { a, b -> a intersect b }
                        .orEmpty()
                val far =
                    shot.fix != null &&
                        anchor != null &&
                        meters(shot.fix.lat, shot.fix.lon, anchor.lat, anchor.lon) > 380
                val different =
                    shot.stations.isNotEmpty() &&
                        sites.isNotEmpty() &&
                        shot.stations.none { it.id in sites }
                !far &&
                    !different &&
                    shot.photo.at - previous.photo.at <= window &&
                    shot.photo.at - group.first().photo.at <= window + 6 * 60_000
            }
        if (join) group!!.add(shot) else groups.add(mutableListOf(shot))
    }
    return groups.map(::PhotoGroup).sortedByDescending { it.priority(now) }
}

/**
 * Two otherwise unidentified dispenses on the driver's diesel/HVO vehicle. Suggestions are confined
 * to review. A receipt label or an unambiguous pump always wins.
 */
internal fun StopBatch.blendByVolume(car: Vehicle, station: Station?): List<String>? {
    val items = purchases
    if (
        fuelKind(car.fuel) !in setOf("Diesel", "HVO") ||
            items.size != 2 ||
            items.any {
                !it.fuel.isNullOrBlank() ||
                    it.multiplePurchases ||
                    it.unit !in listOf(null, "L") ||
                    (it.quantity ?: 0.0) <= 0.0 ||
                    it.foreignTo(car)
            } ||
            items[0].quantity == items[1].quantity
    )
        return null
    val offers = items.map { item ->
        val places = station?.let { listOf(it) } ?: stations
        places.flatMap { offer(it, item) }.distinctBy { it.kind }
    }
    if (
        offers.any { options ->
            options.size == 1 || options.any { it.kind !in setOf("Diesel", "HVO") }
        }
    )
        return null
    val diesel = if (items[0].quantity!! > items[1].quantity!!) 0 else 1
    return items.indices.map { i ->
        val kind = if (i == diesel) "Diesel" else "HVO"
        offers[i].firstOrNull { it.kind == kind }?.label ?: kind
    }
}

internal fun PhotoHit.needsModel(): Boolean =
    engine != Engine.GEMMA &&
        if (receipt.odometer != null) !verifiedOdo
        else !PumpValues.complete(receipt) || (engine == Engine.OCR && receipt.fuel == null)

internal fun StopBatch.refine(readings: List<PhotoHit>): StopBatch {
    val better = hits.map { old ->
        if (!old.needsModel() || old.source == null) return@map old
        val new = readings.singleOrNull { it.source == old.source } ?: return@map old
        val valid =
            if (new.receipt.odometer != null) new.verifiedOdo else PumpValues.complete(new.receipt)
        if (!valid || new.engine !in listOf(Engine.GEMMA, Engine.NANO, Engine.DISPLAY))
            return@map old
        if (new.receipt.odometer == null && old.receipt.odometer == null)
            new.copy(
                receipt =
                    new.receipt.copy(
                        fuel = new.receipt.fuel ?: old.receipt.fuel,
                        station = new.receipt.station ?: old.receipt.station,
                    )
            )
        else new
    }
    return if (better == hits) this else copy(hits = better, auto = false, needsReview = true)
}
