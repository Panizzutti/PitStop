package io.github.panizzutti.pitstop.obd

import android.content.SharedPreferences
import io.github.panizzutti.pitstop.data.Reading
import io.github.panizzutti.pitstop.data.Vehicle
import io.github.panizzutti.pitstop.stops.fuelKind
import kotlin.math.abs
import kotlin.math.ln

data class GearHint(
    val current: Int? = null,
    val target: Int? = null,
    val at: Long = 0L,
    val hold: Boolean = false,
) {
    fun fresh(now: Long) = if (now - at in 0L..1_500L) this else GearHint()
}

internal fun SharedPreferences.shiftAdvice(car: Vehicle): Boolean {
    val diesel = fuelKind(car.fuel) in setOf("Diesel", "HVO")
    val profile = getBoolean("grandland." + car.id, false)
    val opel = car.name.contains("grandland", true) || car.name.contains("opel", true)
    val auto = Regex("""(?i)\b(auto\w*|eat8|at8|bva8)\b""").containsMatchIn(car.name)
    return getBoolean("manualSix." + car.id, !auto && (profile || diesel && opel))
}

/**
 * A manual transmission locks road speed to RPM. Start with approximate diesel six-speed ratios
 * (km/h per 1000 RPM), then fit one robust centre per gear. These are priors, not a claim about a
 * specific gearbox or an ECU gear signal.
 */
internal class GearAdvisor(saved: String? = null) {
    private val prior = doubleArrayOf(7.9, 14.5, 23.5, 33.2, 42.6, 52.8)
    private val centres = prior.copyOf()
    private val bins = Array(6) { ArrayDeque<Double>() }

    init {
        saved
            ?.split(',')
            ?.takeIf { it.size == centres.size }
            ?.forEachIndexed { i, raw ->
                raw.toDoubleOrNull()
                    ?.takeIf { abs(it / prior[i] - 1) <= .075 }
                    ?.let { centres[i] = it }
            }
    }

    fun calibration() = centres.joinToString(",")

    private var lastRpm = -1L
    private var lastSpeed = -1L
    private var lastPair = -1L
    private var index = -1
    private var since = 0L
    private var stable = 0
    private var previousRatio = 0.0
    private var pending: Int? = null
    private var requestedAt = 0L
    private var hint = GearHint()
    private val speeds = ArrayDeque<Pair<Long, Double>>()

    private fun reset(): GearHint {
        index = -1
        pending = null
        stable = 0
        speeds.clear()
        hint = GearHint()
        return hint
    }

    private fun learn(i: Int, ratio: Double) {
        val window = bins[i]
        window.addLast(ratio)
        if (window.size > 31) window.removeFirst()
        if (window.size >= 9) {
            val median = window.sorted()[window.size / 2]
            if (abs(median / prior[i] - 1) <= .075) centres[i] = median
        }
    }

    // Stamps are monotonic *sensor* times, not the age of the combined snapshot.
    fun update(
        r: Reading,
        now: Long,
        rpmAt: Long,
        speedAt: Long,
        loadAt: Long,
        gradePercent: Double? = null,
    ): GearHint {
        val rpm = r.rpm ?: return reset()
        val speed = r.speed ?: return reset()
        if (
            rpm !in 950.0..4500.0 ||
                speed !in 12.0..205.0 ||
                rpmAt < 0 ||
                speedAt < 0 ||
                now - rpmAt !in 0L..1400L ||
                now - speedAt !in 0L..1400L
        )
            return reset()
        val load = r.load?.takeIf { loadAt >= 0 && now - loadAt in 0L..3500L && it in 8.0..100.0 }
        val blocked =
            load == null ||
                r.filter?.running == true ||
                r.filter?.requested == true ||
                r.rate == 0.0 ||
                r.mil == true ||
                (r.coolant ?: 80.0) > 110
        val grade = gradePercent?.takeIf { it in -18.0..18.0 } ?: 0.0
        val suggestion = pending
        if (
            blocked ||
                (suggestion != null &&
                    (suggestion > index + 1 && load > 60 || suggestion < index + 1 && load < 38))
        ) {
            pending = null
            hint = hint.copy(target = null, hold = false)
        }
        val ratio = 1000 * speed / rpm
        if (rpmAt == lastRpm || speedAt == lastSpeed || abs(rpmAt - speedAt) > 500) {
            // Auxiliary replies never count as additional evidence of an engaged gear.
            if (index >= 0 && abs(ratio / centres[index] - 1) > .12) return reset()
            return hint.fresh(r.at)
        }
        lastRpm = rpmAt
        lastSpeed = speedAt
        if (lastPair >= 0 && now - lastPair !in 1L..1400L) reset()
        lastPair = now
        val distances = centres.map { abs(ln(ratio / it)) }
        val i = distances.indices.minBy { distances[it] }
        val tolerance = if (speed < 25) .085 else .072
        if (
            distances[i] > tolerance ||
                distances.indices.any {
                    it != i && distances[it] - distances[i] < .045
                }
        )
            return reset()
        // Speed PID 0D is quantised to whole km/h. A single tick at low speed
        // is not evidence that the clutch has opened.
        val drift = maxOf(.055, 1.15 / speed)
        if (index != i || abs(ratio / previousRatio - 1) > drift) {
            reset()
            index = i
            since = now
        }
        previousRatio = ratio
        stable++
        speeds.addLast(now to speed)
        while (speeds.size > 2 && now - speeds[1].first >= 900L) speeds.removeFirst()
        if (stable < 3 || now - since < 600L) return hint
        val (then, before) = speeds.first()
        val acceleration = (speed - before) / 3.6 * 1000 / (now - then)
        if (!blocked && abs(acceleration) < .65 && now - since >= 1200L) learn(i, ratio)
        val current = i + 1
        val next =
            if (blocked || acceleration !in -.35..1.1) null
            else recommend(i, rpm, speed, load, (r.coolant ?: 80.0) < 65, grade, acceleration)
        if (pending != next) {
            pending = next
            requestedAt = now
        }
        hint =
            GearHint(
                current,
                next?.takeIf { now - requestedAt >= 850L && now - since >= 1500L },
                r.at,
                hold =
                    next == null &&
                        !blocked &&
                        now - since >= 1500L &&
                        acceleration in -.35..0.65 &&
                        rpm in 1400.0..2650.0 &&
                        load in 12.0..78.0,
            )
        return hint
    }

    private fun recommend(
        i: Int,
        rpm: Double,
        speed: Double,
        load: Double,
        cold: Boolean,
        grade: Double,
        acceleration: Double,
    ): Int? {
        val climb = grade.coerceIn(0.0, 9.0)
        val reserve = climb * 45 + acceleration.coerceIn(0.0, 1.0) * 155
        // Preserve engine braking on a sustained descent.
        if (grade <= -2.5) return null
        // Predict post-shift RPM and extra torque demand at equal road power.
        // Load is a proxy, not a measured torque or fuel economy map.
        if (i < 5 && speed >= 20 && load <= 60) {
            val after = speed * 1000 / centres[i + 1]
            val demand = load * rpm / after
            val floor = 1375 + (load - 20).coerceAtLeast(0.0) * 9 + reserve + if (cold) 175 else 0
            val limit = (if (pending == i + 2) 1750 else 1880) + reserve
            if (rpm >= limit && after in floor..2850.0 && demand < 76) return i + 2
        }
        // Never ask for first while moving or suggest a jump across gears.
        if (i >= 2 && load >= 38) {
            val after = speed * 1000 / centres[i - 1]
            val limit = 1200 + (load - 38) * 7 + climb * 46 + if (pending == i) 80 else 0
            if (rpm < limit && after in 1450.0..2650.0) return i
        }
        return null
    }
}
