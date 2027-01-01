package io.github.panizzutti.pitstop.journal

import io.github.panizzutti.pitstop.data.Reading
import kotlin.math.*

/** A sample is held only until the ordinary recording cadence expires. Never bridge signal gaps. */
internal fun List<Reading>.atTime(
    at: Long,
    moment: Boolean = false,
    gps: Boolean = false,
): Reading? {
    val hit = binarySearchBy(at) { it.at }
    // gpsSpeeds stores the interval average at the *end* of the interval. Inside
    // it, use that value only if there really is a measured span under the cursor.
    if (gps && hit < 0) {
        val next = -hit - 1
        if (next == 0) return null
        return getOrNull(next)?.takeIf {
            it.speed != null && it.at - this[next - 1].at in 1_000..30_000
        }
    }
    val i = if (hit >= 0) hit else -hit - 2
    val current = getOrNull(i) ?: return null
    if (at - current.at > (if (moment) 4_000L else 30_000L)) return null
    return current
}

internal fun gpsSpeeds(samples: List<Reading>) = samples.mapIndexed { i, p ->
    val previous = samples.getOrNull(i - 1)
    val speed =
        if (
            previous == null ||
                p.motion == null ||
                previous.motion == null ||
                p.at - previous.at !in 1000..30_000L
        )
            null
        else
            ((p.motion.km - previous.motion.km) * 3_600_000 / (p.at - previous.at)).takeIf {
                it in 0.0..260.0
            }
    p.copy(speed = speed)
}

/**
 * The unit of position is epoch milliseconds. Avoid interpolating across a tunnel, stop or outage.
 */
internal fun List<TracePoint>.position(at: Long): TracePoint? {
    val hit = binarySearchBy(at) { it.at }
    if (hit >= 0) return this[hit]
    val index = -hit - 1
    val a = getOrNull(index - 1) ?: return null
    val b = getOrNull(index) ?: return null
    if (b.start || b.at - a.at !in 1..30_000L) return null
    val f = (at - a.at).toDouble() / (b.at - a.at)
    return TracePoint(at, a.lat + (b.lat - a.lat) * f, a.lon + (b.lon - a.lon) * f)
}

internal fun List<TracePoint>.segments(): List<List<TracePoint>> {
    val lines = mutableListOf<MutableList<TracePoint>>()
    for (p in this) {
        val prev = lines.lastOrNull()?.lastOrNull()
        if (prev == null || p.start || p.at - prev.at !in 1..30_000L) lines.add(mutableListOf())
        lines.last().add(p)
    }
    return lines.filter { it.size >= 2 }
}
