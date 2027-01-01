package io.github.panizzutti.pitstop.adr

import io.github.panizzutti.pitstop.i18n.Language
import java.io.BufferedReader
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** ADR orange panel. The UN number is a string because its leading zeroes matter. */
data class Plate(val un: String, val hin: String = "") {
    init {
        require(isUn(un) && (hin.isEmpty() || hazard.matches(hin)))
    }

    val shown
        get() = if (hin.isEmpty()) "UN $un" else "$hin / $un"

    companion object {
        private val hazard = Regex("""(?:X?[0-9]{2,3}|1\.5D)""")

        fun isUn(s: String) = s.length == 4 && s.all { it in '0'..'9' }

        fun of(un: String, hin: String = ""): Plate? =
            if (isUn(un) && (hin.isEmpty() || hazard.matches(hin))) Plate(un, hin) else null
    }
}

data class Terms(val en: String, val it: String) {
    operator fun invoke(language: Language) = language(en, it)

    operator fun invoke(italian: Boolean) = if (italian) it else en
}

enum class Rarity(val title: Terms) {
    COMMON(Terms("Common", "Comune")),
    UNCOMMON(Terms("Uncommon", "Non comune")),
    RARE(Terms("Rare", "Raro")),
    EPIC(Terms("Epic", "Epico")),
    LEGENDARY(Terms("Legendary", "Leggendario")),
}

data class Variant(val hazards: Set<String>, val labels: List<String>)

/** One card per number, retaining the alternative hazard labels and compatible upper rows. */
class Good(
    val un: String,
    val name: Terms,
    val adrClass: String,
    val variants: List<Variant>,
    val guides: List<Int>,
    val use: Terms,
    val useKey: String,
    val references: List<String>,
    val tablePage: Int?,
    val status: String,
    val base: Rarity,
    val destination: Int,
    val ticino: Int,
    val generic: Boolean,
    val industry: Industry? = null,
) {
    val hazards = variants.flatMap { it.hazards }.distinct()

    fun accepts(hin: String) = hin.isEmpty() || hin in hazards

    fun labels(hin: String): List<String> =
        variants.filter { hin.isEmpty() || hin in it.hazards }.flatMap { it.labels }.distinct()

    // Keep regional fuel aliases searchable on both sides of a border.
    val searchText: String =
        searchable(
            listOfNotNull(
                    name.en,
                    name.it,
                    synonyms[un],
                    hazards.joinToString(" "),
                    industry?.title?.en,
                    industry?.title?.it,
                )
                .joinToString(" ")
        )

    // Personal sightings can only lower the initial rarity. Repeated taps on one day have no
    // effect.
    fun rarity(days: Int): Rarity {
        val max =
            when {
                days >= 15 -> Rarity.COMMON
                days >= 8 -> Rarity.UNCOMMON
                days >= 4 -> Rarity.RARE
                days >= 2 -> Rarity.EPIC
                else -> Rarity.LEGENDARY
            }
        return minOf(max, base)
    }

    companion object {
        private val synonyms =
            mapOf(
                "1202" to
                    "gasolio diesel nafta HVO heating oil gazole gasoil mazout heizöl heizoel",
                "1203" to
                    "petrol gasoline super verde unleaded E5 E10 benzina Benzin essence sans plomb SP95 SP98",
                "1965" to "butano propano GPL LPG butane propane Flüssiggas Autogas",
                "1971" to "gas naturale CNG GNC metano Erdgas gaz naturel méthane",
                "1972" to "LNG GNL methane",
                "2187" to "CO2 carbon dioxide biossido di carbonio",
                "1013" to "CO2 biossido di carbonio",
                "3257" to "bitume bitumen asfalto asphalt",
                "1824" to "idrossido di sodio NaOH",
                "1823" to "idrossido di sodio NaOH",
                "1863" to "jet A1 jet A-1 cherosene kerosene",
                "1791" to "bleach candeggina",
                "1789" to "acido muriatico HCl",
                "1170" to "alcool alcol etilico",
                "1219" to "isopropanolo isopropanol",
                "3475" to "E85",
                "1845" to "CO2",
                "1073" to "LOX",
                "1977" to "LN2",
                "1005" to "NH3",
                "1830" to "H2SO4",
            )
    }
}

private val marks = Regex("\\p{M}+")
private val spaces = Regex("\\s+")

private fun searchable(value: String) =
    Normalizer.normalize(value, Normalizer.Form.NFD)
        .replace(marks, "")
        .lowercase(Locale.ROOT)
        .replace('’', '\'')

class Catalog private constructor(val goods: List<Good>) {
    private val byNumber = goods.associateBy { it.un }

    operator fun get(un: String): Good? = byNumber[un]

    fun matches(plate: Plate) = get(plate.un)?.accepts(plate.hin) == true

    fun search(query: String): List<Good> {
        val q = searchable(query.take(96)).trim()
        if (q.isEmpty()) return goods
        PlateReader.read(q)?.let { p ->
            return listOfNotNull(get(p.un)?.takeIf { it.accepts(p.hin) })
        }
        val words = q.split(spaces).filterNot { it == "un" || it == "onu" }
        return goods
            .filter { g ->
                words.all { w ->
                    if (w.length >= 3 && w.all { it.isDigit() })
                        g.un.startsWith(w) || w in g.hazards
                    else g.un.startsWith(w) || g.searchText.contains(w)
                }
            }
            .sortedByDescending { it.un.startsWith(q) }
    }

    companion object {
        const val COUNT = 2351

        fun read(uses: BufferedReader, entries: BufferedReader): Catalog {
            val descriptions =
                uses
                    .lineSequence()
                    .associate {
                        val cols = it.split('\t')
                        require(cols.size in 4..5 && Plate.isUn(cols[0]))
                        val references = cols[3].split(',')
                        require(
                            references.all { it == "A" || it == "W" || it in Sources.materials }
                        )
                        cols[0] to
                            Triple(
                                Terms(cols[1], cols[2]),
                                references,
                                cols.getOrNull(4)?.let(Industry::valueOf),
                            )
                    }
                    .also { require(it.size == COUNT) }
            val cards =
                entries
                    .lineSequence()
                    .map { line ->
                        val c = line.split('\t')
                        require(c.size == 13 && Plate.isUn(c[0]))
                        val (description, credits, industry) = descriptions.getValue(c[0])
                        val variants =
                            c[4].split('|').map {
                                Variant(
                                    it.substringBefore(':')
                                        .split(',')
                                        .filterNot { h -> h == "-" }
                                        .toSet(),
                                    it.substringAfter(':').split('+'),
                                )
                            }
                        Good(
                            c[0],
                            Terms(c[1], c[2]),
                            c[3],
                            variants,
                            if (c[5] == "-") emptyList() else c[5].split(',').map(String::toInt),
                            description,
                            c[6],
                            credits,
                            c[12].toIntOrNull(),
                            c[7],
                            Rarity.entries[c[8].toInt() - 1],
                            c[9].toInt(),
                            c[10].toInt(),
                            c[11] == "1",
                            industry,
                        )
                    }
                    .toList()
            require(cards.size == COUNT && cards.zipWithNext().all { (a, b) -> a.un < b.un })
            return Catalog(cards)
        }
    }
}

data class Sighting(val id: String, val plate: Plate, val at: Long)

class Seen(val items: List<Sighting>, zone: ZoneId = ZoneId.systemDefault()) {
    val last = items.first()
    val days =
        items.mapTo(mutableSetOf()) { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() }.size
}

class Journal(sightings: List<Sighting>) {
    val history = sightings.sortedByDescending { it.at }
    val seen = history.groupBy { it.plate.un }.mapValues { Seen(it.value) }

    fun rank(g: Good) = g.rarity(seen[g.un]?.days ?: 0)
}
