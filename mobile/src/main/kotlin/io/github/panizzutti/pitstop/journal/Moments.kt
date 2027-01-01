package io.github.panizzutti.pitstop.journal

import io.github.panizzutti.pitstop.data.Reading
import io.github.panizzutti.pitstop.data.uuid
import java.text.Normalizer
import java.util.Locale

internal const val WING = 60_000L

internal data class Moment(
    val id: String,
    val car: String,
    val drive: String?,
    val at: Long,
    val points: List<Reading>,
    val note: String = "",
)

internal data class MomentCard(
    val id: String,
    val at: Long,
    val start: Long,
    val end: Long,
    val count: Int,
    val note: String,
    val peakRpm: Double?,
    val peakSpeed: Double?,
)

internal enum class Mark {
    OK,
    NO_SIGNAL,
    RECENT,
}

/**
 * Called from the serial reader, the notification and Compose. No disk operations here. Keep enough
 * extra RAM history for one short dictation, never write unmarked history. The timestamp is the tap
 * time, not the end of speech recognition.
 */
internal class MomentBuffer(private val commit: (Moment, Boolean) -> Unit) {
    private val ring = ArrayDeque<Reading>()

    private class Window(val moment: Moment, val samples: MutableList<Reading>, var saved: Long)

    private val active = mutableListOf<Window>()
    private var car = ""
    private var session = ""
    private var drive: String? = null
    private var lastMark: Long? = null

    @Synchronized
    fun push(vehicle: String, token: String, trip: String?, point: Reading) {
        if (token.isBlank()) return
        if (token != session || car != vehicle) {
            finish(session)
            car = vehicle
            session = token
        }
        drive = trip
        val last = ring.lastOrNull()?.at
        if (last != null && point.at < last) return
        // At most ten distinct packets a second. Coalesce only bursts in the same 100 ms slot.
        val replace = last != null && point.at / 100 == last / 100
        if (replace) ring.removeLast()
        ring.addLast(point)
        while (ring.first().at < point.at - WING - 20_000L) ring.removeFirst()
        val iter = active.iterator()
        while (iter.hasNext()) {
            val window = iter.next()
            val until = window.moment.at + WING
            if (point.at <= until) {
                // Keep a packet on both sides of the tap even for a burst in one slot.
                val crossesMark =
                    last != null && last <= window.moment.at && point.at > window.moment.at
                if (replace && !crossesMark && window.samples.lastOrNull()?.at == last)
                    window.samples.removeAt(window.samples.lastIndex)
                window.samples.add(point)
            }
            if (point.at >= until || point.at - window.saved >= 5_000) {
                save(window)
                window.saved = point.at
            }
            if (point.at >= until) iter.remove()
        }
    }

    private fun save(window: Window) {
        commit(window.moment.copy(points = window.samples.toList()), false)
    }

    @Synchronized
    fun mark(vehicle: String, token: String, at: Long, now: Long = at): Mark {
        if (vehicle != car || token.isEmpty() || token != session || now - at !in 0L..20_000L)
            return Mark.NO_SIGNAL
        val head = ring.lastOrNull { it.at <= at } ?: return Mark.NO_SIGNAL
        if (at - head.at > 4_000L || now - ring.last().at > 4_000L) return Mark.NO_SIGNAL
        if (lastMark?.let { at - it < 3_000 } == true) return Mark.RECENT
        val points = ring.filter { it.at >= at - WING && it.at <= at + WING }
        val moment = Moment(uuid(), car, drive, at, points)
        lastMark = at
        active.add(Window(moment, points.toMutableList(), now))
        commit(moment, true)
        return Mark.OK
    }

    @Synchronized
    fun forget(id: String) {
        active.removeAll { it.moment.id == id }
    }

    @Synchronized
    fun finish(token: String) {
        if (session != token) return
        active.forEach(::save)
        active.clear()
        ring.clear()
        lastMark = null
        car = ""
        drive = null
        session = ""
    }
}

// This is an explicit, closed vocabulary. Never mark on a substring or a negative sentence.
internal fun momentCommand(transcript: String): Boolean {
    if (transcript.any { it.isDigit() }) return false
    val clean =
        Normalizer.normalize(transcript.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .replace(Regex("[^a-z]+"), " ")
            .trim()
            .removePrefix("hey ")
            .removePrefix("ehi ")
            .removePrefix("ok ")
            .removePrefix("pit stop ")
            .removePrefix("pitstop ")
            .removePrefix("pit stopp ")
    return clean in commands
}

private val commands =
    setOf(
        "segna questo momento",
        "salva questo momento",
        "registra questo momento",
        "segna il momento",
        "segna ora",
        "segna adesso",
        "salva ora",
        "salva adesso",
        "segna qui",
        "segna un momento",
        "segna questo punto",
        "salva questo punto",
        "segna un evento",
        "salva un momento",
        "mark this moment",
        "save this moment",
        "record this moment",
        "mark now",
        "save now",
        "bookmark this",
        "mark this",
        "save this",
        "mark a moment",
        "mark this point",
    )

/** Numeric SI data only. Relative time, no location, identifiers, notes or spreadsheet formulas. */
internal fun Moment.csv(): String = buildString {
    appendLine(
        "offset_ms,rpm,speed_kmh,coolant_c,control_v,tank_pct,load_pct,intake_c,throttle_pct,oil_c,fuel_lph,mil,soot_g,open_g_l,closed_g_l,dpf_mbar,since_regen_km,D52F_index_pct,regen_running,dpf_inlet_c,dpf_outlet_c,precat_in_c,precat_out_c,denox_c,egt1_c,egt2_c,egt3_c,egt4_c,d526_le"
    )
    for (p in points) {
        val d = p.filter
        appendLine(
            listOf(
                    p.at - at,
                    p.rpm,
                    p.speed,
                    p.coolant,
                    p.volts,
                    p.tank,
                    p.load,
                    p.intake,
                    p.throttle,
                    p.oil,
                    p.rate,
                    p.mil,
                    d?.sootG,
                    d?.openGL,
                    d?.closedGL,
                    d?.pressureMbar,
                    d?.sinceKm,
                    d?.ashPercent,
                    d?.running,
                    d?.inletC,
                    d?.outletC,
                    d?.preCatInC,
                    d?.preCatOutC,
                    d?.deNoxC,
                    d?.egt1C,
                    d?.egt2C,
                    d?.egt3C,
                    d?.egt4C,
                    d?.sootLittleEndian,
                )
                .joinToString(",") { it?.toString().orEmpty() }
        )
    }
}
