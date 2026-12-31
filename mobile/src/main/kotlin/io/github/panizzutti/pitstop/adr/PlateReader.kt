package io.github.panizzutti.pitstop.adr

import io.github.panizzutti.pitstop.i18n.Language
import java.text.Normalizer
import java.util.Locale

/** Parses a single short utterance. Do not silently drop extra digits or fill missing zeroes. */
object PlateReader {
    private val accents = Regex("""\p{M}+""")

    private fun fold(text: String): String =
        Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(accents, "")

    private val small =
        Language.entries.associateWith { lang ->
            lang(
                    "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen",
                    "zero uno due tre quattro cinque sei sette otto nove dieci undici dodici tredici quattordici quindici sedici diciassette diciotto diciannove",
                )
                .split(' ')
        }

    fun say(un: String, language: Language): String {
        val words = small.getValue(language)
        return un.map { words[it.digitToInt()] }.joinToString(", ")
    }

    fun say(un: String, italian: Boolean): String =
        say(un, if (italian) Language.IT else Language.EN)

    /** Only cache the numbers below 100 and the few possible scale prefixes. */
    private class Numbers(private val language: Language) {
        private val units = small.getValue(language).map(::fold)
        private val tens =
            language(
                    "_ _ twenty thirty forty fifty sixty seventy eighty ninety",
                    "_ _ venti trenta quaranta cinquanta sessanta settanta ottanta novanta",
                )
                .split(' ')

        private val pairs =
            buildMap<String, Int> {
                units.forEachIndexed { n, name -> put(name, n) }
                for (n in 20..99) {
                    val t = n / 10
                    val u = n % 10
                    val head = tens[t]
                    val tail = if (u == 0) "" else units[u]
                    val name =
                        when (language) {
                            Language.EN -> head + tail
                            Language.IT -> (if (u == 1 || u == 8) head.dropLast(1) else head) + tail
                        }
                    put(name, n)
                }
                if (language == Language.EN) {
                    for (alias in listOf("o", "oh", "nought")) put(alias, 0)
                }
            }

        private val thousandRoot = language("thousand", "mil")
        private val hundredRoot = language("hundred", "cent")
        private val thousands = buildMap {
            for (n in 1..9) {
                val unit = units[n]
                put(
                    language(
                        unit + "thousand",
                        if (n == 1) "mille" else unit + "mila",
                    ),
                    n * 1000,
                )
            }
        }

        private val hundreds = buildMap {
            for (n in 1..9) {
                val unit = units[n]
                put(
                    language(
                        unit + "hundred",
                        if (n == 1) "cento" else unit + "cento",
                    ),
                    n * 100,
                )
            }
            if (language == Language.EN) {
                for (n in 10..19) put(units[n] + "hundred", n * 100)
            }
        }

        // Speech recognition may join or separate compounds such as milleduecentotre.
        private fun number(word: String): Int? {
            pairs[word]?.let {
                return it
            }
            if (thousandRoot !in word && hundredRoot !in word) return null
            var rest = if (language == Language.IT) word.replace("centott", "centoott") else word
            var value = 0
            for ((prefix, n) in thousands) {
                if (rest.startsWith(prefix)) {
                    value = n
                    rest = rest.substring(prefix.length)
                    break
                }
            }
            for ((prefix, n) in hundreds) {
                if (rest.startsWith(prefix)) {
                    if (value > 0 && n >= 1000) return null
                    value += n
                    rest = rest.substring(prefix.length)
                    break
                }
            }
            if (value == 0) return null
            if (rest.isEmpty()) return value
            if (language == Language.EN) rest = rest.removePrefix("and")
            val tail = pairs[rest] ?: return null
            return if (tail == 0) null else value + tail
        }

        fun digits(terms: List<String>): String? {
            val result = StringBuilder()
            var i = 0
            while (i < terms.size) {
                val w = terms[i]
                if (w == ",") {
                    i++
                } else if (w[0].isDigit()) {
                    result.append(w)
                    i++
                } else if (w in repetitions) {
                    val next = terms.getOrNull(i + 1) ?: return null
                    val digit =
                        next.singleOrNull()?.digitToIntOrNull() ?: pairs[next] ?: return null
                    if (digit > 9) return null
                    repeat(repetitions.getValue(w)) { result.append(digit) }
                    i += 2
                } else {
                    val group = StringBuilder()
                    var end = i
                    var best: Int? = null
                    for (j in i until terms.size) {
                        if (terms[j] == "," || terms[j][0].isDigit()) break
                        group.append(terms[j])
                        if (group.length > 56) break
                        best = number(group.toString()) ?: continue
                        end = j + 1
                    }
                    result.append(best ?: return null)
                    i = end
                }
                if (result.length > 7) return null
            }
            return result.toString()
        }
    }

    private val vocabularies by lazy { Language.entries.associateWith(::Numbers) }
    private val repetitions = mapOf("double" to 2, "doppio" to 2, "triple" to 3, "triplo" to 3)

    // Preserve pauses between groups, for example "twenty, one" versus "twenty one".
    private val tokens = Regex("""[a-z]+|[0-9]+|,""")

    private fun digits(part: String): String? {
        val s = part.trim(' ', ',')
        if (s.isEmpty() || '/' in s) return null
        if (s.all { it.isDigit() || it == ' ' || it == ',' }) return s.filter(Char::isDigit)
        val terms = tokens.findAll(s).map { it.value }.toList()
        if (terms.size !in 1..18) return null
        for (vocabulary in vocabularies.values) vocabulary.digits(terms)?.let {
            return it
        }
        // Some recognizers return the UN label in lowercase before a spoken number.
        if (terms.first() == "un") {
            val words = terms.drop(1)
            for (vocabulary in vocabularies.values) {
                val number = vocabulary.digits(words)
                if (number?.length == 4) return number
            }
        }
        return null
    }

    private val whiteSpace = Regex("""[\s\p{Zs}]+""")
    private val negative = Regex("""(?:^|/) *-""")
    private val punctuation = Regex("""[.:;#‐‑–—-]+""")
    private val thousandsSeparator = Regex("""(?<=\d)['’](?=\d{3}\b)""")
    private val numberSymbol = Regex("""\bn[°º]""")
    private val valid = Regex("""[a-z0-9 ,/]+""")
    private val prefix =
        Regex(
            """^(?:(?:adr|kemler|cerca(?:mi)?|trova|leggi|codice|(?:il )?numero|pannello|sopra|""" +
                """lookup|look up|find|search|code|number|hazmat|top|nr) +)+"""
        )
    private val special =
        Regex("""^(?:adr )?(?:1[.,]5|uno virgola cinque|one point five) *d(?![a-z]) *""")
    private val identifier =
        Regex(
            """(?<![a-z])(?:o *n *u|u +n|u *enne|u +en|you en|united nations|un *(?:nr|number)|un(?=[ ,]*[0-9]))(?![a-z])"""
        )
    private val upperUn = Regex("""\bUN(?=[ ,]+\p{Ll})""")
    private val x = Regex("""^(?:ics|ix|ex|x)(?![a-z]) *""")
    private val divider = Regex("""\b(?:barra|slash|over|fratto|sotto|sopra|bottom)\b""")
    private val marker = Regex("""(?:\b(?:numero|number) +)?\bonu\b *""")

    private val leadingMarker = Regex("""^(?:(?:numero|number) +)?onu\b *""")
    private val numberLabel = Regex("""^(?:numero|number|nr) +""")

    private fun bottom(part: String) =
        digits(part.trim().replaceFirst(leadingMarker, "").replace(numberLabel, ""))

    private fun flat(digits: String, top: String = ""): Plate? =
        when (digits.length) {
            4 -> if (top.isEmpty()) Plate.of(digits) else null
            6,
            7 -> Plate.of(digits.takeLast(4), top + digits.dropLast(4))
            else -> null
        }

    fun read(text: String): Plate? {
        if (text.length !in 1..160) return null
        if (text.all { it in '0'..'9' }) return flat(text)
        var s = fold(text.replace(upperUn, "onu")).replace(whiteSpace, " ").trim()
        if (negative.containsMatchIn(s)) return null
        val specialTop = special.find(s)
        if (specialTop != null) s = s.substring(specialTop.range.last + 1)
        s =
            s.replace(thousandsSeparator, " ")
                .replace(numberSymbol, "numero ")
                .replace(punctuation, " ")
                .replace(",", " , ")
                .trim(' ', ',')
        if (!valid.matches(s)) return null
        s = s.replace(identifier, " onu ").trim().replace(prefix, "").trim(' ', ',')
        s = s.replace(divider, "/")
        if (specialTop != null) return Plate.of(bottom(s.removePrefix("/")) ?: return null, "1.5D")
        val prefixX = x.find(s)
        val top = if (prefixX == null) "" else "X"
        if (prefixX != null) s = s.substring(prefixX.range.last + 1)
        val parts = s.split('/')
        if (parts.size > 2) return null
        if (parts.size == 2) {
            val h = digits(parts[0]) ?: return null
            val n = bottom(parts[1]) ?: return null
            return Plate.of(n, top + h)
        }
        val fields = s.split(marker)
        if (fields.size == 1) return flat(digits(s) ?: return null, top)
        if (fields.size != 2) return null
        val n = digits(fields[1].trim().replace(numberLabel, "")) ?: return null
        val h = if (fields[0].isBlank()) "" else digits(fields[0]) ?: return null
        return Plate.of(n, top + h)
    }

    data class Heard(val choices: List<Plate>, val certain: Boolean)

    /**
     * Never promote a lower ranked guess over a bad first answer, or choose between real
     * alternatives.
     */
    fun interpret(
        catalog: Catalog,
        alternatives: List<String>,
        confidence: FloatArray? = null,
        enteredHin: String = "",
    ): Heard {
        val results =
            alternatives.take(5).map { phrase ->
                val result = read(phrase) ?: return@map null
                when {
                    enteredHin.isEmpty() || enteredHin == result.hin -> result
                    result.hin.isEmpty() -> Plate.of(result.un, enteredHin)
                    else -> null
                }
            }
        val first = results.firstOrNull()
        val choices = results.filterNotNull().filter(catalog::matches).distinct()
        val score = confidence?.firstOrNull()
        val certain =
            choices.size == 1 &&
                choices.first() == first &&
                (score == null || score < 0 || score >= .7f)
        return Heard(choices, certain)
    }
}
