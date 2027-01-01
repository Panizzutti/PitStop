package io.github.panizzutti.pitstop.insights

import io.github.panizzutti.pitstop.data.*
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.max

/** Read-only projections of recorded data. All quantities are SI, timestamps epoch milliseconds. */
internal data class Insights(
    val trips: List<TripReport>,
    val trends: List<Trend>,
    val dpf: DpfForecast?,
    val hvo: HvoLab,
)

internal data class TripReport(
    val drive: Drive,
    val km: Double?,
    val liters: Double?,
    val l100: Double?,
    val fuelSource: FuelSource,
    val averageKph: Double?,
    val baselineL100: Double?,
    val comparisonCount: Int,
    val changePercent: Double?,
    val regenerations: Int,
    val dpfObserved: Boolean,
    val linkedGps: Drive? = null,
    /** Distance taken from a saved GPS track, independently of the source of the fuel estimate. */
    val gpsDistance: Boolean = false,
    /** No end-to-end distance and less than 90% temporal coverage by usable segments. */
    val partial: Boolean = false,
) {
    val kmPerLiter: Double?
        get() = l100?.let { 100 / it }
}

internal enum class Metric {
    CONSUMPTION,
    COOLANT,
    VOLTAGE,
}

internal data class Trend(
    val metric: Metric,
    val recent: Double,
    val usual: Double,
    val samples: Int,
    val notable: Boolean,
)

internal enum class DpfBasis {
    HISTORY,
    ECU,
    NONE,
}

internal data class DpfForecast(
    val at: Long,
    val sinceKm: Double,
    val intervalKm: Double?,
    val remainingKm: Double?,
    val basis: DpfBasis,
    val intervals: Int,
    val running: Boolean,
)

internal data class HvoLab(
    val groups: List<HvoGroup>,
    val skipped: Int,
    val cycles: Int,
    val comparableGroups: List<HvoGroup> = emptyList(),
)

/** Percentage bought at the opening stop. Tank contents and fuel already present are unknown. */
internal data class HvoGroup(
    val hvoPercent: Double,
    val cycles: Int,
    val km: Double,
    val liters: Double,
    val l100: Double,
    val averageKph: Double?,
    val coolantC: Double?,
    val exhaustC: Double?,
    val regenerationKm: Double?,
    val regenerations: Int,
    val observedKm: Double,
    val meanTripKm: Double?,
    val dpfObservedKm: Double,
)

internal fun insights(
    car: Vehicle,
    summary: Summary,
    tank: Int = 1,
    zone: ZoneId = ZoneId.systemDefault(),
): Insights {
    val fills = summary.fills.filter { it.car == car.id && it.measure == "L" }
    val cycles = summary.cycles.filter { it.end.car == car.id && it.end.tank == tank }
    val records =
        summary.records.filter { it.car == car.id && it.source != "ODO" }.sortedBy { it.start }
    val (gps, obd) = records.partition { it.source == "GPS" }
    val (links, paired) = pairGps(obd, gps)

    // Only earlier completed tanks may inform a trip, even when looking at an old log.
    val singleTank = fills.all { it.tank == tank }
    val history = if (singleTank) learn(cycles, tank, car.seedL100) else emptyList()
    var model = car.seedL100.takeIf { singleTank }
    var next = 0
    var unlock = history.firstOrNull()?.cycle?.end?.latestTime(zone)
    val sessions = buildList {
        for (drive in records) {
            if (drive.id in paired || drive.samples.size < 2) continue
            while (unlock != null && unlock <= drive.start) {
                model = history[next++].updatedL100
                unlock = history.getOrNull(next)?.cycle?.end?.latestTime(zone)
            }
            add(analyze(drive, model, links[drive.id]))
        }
    }
    val motor = sessions.filter { it.drive.source != "GPS" }
    return Insights(
        trips = sessions.mapIndexed { i, session -> session.report(sessions, i) }.asReversed(),
        trends = trends(motor),
        dpf = forecast(obd.maxByOrNull { it.end }, motor),
        // The ECU does not identify which tank powered a dual-fuel journey.
        hvo =
            hvoLab(
                cycles,
                fills.filter { it.tank == tank },
                if (singleTank) motor else emptyList(),
                zone,
            ),
    )
}

/** A date-only purchase is known to have happened by the following local midnight. */
internal fun Fill.latestTime(zone: ZoneId): Long =
    at ?: LocalDate.parse(date).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

/** Link the best matching track. Keep the original replay when OBD covered only part of it. */
private fun pairGps(obd: List<Drive>, gps: List<Drive>): Pair<Map<String, Drive>, Set<String>> {
    val active = mutableListOf<Drive>()
    val covered = mutableMapOf<String, Long>()
    val until = mutableMapOf<String, Long>()
    val links = mutableMapOf<String, Drive>()
    var next = 0
    for (drive in obd) {
        if (drive.end == drive.start) continue
        while (next < gps.size && gps[next].start < drive.end) active.add(gps[next++])
        active.removeAll { it.end <= drive.start }
        var best = 0L
        for (track in active) {
            val overlap = minOf(track.end, drive.end) - maxOf(track.start, drive.start)
            if (overlap <= 0) continue
            // OBD sessions are ordered by start. Measure their union to avoid double counting.
            val from = maxOf(drive.start, until[track.id] ?: track.start)
            val to = minOf(track.end, drive.end)
            if (to > from) {
                until[track.id] = to
                covered[track.id] = (covered[track.id] ?: 0L) + (to - from)
            }
            if (overlap > best) {
                links[drive.id] = track
                best = overlap
            }
        }
    }
    // Allow a little start/stop skew when connecting an adapter.
    val paired = mutableSetOf<String>()
    var linkedEnd = 0L
    // At equal start time inspect the longest trace first. A shorter copy contained
    // in the linked track must not appear as a second journey.
    for (track in gps.sortedWith(compareBy<Drive> { it.start }.thenByDescending { it.end })) {
        val overlap = covered[track.id] ?: continue
        if (track.end <= linkedEnd || overlap >= (track.end - track.start) * .8) {
            paired += track.id
            linkedEnd = max(linkedEnd, track.end)
        }
    }
    return links to paired
}

internal fun List<Double>.median(): Double {
    val sorted = sorted()
    return (sorted[(size - 1) / 2] + sorted[size / 2]) * .5
}

// Similar use is a proxy only. Timing, weather, traffic, elevation and road identity are unknown.
// Cap the search so replaying the entire history never runs an unbounded pairwise comparison.
private fun Session.similar(other: Session): Boolean {
    val distance = km ?: return false
    val speed = averageKph ?: return false
    val otherKm = other.km ?: return false
    val otherSpeed = other.averageKph ?: return false
    return otherKm >= 5 &&
        distance >= 5 &&
        abs(distance - otherKm) <= max(2.0, distance * .3) &&
        abs(speed - otherSpeed) <= max(8.0, speed * .25)
}

private fun Session.report(all: List<Session>, index: Int): TripReport {
    val peers =
        if (measuredL100 == null) emptyList()
        else
            (index - 1 downTo max(0, index - 100))
                .asSequence()
                .map { all[it] }
                .filter { it.drive.end <= drive.start && similar(it) }
                .mapNotNull { it.measuredL100 }
                .take(20)
                .toList()
    val baseline = peers.takeIf { it.size >= 3 }?.median()
    return TripReport(
        drive,
        km,
        liters,
        l100,
        source,
        averageKph,
        baseline,
        peers.size,
        baseline?.let { (l100!! / it - 1) * 100 },
        resets.size,
        dpfObserved,
        linkedGps,
        gpsDistance,
        partial = !continuous,
    )
}

/** Compare three recent journeys with earlier, similar journeys. Display thresholds only. */
private fun trends(motor: List<Session>): List<Trend> {
    val recent = motor.takeLast(100).asReversed().filter { it.continuous }
    val anchor =
        recent.firstOrNull { (it.km ?: 0.0) >= 5 && it.averageKph != null } ?: return emptyList()
    val similar = recent.filter { anchor.similar(it) }
    return Metric.entries.mapNotNull { metric ->
        val values =
            similar
                .mapNotNull {
                    when (metric) {
                        Metric.CONSUMPTION -> it.measuredL100
                        Metric.COOLANT -> it.warmCoolant
                        Metric.VOLTAGE -> it.warmVoltage
                    }
                }
                .take(23)
        if (values.size < 8) return@mapNotNull null
        val latest = values.take(3)
        val earlier = values.drop(3)
        val current = latest.median()
        val usual = earlier.median()
        val mad = earlier.map { abs(it - usual) }.median()
        val floor =
            when (metric) {
                Metric.CONSUMPTION -> max(.5, usual * .1)
                Metric.COOLANT -> 5.0
                Metric.VOLTAGE -> .4
            }
        val step = max(floor, mad * 3)
        val sustained = latest.all { it >= usual + step } || latest.all { it <= usual - step }
        Trend(metric, current, usual, values.size, sustained)
    }
}
