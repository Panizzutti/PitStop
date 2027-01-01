package io.github.panizzutti.pitstop.stops

import io.github.panizzutti.pitstop.data.*
import java.time.*
import kotlin.math.abs
import kotlinx.serialization.Serializable

const val WINDOW = 20 * 60_000L

data class Fix(
    val at: Long,
    val lat: Double,
    val lon: Double,
    val accuracy: Float,
    val speed: Float?,
)

/** Two good fixes inside a small area distinguish a stop from a drive-by. */
class StopGate {
    private var start: Fix? = null
    private var used: Fix? = null

    fun observe(fix: Fix, near: Boolean): Long? {
        if (fix.accuracy > 75 || fix.accuracy <= 0) return null
        val prev = used
        if (prev != null) {
            if (
                meters(prev.lat, prev.lon, fix.lat, fix.lon) <= 300 &&
                    fix.at - prev.at < 90 * 60_000
            )
                return null
            used = null
        }
        if (!near || (fix.speed ?: 0f) > 2.2f) {
            start = null
            return null
        }
        val anchor = start
        if (
            anchor == null ||
                fix.at - anchor.at !in 0..180_000 ||
                meters(anchor.lat, anchor.lon, fix.lat, fix.lon) > 42
        ) {
            start = fix
            return null
        }
        if (fix.at - anchor.at < 20_000) return null
        start = null
        used = fix
        return anchor.at
    }
}

@Serializable
data class PhotoHit(
    val receipt: Receipt,
    val verifiedOdo: Boolean = false,
    val alternatives: List<Double> = emptyList(),
    val source: CameraPhoto? = null,
    val engine: Engine? = null,
)

@Serializable
data class StopBatch(
    val id: String = uuid(),
    val car: String,
    val started: Long,
    val date: String,
    val stations: List<Station>,
    val limit: Int,
    val full: Boolean,
    val auto: Boolean,
    val seen: List<Long> = emptyList(),
    val hits: List<PhotoHit> = emptyList(),
    val needsReview: Boolean = false,
    val timing: StopTiming? = null,
    val extendedTo: Long? = null,
    val interrupted: Boolean = false,
    val recovered: Boolean = false,
    val photoMatch: PhotoMatch? = null,
) {
    val end
        get() = timing?.deadline ?: extendedTo ?: (started + WINDOW)

    val photoEnd
        get() = timing?.cutoff ?: end

    fun extend(): StopBatch {
        val next = (end + 10 * 60_000L).coerceAtMost(started + MAX_MANUAL)
        return if (timing == null) copy(extendedTo = next)
        else copy(timing = timing.copy(deadline = next, extraUntil = next, extended = true))
    }

    // A pump and an odometer are sufficient unless a third photo remains unexplained.
    internal val possibleMissedPump: Boolean
        get() = purchases.size == 1 && odometers.isNotEmpty() && seen.size > hits.size

    val missingProduct: Boolean
        get() {
            val count = timing?.expectedProducts ?: 1
            if (count < 2) return false
            return purchases.map { it.price to it.fuel?.lowercase() }.distinct().size < count
        }

    fun observe(f: Fix): StopBatch {
        val t = timing ?: return this
        val s = stations.firstOrNull { it.id == t.site } ?: return this
        val updated =
            t.observe(
                started,
                s,
                f,
                seen.size >= limit ||
                    (purchases.isNotEmpty() && !missingProduct && odometers.any { it.verifiedOdo }),
            )
        return if (t == updated) this else copy(timing = updated)
    }

    fun scanned(id: Long, taken: Long, hit: PhotoHit?): StopBatch =
        copy(
            seen = if (id in seen) seen else seen + id,
            hits =
                if (hit == null) hits
                else
                    (hits.filterNot { it.source?.id == id } +
                            hit.copy(source = CameraPhoto(id, taken)))
                        .sortedBy { it.source?.at },
            timing = if (hit != null) timing?.photo(started, taken) else timing,
        )

    // The location provider can confirm departure *after* MediaStore has delivered
    // a photo. Keep it reversible while the GPS can still return to the pump.
    internal val windowHits
        get() = hits.filter { it.source == null || it.source.at in (started - 999)..photoEnd }

    internal fun closeWindow(): StopBatch {
        val valid = windowHits
        return if (valid.size == hits.size) this
        else copy(hits = valid, needsReview = needsReview || valid.isNotEmpty())
    }

    val purchases
        get() = windowHits.map { it.receipt }.filter { it.odometer == null }

    val odometers
        get() = windowHits.filter { it.receipt.odometer != null }

    fun hasContent() = hits.isNotEmpty() || needsReview

    /**
     * Nearby stations can share a price for one product. Use all photos from this stop to identify
     * a single station before matching fuels.
     */
    fun matchingStation(): Station? {
        val receipts = purchases.filter { it.price != null }
        // A private station has no trustworthy price list. Let the driver
        // choose even when another nearby station happens to match.
        if (receipts.isEmpty() || stations.any { it.personal }) return null
        val day = LocalDate.parse(date)
        return stations.singleOrNull { station ->
            receipts.all { matches(listOf(station), it, day).isNotEmpty() }
        }
    }

    // The driver can be back on the road by the time the photo window closes.
    // Compare each timestamped reading with the odometer at the pump, allowing for
    // display rounding and the distance that could have been driven in between.
    internal fun agreesWithOdometer(log: Summary, km: Double): Boolean {
        val tolerance = 2.0
        if (log.costs.any { (it.km ?: 0.0) > km + tolerance }) return false
        var before: Reading? = null
        fun plausible(p: Reading): Boolean {
            val value = p.odometer ?: return true
            val change = if (p.at <= started) km - value else value - km
            val hours = abs(p.at - started) / 3_600_000.0
            return change in -tolerance..(hours * 260 + tolerance)
        }
        for (drive in log.records) {
            if (drive.source == "GPS" || drive.end < (before?.at ?: 0L)) continue
            for (p in drive.samples.asReversed()) {
                if (p.odometer == null) continue
                if (p.at <= started) {
                    if (p.at > (before?.at ?: 0L)) before = p
                    break
                }
                if (!plausible(p)) return false
            }
        }
        return before?.let(::plausible) ?: true
    }

    fun build(book: Book): List<Fill>? = check(book).takeIf { it.safe }?.entries
}
