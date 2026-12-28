package io.github.panizzutti.pitstop.stops

import kotlin.math.*
import kotlinx.serialization.Serializable

private const val MINUTE = 60_000L
internal const val DAY_MS = 86_400_000L
internal const val MAX_AUTO = 90 * MINUTE
internal const val MAX_MANUAL = 120 * MINUTE
private const val RETAIN_DAYS = 90
private const val RETAIN_VISITS = 48

// A station visit, never a sequence of coordinates. The distance is relative to the
// listed station, rounded to 25 m. Times are durations in seconds, not arrival times.
@Serializable
data class Visit(
    val car: String,
    val site: String,
    val day: Long,
    val duration: Int,
    val photoDelay: Int,
    val offset: Int,
    val filled: Boolean,
)

internal fun List<Visit>.recent(car: String, now: Long) = filter {
    it.car == car && now / DAY_MS - it.day in 0L until RETAIN_DAYS
}
    .take(RETAIN_VISITS)

internal fun List<Visit>.remember(new: Visit, now: Long): List<Visit> {
    val counts = mutableMapOf<String, Int>()
    return (listOf(new) + this).filter {
        now / DAY_MS - it.day in 0L until RETAIN_DAYS &&
            counts.merge(it.car, 1, Int::plus)!! <= RETAIN_VISITS
    }
}

internal fun List<Int>.upperQuartile(): Int = sorted()[((size - 1) * .75).roundToInt()]

/** Learn a conservative upper duration. A single unusually long visit has bounded influence. */
internal data class Habits(
    val expected: Long = WINDOW,
    val dwell: Long = 20_000,
    val localCount: Int = 0,
    val learned: Int = 0,
    val offset: Int? = null,
    val misses: Int = 0,
) {
    companion object {
        fun from(visits: List<Visit>, site: String, previousFills: Int = 0): Habits {
            val here = visits.filter { it.site == site }.take(12)
            val success = here.filter { it.filled }
            val other = visits.filter { it.filled }.take(16)
            val sample = if (success.size >= 2) success else other
            val misses = here.takeWhile { !it.filled }.size
            // Use an upper quantile of comparable visits, giving late receipts extra
            // room. Shrink sparse samples toward the original 20-minute fallback.
            val expected =
                if (sample.isEmpty()) WINDOW
                else {
                    // A break after the receipt must not teach the same delay as a queue
                    // before filling. Include a buffer for late pictures and travel to the exit.
                    val timedPhotos = sample.count { it.photoDelay > 0 }
                    val durations = sample.map {
                        val span = max(it.duration, it.photoDelay)
                        if (timedPhotos < 2 || it.photoDelay == 0) span
                        else min(span, it.photoDelay + (it.photoDelay / 2).coerceIn(120, 600))
                    }
                    val centre = durations.sorted()[(durations.size - 1) / 2]
                    val typical = min(durations.upperQuartile(), centre * 2 + 60)
                    val safe = (typical * 1250L + MINUTE).coerceIn(3 * MINUTE, 60 * MINUTE)
                    val n = sample.size.coerceAtMost(4)
                    (safe * n + WINDOW * (4 - n)) / 4
                }
            val familiar = success.size + previousFills.coerceIn(0, 2)
            // Frequent non-fuel stops (lights, nearby parking) require a longer dwell.
            val wait =
                (20_000L - min(familiar, 3) * 4_000L + min(misses, 4) * 16_000L).coerceIn(
                    8_000,
                    90_000,
                )
            val offset = success.takeIf { it.size >= 2 }?.map { it.offset }?.upperQuartile()
            return Habits(expected, wait, success.size, sample.size, offset, misses)
        }
    }
}

internal fun Fix.usable() =
    lat in -90.0..90.0 &&
        lon in -180.0..180.0 &&
        accuracy in .1f..75f &&
        (speed == null || speed.isFinite() && speed >= 0)

internal data class Arrival(val at: Long, val timing: StopTiming)

/**
 * Recent location history is only held in memory. Motion and spread both matter: a slow drive past
 * a pump is different from a stationary phone with noisy GPS.
 */
internal class ArrivalDetector {
    private val fixes = mutableListOf<Fix>()
    private var site = ""
    private var suppressed: Station? = null
    private var farAt = 0L
    private var lastAt = 0L

    fun reset() {
        fixes.clear()
        site = ""
        suppressed = null
        farAt = 0L
        lastAt = 0L
    }

    fun suppress(station: Station?) {
        reset()
        suppressed = station
    }

    // Do not restart dwell every time two neighbouring pumps swap order
    // inside a single fix's accuracy circle. Retain all candidates for price matching.
    fun candidates(fix: Fix, nearby: List<Station>): List<Station> {
        if (fixes.isEmpty() || nearby.size < 2 || nearby.first().id == site) return nearby
        val known = nearby.firstOrNull { it.id == site } ?: return nearby
        val closest = nearby.first().distance(fix.lat, fix.lon)
        if (known.distance(fix.lat, fix.lon) > closest + fix.accuracy) return nearby
        return listOf(known) + nearby.filterNot { it.id == site }
    }

    fun observe(fix: Fix, nearby: List<Station>, habits: Habits): Arrival? {
        if (!fix.usable() || fix.at <= lastAt) return null
        lastAt = fix.at
        val recent = suppressed
        if (recent != null) {
            val away = recent.distance(fix.lat, fix.lon) > 160 + fix.accuracy
            if (!away) farAt = 0
            else if (farAt == 0L) farAt = fix.at
            else if (fix.at - farAt >= 6000L) {
                suppressed = null
                farAt = 0
            }
            if (suppressed != null) return null
        }
        val closest = nearby.firstOrNull()
        if (closest == null || (fix.speed ?: 0f) > 2.2f) {
            fixes.clear()
            return null
        }
        val origin = fixes.firstOrNull()
        if (
            closest.id != site ||
                origin != null &&
                    (fix.at - fixes.last().at > 90_000 ||
                        meters(origin.lat, origin.lon, fix.lat, fix.lon) >
                            (origin.accuracy + fix.accuracy).toDouble().coerceIn(18.0, 55.0))
        )
            fixes.clear()
        site = closest.id
        fixes.add(fix)
        if (fixes.size > 24) fixes.removeAt(0)
        if (fixes.size < 2) return null
        val first = fixes.first()
        val elapsed = fix.at - first.at
        val displacements = fixes.map { closest.distance(it.lat, it.lon) }.sorted()
        val offset = displacements[displacements.size / 2]
        val penalty =
            if (habits.offset != null && offset > habits.offset + fix.accuracy + 25) 20_000 else 0
        if (elapsed < habits.dwell + penalty) return null
        val drift = meters(first.lat, first.lon, fix.lat, fix.lon)
        val noise = (first.accuracy + fix.accuracy) * .5
        if (drift > max(12.0, noise + elapsed / 1000.0 * .55)) {
            fixes.removeAt(0)
            return null
        }
        val cadence = fixes.zipWithNext { a, b -> (b.at - a.at).toInt() }.upperQuartile()
        suppressed = closest
        fixes.clear()
        return Arrival(
            first.at,
            StopTiming.start(closest.id, first.at, offset, habits, cadence).copy(nearAt = fix.at),
        )
    }
}

/**
 * All fields are persisted with an active window so a service restart doesn't forget a confirmed
 * departure or reassign a picture from the next stop.
 */
@Serializable
data class StopTiming(
    val site: String,
    val estimate: Long,
    val deadline: Long,
    val nearAt: Long,
    val offset: Int,
    val cadence: Int,
    val learned: Int,
    val localCount: Int,
    val outsideAt: Long? = null,
    val departure: Long? = null,
    val lastPhoto: Long? = null,
    val extended: Boolean = false,
    val extraUntil: Long = 0L,
    val remember: Boolean = true,
    val expectedProducts: Int = 1,
) {
    companion object {
        internal fun start(site: String, at: Long, distance: Double, h: Habits, cadence: Int) =
            StopTiming(
                site,
                h.expected,
                at + h.expected,
                at,
                (distance / 25).roundToInt().coerceIn(0, 5) * 25,
                cadence.coerceIn(5_000, 45_000),
                h.learned,
                h.localCount,
            )
    }

    val grace: Long
        get() = (cadence * 2L + estimate / 20).coerceIn(40_000, 150_000)

    val quiet: Long
        get() = (estimate / 3).coerceIn(2 * MINUTE, 10 * MINUTE)

    val signalWait: Long
        get() = (cadence * 5L).coerceIn(90_000, 240_000)

    val cutoff: Long
        get() = max(departure ?: outsideAt ?: deadline, extraUntil).coerceAtMost(deadline)

    fun observe(started: Long, station: Station, fix: Fix, complete: Boolean): StopTiming {
        if (
            !fix.usable() ||
                fix.at <= nearAt ||
                fix.at > deadline ||
                fix.at <= (outsideAt ?: 0L) ||
                station.id != site
        )
            return this
        val distance = station.distance(fix.lat, fix.lon)
        val radius = max(80.0, offset + 45.0) + fix.accuracy
        if (distance > radius) {
            if (departure != null) return this
            if (outsideAt == null || fix.at - outsideAt > signalWait)
                return copy(outsideAt = fix.at)
            if (fix.at - outsideAt < cadence / 2) return this
            // Permit indexing of photos already taken, not photos taken on the road.
            val end = min(started + MAX_AUTO, fix.at + grace)
            return copy(departure = outsideAt, deadline = max(end, extraUntil))
        }
        if (distance > radius - 15 && outsideAt != null) return this
        if ((fix.speed ?: 0f) > 3.0f) return this
        val returned = departure != null
        val provision = (estimate / 2).coerceIn(3 * MINUTE, 15 * MINUTE)
        val previous = if (returned) max(started + estimate, fix.at + provision) else deadline
        // Keep listening at a long stop, including when the driver takes the
        // odometer first or stops for a break. Once a full set is present, leave
        // quiet time for a second product before retiring a stationary window.
        val next =
            when {
                complete -> max(previous, lastPhoto?.plus(quiet) ?: previous)
                previous - fix.at <= provision / 2 -> fix.at + provision
                else -> previous
            }
        val adjusted = max(extraUntil, min(started + MAX_AUTO, next))
        if (outsideAt == null && adjusted == deadline && fix.at - nearAt < 45_000) return this
        return copy(
            nearAt = fix.at,
            outsideAt = null,
            departure = null,
            deadline = adjusted,
            extended = extended || adjusted > started + estimate,
        )
    }

    fun settle(now: Long) =
        if (outsideAt != null && departure == null && now - outsideAt > signalWait)
            copy(outsideAt = null)
        else this

    fun photo(started: Long, at: Long): StopTiming {
        if (at !in started..cutoff || at <= (lastPhoto ?: 0L)) return this
        val adjusted =
            if (departure != null) deadline else max(deadline, min(started + MAX_AUTO, at + quiet))
        return copy(
            lastPhoto = at,
            deadline = adjusted,
            extended = extended || adjusted > started + estimate,
        )
    }
}

internal fun StopBatch.visit(now: Long, savedStationId: String? = null): Visit? {
    val t = timing?.takeIf { it.remember } ?: return null
    val known = savedStationId?.takeIf { id -> stations.any { it.id == id } }
    val filled = known != null
    if (!filled && (hasContent() || stations.size != 1 || t.departure == null)) return null
    val duration = ((t.departure ?: min(end, now)) - started).coerceIn(0, MAX_MANUAL)
    val photoDelay = ((t.lastPhoto ?: started) - started).coerceIn(0, duration)
    return Visit(
        car,
        known ?: t.site,
        started / DAY_MS,
        (duration / 1000).toInt(),
        (photoDelay / 1000).toInt(),
        if (known == null || known == t.site) t.offset else 0,
        filled,
    )
}
