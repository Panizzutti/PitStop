package io.github.panizzutti.pitstop.journal

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.database.sqlite.transaction
import io.github.panizzutti.pitstop.GarageApp
import io.github.panizzutti.pitstop.data.Reading
import io.github.panizzutti.pitstop.data.codec
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.encodeToString

internal data class TracePoint(
    val at: Long,
    val lat: Double,
    val lon: Double,
    val start: Boolean = false,
)

internal fun traceKey(car: String) = "routeOnDevice.$car"

/** Private, device-only data. The JSON book, exports and sync protocol have no coordinates here. */
internal class JourneyStore(private val app: GarageApp) :
    SQLiteOpenHelper(app, "journeys.db", null, 2) {
    private val worker = Dispatchers.IO.limitedParallelism(1)
    val version = MutableStateFlow(0)
    val failed = MutableStateFlow(false)

    val moments = MomentBuffer { m, create ->
        app.scope.launch(worker) {
            guard {
                if (app.store.state.value.book.vehicles.any { it.id == m.car }) persist(m, create)
            }
        }
    }

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    private fun createChunks(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE moment_chunk(
                id TEXT NOT NULL REFERENCES moment(id) ON DELETE CASCADE,
                first_index INTEGER NOT NULL, data BLOB NOT NULL,
                PRIMARY KEY(id,first_index))"""
        )
    }

    override fun onCreate(db: SQLiteDatabase) {

        db.execSQL(
            """CREATE TABLE moment(
            id TEXT PRIMARY KEY,car TEXT NOT NULL,trip TEXT,at INTEGER NOT NULL,
            first INTEGER NOT NULL,last INTEGER NOT NULL,n INTEGER NOT NULL,
            note TEXT NOT NULL DEFAULT '',rpm REAL,kph REAL,data BLOB NOT NULL)"""
        )
        db.execSQL("CREATE INDEX moments_car ON moment(car,at DESC)")
        createChunks(db)
        db.execSQL(
            """CREATE TABLE route(
            car TEXT NOT NULL, trip TEXT NOT NULL, at INTEGER NOT NULL,
            lat REAL NOT NULL,lon REAL NOT NULL,breakpoint INTEGER NOT NULL,
            PRIMARY KEY(car,trip,at)) WITHOUT ROWID"""
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // The original blob represents a complete clip. It remains readable with no extra chunks.
        if (oldVersion < 2) createChunks(db)
    }

    private inline fun guard(block: () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed.value = true
        }
    }

    suspend fun flush() = withContext(worker) { Unit }

    private fun encode(points: List<Reading>) =
        ByteArrayOutputStream()
            .apply {
                GZIPOutputStream(this).bufferedWriter(Charsets.UTF_8).use {
                    it.write(codec.encodeToString(points))
                }
            }
            .toByteArray()

    private fun decode(bytes: ByteArray): List<Reading> =
        GZIPInputStream(bytes.inputStream()).bufferedReader(Charsets.UTF_8).use {
            codec.decodeFromString(it.readText())
        }

    private fun persist(m: Moment, create: Boolean) {
        val db = writableDatabase
        val args = arrayOf(m.car, m.id)
        // The tail can still change in its 100 ms slot. Rewrite just that point and new samples,
        // keeping all compression and disk access off the OBD reader.
        val offset =
            if (create) 0
            else
                db.rawQuery(
                        "SELECT n FROM moment WHERE car=? AND id=?",
                        args,
                    )
                    .use { cursor ->
                        if (!cursor.moveToFirst()) return
                        cursor.getInt(0) - 1
                    }
        check(offset in m.points.indices)
        val chunk = m.points.subList(offset, m.points.size)
        val bytes = encode(chunk)
        val values =
            ContentValues().apply {
                put("first", m.points.first().at)
                put("last", m.points.last().at)
                put("n", m.points.size)
                put("rpm", m.points.asSequence().mapNotNull { it.rpm }.maxOrNull())
                put("kph", m.points.asSequence().mapNotNull { it.speed }.maxOrNull())
            }
        if (create) {
            values.put("id", m.id)
            values.put("car", m.car)
            values.put("trip", m.drive)
            values.put("at", m.at)
            values.put("data", bytes)
            db.insertOrThrow("moment", null, values)
        } else {
            db.transaction {
                // A deleted marker stays deleted and edits to its note survive later updates.
                if (update("moment", values, "car=? AND id=?", args) == 1) {
                    replaceOrThrow(
                        "moment_chunk",
                        null,
                        ContentValues().apply {
                            put("id", m.id)
                            put("first_index", offset)
                            put("data", bytes)
                        },
                    )
                }
            }
        }
        version.value++
    }

    suspend fun cards(car: String) =
        withContext(worker) {
            readableDatabase
                .rawQuery(
                    "SELECT id,at,first,last,n,note,rpm,kph FROM moment WHERE car=? ORDER BY at DESC",
                    arrayOf(car),
                )
                .use { c ->
                    buildList {
                        while (c.moveToNext()) add(
                            MomentCard(
                                c.getString(0),
                                c.getLong(1),
                                c.getLong(2),
                                c.getLong(3),
                                c.getInt(4),
                                c.getString(5),
                                if (c.isNull(6)) null else c.getDouble(6),
                                if (c.isNull(7)) null else c.getDouble(7),
                            )
                        )
                    }
                }
        }

    suspend fun moment(car: String, id: String): Moment? =
        withContext(worker) {
            val db = readableDatabase
            db.rawQuery(
                    "SELECT trip,at,data,note,n FROM moment WHERE car=? AND id=?",
                    arrayOf(car, id),
                )
                .use { c ->
                    if (!c.moveToFirst()) return@use null
                    val points = decode(c.getBlob(2)).toMutableList()
                    db.rawQuery(
                            "SELECT first_index,data FROM moment_chunk WHERE id=? ORDER BY first_index",
                            arrayOf(id),
                        )
                        .use { chunks ->
                            while (chunks.moveToNext()) {
                                val offset = chunks.getInt(0)
                                check(offset == points.lastIndex)
                                points.removeAt(offset)
                                points.addAll(decode(chunks.getBlob(1)))
                            }
                        }
                    check(points.size == c.getInt(4) && points.isNotEmpty())
                    Moment(id, car, c.getString(0), c.getLong(1), points, c.getString(3))
                }
        }

    suspend fun annotate(car: String, id: String, note: String) =
        withContext(worker) {
            val values = ContentValues().apply { put("note", note.trim().take(500)) }
            check(
                writableDatabase.update("moment", values, "car=? AND id=?", arrayOf(car, id)) == 1
            )
            version.value++
        }

    suspend fun delete(car: String, id: String) =
        withContext(worker) {
            if (writableDatabase.delete("moment", "car=? AND id=?", arrayOf(car, id)) > 0)
                moments.forget(id)
            version.value++
        }

    suspend fun append(car: String, id: String, points: List<TracePoint>) =
        withContext(worker) {
            guard {
                if (points.isEmpty() || !app.settings.getBoolean(traceKey(car), false)) return@guard
                val db = writableDatabase
                db.beginTransaction()
                try {
                    db.compileStatement("INSERT OR REPLACE INTO route VALUES(?,?,?,?,?,?)").use { q
                        ->
                        q.bindString(1, car)
                        q.bindString(2, id)
                        for (p in points) {
                            q.bindLong(3, p.at)
                            q.bindDouble(4, p.lat)
                            q.bindDouble(5, p.lon)
                            q.bindLong(6, if (p.start) 1L else 0L)
                            q.executeInsert()
                        }
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            }
        }

    suspend fun trace(car: String, id: String, from: Long, to: Long) =
        withContext(worker) {
            readableDatabase
                .rawQuery(
                    "SELECT at,lat,lon,breakpoint FROM route WHERE car=? AND trip=? AND at BETWEEN ? AND ? ORDER BY at",
                    arrayOf(car, id, from.toString(), to.toString()),
                )
                .use { c ->
                    buildList {
                        while (c.moveToNext()) add(
                            TracePoint(
                                c.getLong(0),
                                c.getDouble(1),
                                c.getDouble(2),
                                c.getInt(3) == 1,
                            )
                        )
                    }
                }
        }

    suspend fun eraseRoutes(car: String, id: String? = null) =
        withContext(worker) {
            if (id == null) writableDatabase.delete("route", "car=?", arrayOf(car))
            else writableDatabase.delete("route", "car=? AND trip=?", arrayOf(car, id))
            version.value++
        }

    suspend fun prune() =
        withContext(worker) {
            guard {
                val state = app.store.state.value
                if (!state.ready || state.failed) return@guard
                val book = state.book
                val cars = book.vehicles.map { it.id }.toSet()
                val drives = book.drives.map { it.car to it.id }.toSet()
                val db = writableDatabase
                for (table in listOf("route", "moment")) {
                    val removed =
                        db.rawQuery("SELECT DISTINCT car,trip FROM $table", null).use { c ->
                            buildList {
                                while (c.moveToNext()) {
                                    val car = c.getString(0)
                                    val trip = c.getString(1)
                                    if (
                                        car !in cars ||
                                            (table == "route" && (car to trip) !in drives)
                                    )
                                        add(car to trip)
                                }
                            }
                        }
                    removed.forEach { (car, trip) ->
                        if (table == "moment") db.delete("moment", "car=?", arrayOf(car))
                        else db.delete("route", "car=? AND trip=?", arrayOf(car, trip))
                    }
                    if (removed.isNotEmpty()) version.value++
                }
            }
        }
}
