package io.github.panizzutti.pitstop.adr

/**
 * Progress is local and reversible. Repeated passes, days on the road and distance earn no extra
 * credit.
 */
class CollectionStats(catalog: Catalog, journal: Journal) {
    private val found = journal.seen.keys.mapNotNull { catalog[it] }
    val distinct = found.size
    val level = thresholds.indexOfLast { it <= distinct } + 1
    val target = thresholds.getOrNull(level)
    val fraction =
        target?.let { upper ->
            val lower = thresholds[level - 1]
            (distinct - lower).toFloat() / (upper - lower)
        } ?: 1f
    val grades = found.groupingBy { journal.rank(it) }.eachCount()
    val classes = found.map { it.adrClass }.distinct().size
    val baseGrades = found.map { it.base }.distinct().size
    val fuels = found.count { it.un == "1202" || it.un == "1203" }
    val cold = found.count { it.adrClass == "2" && it.hazards.any { h -> h.startsWith("22") } }

    companion object {
        private val thresholds = listOf(0, 3, 10, 25, 50, 100, 250)
    }
}
