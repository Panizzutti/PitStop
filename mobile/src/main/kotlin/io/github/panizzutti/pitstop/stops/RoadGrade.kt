package io.github.panizzutti.pitstop.stops

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Estimate a sustained road grade from accepted GPS distances. No coordinates or altitude stored on
 * disk.
 */
internal class RoadGrade {
    private data class Point(
        val at: Long,
        val meters: Double,
        val height: Double,
        val accuracy: Double,
    )

    private val fixes = ArrayDeque<Point>()

    fun update(at: Long, meters: Double, height: Double?, accuracy: Double?): Double? {
        if (
            height == null ||
                !height.isFinite() ||
                accuracy == null ||
                accuracy !in 0.1..10.0 ||
                !meters.isFinite()
        ) {
            fixes.clear()
            return null
        }
        fixes.lastOrNull()?.let { prev ->
            val gap = at - prev.at
            if (gap !in 1_000L..6_500L || meters - prev.meters < gap * .003) fixes.clear()
        }
        fixes.addLast(Point(at, meters, height, accuracy))
        while (at - fixes.first().at > 18_000 || fixes.size > 7) fixes.removeFirst()
        val first = fixes.first()
        val span = meters - first.meters
        if (fixes.size < 4 || span < 125) return null

        // Median of long-baseline slopes rejects isolated altitude spikes.
        val slopes = mutableListOf<Double>()
        for (i in fixes.indices) for (j in i + 1 until fixes.size) {
            val a = fixes[i]
            val b = fixes[j]
            val d = b.meters - a.meters
            if (d >= span * .45) slopes.add(100 * (b.height - a.height) / d)
        }
        if (slopes.size < 3) return null
        slopes.sort()
        val grade = slopes[slopes.size / 2]
        val uncertainty = 100 * hypot(accuracy, first.accuracy) / span
        if (abs(grade) !in maxOf(2.5, 1.3 * uncertainty)..18.0) return null
        if (slopes.count { abs(it - grade) <= 2.0 } * 3 < slopes.size * 2) return null
        val recent = fixes[fixes.size - 3]
        val change = height - recent.height
        if (change * grade <= 0 || abs(change) * 100 < abs(grade) * .35 * (meters - recent.meters))
            return null
        return grade
    }
}
