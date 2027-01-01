package io.github.panizzutti.pitstop.data

import java.security.MessageDigest
import java.util.Base64
import kotlinx.serialization.encodeToString

fun Row.payload(): String =
    when (this) {
        is Vehicle -> codec.encodeToString(this)
        is Fill -> codec.encodeToString(this)
        is Cost -> codec.encodeToString(this)
        is Drive -> codec.encodeToString(this)
        else -> error("Unknown record")
    }

fun digest(bytes: ByteArray): String =
    Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes))

fun Book.hashes() = all().associate { it.id to digest(it.payload().toByteArray()) }

data class Preview(
    val combined: Book,
    val conflicts: Int,
    val received: Int,
    val sent: Int,
    val deletions: Int,
)

// Last common hashes always belong to one configured server. A missing hash
// is a new row. A missing row with a known hash is an intentional deletion.
fun merge(phone: Book, cloud: Book, base: Map<String, String>, preferPhone: Boolean): Preview {
    val local = phone.all().associateBy { it.id }
    val remote = cloud.all().associateBy { it.id }
    val lh = phone.hashes()
    val rh = cloud.hashes()
    val out = linkedMapOf<String, Row>()
    val conflicts = mutableSetOf<String>()

    // Removing a vehicle deletes its entire history on that device. If the other device
    // changed the car or added/edited a child, resolve the whole garage entry together.
    // Otherwise an unchanged trip looks like an independent, uncontested deletion even
    // when the user explicitly keeps the car that owns it.
    val removedCars =
        (phone.vehicles + cloud.vehicles)
            .map { it.id }
            .filterTo(mutableSetOf()) { it in base && (it !in local || it !in remote) }
    fun Row.vehicleId() = if (this is Owned) car else id
    val contested = mutableSetOf<String>()
    if (removedCars.isNotEmpty()) {
        fun checkChildren(rows: Collection<Row>, hashes: Map<String, String>) {
            for (row in rows) {
                val car = row.vehicleId()
                if (car in removedCars && hashes[row.id] != base[row.id]) contested += car
            }
        }
        checkChildren(local.values, lh)
        checkChildren(remote.values, rh)
        conflicts += contested
    }
    for (id in local.keys + remote.keys) {
        val l = lh[id]
        val r = rh[id]
        val chosen =
            when {
                (local[id] ?: remote.getValue(id)).vehicleId() in contested ->
                    if (preferPhone) local[id] else remote[id]
                l == r -> local[id]
                l == base[id] -> remote[id]
                r == base[id] -> local[id]
                else -> {
                    conflicts += id
                    if (preferPhone) local[id] else remote[id]
                }
            }
        if (chosen != null) out[id] = chosen
    }
    // A car removed on one device may still own a new drive on the other.
    // Ask before either losing the new record or restoring its parent.
    val orphans = out.values.filterIsInstance<Owned>().filter { out[it.car] !is Vehicle }
    for (row in orphans) {
        conflicts += row.car
        val owner = (if (preferPhone) local else remote)[row.car]
        if (owner is Vehicle) out[owner.id] = owner else out.remove(row.id)
    }
    val combined = Book.from(out.values)
    val hashes = combined.hashes()
    return Preview(
        combined,
        conflicts.size,
        (lh.keys + hashes.keys).count { lh[it] != hashes[it] },
        (rh.keys + hashes.keys).count { rh[it] != hashes[it] },
        (lh.keys + rh.keys).count { it !in hashes },
    )
}
