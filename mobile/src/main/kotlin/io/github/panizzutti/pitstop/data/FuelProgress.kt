package io.github.panizzutti.pitstop.data

import java.time.*
import kotlin.math.*
import kotlinx.serialization.Serializable

/** Cumulative within one recording, never across sessions. No location is persisted. */
@Serializable
data class Motion(val km: Double = 0.0, val meteredKm: Double = 0.0, val liters: Double = 0.0) {
    fun validate() {
        require(km in 0.0..1e6 && meteredKm in 0.0..km && liters in 0.0..1e6)
    }

    operator fun plus(other: Motion) =
        Motion(km + other.km, meteredKm + other.meteredKm, liters + other.liters)

    operator fun minus(other: Motion) =
        Motion(km - other.km, meteredKm - other.meteredKm, liters - other.liters)

    operator fun times(f: Double) = Motion(km * f, meteredKm * f, liters * f)
}

@Serializable data class Lifetime(val km: Double, val liters: Double)

/** A trip-computer reading in litres since a specific full tank. Never applied to the next one. */
@Serializable data class FuelMeter(val fullId: String, val tank: Int, val liters: Double)

internal fun flowLiters(a: Reading, b: Reading, hours: Double) =
    if (a.rate != null && b.rate != null) (a.rate + b.rate) * .5 * hours else null

// Whole-kilometre odometers (e.g. D49C) only change after many polls. Track
// how much of each step is already covered by speed and how much is still missing.
internal class MotionIntervals {
    private var elapsed = 0L
    private var bySpeed = 0.0
    private var missing = 0L
    private var metered = 0L

    private fun reset() {
        elapsed = 0L
        bySpeed = 0.0
        missing = 0L
        metered = 0L
    }

    private fun observed(
        a: Reading,
        b: Reading,
        maxGap: Long,
        integrated: Motion? = null,
    ): Motion? {
        val ms = b.at - a.at
        if (ms !in 1..maxGap) {
            reset()
            return null
        }
        val hours = ms / 3_600_000.0
        val liters = flowLiters(a, b, hours)
        val speedKm =
            if (a.speed != null && b.speed != null) (a.speed + b.speed) * .5 * hours else null
        val measured = speedKm?.let { if (liters == null) Motion(it) else Motion(it, it, liters) }
        if (a.odometer == null || b.odometer == null) {
            reset()
            return measured
        }
        val step = b.odometer - a.odometer
        elapsed += ms
        // A live GPS speed may have been integrated without becoming an ECU speed field.
        val known = integrated?.km?.takeIf { it > 0 && step == 0.0 } ?: speedKm
        if (known == null) {
            missing += ms
            if (liters != null) metered += ms
        } else bySpeed += known
        val base = measured ?: Motion(liters = liters ?: 0.0)
        if (step == 0.0) return base
        val plausible =
            step in 0.0..(elapsed / 3_600_000.0 * 260 + .11) && step <= max(1.0, hours * 260 + .11)
        val additional = if (missing > 0) max(0.0, step - bySpeed) else 0.0
        val fraction = if (missing > 0) metered.toDouble() / missing else 0.0
        reset()
        return if (!plausible) measured else base + Motion(additional, additional * fraction)
    }

    fun live(a: Reading, b: Reading) = observed(a, b, 20_000)

    fun saved(a: Reading, b: Reading): Motion? {
        val d = if (a.motion != null && b.motion != null) b.motion - a.motion else null
        val estimate = observed(a, b, if (d == null) 45_000 else 20_000, d)
        if (d == null) return estimate
        val ms = b.at - a.at
        if (ms <= 0 || d.km < 0 || d.meteredKm !in 0.0..(d.km + .00001) || d.liters < 0) return null
        // Recover a step skipped by older integrators. A zero delta over a blackout
        // must never become measured flow from the two last known rates.
        if (
            d.km == 0.0 && estimate != null && estimate.km > 0 && a.speed == null && b.speed == null
        )
            return estimate.copy(liters = d.liters.takeIf { it > 0 } ?: estimate.liters)
        if (d.km == 0.0 && d.liters == 0.0 && estimate == null) return null
        if (
            d.km > ms / 3_600_000.0 * 300 + .12 && (estimate == null || d.km > estimate.km + .00001)
        )
            return null
        return d
    }
}

// A stationary whole-km display is inconclusive while the speed PID is missing.
// Only use a simultaneous GPS span *after* the last odometer step. Earlier spans
// have already been counted by MotionIntervals when the odometer advanced.
internal class RecordedMotion(
    private val drive: Drive,
    private val tracks: List<Drive>,
    private val live: Reading? = null,
) {
    private val intervals = MotionIntervals()
    var usedGps = false
        private set

    private val lastTick by lazy {
        var previous: Double? = null
        var tick = drive.start
        for (p in drive.samples.asSequence() + listOfNotNull(live)) {
            val km = p.odometer ?: continue
            if (previous != null && previous != km) tick = p.at
            previous = km
        }
        tick
    }

    fun saved(a: Reading, b: Reading): Motion? {
        val d = intervals.saved(a, b)
        if (
            tracks.isEmpty() ||
                drive.source == "GPS" ||
                a.speed != null ||
                b.speed != null ||
                (d?.km ?: 0.0) > 0 ||
                a.odometer != b.odometer ||
                b.at - a.at !in 1..20_000 ||
                a.at < lastTick
        )
            return d
        val distance = tracks.firstNotNullOfOrNull { it.distanceDuring(a.at, b.at) } ?: return d
        if (distance <= 0.0) return d
        usedGps = true
        val liters = d?.liters?.takeIf { it > 0 } ?: flowLiters(a, b, (b.at - a.at) / 3_600_000.0)
        return if (liters == null) Motion(distance) else Motion(distance, distance, liters)
    }

    // Both endpoints must be covered by the same recording. Reject a gap or
    // a counter reset even if the endpoints happen to look plausible.
    private fun Drive.distanceDuring(from: Long, until: Long): Double? {
        if (from < start || until > end) return null
        val hit = samples.binarySearchBy(from) { it.at }
        var i = if (hit < 0) -hit - 2 else hit
        var km = 0.0
        val gps = MotionIntervals()
        while (samples[i].at < until) {
            val a = samples[i++]
            val b = samples[i]
            val ms = b.at - a.at
            if (ms !in 1..45_000) return null
            val d = gps.saved(a, b) ?: return null
            km += d.km * (min(until, b.at) - max(from, a.at)) / ms
        }
        return km
    }
}

class TripIntegrator {
    private val intervals = MotionIntervals()
    private var last: Reading? = null
    private var total = Motion()

    var litersWithoutDistance = 0.0
        private set

    fun record(point: Reading, gpsKph: Double? = null): Reading {
        val prev = last
        // A fresh GPS fix can supply movement for a missing speed PID. Retain the source
        // distinction. Only the integrator sees this velocity, never the ECU history field.
        val current =
            if (point.speed == null && gpsKph != null && gpsKph in 0.0..260.0)
                point.copy(speed = gpsKph)
            else point
        if (prev != null) {
            val part = intervals.live(prev, current)
            if (part != null) total += part
            else if (current.at - prev.at in 1..20_000)
                litersWithoutDistance +=
                    flowLiters(prev, current, (current.at - prev.at) / 3600000.0) ?: 0.0
        }
        last = current
        return point.copy(motion = total)
    }
}

/** Integrate only observed segments. GPS fills gaps in OBD when they run concurrently. */
internal data class Segment(val from: Long, val until: Long, val amount: Motion, val gps: Boolean)

private fun Drive.segments(live: Reading?, tracks: List<Drive>): Sequence<Segment> = sequence {
    val intervals = RecordedMotion(this@segments, tracks, live)
    var a = samples.first()
    for (i in 1..samples.size) {
        val b = samples.getOrNull(i) ?: live ?: break
        val amount = intervals.saved(a, b)
        if (amount != null && (amount.km > 0 || amount.liters > 0))
            yield(Segment(a.at, b.at, amount, source == "GPS"))
        a = b
    }
}

private data class Window(val start: Long, val end: Long)

/** Combine sorted recordings, clipping overlap before summing elapsed-distance and fuel. */
internal fun coverage(all: List<Segment>, after: Long): Motion {
    val observed = mutableListOf<Window>()
    var total = Motion()
    var end = after
    for (s in all) if (!s.gps && s.until > end) {
        val start = max(end, s.from)
        total += s.amount * ((s.until - start).toDouble() / (s.until - s.from))
        if (observed.lastOrNull()?.end == start)
            observed[observed.lastIndex] = Window(observed.last().start, s.until)
        else observed += Window(start, s.until)
        end = s.until
    }
    var i = 0
    end = after
    for (s in all) if (s.gps && s.until > end) {
        val start = max(end, s.from)
        while (i < observed.size && observed[i].end <= start) i++
        var j = i
        var gaps = s.until - start
        while (j < observed.size && observed[j].start < s.until) {
            gaps -= min(s.until, observed[j].end) - max(start, observed[j].start)
            j++
        }
        total += s.amount * (gaps.coerceAtLeast(0L).toDouble() / (s.until - s.from))
        end = s.until
    }
    return total
}

data class Calibration(val cycle: Interval, val predictedL: Double?, val updatedL100: Double) {
    val errorL
        get() = predictedL?.let { cycle.volume - it }
}

/** Update only on a complete interval. Short intervals have proportionally less influence. */
fun learn(cycles: List<Interval>, tank: Int, seedL100: Double?): List<Calibration> {
    var distance = 0.0
    var volume = 0.0
    var model = seedL100
    return buildList {
        for (c in cycles) if (c.end.tank == tank) {
            val prediction = model?.let { it * c.distance / 100 }
            // Decay completed intervals, never future data. Recomputing makes edits reversible.
            distance = .8 * distance + c.distance
            volume = .8 * volume + c.volume
            val updated = volume * 100 / distance
            add(Calibration(c, prediction, updated))
            model = updated
        }
    }
}

enum class FuelSource {
    METER,
    COUNTER,
    FLOW,
    HYBRID,
    MODEL,
    TOP_UP,
    LEVEL,
    EMPTY,
    UNKNOWN,
}

data class FuelProgress(
    val full: Fill?,
    val lastKm: Double?,
    val extraKm: Double,
    val topUps: Double,
    val gap: Boolean,
    val history: List<Calibration>,
    val rate: Double?,
    val usedL: Double?,
    val source: FuelSource,
    val flow: Motion,
    val lastAt: Long?,
    val levelEstimateL: Double? = null,
    val remainingL: Double? = null,
    val tankCapacityL: Double? = null,
    val lastLevel: Fill? = null,
    val forecastL100: Double? = rate,
) {
    val odoKm
        get() = lastKm?.plus(extraKm)

    val distance
        get() = if (full == null || gap) null else odoKm?.minus(full.km)?.coerceAtLeast(0.0)

    val neededL
        get() =
            usedL?.let { max(0.0, it - topUps) }
                ?: remainingL?.let { left -> tankCapacityL?.let { max(0.0, it - left) } }
}

private fun String.endOfDate(zone: ZoneId) =
    LocalDate.parse(this).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1

private fun Long.date(zone: ZoneId) =
    Instant.ofEpochMilli(this).atZone(zone).toLocalDate().toString()

/**
 * Calculate each tank independently. A later odometer replaces all distance estimates up to its
 * timestamp. Intervening top-ups reduce the refill, not the mileage or litres already burned.
 */
fun Summary.progress(
    car: Vehicle,
    tank: Int = 1,
    live: Reading? = null,
    liveDrive: String? = null,
    zone: ZoneId = ZoneId.systemDefault(),
): FuelProgress {
    val log = fills.filter { it.measure == "L" && it.tank == tank }
    val start = log.indexOfLast { it.full }
    val full = log.getOrNull(start)
    val after = log.drop(start + 1)
    val partial = if (full == null) 0.0 else after.sumOf { it.liters }
    // A rollback between two partial fills also breaks the interval, even if both
    // odometer values are higher than the last full tank.
    fun gapAfter(index: Int) =
        (index + 1 until log.size).any { log[it].missed || log[it].km < log[it - 1].km }
    val gap = full != null && gapAfter(start)
    val cap = car.capacityFor(tank)
    val levelIndex = after.indexOfLast { it.tankAfterL != null }
    val sinceLevel = after.drop(levelIndex + 1)
    val recorded =
        after.getOrNull(levelIndex)?.takeIf { mark ->
            validTankLevel(mark.tankAfterL!!, mark.liters, cap) && !gapAfter(start + 1 + levelIndex)
        }
    val laterTopUps = if (recorded == null) 0.0 else sinceLevel.sumOf { it.liters }
    // A standalone reading can answer "how much is left?" without pretending that
    // we know the distance or consumption since an unrecorded full tank.
    val relative = full == null || gap
    val origin = if (relative) recorded else full
    val memory = learn(cycles, tank, car.seedL100)
    val rate = memory.lastOrNull()?.updatedL100 ?: car.seedL100
    // A legacy import can have a date but no clock time. Avoid assigning the whole
    // morning to that fill. An explicit meter mark or a higher odometer is a safe upper bound.
    fun fillTime(fill: Fill?) =
        fill?.at
            ?: fill?.let { base ->
                val dayEnd = base.date.endOfDate(zone)
                val dayStart =
                    LocalDate.parse(base.date).atStartOfDay(zone).toInstant().toEpochMilli()
                val stamp =
                    records
                        .asSequence()
                        .filter { it.start <= dayEnd && it.end >= dayStart }
                        .flatMap { it.samples.asSequence() }
                        .plus(listOfNotNull(live))
                        .filter {
                            it.at in dayStart..dayEnd &&
                                it.odometer != null &&
                                (it.odometer > base.km || it.measured?.fullId == base.id)
                        }
                        .minOfOrNull { it.at }
                stamp ?: dayEnd
            }
            ?: 0L
    val anchor = fillTime(origin)
    var observed = origin?.km
    var at = anchor
    var preciseAt = origin?.at != null
    var date = origin?.date.orEmpty()
    fun accept(km: Double?, whenDate: String, stamp: Long, precise: Boolean = true) {
        if (km == null || whenDate < date || (observed != null && km < observed!!)) return
        if (
            whenDate > date || km > (observed ?: -1.0) || (precise && (!preciseAt || stamp >= at))
        ) {
            observed = km
            at = stamp
            preciseAt = precise
            date = whenDate
        }
    }
    // A counter reading from a second tank is still a valid vehicle odometer.
    for (f in fills) if (f.date >= date)
        accept(f.km, f.date, f.at ?: f.date.endOfDate(zone), f.at != null)
    for (c in costs) if (c.km != null && c.date >= date)
        accept(c.km, c.date, c.date.endOfDate(zone), false)
    val recent = records.filter { it.end >= anchor - 30 * 60_000L }
    var manual: Reading? = null
    var atLevel: Reading? = null
    var level: Reading? = null
    val counters = mutableListOf<Reading>()
    fun sample(p: Reading, repeated: Boolean = false) {
        if (!multiTank && p.lifetime != null && p.at >= anchor - 30 * 60_000L) counters += p
        // A cached ECU counter is not a new manual correction. Retain the distance
        // integrated since the first read until the next real counter change.
        if (
            !repeated &&
                p.odometer != null &&
                p.at >= anchor &&
                (observed == null || p.odometer >= observed!!)
        )
            accept(p.odometer, p.at.date(zone), p.at)
        if (
            p.at >= anchor &&
                p.measured != null &&
                p.measured.fullId == full?.id &&
                p.measured.tank == tank &&
                p.odometer != null &&
                p.odometer >= full.km
        ) {
            if (p.at > (manual?.at ?: 0L)) manual = p
            // A trip computer mark taken at the partial fill also anchors the
            // measured amount left, even without the tank's nominal capacity.
            if (
                recorded != null &&
                    abs(p.odometer - recorded.km) < .01 &&
                    (recorded.at?.let { abs(p.at - it) <= 300_000 }
                        ?: (p.at.date(zone) == recorded.date)) &&
                    p.at > (atLevel?.at ?: 0L)
            )
                atLevel = p
        }
        if (p.tank != null && p.at > (level?.at ?: 0L)) level = p
    }
    var liveOdo: Double? = null
    for (d in recent.asReversed()) {
        var previous: Double? = null
        for (p in d.samples) if (p.at >= anchor - 30 * 60_000L) {
            sample(p, d.source != "ODO" && previous != null && previous == p.odometer)
            if (p.at >= anchor) previous = p.odometer
        }
        if (d.id == liveDrive) liveOdo = previous
    }
    if (live != null) sample(live, liveOdo != null && liveOdo == live.odometer)
    val tracks = recent.filter { it.source == "GPS" }
    val segments =
        recent
            .asSequence()
            .filter { it.source != "ODO" }
            .flatMap { it.segments(live.takeIf { _ -> it.id == liveDrive }, tracks) }
            .filter { it.until > anchor }
            .sortedBy { it.from }
            .toList()
    val extra = coverage(segments, at).km
    val latest = listOfNotNull(segments.lastOrNull()?.until, at.takeIf { it > 0 }).maxOrNull()
    fun empty() =
        FuelProgress(
            full,
            observed,
            extra,
            partial,
            gap,
            memory,
            rate,
            null,
            FuelSource.UNKNOWN,
            Motion(),
            latest,
        )
    if (origin == null || observed == null) return empty()
    val recordedAt = fillTime(recorded)
    val mark = manual?.takeUnless { relative }
    val useLevel =
        recorded != null &&
            (relative || cap != null) &&
            (mark == null ||
                mark.odometer!! < recorded.km ||
                mark.odometer == recorded.km && mark.at < recordedAt)
    val meterKm = if (useLevel) recorded.km else mark?.odometer ?: origin.km
    val startAt = if (useLevel) recordedAt else mark?.at ?: anchor
    // Fuel already used = capacity + purchases up to the reading - post-fill level.
    // Later purchases reduce the amount needed at the next pump, once.
    val initialUse =
        when {
            relative -> 0.0
            useLevel -> (cap!! + partial - laterTopUps - recorded.tankAfterL!!).coerceAtLeast(0.0)
            else -> mark?.measured?.liters ?: 0.0
        }
    // Compare matched lifetime counters within this fill window only. Missing support,
    // a rollback, a swapped car or a start reading far from the pump invalidates the pair.
    val ordered = counters.filter { it.at >= startAt - 30 * 60_000L }.sortedBy { it.at }
    // Some ECUs offer 09 17 without 01 A6. Accept their lifetime distance only if a
    // counter seen at the pump agrees with the recorded odometer. Never add kilometres
    // from an unrelated counter whose baseline is unknown.
    val startCounter =
        ordered
            .asSequence()
            .filter {
                abs(it.at - startAt) <= 30 * 60_000L &&
                    abs((it.odometer ?: it.lifetime!!.km) - meterKm) <= .3
            }
            .minByOrNull { abs(it.at - startAt) }
    val first = startCounter?.lifetime
    // Repeated snapshots in the PID cache must not swallow newer speed and flow samples.
    val endCounter =
        ordered.lastOrNull()?.let { tip ->
            ordered[ordered.indexOfLast { it.lifetime != tip.lifetime } + 1]
        }
    val last = endCounter?.lifetime
    val endKm =
        endCounter?.odometer ?: last?.km?.takeIf { first != null && abs(first.km - meterKm) <= .3 }
    val counter =
        if (
            first != null &&
                last != null &&
                endCounter.at > startCounter.at &&
                last.km >= first.km &&
                last.liters > first.liters &&
                endKm != null &&
                abs((endKm - meterKm) - (last.km - first.km)) <=
                    max(1.0, (last.km - first.km) * .02) &&
                ordered
                    .dropWhile { it.at < startCounter.at }
                    .zipWithNext()
                    .all { (a, b) ->
                        b.lifetime!!.km >= a.lifetime!!.km && b.lifetime.liters >= a.lifetime.liters
                    }
        )
            last.liters - first.liters
        else null
    val knownKm = if (counter != null) endKm!! else meterKm
    if (counter != null && endCounter!!.odometer == null && endCounter.at >= at) {
        accept(knownKm, endCounter.at.date(zone), endCounter.at)
    }
    val remainingKm =
        if (counter != null && endCounter!!.odometer == null) coverage(segments, at).km else extra
    val distance = (observed!! + remainingKm - knownKm).coerceAtLeast(0.0)
    // OBD's generic flow PID cannot identify which tank powered a bifuel car.
    // Use tank-specific manual marks and calibrated estimates in that case.
    val flow =
        if (multiTank) Motion()
        else coverage(segments, if (counter != null) endCounter!!.at else startAt)
    val covered = min(distance, flow.meteredKm)
    // Reject incompatible coverage (an odometer correction may invalidate a long recording).
    val fits = flow.meteredKm <= distance + max(.2, distance * .06)
    val seen = if (fits) covered else 0.0
    val liters = if (fits) flow.liters else 0.0
    val missing = distance - seen
    val explicit = initialUse + (counter ?: 0.0)
    // In the first interval with no baseline, extend an observed mean only after
    // enough distance for the gauge/odometer resolution to be useful.
    val trackedKm = knownKm - origin.km + seen
    val currentRate =
        if (trackedKm >= 10.0) ((explicit + liters) * 100 / trackedKm).takeIf { it in .01..1000.0 }
        else null
    val forecastRate =
        rate
            ?: currentRate
            ?: if (relative)
                levelIntervals(car, tank)
                    .lastOrNull()
                    ?.takeIf { it.end.id == recorded?.id && it.distance >= 10.0 }
                    ?.let { (it.volume * 100 / it.distance).takeIf { n -> n in .01..1000.0 } }
            else null
    val lastFill = log.last()
    val gauge = level?.takeIf {
        !multiTank &&
            it.at > (lastFill.at ?: lastFill.date.endOfDate(zone)) &&
            it.at + 90_000 >= (latest ?: 0)
    }
    val fromLevel =
        if (
            cap != null &&
                gauge?.tank != null &&
                (observed!! + remainingKm > lastFill.km ||
                    gauge.speed != null && gauge.speed > 0 ||
                    gauge.odometer == null && gauge.at - anchor > 300000)
        )
            if (relative)
                (recorded!!.tankAfterL!! + laterTopUps - cap * gauge.tank / 100).takeIf {
                    it >= 0.0
                }
            else cap * (1 - gauge.tank / 100) + partial
        else null
    val source =
        when {
            counter != null && distance < .0001 && liters == 0.0 -> FuelSource.COUNTER
            useLevel && distance < .0001 && liters == 0.0 -> FuelSource.TOP_UP
            mark != null && distance < .0001 && liters == 0.0 -> FuelSource.METER
            missing < .0001 && (seen > 0 || liters > 0) -> FuelSource.FLOW
            distance < .0001 && fromLevel != null && fromLevel > partial -> FuelSource.LEVEL
            distance < .0001 -> FuelSource.EMPTY
            forecastRate != null ->
                if (seen > 0 || liters > 0 || useLevel || mark != null || counter != null)
                    FuelSource.HYBRID
                else FuelSource.MODEL
            fromLevel != null -> FuelSource.LEVEL
            else -> FuelSource.UNKNOWN
        }
    val consumed =
        when (source) {
            FuelSource.UNKNOWN -> null
            FuelSource.LEVEL -> fromLevel
            else -> explicit + liters + missing * (forecastRate ?: 0.0) / 100
        }
    val currentKm = observed!! + remainingKm
    val levelMeter = atLevel?.measured?.liters
    val remaining =
        when {
            relative && consumed != null -> recorded!!.tankAfterL!! + laterTopUps - consumed
            recorded != null &&
                !useLevel &&
                levelMeter != null &&
                consumed != null &&
                consumed >= levelMeter ->
                recorded.tankAfterL!! + laterTopUps - (consumed - levelMeter)
            !relative && cap != null && consumed != null -> cap + partial - consumed
            recorded != null && cap == null -> {
                // The reading still anchors the fuel left even when the previous full tank
                // has no capacity. Only estimate the distance the flow meter didn't cover.
                val kmSince = max(0.0, currentKm - recorded.km)
                val measured =
                    (if (multiTank) Motion() else coverage(segments, recordedAt)).takeIf {
                        it.meteredKm <= kmSince + max(.2, kmSince * .06)
                    } ?: Motion()
                val uncovered = max(0.0, kmSince - measured.meteredKm)
                if (uncovered > .0001 && forecastRate == null) null
                else
                    recorded.tankAfterL!! + laterTopUps -
                        measured.liters -
                        uncovered * (forecastRate ?: 0.0) / 100
            }
            recorded != null && currentKm == recorded.km -> recorded.tankAfterL!! + laterTopUps
            else -> null
        }?.coerceIn(0.0, cap ?: 1e6)
    return FuelProgress(
        full,
        observed,
        remainingKm,
        partial,
        gap,
        memory,
        rate,
        consumed.takeUnless { relative },
        source,
        flow,
        max(at, latest ?: 0L),
        fromLevel.takeUnless { relative },
        remaining,
        cap,
        recorded,
        forecastRate,
    )
}
