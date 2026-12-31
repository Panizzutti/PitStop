package io.github.panizzutti.pitstop.data

/** Values for display. A projection must never become a measured PID or train the next tank. */
data class LiveFuel(
    val litersPerHour: Double,
    val speed: Double?,
    val estimated: Boolean,
) {
    fun efficiency(units: Units): Double? {
        // A per-distance figure is undefined when stopped and unstable while manoeuvring.
        val moving = speed?.takeIf { it >= 5 } ?: return null
        return units.efficiency(moving, litersPerHour).takeIf { it.isFinite() }
    }
}

fun liveFuel(rate: Double?, speed: Double?, forecastL100: Double?): LiveFuel? {
    val velocity = speed?.takeIf { it in 0.0..260.0 }
    if (rate != null && rate.isFinite() && rate >= 0)
        return LiveFuel(rate, velocity, estimated = false)
    // At idle the engine can still burn fuel, even at zero road speed. Do not invent a rate.
    if (velocity == null || velocity < 5 || forecastL100 == null || forecastL100 !in .01..1000.0)
        return null
    return LiveFuel(velocity * forecastL100 / 100, velocity, estimated = true)
}

data class TripFuel(val liters: Double, val estimated: Boolean)

fun Motion.used(forecastL100: Double?, litersWithoutDistance: Double = 0.0): TripFuel? {
    val measured = liters + litersWithoutDistance
    val missing = (km - meteredKm).coerceAtLeast(0.0)
    if (missing > 0) {
        if (forecastL100 == null || forecastL100 !in .01..1000.0) return null
        return TripFuel(measured + missing * forecastL100 / 100, estimated = true)
    }
    return TripFuel(measured, estimated = false).takeIf { meteredKm > 0 || measured > 0 }
}
