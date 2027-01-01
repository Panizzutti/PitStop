package io.github.panizzutti.pitstop.stops

import io.github.panizzutti.pitstop.data.Motion
import io.github.panizzutti.pitstop.data.Reading
import io.github.panizzutti.pitstop.journal.TracePoint

/** Use only short, accurate GPS segments and ignore stationary jitter. This object stays in RAM. */
class GpsTrip {
    private var last: Fix? = null
    val lastAt: Long?
        get() = last?.at

    var km = 0.0
        private set

    // A few GPS providers omit velocity. Only use the latest accepted short displacement,
    // never a jump across a break, a repeated coordinate or a previous trip's speed.
    var inferredKph: Double? = null
        private set

    fun push(point: Fix): Double {
        inferredKph = null
        if (
            point.accuracy !in .1f..30f ||
                point.lat !in -90.0..90.0 ||
                point.lon !in -180.0..180.0 ||
                point.speed?.let { it !in 0f..72f } == true
        )
            return km
        val prev = last
        if (prev == null) {
            last = point
            return km
        }
        val ms = point.at - prev.at
        if (ms <= 0) return km
        if (ms > 30_000L) {
            last = point
            return km
        }
        if (ms < 1_000L) return km
        val distance = meters(point.lat, point.lon, prev.lat, prev.lon)
        val speed = distance * 1000 / ms
        if (speed > 72) return km
        // Some providers keep emitting a stale velocity while reporting the same
        // position. Don't publish that as the vehicle's live speed.
        if (distance < 1.0 && (point.speed ?: 0f) >= 1.6f) return km
        if ((point.speed ?: speed.toFloat()) < 1.6f || speed < 1.0) {
            last = point
            return km
        }
        if (distance < maxOf(4.0, (prev.accuracy + point.accuracy) * .45)) return km
        if (ms <= 12_000 && point.speed == null && distance > prev.accuracy + point.accuracy)
            inferredKph = speed * 3.6
        km += distance / 1000
        last = point
        return km
    }
}

/**
 * Preserve the start and end of moving sections without saving idle readings or coordinates. A
 * later fill or odometer correction can fall inside an idle gap.
 */
class GpsRecorder {
    private val trip = GpsTrip()
    internal var keepRoute = false
    private var accepted: Fix? = null
    private var lastMovingAt: Long? = null
    private val trace = ArrayDeque<TracePoint>()
    // A small in-memory tail covers the delay between fixes and the next database write.
    // Only cumulative distances go to the dashboard. Do not retain coordinates here.
    private val recent = ArrayDeque<Reading>()

    internal fun recentMotion(): List<Reading> = recent.toList()

    internal fun drain(until: Long): List<TracePoint> = buildList {
        while (trace.isNotEmpty() && trace.first().at <= until) add(trace.removeFirst())
    }

    private fun addPosition(fix: Fix, before: Double, next: Double) {
        if (!keepRoute || trip.lastAt != fix.at || fix.at == (accepted?.at)) return
        val prev = accepted
        accepted = fix
        if (next <= before || prev == null) return
        // Every jump across a GPS outage or stop starts a new section; don't draw a phantom road.
        if (lastMovingAt != prev.at) trace.addLast(TracePoint(prev.at, prev.lat, prev.lon, true))
        trace.addLast(TracePoint(fix.at, fix.lat, fix.lon))
        lastMovingAt = fix.at
    }

    val km
        get() = trip.km

    val lastAcceptedAt
        get() = trip.lastAt

    val inferredKph
        get() = trip.inferredKph

    private var start: Reading? = null
    private var end: Reading? = null
    private var savedAt = 0L

    private fun flush(): List<Reading> {
        val point = end ?: return emptyList()
        val batch = listOfNotNull(start, point)
        savedAt = point.at
        start = null
        end = null
        return batch
    }

    fun finish() = flush()

    fun push(fix: Fix): List<Reading> {
        val previous = trip.lastAt
        val before = km
        val next = trip.push(fix)
        addPosition(fix, before, next)
        if (previous == null) return emptyList()
        if (next == before) {
            // Save the last moving fix, never stretch it across a stop or loss of signal.
            return if (end != null && fix.at - end!!.at >= 15_000) flush() else emptyList()
        }
        if (recent.lastOrNull()?.at != previous)
            recent.addLast(Reading(previous, motion = Motion(before)))
        recent.addLast(Reading(fix.at, motion = Motion(next)))
        while (recent.size > 2 && (recent.first().at < fix.at - 60_000 || recent.size > 90)) recent
            .removeFirst()
        val tail = if (end != null && previous - end!!.at >= 15_000) flush() else emptyList()
        if (end == null && (savedAt == 0L || previous - savedAt >= 15_000))
            start = Reading(previous, motion = Motion(before))
        end = Reading(fix.at, motion = Motion(next))
        val anchor = start?.at ?: savedAt
        if (fix.at - anchor >= 15_000) return tail + flush()
        return tail
    }
}
