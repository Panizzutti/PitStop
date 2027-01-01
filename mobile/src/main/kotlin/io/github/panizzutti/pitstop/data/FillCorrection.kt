package io.github.panizzutti.pitstop.data

import kotlinx.serialization.Serializable

/**
 * A single local undo, never part of Book, API payloads, CSV or exported backups. Explicit
 * deletions, garage restores and server replacements cannot create undo records.
 */
@Serializable
internal data class FillCorrection(
    val before: List<Fill>,
    val after: List<Fill>,
    val day: String? = null,
) {
    val car
        get() = after.first().car

    fun current(book: Book): Boolean {
        val anchor = after.firstOrNull() ?: return false
        if (day != null) {
            val affected = after.associateBy { it.id }
            val stops = after.map { it.stop }.filter(String::isNotBlank).toSet()
            return (before + after).all { it.car == anchor.car && it.date == day } &&
                before.all { it.id in affected } &&
                affected.size == after.size &&
                before.distinctBy { it.id }.size == before.size &&
                book.fills
                    .filter { it.id in affected || it.car == anchor.car && it.stop in stops }
                    .sortedBy { it.id } == after
        }
        if (
            before.isEmpty() ||
                before.size != after.size ||
                before.map { it.id } != after.map { it.id } ||
                (before + after).any { it.car != anchor.car || it.stop != anchor.stop }
        )
            return false
        return book.stopRows(anchor) == after
    }

    fun restored(book: Book): Book {
        check(current(book)) { "stale" }
        val original = before.associateBy { it.id }
        val affected = after.mapTo(hashSetOf()) { it.id }
        return book.copy(
            fills = book.fills.mapNotNull { if (it.id in affected) original[it.id] else it }
        )
    }
}

private fun Book.stopRows(row: Fill): List<Fill> =
    fills
        .filter {
            it.car == row.car && (if (row.stop.isBlank()) it.id == row.id else it.stop == row.stop)
        }
        .sortedBy { it.id }

internal fun Book.newCorrection(next: Book): FillCorrection? {
    if (fills == next.fills || fills.size != next.fills.size) return null
    val newer = next.fills.associateBy { it.id }
    val changed = fills.filter { it != newer[it.id] }
    val anchor = changed.firstOrNull() ?: return null
    val before = stopRows(anchor)
    if (before.size > 10 || !before.containsAll(changed)) return null
    val correction = FillCorrection(before, next.stopRows(anchor))
    return correction.takeIf { it.current(next) }
}

/** Only an explicitly accepted comparison can include newly created rows in an undo. */
internal fun Book.dayCorrection(next: Book, car: String, date: String): FillCorrection {
    val old = fills.associateBy { it.id }
    val diff = next.fills.filter { it != old[it.id] }
    val sites = diff.map { it.stop }.filter(String::isNotBlank).toSet()
    val after =
        next.fills.filter { it in diff || it.car == car && it.stop in sites }.sortedBy { it.id }
    val result = FillCorrection(after.mapNotNull { old[it.id] }, after, date)
    check(result.current(next) && result.car == car && result.restored(next) == this) { "stale" }
    return result
}
