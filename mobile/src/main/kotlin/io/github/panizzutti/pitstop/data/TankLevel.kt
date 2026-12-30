package io.github.panizzutti.pitstop.data

// Compare in litres. The tiny tolerance only covers a round trip through gallon conversions.
fun validTankLevel(afterL: Double, addedL: Double, capacityL: Double?): Boolean =
    afterL > 0 &&
        afterL <= 1e6 &&
        addedL >= 0 &&
        afterL + 1e-7 >= addedL &&
        (capacityL == null || afterL <= capacityL + 1e-7)

fun tankLevelAfter(
    value: Double,
    before: Boolean,
    addedL: Double,
    capacityL: Double?,
    units: Units = Units.METRIC,
): Double? {
    if (value < 0 || !value.isFinite()) return null
    val total = value * units.liters + if (before) addedL else 0.0
    return total.takeIf { validTankLevel(it, addedL, capacityL) }
}

fun Vehicle.capacityFor(tank: Int): Double? = capacityL.takeIf { tank == 1 }

/**
 * Optional estimates between known levels. Do not mix them into full-to-full calibration. An
 * intermediate reading in a mixed stop is superseded by the last purchase, so the distance to the
 * pump can only occur once.
 */
fun Summary.levelIntervals(car: Vehicle, tank: Int): List<Interval> = buildList {
    val capacity = car.capacityFor(tank)
    val log = fills.filter { it.measure == "L" && it.tank == tank }
    var start: Fill? = null
    var initial = 0.0
    var added = 0.0
    var lastKm = 0.0
    for ((i, f) in log.withIndex()) {
        if (f.missed || f.km < lastKm) start = null
        lastKm = f.km
        added += f.liters
        val next = log.getOrNull(i + 1)
        if (
            f.stop.isNotEmpty() &&
                f.stop == next?.stop &&
                f.km == next.km &&
                (next.full || next.tankAfterL != null)
        )
            continue
        val level =
            if (f.full) capacity
            else
                f.tankAfterL?.takeIf {
                    validTankLevel(it, f.liters, capacity)
                }
        if (level == null) {
            if (f.full || f.tankAfterL != null) start = null
            continue
        }
        val from = start
        if (from != null && f.km > from.km && (!f.full || !from.full)) {
            val used = initial + added - level
            if (used > 0) add(Interval(f, f.km - from.km, used, null, from))
        }
        start = f
        initial = level
        added = 0.0
    }
}
