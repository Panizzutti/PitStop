package io.github.panizzutti.pitstop.stops

import io.github.panizzutti.pitstop.data.*
import kotlin.math.*

/**
 * A small delivery is not evidence of a partial tank by itself. Compare the sum for the visit with
 * the measured deficit or the driver's learned rate since the last full tank. Earlier top-ups
 * reduce that deficit. Never learn from the stop we are evaluating.
 */
private fun Summary.deficit(
    vehicle: Vehicle,
    km: Double,
    tank: Int,
): Pair<Double, Boolean>? {
    if (!km.isFinite()) return null
    val p = progress(vehicle, tank)
    val base = p.full ?: return null
    if (
        p.gap ||
            km <= base.km ||
            fills.lastOrNull { it.tank == tank && it.measure == "L" }?.km?.let { it > km } == true
    )
        return null
    val metered =
        p.source in setOf(FuelSource.METER, FuelSource.COUNTER, FuelSource.FLOW) &&
            p.odoKm?.let { abs(km - it) <= 2 } == true
    val expected =
        if (metered) p.neededL else p.rate?.let { rate -> (km - base.km) * rate / 100 - p.topUps }
    if (expected == null || !expected.isFinite() || expected <= 0) return null
    // An impossible deficit more likely means an incomplete log.
    if (vehicle.capacityL != null && expected > vehicle.capacityL * 1.15) return null
    return expected to metered
}

internal fun Summary.expectedAtPump(vehicle: Vehicle, km: Double) = deficit(vehicle, km, 1)?.first

internal fun Summary.possiblePartial(
    vehicle: Vehicle,
    km: Double,
    bought: Double,
    tank: Int = 1,
): Double? {
    if (bought <= 0.0 || !bought.isFinite()) return null
    val (expected, metered) = deficit(vehicle, km, tank) ?: return null
    val allowance = if (metered) max(3.0, expected * .15) else max(5.0, expected * .30)
    return expected.takeIf { bought + allowance < it }
}

internal fun StopBatch.shortfall(book: Book, km: Double): Double? {
    val vehicle = book.vehicles.singleOrNull { it.id == car } ?: return null
    if (
        purchases.isEmpty() ||
            purchases.any { it.unit !in listOf(null, "L") || it.quantity == null }
    )
        return null
    return book.summary(car).possiblePartial(vehicle, km, purchases.sumOf { it.quantity!! })
}

/**
 * Only an unambiguous site is preselected. Price freshness determines the product, not whether a
 * station with no price feed exists at the photographed coordinates.
 */
internal fun StopBatch.photoStation(): Station? =
    matchingStation()
        ?: stations.singleOrNull()?.takeIf {
            (photoMatch != null || timing?.site == it.id || hits.any { h -> h.source != null }) &&
                (timing == null || timing.site == it.id && timing.offset < 100)
        }

internal enum class FuelEvidence {
    IDENTIFIED,
    VOLUME,
    VEHICLE,
    OTHER_PUMP,
}

internal data class Dispenses(val labels: List<String>, val evidence: FuelEvidence)

/**
 * Preserve explicit products and fresh exact prices. On a diesel vehicle a single unlabelled pump
 * is ordinary diesel. For the driver's pair of pumps the larger volume is diesel.
 */
internal fun StopBatch.dispenses(vehicle: Vehicle, station: Station?): Dispenses? {
    val items = purchases
    if (
        items.size !in 1..2 ||
            items.any {
                it.multiplePurchases ||
                    it.unit !in listOf(null, "L") ||
                    it.foreignTo(vehicle) ||
                    (it.quantity ?: 0.0) <= 0.0
            }
    )
        return null
    val pair = setOf("HVO", "Diesel")
    val usual = fuelKind(vehicle.fuel)
    val options = items.map { offer(station, it).distinctBy { p -> p.kind } }
    val labels = items.mapIndexed { i, r ->
        val raw = r.fuel?.trim()?.takeIf { it.isNotEmpty() }
        val exact = options[i].singleOrNull()
        if (exact != null && exact.unit != "L") return null
        val label = exact?.label ?: raw
        if (
            label != null && fuelKind(label) != usual && !(usual in pair && fuelKind(label) in pair)
        )
            return null
        label
    }
    if (labels.none { it == null }) {
        val known = labels.filterNotNull()
        if (known.distinctBy(::fuelKind).size != items.size) {
            // A station sometimes publishes just one of two identical pump prices.
            // That is not independent product evidence for both purchases.
            if (
                usual !in pair ||
                    items.any { !it.fuel.isNullOrBlank() } ||
                    items[0].quantity == items[1].quantity
            )
                return null
            val diesel = if (items[0].quantity!! > items[1].quantity!!) 0 else 1
            return Dispenses(
                items.indices.map { if (it == diesel) "Diesel" else "HVO" },
                FuelEvidence.VOLUME,
            )
        }
        return Dispenses(known, FuelEvidence.IDENTIFIED)
    }
    if (usual !in pair || options.flatten().any { it.kind !in pair }) return null
    if (items.size == 1) return Dispenses(listOf(usual), FuelEvidence.VEHICLE)
    val known = labels.filterNotNull().singleOrNull()
    if (known == null)
        return blendByVolume(vehicle, station)?.let { Dispenses(it, FuelEvidence.VOLUME) }
    val other = if (fuelKind(known) == "Diesel") "HVO" else "Diesel"
    return Dispenses(
        labels.mapIndexed { i, label ->
            label ?: options[i].firstOrNull { it.kind == other }?.label ?: other
        },
        FuelEvidence.OTHER_PUMP,
    )
}

/** The values on the confirmation card. No IDs are allocated until it is committed. */
internal data class PhotoFill(
    val payments: List<Fill>,
    val station: Station?,
    val evidence: FuelEvidence,
    val expectedL: Double?,
    val unanchored: Boolean,
) {
    val liters
        get() = payments.sumOf { it.liters }

    val total
        get() = payments.sumOf { it.cents!! }

    fun entries(full: Boolean, swap: Boolean): List<Fill> {
        require(!swap || evidence == FuelEvidence.VOLUME && payments.size == 2)
        return payments.mapIndexed { i, row ->
            row.copy(
                id = uuid(),
                full = full && i == payments.lastIndex,
                fuel = if (swap) payments[1 - i].fuel else row.fuel,
            )
        }
    }
}

/**
 * User-reviewed only. Explicitly keep the stricter checks in StopBatch.build for unattended writes.
 */
internal fun StopBatch.photoFill(book: Book, historical: Boolean = false): PhotoFill? {
    if (hits.none { it.source != null } && photoMatch == null) return null
    if (interrupted || needsReview || hits.size != windowHits.size || odometers.isEmpty())
        return null
    if (book.fills.any { it.car == car && it.stop == id }) return null
    val vehicle = book.vehicles.singleOrNull { it.id == car } ?: return null
    val log = book.summary(car)
    val context = PhotoContext.from(log, vehicle, started)
    val odo =
        context
            .choose(
                odometers.flatMap { h ->
                    (h.alternatives + listOfNotNull(h.receipt.odometer)).distinct().map { n ->
                        OdoChoice(n, h.receipt.distanceUnit, 0)
                    }
                }
            )
            .singleOrNull() ?: return null
    val km = context.km(odo)
    if (km <= 0.0) return null
    if (historical) {
        // The current odometer can be months newer. For a retrospective scan only the
        // neighbouring entries and readings around this visit are relevant.
        if (log.fills.any { (it.date < date && it.km > km) || (it.date > date && it.km < km) })
            return null
    } else if (
        !agreesWithOdometer(log, km) ||
            log.fills.lastOrNull()?.let { date < it.date || km < it.km || km - it.km > 4000 } ==
                true
    )
        return null
    val station = photoStation()
    if (station == null && (stations.isNotEmpty() || photoMatch != PhotoMatch.SELECTION))
        return null
    if (
        station != null &&
            (ReviewReason.STATION_CONFLICT in check(book).reasons ||
                purchases.any { p ->
                    p.station?.trim()?.takeIf(String::isNotBlank)?.let {
                        val name = station.name.substringBefore(" · ").trim()
                        !it.contains(name, true) && !name.contains(it, true)
                    } == true
                })
    )
        return null
    val products = dispenses(vehicle, station) ?: return null
    val rows = purchases.mapIndexed { index, original ->
        val r = context.pump(original)
        if (
            !PumpValues.complete(r) ||
                (r.date != null && r.date != date) ||
                r.unit == null && vehicle.units.liters != 1.0 ||
                r.quantity!! > 1e6 ||
                !context.credible(r)
        )
            return null
        val cents = r.total!!.toString().toCents() ?: return null
        if (cents <= 0 || cents / 100.0 != r.total) return null
        val entry =
            Fill(
                id = "",
                car = car,
                date = date,
                km = km,
                liters = r.quantity,
                cents = cents,
                full = false,
                fuel = products.labels[index],
                station = station?.name ?: r.station.orEmpty(),
                pricePerLiter = r.price,
                stationId = station?.id.orEmpty(),
                stop = id,
                at = started,
            )
        if (book.fills.any { it.sameVisit(entry) }) return null
        entry
    }
    if (
        rows.map { it.station }.distinct().size > 1 ||
            vehicle.capacityL != null && rows.sumOf { it.liters } > vehicle.capacityL + .02
    )
        return null
    return PhotoFill(
        rows,
        station,
        products.evidence,
        if (historical) null else shortfall(book, km),
        context.beforeKm == null && context.afterKm == null && odometers.any { !it.verifiedOdo },
    )
}

/**
 * A recovered visit has a higher bar than a live window. Never silently commit a camera selection,
 * an inferred product, an unfinished pair or an old partial draft.
 */
internal fun StopBatch.verifiedRecovery(book: Book, run: PhotoRun): List<Fill>? {
    if (
        !run.saveVerified ||
            run.mode != PhotoMode.AUTO ||
            !recovered ||
            car != run.car ||
            photoMatch !in listOf(PhotoMatch.GPS, PhotoMatch.STOP) ||
            hits.size !in 2..3 ||
            stations.size != 1 ||
            !full ||
            !run.full
    )
        return null
    val set =
        run.groups.singleOrNull { group -> hits.all { it.source in group.photos } } ?: return null
    if (
        set.extend != null ||
            set.photos.size != hits.size ||
            set.photos.any { !it.dated || it.picked != null }
    )
        return null
    // Do not close a diesel-only stop while the second pump photo could still arrive.
    if (purchases.size == 1 && run.at - set.photos.maxOf { it.at } < WINDOW) return null
    if (hits.any { it.engine !in setOf(Engine.DISPLAY, Engine.OCR, Engine.NANO, Engine.GEMMA) })
        return null
    val plan = photoFill(book) ?: return null
    if (plan.evidence != FuelEvidence.IDENTIFIED || plan.expectedL != null || plan.unanchored)
        return null
    val previous = book.summary(car).fills.lastOrNull() ?: return null
    val distance = plan.payments.first().km - previous.km
    if (distance !in 1.0..4000.0 || previous.at?.let { it >= started } == true) return null
    // A plausible number from a generative model alone is not a verified odometer.
    val odo = odometers.singleOrNull() ?: return null
    if (odo.engine == Engine.GEMMA || odo.engine == Engine.NANO) {
        val supported =
            book.summary(car).records.any { drive ->
                drive.source != "GPS" &&
                    drive.samples.any { sample ->
                        abs(sample.at - started) <= 5 * 60_000L &&
                            sample.odometer?.let { abs(it - plan.payments.first().km) <= 2.0 } ==
                                true
                    }
            }
        if (!supported) return null
    }
    return copy(auto = true).build(book)
}
