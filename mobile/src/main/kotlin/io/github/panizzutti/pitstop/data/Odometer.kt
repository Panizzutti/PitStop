package io.github.panizzutti.pitstop.data

data class OdoChoice(val value: Double, val unit: String?, val score: Int)

object Odometer {
    private val label = Regex("""\b(odo(?:meter)?|totale?|gesamt|contachilometri|mileage)\b""")
    private val distractor =
        Regex(
            """\b(?:trip|parziale|range|autonomia|avg|media|remaining|rpm|giri|service|temp|consumo|distance to empty|dte)\b|km\s*/\s*h|mph|°[cf]|l\s*/\s*100|%"""
        )
    private val reading = Regex("""(?<![\d:.,])(\d{1,3}(?:[ .,'’]\d{3}){1,2}|\d{1,8})(?![\d:.,])""")
    private val km = Regex("""\b(?:km|kms)\b""")
    private val mi = Regex("""\b(?:mi|miles?)\b""")

    /**
     * Unlabelled numbers (including rows of seven-segment digits) are offered for review only.
     * Never upgrade confidence after selecting one.
     */
    fun reliable(choices: List<OdoChoice>): Boolean {
        val only = choices.singleOrNull() ?: return false
        return only.score >= 10 || only.unit != null && only.value >= 1000
    }

    fun possible(text: String, choices: List<OdoChoice>): Boolean =
        choices.any { it.value >= 1000 } &&
            (Regex("""(?i)\b(?:km|odo|odometer|mi|miles?|trip|mph|km/h|rpm)\b""")
                .containsMatchIn(text) ||
                text.trim().matches(Regex("""\d{5,8}""")) ||
                text.isBlank() && choices.singleOrNull()?.value?.let { it >= 10000 } == true)

    fun candidates(text: String): List<OdoChoice> {
        val lines =
            text.take(12000).lowercase().lines().map { it.trim() }.filter { it.isNotEmpty() }
        val choices = mutableListOf<OdoChoice>()
        lines.forEachIndexed { index, raw ->
            val last = lines.getOrNull(index - 1).orEmpty()
            val next = lines.getOrNull(index + 1).orEmpty()
            val s =
                if (label.containsMatchIn(raw)) raw.substring(label.find(raw)!!.range.first)
                else raw
            val explicit = label.containsMatchIn(s) || label.matches(last)
            if (
                !explicit &&
                    (distractor.containsMatchIn(s) ||
                        (last.length < 16 &&
                            distractor.containsMatchIn(last) &&
                            !last.any(Char::isDigit)) ||
                        (next == "km/h" || next == "mph"))
            )
                return@forEachIndexed
            val section =
                if (explicit) distractor.find(s)?.let { s.take(it.range.first) } ?: s else s
            val unit =
                when {
                    km.containsMatchIn(section) || next == "km" -> "km"
                    mi.containsMatchIn(section) || next == "mi" || next == "miles" -> "mi"
                    else -> null
                }
            for (m in reading.findAll(section)) {
                val digits = m.value.filter(Char::isDigit)
                if (digits.length > 8 || (!explicit && digits.length < 4 && unit == null)) continue
                if (
                    !explicit &&
                        unit == null &&
                        (digits.length == 4 && digits.toInt() in 1900..2100)
                )
                    continue
                val value = digits.toDoubleOrNull() ?: continue
                val score =
                    (if (explicit) 10 else 0) +
                        (if (unit != null) 4 else 0) +
                        digits.length.coerceAtMost(6)
                choices += OdoChoice(value, unit, score)
            }
        }
        return choices.sortedByDescending { it.score }.distinctBy { it.value }.take(8)
    }
}
