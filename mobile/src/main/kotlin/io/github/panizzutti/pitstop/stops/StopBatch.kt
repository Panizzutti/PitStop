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

    fun observe(f: Fix): StopBatch {
        val t = timing ?: return this
        val s = stations.firstOrNull { it.id == t.site } ?: return this
        val updated =
            t.observe(started, s, f, purchases.isNotEmpty() && odometers.any { it.verifiedOdo })
        return if (t == updated) this else copy(timing = updated)
    }

    fun scanned(id: Long, taken: Long, hit: PhotoHit?): StopBatch =
        copy(
            seen = seen + id,
            hits = hits + listOfNotNull(hit),
            timing = if (hit != null) timing?.photo(started, taken) else timing,
        )

    val purchases
        get() = hits.map { it.receipt }.filter { it.odometer == null }

    val odometers
        get() = hits.filter { it.receipt.odometer != null }

    fun hasContent() = hits.isNotEmpty()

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
    private fun agreesWithOdometer(log: Summary, km: Double): Boolean {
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

    fun build(book: Book): List<Fill>? {
        val vehicle = book.vehicles.find { it.id == car } ?: return null
        if (purchases.isEmpty() || vehicle.currency != "EUR" || !auto || needsReview) return null
        val readings =
            odometers.filter { it.verifiedOdo }.mapNotNull { it.receipt.odometer }.distinct()
        val odo = readings.singleOrNull() ?: return null
        if (
            odometers.any { it.receipt.odometer != odo || !it.verifiedOdo } ||
                odo <= 0 ||
                odo >= 10_000_000
        )
            return null
        if (odometers.map { it.receipt.distanceUnit ?: vehicle.units.distance }.distinct().size > 1)
            return null
        val unit = odometers.first().receipt.distanceUnit ?: vehicle.units.distance
        val km = odo * if (unit == "mi") Units.US.km else 1.0
        val last = book.summary(car)
        val prev = last.fills.lastOrNull()
        if (prev != null && (km < prev.km || km - prev.km > 4000 || date < prev.date)) return null
        if (!agreesWithOdometer(last, km)) return null
        val station = matchingStation() ?: return null
        val fresh = purchases.map { receipt ->
            if (receipt.date != null && receipt.date != date) return null
            val total = receipt.total ?: return null
            val quantity = receipt.quantity ?: return null
            val price = receipt.price ?: return null
            if (price <= 0 || quantity <= 0 || abs(quantity * price - total) > .0151) return null
            val match =
                matches(listOf(station), receipt, LocalDate.parse(date)).singleOrNull()
                    ?: return null
            val cents = total.toString().toCents() ?: return null
            if (
                last.fills.any {
                    abs(it.km - km) < .01 && it.cents == cents && abs(it.liters - quantity) < .005
                }
            )
                return null
            Fill(
                car = car,
                date = date,
                km = km,
                liters = quantity,
                cents = cents,
                full = false,
                fuel = match.price.label,
                station = station.name,
                pricePerLiter = price,
                stationId = station.id,
                measure = match.price.unit,
                stop = id,
                at = started,
            )
        }
        if (
            fresh.map { it.stationId }.distinct().size > 1 ||
                fresh.map { it.fuel }.distinct().size != fresh.size
        )
            return null
        if (
            vehicle.capacityL != null &&
                fresh.filter { it.measure == "L" }.sumOf { it.liters } > vehicle.capacityL * 1.08
        )
            return null
        // Diesel and HVO can be put in the same tank at one stop. Close
        // the interval just once so both amounts contribute to consumption.
        return fresh.mapIndexed { i, f ->
            f.copy(full = full && fresh.indexOfLast { it.measure == f.measure } == i)
        }
    }
}
