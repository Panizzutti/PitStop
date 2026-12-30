package io.github.panizzutti.pitstop.data

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/** All amounts use the same display unit. Round once, then split the exact hundredths. */
data class Blend(
    val amount: Double,
    val hvo: Double,
    val diesel: Double,
    val achieved: Double,
    val limited: Boolean,
)

fun blend(
    amount: Double,
    percent: Double = 30.0,
    residual: Double = 0.0,
    currentPercent: Double = 0.0,
): Blend? {
    if (
        amount !in .005..1e6 ||
            percent !in 0.0..100.0 ||
            residual !in 0.0..1e6 ||
            currentPercent !in 0.0..100.0
    )
        return null
    val volume = BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP)
    val left = BigDecimal.valueOf(residual)
    val existing = (left * BigDecimal.valueOf(currentPercent)).movePointLeft(2)
    val want = ((volume + left) * BigDecimal.valueOf(percent)).movePointLeft(2) - existing
    val hvo = want.coerceIn(BigDecimal.ZERO, volume).setScale(2, RoundingMode.HALF_UP)
    val achieved = (hvo + existing).toDouble() * 100 / (volume + left).toDouble()
    return Blend(
        volume.toDouble(),
        hvo.toDouble(),
        (volume - hvo).toDouble(),
        achieved,
        want.signum() < 0 || want > volume,
    )
}

/** The pump volumes must be confirmed. A two-product stop closes only one interval. */
fun blendEntries(
    car: Vehicle,
    tank: Int,
    date: String,
    km: Double,
    hvo: Double,
    diesel: Double,
    hvoPrice: Double?,
    dieselPrice: Double?,
    station: String,
    full: Boolean,
    now: Long = System.currentTimeMillis(),
    stationId: String = "",
    tankAfterL: Double? = null,
): List<Fill> {
    require(tank in 1..99 && km in 0.0..1e9 && station.length <= 512)
    val factor = car.units.liters
    require(hvo in 0.0..1e6 && diesel in 0.0..1e6 && (hvo + diesel) * factor in .0001..1e6)
    require(listOfNotNull(hvoPrice, dieselPrice).all { it in 0.0..1e8 })
    require(
        tankAfterL == null ||
            (!full && validTankLevel(tankAfterL, (hvo + diesel) * factor, car.capacityFor(tank)))
    )
    val stop = uuid()
    val stamp = now.takeIf { date == LocalDate.now().toString() }
    val lines =
        listOf(Triple("HVO", hvo, hvoPrice), Triple("Diesel", diesel, dieselPrice)).filter {
            it.second > 0
        }
    return lines.mapIndexed { i, (fuel, vol, price) ->
        Fill(
            car = car.id,
            date = date,
            km = km,
            liters = vol * factor,
            cents = price?.let { requireNotNull(totalCents(vol, it)) },
            full = full && i == lines.lastIndex,
            fuel = fuel,
            station = station.trim(),
            tank = tank,
            pricePerLiter = price?.div(factor),
            stop = stop,
            at = stamp,
            stationId = stationId,
            tankAfterL = tankAfterL.takeIf { i == lines.lastIndex },
        )
    }
}
