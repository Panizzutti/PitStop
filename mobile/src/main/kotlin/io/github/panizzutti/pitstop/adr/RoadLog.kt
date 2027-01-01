package io.github.panizzutti.pitstop.adr

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Personal, not tied to a garage, car or route. Never sent to a PitStop server. */
class RoadLog(context: Context) : SQLiteOpenHelper(context, "sightings.db", null, 1) {
    private val lock = Mutex()

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE sightings (id TEXT PRIMARY KEY NOT NULL, un TEXT NOT NULL, hin TEXT NOT NULL, at_ms INTEGER NOT NULL)"
        )
        db.execSQL("CREATE INDEX sightings_by_time ON sightings(at_ms)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) =
        error("Unknown sightings schema")

    private fun read(db: SQLiteDatabase): List<Sighting> =
        db.rawQuery("SELECT id,un,hin,at_ms FROM sightings ORDER BY at_ms DESC,rowid DESC", null)
            .use { cur ->
                buildList {
                    while (cur.moveToNext()) add(
                        Sighting(
                            cur.getString(0),
                            Plate(cur.getString(1), cur.getString(2)),
                            cur.getLong(3),
                        )
                    )
                }
            }

    private fun insert(db: SQLiteDatabase, hit: Sighting) {
        db.execSQL(
            "INSERT INTO sightings(id,un,hin,at_ms) VALUES(?,?,?,?)",
            arrayOf<Any>(hit.id, hit.plate.un, hit.plate.hin, hit.at),
        )
    }

    suspend fun open() =
        withContext(Dispatchers.IO) { lock.withLock { Journal(read(readableDatabase)) } }

    private suspend fun write(block: (SQLiteDatabase) -> Unit) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val db = writableDatabase
                db.beginTransaction()
                try {
                    block(db)
                    Journal(read(db)).also { db.setTransactionSuccessful() }
                } finally {
                    db.endTransaction()
                }
            }
        }

    suspend fun add(hit: Sighting, catalog: Catalog) = write { db ->
        require(catalog.matches(hit.plate))
        insert(db, hit)
    }

    suspend fun replace(hit: Sighting, catalog: Catalog) = write { db ->
        require(catalog.matches(hit.plate))
        db.execSQL(
            "UPDATE sightings SET un=?,hin=? WHERE id=?",
            arrayOf(hit.plate.un, hit.plate.hin, hit.id),
        )
    }

    suspend fun remove(id: String) = write { db ->
        db.delete("sightings", "id=?", arrayOf(id))
    }

    suspend fun merge(hits: List<Sighting>, catalog: Catalog) = write { db ->
        val existing = read(db).associateBy { it.id }
        for (hit in hits) {
            require(catalog.matches(hit.plate))
            val old = existing[hit.id]
            if (old == null) insert(db, hit) else require(old == hit)
        }
    }
}

@Serializable
private data class Entry(val id: String, val un: String, val hin: String, val at: Long)

@Serializable private data class Backup(val pitstopSightings: Int, val entries: List<Entry>)

object SightingsBackup {
    const val LIMIT = 16 * 1024 * 1024

    fun encode(journal: Journal): String =
        Json.encodeToString(
            Backup(
                1,
                journal.history.map { Entry(it.id, it.plate.un, it.plate.hin, it.at) },
            )
        )

    fun decode(value: String, catalog: Catalog): List<Sighting> {
        require(value.length <= LIMIT && value.encodeToByteArray().size <= LIMIT)
        val data = Json.decodeFromString<Backup>(value)
        // The size limit already bounds the number of records. A backup created
        // within that limit must still import after merging multiple devices.
        require(data.pitstopSightings == 1)
        val seen = hashSetOf<String>()
        return data.entries.map { e ->
            require(e.id.length == 36 && UUID.fromString(e.id).toString() == e.id && seen.add(e.id))
            require(e.at in 0..253402300799999L)
            val plate = Plate(e.un, e.hin)
            require(catalog.matches(plate))
            Sighting(e.id, plate, e.at)
        }
    }
}

fun freshSighting(plate: Plate, at: Long = Instant.now().toEpochMilli()) =
    Sighting(UUID.randomUUID().toString(), plate, at)
