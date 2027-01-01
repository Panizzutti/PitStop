package io.github.panizzutti.pitstop.data

import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

/**
 * Odometers are stored in kilometres. Compare every candidate in the same unit, including miles and
 * photographs taken before the latest trip ended.
 */
data class PhotoContext(
    val units: Units = Units.METRIC,
    val currency: String? = null,
    val capacityL: Double? = null,
    val beforeKm: Double? = null,
    val afterKm: Double? = null,
    val estimatedKm: Double? = null,
    val diesel: Boolean = false,
) {
    fun km(item: OdoChoice): Double =
        item.value *
            when (item.unit) {
                "km" -> 1.0
                "mi" -> Units.US.km
                else -> units.km
            }

    internal fun mileageHint(): String {
        val floor = beforeKm ?: return ""
        val digits = (floor / units.km).toLong().toString().length
        if (digits < 4) return ""
        return "\nFor an odometer photo the total should have at least $digits digits in " +
            units.distance +
            ". Smaller counters can be the trip or range. Only transcribe a visible reading."
    }

    private fun consistent(value: Double): Boolean =
        value.isFinite() &&
            value in 0.0..9_999_999.0 &&
            (beforeKm == null || value >= beforeKm - 2) &&
            (afterKm == null || value <= afterKm + 2)

    fun choose(input: List<OdoChoice>): List<OdoChoice> {
        val options = input.filter { consistent(km(it)) }.distinctBy { km(it) }
        val anchor = estimatedKm ?: beforeKm ?: afterKm ?: return options
        val nearby = options.filter { abs(km(it) - anchor) <= 4000 }
        // Filter other counters only when a plausible reading survives. A very old log
        // does not imply that a long interval since the last recorded fill was impossible.
        val plausible = nearby.ifEmpty { options }
        return plausible.sortedWith(
            compareBy<OdoChoice> { abs(km(it) - anchor) }.thenByDescending { it.score }
        )
    }

    fun credible(r: Receipt): Boolean {
        val q = r.quantity ?: return true
        if (
            capacityL == null ||
                r.unit !in listOf(null, "L") ||
                (r.unit == null && units.liters != 1.0)
        )
            return true
        return q <= capacityL * 1.10 + 1
    }

    fun pump(input: Receipt): Receipt {
        val normal = PumpValues.check(input, currency)
        val r =
            if (normal.unit == null && units.liters != 1.0) normal
            else PumpValues.withTankBounds(normal, currency, capacityL)
        return if (!credible(r)) r.copy(quantity = null, price = null) else r
    }

    companion object {
        fun from(log: Summary, car: Vehicle, at: Long = System.currentTimeMillis()): PhotoContext {
            val day =
                Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate().toString()
            var before: Pair<Long, Double>? = null
            var after: Pair<Long, Double>? = null
            fun point(time: Long, value: Double?) {
                if (value == null || !value.isFinite() || value <= 0) return
                if (time <= at) {
                    if (time > (before?.first ?: Long.MIN_VALUE)) before = time to value
                } else if (time < (after?.first ?: Long.MAX_VALUE)) after = time to value
            }
            for (drive in log.records) {
                if (drive.source == "GPS" || drive.samples.isEmpty()) continue
                if (
                    drive.start > (after?.first ?: Long.MAX_VALUE) ||
                        drive.end < (before?.first ?: Long.MIN_VALUE)
                )
                    continue
                for (p in drive.samples.asReversed()) {
                    if (p.odometer == null) continue
                    point(p.at, p.odometer)
                    if (p.at <= at) break
                }
            }
            for (fill in log.fills) fill.at?.let { point(it, fill.km) }
            val lower =
                listOfNotNull(
                        before?.second,
                        log.fills.filter { it.at == null && it.date <= day }.maxOfOrNull { it.km },
                        log.costs.filter { it.date <= day }.mapNotNull { it.km }.maxOrNull(),
                    )
                    .maxOrNull()
            val upper =
                listOfNotNull(
                        after?.second,
                        log.fills.filter { it.at == null && it.date > day }.minOfOrNull { it.km },
                    )
                    .minOrNull()
            return PhotoContext(
                car.units,
                car.currency,
                car.capacityL,
                lower,
                upper,
                if (upper == null) log.progress(car).odoKm else lower ?: upper,
                io.github.panizzutti.pitstop.stops.fuelKind(car.fuel) in setOf("Diesel", "HVO"),
            )
        }
    }
}
