package io.github.panizzutti.pitstop.obd

import io.github.panizzutti.pitstop.data.Reading
import java.io.IOException
import java.util.Locale
import kotlin.math.round

/** ELM327 in automatic protocol, headers off, standard OBD-II services 01 and 03 only. */
object Elm {
    val pids = listOf(0x0C, 0x0D, 0x05, 0x42, 0x2F, 0xA6, 0x04, 0x0F, 0x11, 0x5C, 0x5E, 0x01)
    private val status = Regex("""(?:SEARCHING\.{0,3}|BUS INIT:?\s*(?:\.+)?OK)""")
    private val hex = Regex("[0-9A-F]+")

    fun command(pid: Int) = "01%02X".format(Locale.US, pid)

    private fun packets(raw: String, prefix: String): List<String> {
        val packets = mutableListOf<String>()
        val frames = linkedMapOf<String, String>()
        for (line in raw.uppercase(Locale.ROOT).replace('>', '\r').split('\r', '\n')) {
            val trimmed = status.replace(line, "").trim()
            if (trimmed.isEmpty()) continue
            val numbered = trimmed.length >= 2 && trimmed[1] == ':'
            val text = if (numbered) trimmed.drop(2).trim() else trimmed
            val tokens = text.split(Regex("\\s+"))
            var bus = ""
            var s = tokens.joinToString("")
            if (tokens.size > 1 && tokens.first().length in listOf(3, 8)) {
                bus = tokens.first()
                s = tokens.drop(1).joinToString("")
            } else if (s.length % 2 == 1 && s.length >= 9 && s.startsWith("7E")) {
                bus = s.take(3)
                s = s.drop(3)
            } else if (s.length > 12 && s.startsWith("18DA")) {
                bus = s.take(8)
                s = s.drop(8)
            }
            if (!hex.matches(s) || s.length % 2 != 0) continue
            if (numbered && trimmed[0] != '0') {
                frames[bus]?.let { frames[bus] = it + s }
                continue
            }
            if (s.startsWith("2") && bus in frames) {
                frames[bus] = frames.getValue(bus) + s.drop(2)
                continue
            }
            if (s.startsWith("10") && s.drop(4).startsWith(prefix)) {
                frames[bus] = s.drop(4)
                continue
            }
            if (s.startsWith("0") && s.drop(2).startsWith(prefix)) {
                val n = s.take(2).toInt(16)
                s = s.drop(2).take(n * 2)
            }
            if (!s.startsWith(prefix)) continue
            if (numbered) frames[bus] = s else packets += s
        }
        return packets + frames.values
    }

    private fun bytes(raw: String, pid: Int): List<List<Int>> {
        val prefix = "41%02X".format(Locale.US, pid)
        return packets(raw, prefix).map { it.drop(4).chunked(2).map { b -> b.toInt(16) } }
    }

    fun supported(raw: String, base: Int): Set<Int> = buildSet {
        for (packet in bytes(raw, base)) if (packet.size >= 4) {
            for (i in 0 until 32) if (packet[i / 8] and (0x80 shr (i % 8)) != 0) add(base + i + 1)
        }
    }

    fun value(raw: String, pid: Int): Double? {
        val length =
            when (pid) {
                0xA6 -> 4
                0x0C,
                0x42,
                0x5E -> 2
                else -> 1
            }
        val b = bytes(raw, pid).firstOrNull { it.size >= length } ?: return null
        val n = b.take(length).fold(0L) { acc, i -> acc * 256 + i }
        return when (pid) {
            0x01 -> if (n and 0x80 != 0L) 1.0 else 0.0
            0x0D -> n.toDouble()
            0x0C -> n / 4.0
            0x05,
            0x0F,
            0x5C -> n - 40.0
            0x04,
            0x11,
            0x2F -> round(n * 1000 / 255.0) / 10
            0x42 -> n / 1000.0
            0x5E -> n / 20.0
            0xA6 -> if (n == 0xffffffffL) null else n / 10.0
            else -> null
        }
    }

    fun trouble(raw: String): List<String>? {
        val data = packets(raw, "43")
        if (data.isEmpty()) return null
        val codes = linkedSetOf<String>()
        var valid = false
        for (response in data) {
            val bytes = response.drop(2).chunked(2).map { it.toInt(16) }
            if (bytes.isEmpty()) continue
            // CAN includes a count byte. Older protocols just send pairs.
            val payload =
                if (bytes.size % 2 != 0) {
                    if (bytes.first() > (bytes.size - 1) / 2) continue
                    bytes.drop(1).take(bytes.first() * 2)
                } else bytes
            valid = true
            for ((a, b) in payload.chunked(2)) {
                if (a == 0 && b == 0) continue
                codes +=
                    "%c%d%X%02X".format(Locale.US, "PCBU"[a shr 6], (a shr 4) and 3, a and 15, b)
            }
        }
        return if (valid) codes.toList().take(256) else null
    }
}

interface ElmChannel : AutoCloseable {
    fun connect()

    fun query(command: String, timeoutMs: Long = 3000): String
}

class NoVehicle : IOException()

class UnsupportedAdapter : IOException()

class ElmSession(private val channel: ElmChannel) {
    var enabled: List<Int> = emptyList()
        private set

    var dtcs: List<String>? = null
        private set

    fun initialize() {
        channel.connect()
        for (command in listOf("ATZ", "ATE0", "ATL0", "ATS1", "ATH0", "ATSP0")) {
            val reply = channel.query(command, if (command == "ATZ") 6000 else 3000)
            if (command == "ATSP0" && !reply.contains("OK", ignoreCase = true))
                throw UnsupportedAdapter()
        }
        val supported = mutableSetOf<Int>()
        for (base in 0..0xA0 step 0x20) {
            if (base > 0 && base !in supported) break
            val answer = channel.query(Elm.command(base), if (base == 0) 15000 else 4000)
            supported += Elm.supported(answer, base)
        }
        enabled = Elm.pids.filter { it in supported }
        if (enabled.isEmpty()) throw NoVehicle()
        dtcs = Elm.trouble(channel.query("03", 7000))
    }

    fun read(): Reading {
        val a = HashMap<Int, Double?>()
        for (pid in enabled) {
            a[pid] = Elm.value(channel.query(Elm.command(pid)), pid)
        }
        return Reading(
            System.currentTimeMillis(),
            rpm = a[0x0C],
            speed = a[0x0D],
            coolant = a[0x05],
            volts = a[0x42],
            tank = a[0x2F],
            odometer = a[0xA6],
            load = a[0x04],
            intake = a[0x0F],
            throttle = a[0x11],
            oil = a[0x5C],
            rate = a[0x5E],
            mil = a[1]?.let { it == 1.0 },
        )
    }
}
