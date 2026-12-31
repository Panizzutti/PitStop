package io.github.panizzutti.pitstop.insights

import io.github.panizzutti.pitstop.data.Drive
import io.github.panizzutti.pitstop.data.Reading
import kotlin.math.abs

internal data class Reset(val at: Long, val odometer: Double?, val intervalKm: Double)

internal val Reading.counterKm
    get() = filter?.sinceKm?.takeIf { it >= 0 && it < 4096 }

private fun plausibleRise(deltaKm: Double, ms: Long) = deltaKm in 0.0..(ms * 300 / 3_600_000.0 + 1)

/**
 * Count only directly observed counter resets, within one continuous recording. A change between
 * two trips could conceal multiple events. A command request, hot exhaust or soot drop alone cannot
 * identify an event. Confirm past the lifetime of the cached ECU sample.
 */
internal fun resets(drive: Drive): List<Reset> = buildList {
    var previous: Reading? = null
    var steady = false
    var pending: Reset? = null
    for (sample in drive.samples) {
        val km = sample.counterKm ?: continue
        val prev = previous
        previous = sample
        if (prev == null || sample.at - prev.at > 45_000) {
            steady = false
            pending = null
            continue
        }
        val last = prev.counterKm!!
        val consistent = plausibleRise(km - last, sample.at - prev.at)
        val event = pending
        if (event != null) {
            if (!consistent) pending = null
            else if (sample.at - event.at >= 30_000) {
                add(event)
                pending = null
            }
        }
        val prior = lastOrNull()
        if (
            steady &&
                last >= 10 &&
                km <= 4 &&
                last - km >= 8 &&
                (prior == null || plausibleRise(last, sample.at - prior.at))
        ) {
            pending = Reset(sample.at, sample.odometer, last)
        }
        steady = consistent
    }
}

internal fun forecast(latest: Drive?, sessions: List<Session>): DpfForecast? {
    if (latest == null) return null
    val recent = latest.samples.asReversed().takeWhile { latest.end - it.at <= 75_000 }
    val point =
        recent.firstOrNull { it.counterKm != null && latest.end - it.at <= 45_000 } ?: return null
    val since = point.counterKm!!
    val running =
        recent
            .takeWhile { latest.end - it.at <= 30_000 }
            .firstNotNullOfOrNull { it.filter?.running } == true
    val ecu =
        recent.firstNotNullOfOrNull { it.filter?.mean10Km }?.takeIf { it in 10.0..<4096.0 }
            ?: recent.firstNotNullOfOrNull { it.filter?.averageKm }?.takeIf { it in 10.0..<4096.0 }
    val observations =
        sessions
            .asReversed()
            .asSequence()
            .flatMap { it.resets.asReversed().asSequence() }
            .distinctBy { it.at }
            .map { it.intervalKm }
            .take(5)
            .toList()

    // A broad spread or competing estimates make a countdown misleading. These tolerances
    // govern data presentation only and do not define a normal regeneration interval.
    val history = observations.takeIf { it.size >= 3 }?.median()
    val inconsistent =
        history != null &&
            (observations.any { abs(it - history) > history * .35 } ||
                ecu != null && abs(ecu - history) > history * .35)
    val basis =
        when {
            inconsistent -> DpfBasis.NONE
            history != null -> DpfBasis.HISTORY
            ecu != null -> DpfBasis.ECU
            else -> DpfBasis.NONE
        }
    val interval =
        when (basis) {
            DpfBasis.HISTORY -> history
            DpfBasis.ECU -> ecu
            DpfBasis.NONE -> null
        }
    val unconfirmed =
        recent.any { (it.counterKm ?: 0.0) > since + 1 } &&
            sessions
                .lastOrNull { it.drive.id == latest.id }
                ?.resets
                ?.lastOrNull()
                ?.let { point.at - it.at in 0..75_000 } != true
    val jump = recent.any { previous ->
        val before = previous.counterKm
        before != null && since > before && !plausibleRise(since - before, point.at - previous.at)
    }
    val remaining = interval?.minus(since)?.takeIf { it > 0 && !running && !unconfirmed && !jump }
    return DpfForecast(
        point.at,
        since,
        interval,
        remaining,
        basis,
        if (basis == DpfBasis.HISTORY) observations.size else 0,
        running,
    )
}
