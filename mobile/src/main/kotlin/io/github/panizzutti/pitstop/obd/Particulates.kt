package io.github.panizzutti.pitstop.obd

import io.github.panizzutti.pitstop.data.*
import java.util.Locale

/** For the bank-one J1979 DPF parameters, reassemble only complete responses from one ECU. */
object Particulates {
    val pids = listOf(0x7A, 0x7C, 0x78, 0x8B)
    private val hexadecimal = Regex("[0-9A-F]+")
    private val spaced = Regex("\\s+")

    private fun payload(raw: String, pid: Int): List<Int>? {
        val n = if (pid == 0x7C || pid == 0x78) 11 else 9
        val prefix = "41%02X".format(Locale.US, pid)
        val candidates = linkedMapOf<String, String>()
        val frames = mutableMapOf<String, String>()
        var declared: Int? = null
        for (line in raw.uppercase(Locale.ROOT).replace('>', '\r').split('\n', '\r')) {
            val value = line.replace(spaced, "")
            if (value.isEmpty() || value == Elm.command(pid)) continue
            if (value.length == 3 && hexadecimal.matches(value)) {
                declared = value.toInt(16)
                continue
            }
            when {
                value.startsWith("0:") -> {
                    frames.remove("")
                    if (
                        (declared == null || declared == n) &&
                            value.drop(2).startsWith(prefix) &&
                            value.length == 14
                    )
                        frames[""] = value.drop(2)
                    declared = null
                    continue
                }
                value.startsWith("1:") -> {
                    val initial = frames.remove("") ?: continue
                    val rest = value.drop(2)
                    if (initial.length + rest.length == n * 2) candidates[""] = initial + rest
                    continue
                }
            }
            if (!hexadecimal.matches(value)) continue
            if (value.startsWith(prefix) && value.length == n * 2) {
                candidates[""] = value
                continue
            }
            val bus =
                when {
                    value.startsWith("18DA") && value.length >= 12 -> value.take(8)
                    value.startsWith("7E") && value.length % 2 == 1 -> value.take(3)
                    else -> continue
                }
            val s = value.drop(bus.length)
            when {
                s.length == 16 && s.startsWith("10%02X".format(Locale.US, n) + prefix) ->
                    frames[bus] = s.drop(4)
                s.startsWith("21") -> {
                    val initial = frames.remove(bus) ?: continue
                    if (s.length % 2 == 0 && s.length in (2 + 2 * (n - 6))..16)
                        candidates[bus] = (initial + s.drop(2)).take(n * 2)
                }
                else -> frames.remove(bus)
            }
        }
        val s = candidates["7E8"] ?: candidates.values.singleOrNull() ?: return null
        if (!hexadecimal.matches(s) || s.length != n * 2 || !s.startsWith(prefix)) return null
        return s.drop(4).chunked(2).map { it.toInt(16) }
    }

    private fun List<Int>.word(i: Int) = this[i] * 256 + this[i + 1]

    private fun Int.flag(bit: Int) = (this and (1 shl bit)) != 0

    fun standard(replies: Map<Int, String>): FilterReading {
        fun read(pid: Int, mask: Int) =
            replies[pid]?.let { payload(it, pid) }?.takeIf { it.first() and mask.inv() == 0 }
        val p = read(0x7A, 0x07)
        val t = read(0x7C, 0x0F)
        val exhaust = read(0x78, 0x0F)
        fun temperature(reply: List<Int>?, sensor: Int) =
            reply
                ?.takeIf { it[0].flag(sensor) }
                ?.word(1 + 2 * sensor)
                ?.takeUnless { it == 0xFFFF }
                ?.let { it / 10.0 - 40 }
        val r = read(0x8B, 0x7F)
        val running = r?.takeIf { it[0].flag(0) }?.get(1)?.flag(0)
        return FilterReading(
            pressureMbar = p?.takeIf { it[0].flag(0) }?.word(1)?.toShort()?.div(10.0),
            inletC = temperature(t, 0),
            outletC = temperature(t, 1),
            egt1C = temperature(exhaust, 0),
            egt2C = temperature(exhaust, 1),
            egt3C = temperature(exhaust, 2),
            egt4C = temperature(exhaust, 3),
            running = running,
            active = r?.takeIf { running == true && it[0].flag(1) }?.get(1)?.flag(1),
            threshold = r?.takeIf { it[0].flag(4) }?.let { it[2] * 100.0 / 255 },
            averageMinutes = r?.takeIf { it[0].flag(5) }?.word(3)?.toDouble(),
            averageKm = r?.takeIf { it[0].flag(6) }?.word(5)?.toDouble(),
        )
    }
}

/** Fixed read-only allowlist for Bosch MD1CS003. See docs/Grandland.md for signal evidence. */
object Grandland {
    val sensors =
        listOf(
            "D54A",
            "D54B",
            "D526",
            "D520",
            "D519",
            "D525",
            "D521",
            "D528",
            "D52F",
            "D52E",
            "D555",
            "D543",
        )
    const val ODOMETER = "D49C"
    // MD1CS003 transmits the high byte first. Some third-party readers reverse
    // individual fields. Provide an explicit, per-car alternative for D526 only.
    private val spaces = Regex("\\s+")
    private val valid = Regex("[0-9A-F]+")

    // Some adapters include a CAN DLC nibble between the address and PCI. Remove it only
    // when it truthfully describes all transmitted bytes. The ISO-TP length is still required.
    private fun frames(raw: String) =
        raw.uppercase(Locale.ROOT)
            .replace('>', '\r')
            .lineSequence()
            .map { it.replace(spaces, "") }
            .filter { it.startsWith("688") && valid.matches(it) && it.length in 9..20 }
            .mapNotNull { frame ->
                when {
                    frame.length % 2 == 1 -> frame
                    frame[3].digitToInt(16) * 2 == frame.length - 4 -> "688" + frame.drop(4)
                    else -> null
                }
            }

    internal fun readError(raw: String) = negative(raw, "22")

    internal fun sessionError(raw: String) = negative(raw, "10")

    private fun negative(raw: String, service: String): String? =
        frames(raw)
            .filter { it.startsWith("688037F" + service) && it.length >= 11 }
            .map { it.substring(9, 11) }
            .lastOrNull()

    fun opened(raw: String): Boolean =
        frames(raw).any {
            it.startsWith("688065003") && it.length >= 17 || it.startsWith("688025003")
        }

    fun decode(did: String, raw: String, reverseSoot: Boolean = false): Double? {
        val len =
            when (did) {
                "D521",
                "D528" -> 1
                ODOMETER -> 4
                in sensors -> 2
                else -> return null
            }
        // ATH1, CAF1. Expect the 11-bit reply ID, ISO-TP single-frame length, positive
        // response and exact DID. Ignore other modules, error replies and incomplete frames.
        val header = "6880" + (3 + len) + "62" + did
        val values =
            frames(raw)
                .filter { it.startsWith(header) && it.length >= header.length + len * 2 }
                .map { it.drop(header.length).take(len * 2).toLong(16) }
                .distinct()
        val wire = values.singleOrNull() ?: return null
        val rawValue =
            if (did == "D526" && reverseSoot) ((wire and 0xffL) shl 8) or (wire shr 8) else wire
        if (len == 2 && rawValue == 65535L && did != "D520") return null
        return when (did) {
            "D526" -> rawValue / 128.0
            "D54A",
            "D54B" -> rawValue / 1024.0
            "D520" -> rawValue.toShort().toDouble()
            "D52E",
            "D555" -> (rawValue.toShort() / 10.0 - 273.14).takeIf { it in -60.0..1300.0 }
            "D543" -> (rawValue.toShort() / 16.0).takeIf { it in -60.0..1300.0 }
            "D519",
            "D525" -> rawValue / 16.0
            "D521",
            "D528" -> rawValue.toDouble().takeIf { it <= 1 }
            "D52F" -> (rawValue * 100.0 / 1024.0).takeIf { it <= 100.0 }
            ODOMETER -> rawValue.toDouble().takeIf { it in 0.0..9999999.0 }
            else -> null
        }
    }

    fun combine(
        standard: FilterReading,
        values: Map<String, Double>,
        reverseSoot: Boolean = false,
    ) =
        standard.copy(
            sootG = values["D526"],
            sootLittleEndian = reverseSoot.takeIf { "D526" in values },
            preCatInC = values["D52E"],
            preCatOutC = values["D555"],
            deNoxC = values["D543"],
            openGL = values["D54A"],
            closedGL = values["D54B"],
            pressureMbar = values["D520"] ?: standard.pressureMbar,
            psaPressure = true.takeIf { "D520" in values },
            sinceKm = values["D519"],
            mean10Km = values["D525"],
            ashPercent = values["D52F"],
            requested = values["D521"]?.let { it == 1.0 },
            allowed = values["D528"]?.let { it == 1.0 },
        )
}
