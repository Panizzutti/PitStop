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

private fun flowLiters(a: Reading, b: Reading, hours: Double) =
    if (a.rate != null && b.rate != null) (a.rate + b.rate) * .5 * hours else null

// A missing distance is different from a measured standstill. Don't let a fuel-only
// observation displace a valid GPS segment or be charged twice after an odometer update.
private fun delta(a: Reading, b: Reading, maxGap: Long): Motion? {
    val ms = b.at - a.at
    if (ms !in 1..maxGap) return Motion()
    val hours = ms / 3600000.0
    val km =
        if (a.speed != null && b.speed != null) (a.speed + b.speed) * .5 * hours
        else if (a.odometer != null && b.odometer != null)
            (b.odometer - a.odometer).takeIf { it in 0.0..(hours * 260 + 0.11) } ?: return null
        else return null
    val liters = flowLiters(a, b, hours) ?: return Motion(km)
    return Motion(km, km, liters)
}

class TripIntegrator {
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
            val part = delta(prev, current, 20_000)
            if (part != null) total += part
            else
                litersWithoutDistance +=
                    flowLiters(prev, current, (current.at - prev.at) / 3600000.0) ?: 0.0
        }
        last = current
        return point.copy(motion = total)
    }
}

/** Integrate only observed segments. GPS fills gaps in OBD when they run concurrently. */
private data class Segment(val from: Long, val until: Long, val amount: Motion, val gps: Boolean)

private fun Drive.segments(live: Reading?): Sequence<Segment> = sequence {
    var a = samples.first()
    for (i in 1..samples.size) {
        val b = samples.getOrNull(i) ?: live ?: break
        val prev = a.motion
        val next = b.motion
        val ms = b.at - a.at
        val amount =
            if (prev != null && next != null) next - prev else delta(a, b, 45_000) ?: Motion()
        if (
            ms > 0 &&
                amount.km >= 0 &&
                amount.meteredKm >= 0 &&
                amount.liters >= 0 &&
                (amount.km > 0 || amount.liters > 0) &&
                amount.km <= ms / 3600000.0 * 300 + .12
        )
            yield(Segment(a.at, b.at, amount, source == "GPS"))
        a = b
    }
}

private data class Window(val start: Long, val end: Long)

/** Combine sorted recordings, clipping overlap before summing elapsed-distance and fuel. */
private fun coverage(all: List<Segment>, after: Long): Motion {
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
    val gap = full != null && after.any { it.missed || it.km < full.km }
    val cap = car.capacityFor(tank)
    val levelIndex = after.indexOfLast { it.tankAfterL != null }
    val sinceLevel = after.drop(levelIndex + 1)
    val recorded =
        after.getOrNull(levelIndex)?.takeIf { mark ->
            validTankLevel(mark.tankAfterL!!, mark.liters, cap) &&
                sinceLevel.none { it.missed || it.km < mark.km }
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
    var date = origin?.date.orEmpty()
    fun accept(km: Double?, whenDate: String, stamp: Long, precise: Boolean = true) {
        if (km == null || whenDate < date || (observed != null && km < observed!!)) return
        if (whenDate > date || km > (observed ?: -1.0) || (precise && stamp >= at)) {
            observed = km
            at = stamp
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
    var level: Reading? = null
    val counters = mutableListOf<Reading>()
    fun sample(p: Reading) {
        if (p.lifetime != null && p.at >= anchor - 30 * 60_000L) counters += p
        if (p.odometer != null && p.at >= anchor && (observed == null || p.odometer >= observed!!))
            accept(p.odometer, p.at.date(zone), p.at)
        if (
            p.at >= anchor &&
                p.measured != null &&
                p.measured.fullId == full?.id &&
                p.measured.tank == tank &&
                p.odometer != null &&
                p.odometer >= full.km &&
                p.at > (manual?.at ?: 0L)
        )
            manual = p
        if (p.tank != null && p.at > (level?.at ?: 0L)) level = p
    }
    for (d in recent.asReversed()) {
        for (p in d.samples) if (p.at >= anchor - 30 * 60_000L) sample(p)
    }
    if (live != null) sample(live)
    val segments =
        recent
            .asSequence()
            .filter { it.source != "ODO" }
            .flatMap { it.segments(live.takeIf { _ -> it.id == liveDrive }) }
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
    val endCounter = ordered.lastOrNull()
    val last = endCounter?.lifetime
    val endKm =
        endCounter?.odometer ?: last?.km?.takeIf { first != null && abs(first.km - meterKm) <= .3 }
    val counter =
        if (
            first != null &&
                last != null &&
                endCounter.at > startCounter.at &&
                last.km >= first.km &&
                last.liters >= first.liters &&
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
    val flow = coverage(segments, if (counter != null) endCounter!!.at else startAt)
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
    val remaining =
        when {
            relative && consumed != null -> recorded!!.tankAfterL!! + laterTopUps - consumed
            !relative && cap != null && consumed != null -> cap + partial - consumed
            recorded != null && currentKm == recorded.km -> recorded.tankAfterL!! + laterTopUps
            recorded != null && cap == null && forecastRate != null ->
                recorded.tankAfterL!! + laterTopUps - (currentKm - recorded.km) * forecastRate / 100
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
