package io.github.panizzutti.pitstop.data

import java.time.*
import kotlin.math.*

/** Reject rollback and counters covering only a small portion of this recording. */
internal fun Drive.counter(distance: Double?): Lifetime? {
    val startPoint = samples.firstOrNull { it.lifetime != null } ?: return null
    val endPoint = samples.last { it.lifetime != null }
    if (
        endPoint.at - startPoint.at < (end - start) * .9 ||
            startPoint.at - start > 30_000 ||
            end - endPoint.at > 30_000
    )
        return null
    val first = startPoint.lifetime!!
    var last = first
    for (sample in samples) {
        val c = sample.lifetime ?: continue
        if (c.km < last.km || c.liters < last.liters) return null
        last = c
    }
    val km = last.km - first.km
    val liters = last.liters - first.liters
    if (km <= 0 || liters <= 0 || km > (endPoint.at - startPoint.at) / 3_600_000.0 * 300 + .12)
        return null
    if (distance != null && abs(km - distance) > max(.2, km * .06)) return null
    return Lifetime(km, liters)
}

/** Amounts consumed on recorded stretches, independent of the last full tank. */
internal data class Burn(
    val liters: Double? = null,
    val km: Double = 0.0,
    val estimated: Boolean = false,
    val partial: Boolean = false,
    val measuredL: Double = 0.0,
    val estimatedKm: Double = 0.0,
)

internal data class TripTotals(val trip: Burn = Burn(), val today: Burn = Burn())

internal data class CurrentRecording(
    val startedAt: Long,
    val obd: Drive? = null,
    val latest: Reading? = null,
    val gps: List<Reading> = emptyList(),
    val extraLiters: Double = 0.0,
)

internal fun Motion.burn(rate: Double?, allowZero: Boolean = false): Burn {
    val missing = (km - meteredKm).coerceAtLeast(0.0).takeIf { it > .00001 } ?: 0.0
    val known = liters.takeIf { it > 0 || meteredKm > 0 || allowZero }
    val forecast = rate?.takeIf { it in .01..1000.0 }
    val partial = missing > 0 && forecast == null
    val estimate = missing > 0 && forecast != null
    return Burn(
        if (estimate) liters + missing * forecast / 100 else known,
        km,
        estimate,
        partial,
        liters,
        missing,
    )
}

private fun Drive.fuelSegments(tracks: List<Drive>, midnight: Long): List<Segment> {
    val intervals = RecordedMotion(this, tracks)
    val gps = source == "GPS"
    val result = mutableListOf<Segment>()
    var distance = 0.0
    var metered = 0.0
    var observed = 0L
    for (i in 1 until samples.size) {
        val a = samples[i - 1]
        val b = samples[i]
        val dt = b.at - a.at
        if (dt <= 0) continue
        var motion = intervals.saved(a, b)
        // The live integrator keeps flow without a speed PID out of the distance model.
        // For a consumption total that fuel counts too, including time spent idling.
        if (
            !gps &&
                dt <= 20_000 &&
                (motion?.km ?: 0.0) == 0.0 &&
                (motion?.liters ?: 0.0) == 0.0 &&
                (a.speed == null || b.speed == null) &&
                (a.odometer == null || b.odometer == null)
        ) {
            flowLiters(a, b, dt / 3_600_000.0)?.let { motion = Motion(liters = it) }
        }
        val part = motion ?: continue
        distance += part.km
        metered += part.meteredKm
        observed += dt
        if (part.km > 0 || part.liters > 0) result += Segment(a.at, b.at, part, gps)
    }
    // A validated lifetime delta can cover an entire recorded trip without a flow PID.
    // Avoid spreading a counter across midnight when actual flow samples exist.
    if (
        !gps &&
            (distance - metered > .00001 || result.isEmpty() || observed < end - start) &&
            !(start < midnight && end > midnight && result.any { it.amount.liters > 0 })
    ) {
        val verified = counter(distance.takeIf { observed >= (end - start) * .9 && it > 0 })
        if (verified != null)
            return listOf(
                Segment(start, end, Motion(verified.km, verified.km, verified.liters), false)
            )
    }
    return result
}

/**
 * Connected GPS and ECU recordings form one trip, including the shared boundary sample of a
 * recording split for storage. Separate trips are never merged by a time heuristic.
 */
private fun List<Drive>.lastTripStart(): Long? {
    val sorted = sortedByDescending { it.end }
    var start = sorted.firstOrNull()?.start ?: return null
    for (drive in sorted) {
        if (drive.end < start) break
        start = min(start, drive.start)
    }
    return start
}

/**
 * Only the selected vehicle's records are passed in. Compute both figures from the same ordered
 * timeline so a concurrent GPS trip can only fill gaps left by the ECU.
 */
internal fun Summary.tripTotals(
    now: Long,
    rate: Double?,
    current: CurrentRecording? = null,
    zone: ZoneId = ZoneId.systemDefault(),
): TripTotals {
    val midnight =
        Instant.ofEpochMilli(now)
            .atZone(zone)
            .toLocalDate()
            .atStartOfDay(zone)
            .toInstant()
            .toEpochMilli()
    val recorded = records.filter {
        it.source != "ODO" && it.samples.isNotEmpty() && it.start <= now
    }
    val start = current?.startedAt ?: recorded.lastTripStart() ?: return TripTotals()
    val since = min(start, midnight)
    val active = current?.obd
    val drives = recorded.filter { it.end > since && it.id != active?.id }.toMutableList()
    if (active != null && active.samples.isNotEmpty()) {
        val last = current.latest?.takeIf { it.at > active.end && it.at <= now }
        drives += if (last == null) active else active.copy(samples = active.samples + last)
    }
    if (current != null && current.gps.size >= 2)
        drives += Drive("live-gps", "live", "GPS", current.gps)
    val gps = drives.filter { it.source == "GPS" }
    val spans =
        drives
            .asSequence()
            .filter { it.start <= now && it.end > since }
            .map {
                if (it.end <= now) it
                else it.copy(samples = it.samples.takeWhile { p -> p.at <= now })
            }
            .flatMap { it.fuelSegments(gps, midnight) }
            .filter { it.until > since }
            .sortedBy { it.from }
            .toList()
    val amount = coverage(spans, start)
    val point = current?.latest
    val fallback = point?.motion?.let { it.copy(liters = it.liters + current.extraLiters) }
    val trip = if (amount == Motion() && fallback != null) fallback else amount
    // Include a first live measurement before the recorder has stored its initial pair.
    // A midnight split always uses clipped intervals, never the whole trip since ignition.
    val today =
        if (start >= midnight && amount == Motion() && fallback != null)
            coverage(spans, midnight) + trip
        else coverage(spans, midnight)
    val zero = point?.rate != null
    return TripTotals(trip.burn(rate, zero), today.burn(rate, zero && start >= midnight))
}
