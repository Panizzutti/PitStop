package io.github.panizzutti.pitstop.insights

import io.github.panizzutti.pitstop.data.*
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Saved samples can be irregular. Never extrapolate a PID across a gap in the recording. */
internal class TimeMean {
    private var total = 0.0
    var ms = 0L
        private set

    val value
        get() = if (ms > 0) total / ms else null

    fun add(a: Double?, b: Double?, duration: Long) {
        if (a == null || b == null || duration <= 0) return
        total += (a + b) * .5 * duration
        ms += duration
    }

    fun add(other: TimeMean) {
        total += other.total
        ms += other.ms
    }
}

internal class Session(
    val drive: Drive,
    val linkedGps: Drive?,
    val km: Double?,
    val liters: Double?,
    val source: FuelSource,
    val continuous: Boolean,
    val gpsDistance: Boolean,
    val warmCoolant: Double?,
    val warmVoltage: Double?,
    val coolant: TimeMean,
    val exhaust: TimeMean,
    val resets: List<Reset>,
    val dpfObserved: Boolean,
    val dpfObservedKm: Double,
) {
    val averageKph = km?.takeIf { continuous }?.let { it * 3_600_000 / (drive.end - drive.start) }
    val l100 = if (km != null && km > 0 && liters != null && liters > 0) liters * 100 / km else null
    val measuredL100 = l100?.takeIf {
        continuous && (source == FuelSource.FLOW || source == FuelSource.COUNTER)
    }
}

/** Recover pre-integrator recordings from adjacent snapshots only. */
private fun segment(a: Reading, b: Reading): Motion? {
    val ms = b.at - a.at
    val hours = ms / 3_600_000.0
    val prev = a.motion
    val next = b.motion
    if (prev != null && next != null) {
        // The first point can be the end of the previous chunk, not a fresh zero.
        val d = next - prev
        if (d.km == 0.0 && d.liters == 0.0 && a.speed == null && a.odometer == null) return null
        return d.takeIf {
            d.km in 0.0..(300 * hours + .12) && d.meteredKm in 0.0..(d.km + .00001) && d.liters >= 0
        }
    }
    if (ms > 45_000) return null
    val startSpeed = a.speed
    val endSpeed = b.speed
    val startKm = a.odometer
    val endKm = b.odometer
    val km =
        when {
            startSpeed != null && endSpeed != null -> (startSpeed + endSpeed) * .5 * hours
            startKm != null && endKm != null ->
                (endKm - startKm).takeIf { it in 0.0..(260 * hours + .11) }
            else -> null
        } ?: return null
    val startRate = a.rate ?: return Motion(km)
    val endRate = b.rate ?: return Motion(km)
    return Motion(km, km, (startRate + endRate) * .5 * hours)
}

/** GPS fallback clipped at OBD boundaries. A simultaneous recording never adds to OBD distance. */
private fun Drive.overlapKm(startAt: Long, endAt: Long): Pair<Double, Long>? {
    var km = 0.0
    var ms = 0L
    for (i in 1 until samples.size) {
        val a = samples[i - 1]
        val b = samples[i]
        if (a.at >= endAt) break
        val overlap = min(b.at, endAt) - max(a.at, startAt)
        if (overlap <= 0 || b.at - a.at > 45_000) continue
        val d = segment(a, b) ?: continue
        km += d.km * overlap / (b.at - a.at)
        ms += overlap
    }
    return if (km > 0) km to ms else null
}

/** Reject rollback and counters covering only a small portion of this recording. */
private fun Drive.counter(distance: Double?): Lifetime? {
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

/** Endpoint distance can bridge gaps, even though no flow may be assumed inside the gap. */
private fun Drive.odometerKm(): Double? {
    val first = samples.first().odometer ?: return null
    val last = samples.last().odometer ?: return null
    val km = last - first
    if (km <= 0 || km > (end - start) / 3_600_000.0 * 300 + .12) return null
    var previous = first
    for (sample in samples) {
        val value = sample.odometer ?: continue
        if (value < previous) return null
        previous = value
    }
    return km
}

internal fun analyze(drive: Drive, model: Double?, linkedGps: Drive?): Session {
    val coolant = TimeMean()
    val exhaust = TimeMean()
    val laterCoolant = TimeMean()
    val laterVoltage = TimeMean()
    var total = Motion()
    var observedMs = 0L
    var dpfKm = 0.0
    var dpfObserved = false
    val samples = drive.samples
    var lastDpf = samples.first().takeIf { it.counterKm != null }?.at
    for (i in 1 until samples.size) {
        val a = samples[i - 1]
        val b = samples[i]
        val ms = b.at - a.at
        val d = segment(a, b)
        if (d != null) {
            observedMs += ms
            total += d
        }
        if (b.counterKm != null) {
            if (lastDpf != null && b.at - lastDpf <= 45_000) {
                dpfObserved = true
                if (a.at == lastDpf) dpfKm += d?.km ?: 0.0
            }
            lastDpf = b.at
        }
        if (ms > 45_000) continue
        coolant.add(a.coolant, b.coolant, ms)
        exhaust.add(a.filter?.inletC, b.filter?.inletC, ms)
        // Standardize the observation window without assuming a target operating temperature.
        if (a.at - drive.start >= 300_000 && ((d?.km ?: 0.0) > 0 || (a.rpm ?: 0.0) > 0)) {
            laterCoolant.add(a.coolant, b.coolant, ms)
            laterVoltage.add(a.volts, b.volts, ms)
        }
    }

    val endpoint =
        if (observedMs < drive.end - drive.start) drive.odometerKm()?.takeIf { it >= total.km }
        else null
    val distance = endpoint ?: total.km.takeIf { observedMs > 0 }
    val counter = drive.counter(distance)
    val gps =
        if (counter == null && distance == null) linkedGps?.overlapKm(drive.start, drive.end)
        else null
    val km = counter?.km ?: distance ?: gps?.first
    val continuous =
        endpoint != null ||
            counter != null ||
            (gps?.second ?: observedMs) >= (drive.end - drive.start) * .9
    // Float cancellation is possible when subtracting cumulative snapshots.
    val metered = if (total.km - total.meteredKm < .00001) total.km else total.meteredKm
    val used = Motion(km ?: 0.0, metered, total.liters).used(model)
    val source =
        when {
            counter != null -> FuelSource.COUNTER
            used == null -> FuelSource.UNKNOWN
            !used.estimated -> FuelSource.FLOW
            metered > 0 || total.liters > 0 -> FuelSource.HYBRID
            else -> FuelSource.MODEL
        }
    return Session(
        drive,
        linkedGps,
        km,
        counter?.liters ?: used?.liters,
        source,
        continuous,
        gps != null || (drive.source == "GPS" && km != null),
        laterCoolant.value?.takeIf { laterCoolant.ms >= 60_000 },
        laterVoltage.value?.takeIf { laterVoltage.ms >= 60_000 },
        coolant,
        exhaust,
        if (dpfObserved) resets(drive) else emptyList(),
        dpfObserved,
        min(dpfKm, km ?: 0.0),
    )
}
