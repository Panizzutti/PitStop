package io.github.panizzutti.pitstop.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.database.sqlite.transaction
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.*

private class Db(context: Context) : SQLiteOpenHelper(context, "garage.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE records (id TEXT PRIMARY KEY NOT NULL, kind TEXT NOT NULL, payload TEXT NOT NULL)"
        )
        db.execSQL("CREATE TABLE metadata (name TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)")
        db.execSQL("CREATE TABLE baseline (id TEXT PRIMARY KEY NOT NULL, digest TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) =
        error("Unknown schema")
}

data class Local(
    val book: Book = Book(),
    val selected: String = "",
    val lastSync: Long = 0,
    val ready: Boolean = false,
    val failed: Boolean = false,
) {
    val car: Vehicle?
        get() = book.vehicles.find { it.id == selected } ?: book.vehicles.firstOrNull()
}

class Store(context: Context) : AutoCloseable {
    private val db = Db(context)
    private val lock = Mutex()
    private val _state = MutableStateFlow(Local())
    val state = _state.asStateFlow()
    private val prefs = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    override fun close() = db.close()

    suspend fun open() =
        withContext(Dispatchers.IO) {
            lock.withLock {
                if (_state.value.ready) return@withLock
                try {
                    val rows = mutableListOf<Row>()
                    db.readableDatabase
                        .rawQuery("SELECT kind, payload FROM records ORDER BY rowid", null)
                        .use { r ->
                            while (r.moveToNext()) {
                                val p = r.getString(1)
                                rows +=
                                    when (r.getString(0)) {
                                        "v" -> codec.decodeFromString<Vehicle>(p)
                                        "f" -> codec.decodeFromString<Fill>(p)
                                        "c" -> codec.decodeFromString<Cost>(p)
                                        "d" -> codec.decodeFromString<Drive>(p)
                                        else -> error("Unknown kind")
                                    }
                            }
                        }
                    val meta = metadata()
                    _state.value =
                        Local(
                            Book.from(rows),
                            prefs.getString("selected", "").orEmpty(),
                            meta["last"]?.toLongOrNull() ?: 0,
                            ready = true,
                        )
                } catch (_: Exception) {
                    _state.value = Local(failed = true)
                }
            }
        }

    private fun metadata() = buildMap {
        db.readableDatabase.rawQuery("SELECT name, value FROM metadata", null).use { q ->
            while (q.moveToNext()) put(q.getString(0), q.getString(1))
        }
    }

    fun select(id: String) {
        prefs.edit().putString("selected", id).apply()
        _state.update { it.copy(selected = id) }
    }

    // Serialize the opening of a photo window with vehicle removal and garage replacement.
    // The block may write the separate stop inbox, never the garage itself.
    internal suspend fun withVehicle(id: String, block: suspend (Book) -> Unit) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                if (_state.value.car?.id == id) block(current())
            }
        }

    suspend fun edit(transform: (Book) -> Book) =
        withContext(Dispatchers.IO) {
            lock.withLock { persist(transform(current()).checked()) }
        }

    private fun current(): Book = _state.value.also { check(it.ready) }.book

    // Only changed rows are written. A drive is split before reaching the
    // SQLite cursor window limit. Update the sync watermark in the same commit.
    private fun persist(book: Book, origin: String? = null) {
        val old = current().all().associateBy { it.id }
        val fresh = book.all().associateBy { it.id }
        val database = db.writableDatabase
        val now = System.currentTimeMillis()
        database.transaction {
            for (id in old.keys - fresh.keys) database.delete("records", "id=?", arrayOf(id))
            // SQLite REPLACE normally allocates a new rowid. Preserve it so edits
            // don't change the default car or reorder purchases after a restart.
            database
                .compileStatement(
                    "INSERT OR REPLACE INTO records(rowid,id,kind,payload) " +
                        "VALUES ((SELECT rowid FROM records WHERE id=?1),?1,?2,?3)"
                )
                .use { st ->
                    for ((id, row) in fresh) {
                        if (old[id] == row) continue
                        val kind =
                            when (row) {
                                is Vehicle -> "v"
                                is Fill -> "f"
                                is Cost -> "c"
                                is Drive -> "d"
                                else -> error("record")
                            }
                        val payload = row.payload()
                        require(payload.toByteArray().size <= 1_800_000)
                        st.bindString(1, id)
                        st.bindString(2, kind)
                        st.bindString(3, payload)
                        st.executeInsert()
                    }
                }
            if (origin != null) {
                database.delete("baseline", null, null)
                database.compileStatement("INSERT INTO baseline VALUES (?,?)").use { st ->
                    if (origin.isNotEmpty())
                        for ((id, hash) in book.hashes()) {
                            st.bindString(1, id)
                            st.bindString(2, hash)
                            st.executeInsert()
                        }
                }
                database.execSQL(
                    "INSERT OR REPLACE INTO metadata VALUES ('origin',?)",
                    arrayOf(origin),
                )
                database.execSQL(
                    "INSERT OR REPLACE INTO metadata VALUES ('last',?)",
                    arrayOf(if (origin.isBlank()) "0" else now.toString()),
                )
            }
        }
        _state.update {
            it.copy(
                book = book,
                lastSync =
                    when (origin) {
                        null -> it.lastSync
                        "" -> 0
                        else -> now
                    },
            )
        }
    }

    suspend fun plan(api: Api) =
        withContext(Dispatchers.IO) {
            val remote = api.fetch()
            lock.withLock {
                val base = mutableMapOf<String, String>()
                if (api.origin == metadata()["origin"]) {
                    db.readableDatabase.rawQuery("SELECT id, digest FROM baseline", null).use { q ->
                        while (q.moveToNext()) base[q.getString(0)] = q.getString(1)
                    }
                }
                val local = current()
                Plan(
                    local,
                    remote.etag,
                    api.origin,
                    merge(local, remote.book, base, true),
                    merge(local, remote.book, base, false),
                )
            }
        }

    suspend fun confirm(api: Api, plan: Plan, phone: Boolean, allowed: (Book) -> Boolean) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                check(plan.original == current() && api.origin == plan.origin) { "stale" }
                val book = (if (phone) plan.phone else plan.server).combined
                check(allowed(book)) { "stale" }
                api.put(plan.etag, book)
                persist(book, api.origin)
            }
        }

    suspend fun restore(replacement: Book, allowed: () -> Boolean = { true }) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                check(allowed()) { "stale" }
                persist(replacement.checked(), "")
            }
        }
}

data class Plan(
    val original: Book,
    val etag: String,
    val origin: String,
    val phone: Preview,
    val server: Preview,
)
