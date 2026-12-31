package io.github.panizzutti.pitstop.europe

import io.github.panizzutti.pitstop.stops.Pin
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import java.util.Locale
import kotlin.math.*
import kotlinx.serialization.json.*

internal data class Savings(
    val gross: Double,
    val extraLiters: Double,
    val roadCost: Double,
    val net: Double,
    val breakEvenKm: Double?,
)

/** Currency of all outputs is the reference currency. FX = candidate units per reference unit. */
internal fun comparePumps(
    refPrice: Double,
    otherPrice: Double,
    liters: Double,
    l100: Double,
    extraKm: Double,
    fx: Double = 1.0,
): Savings? {
    if (listOf(refPrice, otherPrice, liters, l100, fx).any { !it.isFinite() || it <= 0 })
        return null
    if (
        refPrice > 1e7 ||
            otherPrice > 1e7 ||
            liters > 10000 ||
            l100 > 500 ||
            extraKm !in 0.0..20000.0 ||
            fx !in 1e-8..1e8
    )
        return null
    // Keep decimal price inputs until the last step. A half-cent is common with mill prices.
    val ref = refPrice.toBigDecimal()
    val alternative = otherPrice.toBigDecimal().divide(fx.toBigDecimal(), MathContext.DECIMAL128)
    val gross = (ref - alternative) * liters.toBigDecimal()
    val fuel = (extraKm.toBigDecimal() * l100.toBigDecimal()).movePointLeft(2)
    val cost = fuel * ref
    return Savings(
        gross.toDouble(),
        fuel.toDouble(),
        cost.toDouble(),
        (gross - cost).toDouble(),
        (gross.toDouble() * 100 / (refPrice * l100)).takeIf { it >= 0 && it.isFinite() },
    )
}

internal fun Double.toDisplayAmount() = toBigDecimal().setScale(2, RoundingMode.HALF_UP).toDouble()

internal const val FX_URL = "https://www.ecb.europa.eu/stats/eurofxref/eurofxref-daily.xml"

internal data class Exchange(val date: LocalDate, val rates: Map<String, Double>) {
    fun cross(ref: String, other: String): Double? {
        val a = rates[ref] ?: return null
        val b = rates[other] ?: return null
        return (b / a).takeIf { it.isFinite() && it > 0 }
    }
}

/** Extract just the date and positive numeric values. Never enable entity or DTD processing. */
internal fun exchange(bytes: ByteArray): Exchange {
    require(bytes.size <= 64 * 1024)
    val raw = bytes.decodeToString()
    val stamp = Regex("""<Cube\s+time=['"](\d{4}-\d\d-\d\d)['"]""").find(raw) ?: error("ECB")
    val rates = mutableMapOf("EUR" to 1.0)
    val entry = Regex("""<Cube\s+currency=['"]([A-Z]{3})['"]\s+rate=['"](\d+(?:\.\d+)?)['"]\s*/>""")
    for (hit in entry.findAll(raw)) {
        val n = hit.groupValues[2].toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 } ?: continue
        require(rates.put(hit.groupValues[1], n) == null)
    }
    require(rates.size > 1)
    return Exchange(LocalDate.parse(stamp.groupValues[1]), rates)
}

internal const val ROAD_SITE = "https://routing.openstreetmap.de/about.html"
internal const val OSM_SITE = "https://www.openstreetmap.org/copyright"

internal data class RoadEstimate(
    val km: Double,
    val extraKm: Double,
    val directKm: Double,
    val extraSeconds: Double,
)

internal object Routing {
    private const val SERVER = "https://router.project-osrm.org/table/v1/driving/"
    private var last: Long? = null

    @Synchronized
    internal fun accept(now: Long): Boolean {
        if (last?.let { now - it in 0..1100 } == true) return false
        last = now
        return true
    }

    /**
     * One explicit OSRM Table request. Omit the destination for a round trip, never double a
     * one-way distance.
     */
    fun lookup(start: Pin, via: Pin, destination: Pin?, http: PumpHttp): RoadEstimate {
        val coords =
            listOfNotNull(start, via, destination).joinToString(";") {
                require(it.lat in -85.0..85.0 && it.lon in -180.0..180.0)
                String.format(Locale.ROOT, "%.5f,%.5f", it.lon, it.lat)
            }
        val payload = http.get(SERVER + coords + "?annotations=distance,duration", 64 * 1024)
        return parse(payload, destination != null)
    }

    internal fun parse(payload: ByteArray, through: Boolean): RoadEstimate {
        val obj = Json.parseToJsonElement(payload.decodeToString()).jsonObject
        require(obj["code"]?.jsonPrimitive?.content == "Ok")
        val n = if (through) 3 else 2
        for (key in listOf("sources", "destinations")) {
            val points = obj.getValue(key).jsonArray
            require(points.size == n)
            for (p in points) require(
                p.jsonObject.getValue("distance").jsonPrimitive.double in 0.0..350.0
            )
        }
        fun read(key: String): Pair<Double, Double> {
            val mat = obj.getValue(key).jsonArray
            require(mat.size == n && mat.all { it.jsonArray.size == n })
            fun leg(i: Int, j: Int) =
                mat[i].jsonArray[j].jsonPrimitive.doubleOrNull?.takeIf { it.isFinite() && it >= 0 }
                    ?: error("No route")
            return (leg(0, 1) + leg(1, if (through) 2 else 0)) to if (through) leg(0, 2) else 0.0
        }
        val (via, direct) = read("distances")
        val (time, baseline) = read("durations")
        require(via > 0 && via <= 20_000_000 && direct <= 20_000_000 && time.isFinite())
        // OSRM chooses fast paths. A slower shortcut is never credited as negative extra distance.
        return RoadEstimate(
            via / 1000,
            max(0.0, via - direct) / 1000,
            direct / 1000,
            max(0.0, time - baseline),
        )
    }
}
