package io.github.panizzutti.pitstop.obd

import io.github.panizzutti.pitstop.data.Lifetime
import java.util.Locale

/** J1979 Mode 09, info type 17 (non-plug-in OBFCM). No VIN query. */
object Obfcm {
    private val spaces = Regex("\\s+")
    private val frames = Regex("[0-9A-F]+")

    fun supported(answer: String): Boolean {
        return answer.uppercase(Locale.ROOT).replace('>', '\r').split('\r', '\n').any { line ->
            val s = line.replace(spaces, "").removePrefix("7E806").removePrefix("18DAF11006")
            (s.length == 12 || s.length == 16) &&
                s.startsWith("4900") &&
                frames.matches(s) &&
                s.substring(8, 10).toInt(16) and 2 != 0
        }
    }

    fun decode(raw: String): Lifetime? {
        val lines =
            raw.uppercase(Locale.ROOT)
                .replace('>', '\r')
                .split('\r', '\n')
                .map { it.replace(spaces, "") }
                .filter { it.isNotEmpty() && it != "0917" }
        val payload =
            when {
                lines.size == 1 -> lines[0]
                lines.size == 4 && lines.first() == "013" -> {
                    val numbered = lines.drop(1)
                    if (
                        !numbered.indices.all { numbered[it].startsWith(it.toString() + ":") } ||
                            numbered.map { it.length } != listOf(14, 16, 14)
                    )
                        return null
                    numbered.joinToString("") { it.drop(2) }
                }
                lines.size == 3 -> {
                    val bus =
                        when {
                            lines[0].startsWith("7E8") -> "7E8"
                            lines[0].startsWith("18DAF110") -> "18DAF110"
                            else -> return null
                        }
                    val seq = listOf("1013", "21", "22")
                    if (
                        !lines.indices.all {
                            lines[it].startsWith(bus + seq[it]) &&
                                (lines[it].length == bus.length + 16 ||
                                    it == 2 && lines[it].length == bus.length + 14)
                        }
                    )
                        return null
                    lines.indices
                        .joinToString("") { lines[it].removePrefix(bus + seq[it]) }
                        .take(38)
                }
                else -> return null
            }
        if (payload.length != 38 || !payload.startsWith("491701") || !frames.matches(payload))
            return null
        val totals = payload.drop(6).chunked(8).map { it.toLong(16) }
        if (totals[1] == 0xffffffffL || totals[3] == 0xffffffffL) return null
        return Lifetime(totals[1] / 10.0, totals[3] / 100.0)
    }
}
