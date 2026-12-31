package io.github.panizzutti.pitstop.insights

import io.github.panizzutti.pitstop.data.Fill
import io.github.panizzutti.pitstop.data.Interval
import io.github.panizzutti.pitstop.stops.fuelKind
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/** Keep unknown products out of the denominator. A free-text "HVO30" is not pure HVO. */
private val hvoLabel =
    Regex("""(?:(?:diesel |gasolio (?:bio )?)?hvo(?:[ -]?100%?)?|hvolution|bchvo|rehvo)""")

private fun List<Fill>.share(): Int? {
    var hvo = 0.0
    var total = 0.0
    for (fill in this) {
        val label = fill.fuel.trim().lowercase()
        when (fuelKind(label)) {
            "HVO" -> if (hvoLabel.matches(label)) hvo += fill.liters else return null
            "Diesel" -> if ("bio" in label || "+" in label.dropLast(1) || "/" in label) return null
            else -> return null
        }
        total += fill.liters
    }
    // Preserve the distinction between a tiny blend and an unmixed purchase.
    return when (hvo) {
        0.0 -> 0
        total -> 100
        else -> (100 * hvo / total).roundToInt().coerceIn(1, 99)
    }
}

private fun Fill.earliestTime(zone: ZoneId): Long =
    at ?: LocalDate.parse(date).atStartOfDay(zone).toInstant().toEpochMilli()

/** Only unambiguous stops are eligible. Multiple products share a stop ID in PitStop and Fuelio. */
private class Stops(fills: List<Fill>) {
    private val byStop = fills.filter { it.stop.isNotBlank() }.groupBy { it.stop }
    private val byVisit = fills.groupBy { it.date to it.km }

    fun lines(full: Fill): List<Fill>? {
        val rows = byVisit[full.date to full.km] ?: return null
        if (rows.size == 1 && full.stop.isBlank()) return rows
        val linked = byStop[full.stop] ?: return null
        return rows.takeIf {
            linked.size == rows.size &&
                rows.all { it.stop == full.stop } &&
                rows.count { it.full } == 1
        }
    }
}

private class Cycle(
    val interval: Interval,
    val percent: Int,
    val earliest: Long,
    val after: Long,
    val before: Long,
    val latest: Long,
) {
    var trips = 0
    var km = 0.0
    var ms = 0L
    var dpfKm = 0.0
    var regenerations = 0
    val distances = mutableListOf<Double>()
    val coolant = TimeMean()
    val exhaust = TimeMean()

    fun contains(session: Session, firstOdo: Double?, lastOdo: Double?): Boolean {
        val drive = session.drive
        if (drive.start < earliest || drive.end > latest) return false
        val lo = interval.start!!.km
        val hi = interval.end.km
        if (firstOdo != null && firstOdo < lo || lastOdo != null && lastOdo > hi) return false
        // Date-only imports: require odometer evidence at an uncertain boundary.
        if (drive.start < after && (firstOdo == null || firstOdo <= lo)) return false
        if (drive.end > before && (lastOdo == null || lastOdo >= hi)) return false
        return true
    }

    fun record(session: Session) {
        val distance = session.km ?: return
        if (distance <= 0 || km + distance > interval.distance * 1.1 + .2) return
        val drive = session.drive
        trips++
        ms += drive.end - drive.start
        dpfKm += session.dpfObservedKm
        coolant.add(session.coolant)
        exhaust.add(session.exhaust)
        regenerations += session.resets.size
        for (reset in session.resets) {
            // A reset is observable even when part of its interval preceded this fuel purchase.
            val inside = reset.odometer?.minus(interval.start!!.km) ?: km
            if (inside >= reset.intervalKm) distances += reset.intervalKm
        }
        km += distance
    }

    /** Similar usage only. Choose one shared speed and trip-length band with broad OBD coverage. */
    fun usage(): Pair<Int, Int>? {
        if (trips < 2 || km < interval.distance * .6) return null
        return (km * 3_600_000 / ms / 10).toInt() to (km / trips / 10).toInt()
    }
}

private fun List<Cycle>.groups() =
    groupBy(Cycle::percent).toSortedMap().map { (percent, cycles) ->
        val distance = cycles.sumOf { it.interval.distance }
        val volume = cycles.sumOf { it.interval.volume }
        val km = cycles.sumOf { it.km }
        val ms = cycles.sumOf { it.ms }
        val trips = cycles.sumOf { it.trips }
        val coolant = TimeMean()
        val exhaust = TimeMean()
        for (cycle in cycles) {
            coolant.add(cycle.coolant)
            exhaust.add(cycle.exhaust)
        }
        val resets = cycles.flatMap { it.distances }
        HvoGroup(
            percent.toDouble(),
            cycles.size,
            distance,
            volume,
            volume * 100 / distance,
            if (ms > 0) km * 3_600_000 / ms else null,
            coolant.value,
            exhaust.value,
            resets.takeIf { it.isNotEmpty() }?.median(),
            cycles.sumOf { it.regenerations },
            km,
            if (trips > 0) km / trips else null,
            cycles.sumOf { it.dpfKm },
        )
    }

internal fun hvoLab(
    intervals: List<Interval>,
    fills: List<Fill>,
    motor: List<Session>,
    zone: ZoneId,
): HvoLab {
    if (intervals.isEmpty()) return HvoLab(emptyList(), 0, 0)
    val stops = Stops(fills)
    val cycles =
        intervals
            .mapNotNull { interval ->
                val first = interval.start ?: return@mapNotNull null
                val opening = stops.lines(first) ?: return@mapNotNull null
                val closing = stops.lines(interval.end) ?: return@mapNotNull null
                // Other visits change the mix. Closing volume measures quantity burned.
                if (abs(closing.sumOf { it.liters } - interval.volume) > .00001)
                    return@mapNotNull null
                val percent = opening.share() ?: return@mapNotNull null
                Cycle(
                    interval,
                    percent,
                    opening.maxOf { it.earliestTime(zone) },
                    opening.maxOf { it.latestTime(zone) },
                    closing.minOf { it.earliestTime(zone) },
                    closing.minOf { it.latestTime(zone) },
                )
            }
            .sortedBy { it.earliest }

    var next = 0
    var end = 0L
    val active = mutableListOf<Cycle>()
    for (session in motor) {
        val drive = session.drive
        if (
            !session.continuous ||
                session.gpsDistance ||
                drive.start < end ||
                (session.km ?: 0.0) <= 0
        )
            continue
        while (next < cycles.size && cycles[next].earliest <= drive.start) {
            active.add(cycles[next++])
        }
        active.removeAll { it.latest <= drive.start }
        if (active.isEmpty()) continue
        val first = drive.samples.firstNotNullOfOrNull { it.odometer }
        val last = drive.samples.lastOrNull { it.odometer != null }?.odometer
        if (first != null && last != null && last < first) continue
        val cycle = active.singleOrNull { it.contains(session, first, last) } ?: continue
        cycle.record(session)
        end = drive.end
    }

    val matched =
        cycles
            .groupBy { it.usage() }
            .filterKeys { it != null }
            .values
            .map { band ->
                band
                    .groupBy { it.percent }
                    .values
                    .filter { it.size >= 2 }
                    .takeIf { it.size >= 2 }
                    ?.flatten()
                    .orEmpty()
            }
            .maxByOrNull { it.size }
            .orEmpty()
    return HvoLab(cycles.groups(), intervals.size - cycles.size, intervals.size, matched.groups())
}
