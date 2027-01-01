package io.github.panizzutti.pitstop.stops

import io.github.panizzutti.pitstop.data.*
import java.time.*
import kotlin.math.*
import kotlinx.serialization.Serializable

/** Calendar boundaries, including 23- and 25-hour days. The same range is used on resume. */
@Serializable
data class DayRequest(
    val date: String,
    val start: Long,
    val end: Long,
    val focus: String? = null,
) {
    companion object {
        fun create(day: LocalDate, focus: String? = null, zone: ZoneId = ZoneId.systemDefault()) =
            DayRequest(
                day.toString(),
                day.atStartOfDay(zone).toInstant().toEpochMilli(),
                day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1,
                focus,
            )
    }
}

@Serializable
data class DayVisit(
    val set: PhotoSet,
    val batch: StopBatch,
    val failed: List<CameraPhoto> = emptyList(),
    val readings: List<PhotoHit> = batch.hits,
) {
    val errors
        get() = failed.size

    // A user correction belongs to the preview. Neither the saved scan nor the gallery changes.
    internal fun corrected(choice: DayChoice): DayVisit {
        if (choice.edits.isEmpty()) return this
        require(choice.edits.keys.all { it in set.photos })
        val hits =
            readings.filterNot { it.source in choice.edits } +
                choice.edits.mapNotNull { (photo, value) ->
                    value?.let { PhotoHit(it, it.odometer != null, source = photo) }
                }
        val remaining = failed.filterNot { it in choice.edits }
        val sorted = hits.sortedBy { it.source?.at }
        val updated =
            set.group().proposal(batch.car, sorted, batch.full, emptyList())
                ?: batch.copy(
                    hits = sorted,
                    started = set.photos.minOf { it.at },
                    extendedTo = set.photos.maxOf { it.at },
                )
        return copy(
            failed = remaining,
            batch =
                updated.copy(
                    id = batch.id,
                    date = batch.date,
                    seen = batch.seen,
                    photoMatch = batch.photoMatch,
                    needsReview = remaining.isNotEmpty(),
                ),
        )
    }

    internal fun missing(choice: DayChoice): Boolean =
        set.photos.any { photo ->
            photo !in choice.edits &&
                readings.none { hit ->
                    hit.source == photo &&
                        (hit.receipt.odometer != null || PumpValues.complete(hit.receipt))
                }
        }
}

@Serializable
data class DayRead(
    val car: String,
    val date: String,
    val at: Long,
    val visits: List<DayVisit>,
    val id: String = uuid(),
    val refreshed: String? = null,
)

internal fun PhotoRun.dayRead(previous: DayRead?): DayRead {
    val request = requireNotNull(day)
    val fresh = groups.map { set ->
        val results = done.filter { it.photo in set.photos }
        val hits = results.mapNotNull { it.hit }
        val failed = results.filterNot { it.read }.map { it.photo }
        val start = set.photos.minOf { it.at }
        // Keep even an incomplete visit visible, so a failed scan can be retried on its own.
        val batch =
            set.group().proposal(car, hits, full, emptyList())
                ?: StopBatch(
                    car = car,
                    date = request.date,
                    started = start,
                    stations = set.stations,
                    limit = set.photos.size,
                    full = full,
                    auto = false,
                    hits = hits,
                    extendedTo = set.photos.maxOf { it.at },
                    recovered = true,
                )
        DayVisit(
            set,
            batch.copy(
                id = request.focus ?: batch.id,
                date = request.date,
                seen = set.photos.map { it.id },
                photoMatch = set.match,
                needsReview = failed.isNotEmpty(),
            ),
            failed,
            hits,
        )
    }
    val visits =
        if (request.focus == null) fresh
        else {
            require(
                previous?.car == car &&
                    previous.date == request.date &&
                    fresh.size == 1 &&
                    previous.visits.count { it.batch.id == request.focus } == 1
            )
            previous.visits.map { if (it.batch.id == request.focus) fresh.single() else it }
        }
    return DayRead(car, request.date, at, visits.sortedBy { it.batch.started }, id, request.focus)
}

internal enum class DayChange {
    NEW,
    JOIN,
    CORRECT,
    SAME,
    UNCLEAR,
    CONFLICT,
    ACTIVE,
}

internal data class DayChoice(
    val station: String? = null,
    val swap: Boolean = false,
    val full: Boolean? = null,
    val include: Boolean? = null,
    val odometerKm: Double? = null,
    val picks: Map<String, MergeSource> = emptyMap(),
    val combineWith: Fill? = null,
    val edits: Map<CameraPhoto, Receipt?> = emptyMap(),
) {
    // Drop decisions calculated from the previous proposal, keeping other photo edits.
    fun edit(shot: CameraPhoto, reading: Receipt?, restore: Boolean = false) =
        DayChoice(
            station = station,
            full = full,
            edits = if (restore) edits - shot else edits + (shot to reading),
            odometerKm = odometerKm.takeUnless { reading?.odometer != null || restore },
        )
}

internal data class DayItem(
    val visit: DayVisit,
    val change: DayChange,
    val before: List<Fill> = emptyList(),
    val after: List<Fill> = emptyList(),
    val plan: PhotoFill? = null,
    val inheritedKm: Boolean = false,
    val differences: List<Difference> = emptyList(),
    val retained: List<Fill> = emptyList(),
    val otherPayment: Fill? = null,
    val checkPhotos: Boolean = false,
) {
    val id
        get() = visit.batch.id

    val unresolved
        get() = differences.any { it.selection == null }

    val enabled
        get() = !unresolved && change in setOf(DayChange.NEW, DayChange.JOIN, DayChange.CORRECT)

    val suggested
        get() =
            enabled &&
                (change != DayChange.CORRECT ||
                    differences.isNotEmpty() && differences.all { it.picked != null }) &&
                (plan?.expectedL == null || after.none { it.full }) &&
                !inheritedKm &&
                !checkPhotos &&
                plan?.unanchored != true

    val km
        get() = after.firstOrNull()?.km
}

internal data class DayPreview(
    val read: DayRead,
    val items: List<DayItem>,
    val untouched: List<Fill>,
    val selected: List<DayItem>,
) {
    val confirmed
        get() = selected + items.filter { it.change == DayChange.SAME }

    /** Retire an older fragment only when all its readings belong to a confirmed visit. */
    fun covers(batch: StopBatch): Boolean {
        if (batch.car != read.car || batch.date != read.date || batch.hits.isEmpty()) return false
        return confirmed.any { item ->
            val start = item.visit.batch.started
            val rows = item.after
            val site = rows.first().stationId
            if (batch.stations.isNotEmpty() && batch.stations.none { it.id == site })
                return@any false
            batch.hits.all { h ->
                val source = h.source
                if (source != null && item.visit.set.photos.none(source::sameShot)) false
                else if (
                    source != null &&
                        item.visit.batch.hits.any { read ->
                            read.source?.sameShot(source) == true &&
                                (read.receipt.odometer == null) == (h.receipt.odometer == null)
                        }
                )
                    true
                else {
                    val r = h.receipt
                    val n = r.odometer
                    batch.stations.any { it.id == site } &&
                        abs(batch.started - start) <= WINDOW &&
                        (if (n != null) r.distanceUnit == "km" && abs(n - rows.first().km) <= .5
                        else
                            rows.any { row ->
                                r.quantity?.let { abs(row.liters - it) < .005 } == true &&
                                    r.total != null &&
                                    row.cents == r.total.toString().toCents()
                            })
                }
            }
        }
    }

    /**
     * Update precisely the rows shown in the comparison. Preserve order and every unrelated row.
     */
    fun applyTo(book: Book): Book {
        require(selected.isNotEmpty())
        require(selected.all { it.enabled && it in items })
        val old = selected.flatMap { it.before }
        val after = selected.flatMap { it.after }
        val ids = after.associateBy { it.id }
        require(ids.size == after.size && old.all { it.id in ids && it in book.fills })
        val changed = old.mapTo(hashSetOf()) { it.id }
        val additions = after.filter { it.id !in changed }
        require(book.all().none { existing -> additions.any { it.id == existing.id } })
        return book.copy(fills = book.fills.map { ids[it.id] ?: it } + additions).checked()
    }
}

/** Reconcile by physical purchase, never by list position, day alone, or the user's last entry. */
private fun DayVisit.compare(
    book: Book,
    history: Book,
    logged: List<Fill>,
    active: StopBatch?,
    choice: DayChoice,
): DayItem {
    val base = batch
    val current =
        if (choice.station != null) {
            val station =
                base.stations.singleOrNull { it.id == choice.station }
                    ?: return DayItem(this, DayChange.UNCLEAR)
            base.copy(stations = listOf(station))
        } else base
    val site = current.photoStation() ?: return DayItem(this, DayChange.UNCLEAR)
    if (active?.car == current.car && set.photos.any { it.at in active.started..active.photoEnd })
        return DayItem(this, DayChange.ACTIVE)
    val compatible = logged.filter {
        it.measure == "L" && (it.stationId.isBlank() || it.stationId == site.id)
    }
    val recordedKm =
        compatible
            .filter { row ->
                row.stationId == site.id &&
                    row.closeTo(current.started) &&
                    current.purchases.any {
                        it.quantity?.let { n -> abs(n - row.liters) < .005 } == true &&
                            it.total?.toString()?.toCents() == row.cents &&
                            row.cents != null
                    }
            }
            .map { it.km }
            .distinct()
            .singleOrNull()
    val fromLog = choice.odometerKm == null && current.odometers.isEmpty() && recordedKm != null
    val forced = choice.odometerKm ?: recordedKm?.takeIf { fromLog }
    val reading =
        if (forced != null)
            current.copy(
                hits =
                    current.hits.filter { it.receipt.odometer == null } +
                        PhotoHit(Receipt(odometer = forced, distanceUnit = "km"), true)
            )
        else current
    val plan =
        reading.photoFill(history, historical = true) ?: return DayItem(this, DayChange.UNCLEAR)
    return matchRows(book, history, logged, current, plan, choice, fromLog)
}

internal fun DayRead.preview(
    book: Book,
    choices: Map<String, DayChoice> = emptyMap(),
    active: StopBatch? = null,
): DayPreview {
    val vehicle = book.vehicles.single { it.id == car }
    val logged = book.summary(car).fills.filter { it.date == date }
    val history = book.copy(fills = book.fills.filterNot { it.car == car && it.date == date })
    val raw = visits.map {
        val choice = choices[it.batch.id] ?: DayChoice()
        val visit = it.corrected(choice)
        val item = visit.compare(book, history, logged, active, choice)
        // Do not propose a diesel-only fill as complete when the missing shot could be HVO.
        item.copy(checkPhotos = visit.missing(choice) && visit.batch.purchases.size < 2)
    }
    val selected = mutableListOf<DayItem>()
    val items = raw.map { item ->
        if (!item.enabled) return@map item
        val collides = raw.any { other ->
            other !== item &&
                (item.before.any { it in other.before } ||
                    other.after.any { row -> item.after.any { it.sameVisit(row) } } ||
                    other.km?.let { n ->
                        if (other.visit.batch.started < item.visit.batch.started) n > item.km!!
                        else n < item.km!!
                    } == true)
        }
        if (collides) return@map item.copy(change = DayChange.CONFLICT)
        val earlier = logged.filter { row ->
            row.km < item.km!! && row !in item.before && selected.none { p -> row in p.before }
        }
        val previous =
            history.copy(
                fills =
                    history.fills.filter { it.car == car && it.date < date } +
                        earlier +
                        selected.flatMap { it.after },
                costs = history.costs.filter { it.date <= date },
                drives = history.drives.filter { it.end <= item.visit.batch.started },
            )
        val expected =
            previous
                .summary(car)
                .possiblePartial(vehicle, item.km!!, item.after.sumOf { it.liters })
        val checked = item.copy(plan = item.plan!!.copy(expectedL = expected))
        if (choices[item.id]?.include ?: checked.suggested) selected += checked
        checked
    }
    val covered = items.flatMap { it.before }.mapTo(hashSetOf()) { it.id }
    return DayPreview(this, items, logged.filterNot { it.id in covered }, selected)
}
