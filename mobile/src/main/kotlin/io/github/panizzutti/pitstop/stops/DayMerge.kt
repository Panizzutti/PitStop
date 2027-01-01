package io.github.panizzutti.pitstop.stops

import io.github.panizzutti.pitstop.data.*
import kotlin.math.*

internal enum class MergeSource {
    LOG,
    PHOTO,
}

internal enum class MergeField {
    STATION,
    DISTANCE,
    PURCHASE,
    FUELS,
    BREAKDOWN,
}

internal enum class Advice {
    DECIMAL,
    TANK,
    TOTAL,
    UNIT_PRICE,
    MILEAGE,
    POSITION,
    LABEL,
    BREAKDOWN,
    CONSUMPTION,
}

/**
 * Keep one coherent payment. Mixing the litres of one reading with the price of another can
 * manufacture a total that never appeared on either receipt.
 */
internal data class Difference(
    val field: MergeField,
    val logged: List<Fill>,
    val scanned: List<Fill>,
    val recommended: MergeSource? = null,
    val reason: Advice? = null,
    val picked: MergeSource? = null,
) {
    // Bind the driver's choice to these particular values. A later sync or new scan
    // must not reuse approval of a different version of the row.
    val key
        get() = field.name + "/" + logged.hashCode() + "/" + scanned.hashCode()

    val selection
        get() = picked ?: recommended
}

private fun shifted(a: Double?, b: Double?, tolerance: Double = .002): Boolean {
    if (a == null || b == null || min(a, b) <= 0) return false
    val scale = max(a, b) / min(a, b)
    return listOf(10, 100, 1000, 10000).any { abs(scale / it - 1.0) <= tolerance }
}

private fun Fill.decimalDifference(other: Fill) =
    shifted(liters, other.liters) ||
        shifted(price, other.price) ||
        shifted(cents?.toDouble(), other.cents?.toDouble())

internal fun Fill.sameAmounts(other: Fill): Boolean =
    abs(liters - other.liters) < .005 &&
        (cents == null || other.cents == null || abs(cents - other.cents) <= 1)

internal fun Fill.closeTo(at: Long): Boolean = this.at?.let { abs(it - at) <= WINDOW } == true

private fun Fill.doubt(car: Vehicle): Advice? {
    if (car.capacityL != null && liters > car.capacityL + .02) return Advice.TANK
    if (car.currency == "EUR" && price?.let { it !in .05..9.9999 } == true) return Advice.UNIT_PRICE
    if (
        pricePerLiter != null &&
            cents != null &&
            !PumpValues.agrees(cents / 100.0, liters, pricePerLiter)
    )
        return Advice.TOTAL
    return null
}

private fun Fill.sameProduct(other: Fill) =
    fuel.isNotBlank() && fuelKind(fuel) == fuelKind(other.fuel)

private fun Fill.matchScore(photo: Fill): Int {
    var score = 0
    if (abs(liters - photo.liters) < .005) score += 40
    if (cents != null && photo.cents != null && abs(cents - photo.cents) <= 1) score += 40
    if (sameProduct(photo)) score += 12
    if (shifted(liters, photo.liters)) score += 20
    if (shifted(cents?.toDouble(), photo.cents?.toDouble())) score += 20
    if (price?.let { abs(it - photo.price!!) < .0005 } == true) score += 3
    return score
}

private fun List<Fill>.isBreakdownOf(total: Fill): Boolean =
    size == 2 &&
        abs(sumOf { it.liters } - total.liters) < .005 &&
        total.cents != null &&
        all { it.cents != null } &&
        abs(sumOf { it.cents!! } - total.cents) <= 1

/** Align physical pumps without privileging the order in which the photos were taken. */
private fun align(rows: List<Fill>, photos: List<Fill>): List<Fill?>? {
    if (rows.isEmpty()) return List(photos.size) { null }
    if (rows.size == 1 && photos.size == 1) return rows
    if (rows.size !in 1..2 || photos.size !in 1..2) return null
    if (photos.size == 1) {
        val scores = rows.map { it.matchScore(photos.single()) }
        if (scores[0] == scores[1] || scores.max() < 12) return null
        return listOf(rows[scores.indexOf(scores.max())])
    }
    val natural = listOf(rows.first(), rows.getOrNull(1))
    val reverse = natural.reversed()
    fun score(option: List<Fill?>) =
        option.mapIndexed { i, r -> r?.matchScore(photos[i]) ?: 0 }.sum()
    val a = score(natural)
    val b = score(reverse)
    if (a == b || max(a, b) < 12) return null
    return if (a > b) natural else reverse
}

private fun comparePayment(
    old: Fill,
    photo: Fill,
    car: Vehicle,
    expected: Double?,
    rest: Double,
): Difference {
    val oldProblem = old.doubt(car)
    val photoProblem = photo.doubt(car)
    val shifted = old.decimalDifference(photo)
    fun diff(source: MergeSource? = null, why: Advice? = null) =
        Difference(MergeField.PURCHASE, listOf(old), listOf(photo), source, why)
    if (oldProblem != null && photoProblem == null)
        return diff(MergeSource.PHOTO, if (shifted) Advice.DECIMAL else oldProblem)
    if (photoProblem != null && oldProblem == null)
        return diff(MergeSource.LOG, if (shifted) Advice.DECIMAL else photoProblem)
    // A cost-only import may have no explicit unit price. Both readings can then
    // balance while one implies, for example, 20 cents per litre of diesel.
    if (
        shifted &&
            car.currency == "EUR" &&
            oldProblem == null &&
            photoProblem == null &&
            fuelKind(photo.fuel) in setOf("Diesel", "HVO") &&
            shifted(old.price, photo.price, .01)
    ) {
        fun credible(value: Double?) = value != null && value in .65..3.99
        fun extreme(value: Double?) = value != null && (value < .35 || value > 6)
        if (credible(photo.price) && extreme(old.price))
            return diff(MergeSource.PHOTO, Advice.DECIMAL)
        if (credible(old.price) && extreme(photo.price))
            return diff(MergeSource.LOG, Advice.DECIMAL)
    }
    if (
        shifted &&
            oldProblem == null &&
            photoProblem == null &&
            expected != null &&
            expected > 5 &&
            old.full
    ) {
        // Both totals can be arithmetically correct. Quote a learned deficit only
        // when one agrees closely and the alternative misses by a wide margin.
        fun fits(v: Double) = abs(v + rest - expected) < expected * .18
        fun far(v: Double) = abs(v + rest - expected) > expected * .65
        if (fits(old.liters) && far(photo.liters)) return diff(MergeSource.LOG, Advice.CONSUMPTION)
        if (fits(photo.liters) && far(old.liters))
            return diff(MergeSource.PHOTO, Advice.CONSUMPTION)
    }
    return diff()
}

/**
 * Sometimes a single saved pump and a single photograph are two different purchases. Offer that
 * interpretation only as an explicit choice, never for a likely decimal error.
 */
private fun PhotoFill.secondPump(rows: List<Fill>, car: Vehicle): Fill? {
    val old = rows.singleOrNull() ?: return null
    val pump = payments.singleOrNull() ?: return null
    val diesel = setOf("Diesel", "HVO")
    if (
        fuelKind(car.fuel) !in diesel ||
            old.fuel.isNotBlank() && fuelKind(old.fuel) !in diesel ||
            old.cents == null ||
            old.cents == pump.cents ||
            old.doubt(car) != null ||
            old.decimalDifference(pump) ||
            !old.sameVisit(pump) ||
            old.stationId.isNotBlank() && old.stationId != pump.stationId ||
            abs(old.liters - pump.liters) < max(.5, max(old.liters, pump.liters) * .05) ||
            car.capacityL?.let { old.liters + pump.liters > it + .02 } == true ||
            old.tankAfterL?.let { it < old.liters + pump.liters } == true ||
            evidence == FuelEvidence.IDENTIFIED && old.sameProduct(pump)
    )
        return null
    return old
}

private fun List<Fill>.sameSources() = map { it.stationId to it.station }.distinct().size <= 1

/**
 * Compare one visit with already persisted rows. Keep original IDs, notes, tank readings and
 * unrelated payments. Every edit is replayed with the current ledger inside Store.correctDay.
 */
internal fun DayVisit.matchRows(
    book: Book,
    history: Book,
    logged: List<Fill>,
    current: StopBatch,
    plan: PhotoFill,
    choice: DayChoice,
    fromLog: Boolean,
): DayItem {
    val car = book.vehicles.single { it.id == current.car }
    val site = requireNotNull(plan.station)
    val photos = plan.payments
    val first = photos.first()
    val nearby = logged.filter { row ->
        if (row.measure != "L" || row.tank != first.tank) return@filter false
        val matching = photos.any(row::sameAmounts)
        val sameSite = row.stationId == site.id
        val anonymous = row.stationId.isBlank()
        row.sameVisit(first) ||
            row.closeTo(current.started) && (sameSite || anonymous || matching) ||
            row.at == null && matching && (sameSite || anonymous)
    }
    val groupIds = nearby.map { it.stop }.filter { it.isNotBlank() }.toSet()
    val before = logged.filter { it in nearby || it.stop in groupIds }
    val differences = mutableListOf<Difference>()
    fun conflict() =
        DayItem(this, DayChange.CONFLICT, before, plan = plan, differences = differences)
    if (
        before.size > 2 ||
            before.any { it.measure != "L" || it.tank != first.tank } ||
            book.fills.any { it.car == current.car && it.stop in groupIds && it !in before } ||
            before.mapNotNull { it.at }.let { it.size > 1 && it.max() - it.min() > 2 * WINDOW } ||
            before.map { it.stationId }.filter { it.isNotBlank() }.distinct().size > 1 &&
                (before.none { it.stationId == site.id } ||
                    photos.size != before.size ||
                    photos.any { p -> before.count { it.sameAmounts(p) } != 1 })
    )
        return conflict()
    // Only present a station or time conflict when another independent value
    // actually relates these photos to that entry.
    if (
        before.any { r ->
            r !in nearby && r.stop.isBlank() ||
                r.stationId.isNotBlank() &&
                    r.stationId != site.id &&
                    !photos.any(r::sameAmounts) &&
                    !r.closeTo(current.started)
        }
    )
        return conflict()
    fun preferPhoto(difference: Difference): Boolean {
        val resolved = difference.copy(picked = choice.picks[difference.key])
        differences += resolved
        return resolved.selection == MergeSource.PHOTO
    }
    val existing =
        before.firstOrNull { it.stationId.isNotBlank() && it.stationId != site.id }
            ?: before.firstOrNull { it.stationId.isNotBlank() }
            ?: before.firstOrNull()
    val previousSite = existing?.takeIf {
        it.stationId.isNotBlank() && it.stationId != site.id ||
            it.stationId.isBlank() && it.station.isNotBlank() && !it.station.equals(site.name, true)
    }
    val keepSite =
        previousSite != null &&
            !preferPhoto(
                Difference(
                    MergeField.STATION,
                    listOf(previousSite),
                    listOf(first),
                    if (set.match == PhotoMatch.GPS && set.stations.size == 1) MergeSource.PHOTO
                    else null,
                    if (set.match == PhotoMatch.GPS && set.stations.size == 1) Advice.POSITION
                    else null,
                )
            )
    val stationId = if (keepSite) previousSite.stationId else site.id
    val station = if (keepSite) previousSite.station else site.name
    val log = history.summary(current.car)
    val context = PhotoContext.from(log, car, current.started)
    val previousKm = before.map { it.km }.distinct()
    val differentKm = before.any { !it.sameVisit(first) }
    val km =
        if (differentKm) {
            val oldReading = previousKm.singleOrNull()
            val options =
                context.choose((previousKm + first.km).distinct().map { OdoChoice(it, "km", 0) })
            val likely =
                when {
                    oldReading == null || options.none { it.value == oldReading } ->
                        MergeSource.PHOTO
                    options.none { it.value == first.km } -> MergeSource.LOG
                    else -> null
                }
            val takePhoto =
                preferPhoto(
                    Difference(
                        MergeField.DISTANCE,
                        before,
                        photos,
                        likely,
                        likely?.let { Advice.MILEAGE },
                    )
                )
            if (takePhoto) first.km else oldReading ?: return conflict()
        } else previousKm.singleOrNull() ?: first.km
    val used = book.fills.mapTo(hashSetOf()) { it.id }
    fun newId(index: Int): String {
        var i = index
        while (!used.add(current.id + "_" + i)) i++
        return current.id + "_" + i
    }
    val expected =
        history
            .copy(
                fills = history.fills.filter { it.date < current.date },
                costs = history.costs.filter { it.date < current.date },
                drives = history.drives.filter { it.end <= current.started },
            )
            .summary(current.car)
            .expectedAtPump(car, km)
    val candidate = plan.secondPump(before, car)
    val combined = candidate?.takeIf { it == choice.combineWith }
    val split = before.size == 1 && photos.isBreakdownOf(before.single())
    val alreadySplit = photos.size == 1 && before.isBreakdownOf(photos.single())
    val splitPhoto =
        split &&
            preferPhoto(
                Difference(
                    MergeField.BREAKDOWN,
                    before,
                    photos,
                    MergeSource.PHOTO,
                    Advice.BREAKDOWN,
                )
            )
    val retained = mutableListOf<Fill>()
    val merged =
        when {
            alreadySplit || split && !splitPhoto -> before
            combined != null -> {
                val identified = plan.evidence == FuelEvidence.IDENTIFIED
                val recordedKind =
                    when {
                        identified -> if (fuelKind(first.fuel) == "Diesel") "HVO" else "Diesel"
                        combined.fuel.isNotBlank() -> fuelKind(combined.fuel)
                        combined.liters > first.liters -> "Diesel"
                        else -> "HVO"
                    }
                val newKind = if (recordedKind == "HVO") "Diesel" else "HVO"
                retained += combined
                listOf(
                    if (combined.fuel.isBlank()) combined.copy(fuel = recordedKind) else combined,
                    first.copy(id = newId(0), fuel = if (identified) first.fuel else newKind),
                )
            }
            else -> {
                val aligned =
                    if (split) {
                        val old = before.single()
                        val primary =
                            photos.indexOfFirst(old::sameProduct).takeIf { it >= 0 }
                                ?: photos.indices.maxBy { photos[it].liters }
                        photos.indices.map { if (it == primary) old else null }
                    } else align(before, photos) ?: return conflict()
                val extra = before.filterNot { it in aligned }
                // Two equal recorded purchases cannot be silently collapsed or added a third time.
                if (extra.any { row -> photos.any(row::sameAmounts) }) return conflict()
                retained.addAll(extra)
                val labels =
                    if (choice.swap && plan.evidence == FuelEvidence.VOLUME)
                        photos.map { it.fuel }.reversed()
                    else photos.map { it.fuel }
                val changedProduct =
                    !split &&
                        aligned.indices.any { i ->
                            val row = aligned[i]
                            row != null &&
                                row.fuel.isNotBlank() &&
                                fuelKind(row.fuel) != fuelKind(labels[i])
                        }
                val takeLabels =
                    !changedProduct ||
                        preferPhoto(
                            Difference(
                                MergeField.FUELS,
                                aligned.filterNotNull(),
                                photos,
                                if (plan.evidence == FuelEvidence.IDENTIFIED) MergeSource.PHOTO
                                else MergeSource.LOG,
                                Advice.LABEL,
                            )
                        )
                val rows = photos.mapIndexed { i, p ->
                    val old = aligned[i]
                    val replace =
                        old == null ||
                            split ||
                            if (
                                !old.sameAmounts(p) ||
                                    old.cents != null && old.cents != p.cents ||
                                    old.pricePerLiter?.let {
                                        abs(it - p.pricePerLiter!!) >= .0005
                                    } == true
                            ) {
                                preferPhoto(
                                    comparePayment(old, p, car, expected, plan.liters - p.liters)
                                )
                            } else old.cents == null
                    val label =
                        when {
                            takeLabels -> labels[i]
                            old != null && old.fuel.isNotBlank() -> old.fuel
                            else -> {
                                val other =
                                    aligned.filterNotNull().singleOrNull()?.fuel?.let(::fuelKind)
                                if (other == "Diesel") "HVO"
                                else if (other == "HVO") "Diesel" else labels[i]
                            }
                        }
                    val sameFuel = old != null && fuelKind(old.fuel) == fuelKind(label)
                    val payment = if (replace) p else old
                    (old ?: p).copy(
                        id = old?.id ?: newId(i),
                        liters = payment.liters,
                        cents = payment.cents,
                        pricePerLiter = payment.pricePerLiter,
                        fuel = if (sameFuel) old.fuel else label,
                        fuelioType = if (sameFuel) old.fuelioType else null,
                    )
                }
                rows + extra
            }
        }
    if (merged.size > 1 && merged.map { fuelKind(it.fuel) }.distinct().size < merged.size)
        return conflict()
    val closing = before.firstOrNull { it.full || it.tankAfterL != null }
    val stops = before.map { it.stop }.filter(String::isNotBlank).distinct()
    val stop = closing?.stop?.takeIf(String::isNotBlank) ?: stops.firstOrNull() ?: current.id
    val levels = before.mapNotNull { it.tankAfterL }.distinct()
    val full =
        choice.full
            ?: when {
                levels.isNotEmpty() -> false
                before.isNotEmpty() && (before.size >= merged.size || split) ->
                    before.any { it.full }
                else -> current.full
            }
    val liters = merged.sumOf { it.liters }
    val tooMuch = car.capacityL != null && liters > car.capacityL + .02
    val invalidLevel =
        !full && (levels.size > 1 || levels.any { !validTankLevel(it, liters, car.capacityL) })
    val after = merged.mapIndexed { i, p ->
        val final = i == merged.lastIndex
        p.copy(
            km = km,
            station = station,
            stationId = stationId,
            stop = stop,
            at =
                if (before.size == 1 && merged.size == 1) p.at ?: current.started
                else current.started,
            full = full && final,
            tankAfterL = if (full || !final) null else levels.singleOrNull(),
        )
    }
    val same =
        before.size == after.size &&
            before.sameSources() &&
            (after.size == 1 || stops.size == 1 && before.all { it.stop == stop }) &&
            before.count { it.full } == after.count { it.full } &&
            before.all { old ->
                after.any { fresh ->
                    old.id == fresh.id &&
                        old.km == fresh.km &&
                        old.stationId == fresh.stationId &&
                        old.cents == fresh.cents &&
                        old.liters == fresh.liters &&
                        old.pricePerLiter == fresh.pricePerLiter &&
                        old.fuel == fresh.fuel
                }
            }
    val change =
        when {
            same && differences.all { it.selection != null } -> DayChange.SAME
            invalidLevel || tooMuch -> DayChange.CONFLICT
            before.isEmpty() -> DayChange.NEW
            differences.isNotEmpty() ||
                choice.full != null && before.size == after.size ||
                before.any { p ->
                    p.tankAfterL != null && p.tankAfterL != after.last().tankAfterL
                } -> DayChange.CORRECT
            else -> DayChange.JOIN
        }
    return DayItem(
        this,
        change,
        before,
        if (change == DayChange.SAME) before else after,
        plan,
        fromLog,
        differences,
        retained,
        candidate,
    )
}
