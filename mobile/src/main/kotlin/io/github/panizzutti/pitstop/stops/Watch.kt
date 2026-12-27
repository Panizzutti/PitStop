package io.github.panizzutti.pitstop.stops

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.MediaStore
import android.util.AtomicFile
import io.github.panizzutti.pitstop.GarageApp
import io.github.panizzutti.pitstop.data.*
import java.io.*
import java.time.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*
import kotlinx.serialization.*

@kotlinx.serialization.Serializable
data class Inbox(
    val active: StopBatch? = null,
    val pending: List<StopBatch> = emptyList(),
    val places: List<Station> = emptyList(),
)

class Watch(private val app: GarageApp) {
    private val lock = Mutex()
    private val file = AtomicFile(File(app.noBackupFilesDir, "inbox.json"))
    private val _inbox = MutableStateFlow(Inbox())
    val inbox = _inbox.asStateFlow()
    val running = MutableStateFlow(false)
    val status = MutableStateFlow("")
    val directory = Directory(app)

    suspend fun open() =
        withContext(Dispatchers.IO) {
            lock.withLock {
                if (file.baseFile.exists())
                    _inbox.value = codec.decodeFromString<Inbox>(file.readFully().decodeToString())
            }
        }

    private suspend fun change(block: (Inbox) -> Inbox) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val current = _inbox.value
                val next = block(current)
                if (next != current) {
                    val out = file.startWrite()
                    try {
                        out.write(codec.encodeToString(next).toByteArray())
                        file.finishWrite(out)
                    } catch (e: Exception) {
                        file.failWrite(out)
                        throw e
                    }
                    _inbox.value = next
                }
            }
        }

    // Private stations live with the local stop queue, outside backups and sync.
    suspend fun addPlace(name: String, lat: Double, lon: Double) = change { old ->
        val label = name.trim()
        require(label.length in 1..80 && lat in -90.0..90.0 && lon in -180.0..180.0)
        val station = Station("local-" + uuid(), label, "", lat, lon)
        old.copy(places = listOf(station) + old.places)
    }

    suspend fun removePlace(id: String) = change { old ->
        old.copy(places = old.places.filterNot { it.id == id })
    }

    fun nearbyPlaces(lat: Double, lon: Double) = Stations("", inbox.value.places).nearby(lat, lon)

    suspend fun dismiss(id: String) = change { old ->
        old.copy(pending = old.pending.filterNot { it.id == id })
    }

    suspend fun begin(time: Long, stations: List<Station>) {
        val car = app.store.state.value.car ?: return
        val prefs = app.settings
        val active =
            StopBatch(
                car = car.id,
                started = time,
                date =
                    Instant.ofEpochMilli(time)
                        .atZone(ZoneId.systemDefault())
                        .toLocalDate()
                        .toString(),
                stations = stations,
                limit = prefs.getInt("limit", 10).coerceIn(2, 50),
                full = prefs.getBoolean("autoFull", true),
                auto = prefs.getBoolean("autoSave", true),
            )
        change { if (it.active == null) it.copy(active = active) else it }
    }

    suspend fun update(active: StopBatch) = change {
        if (it.active?.id == active.id) it.copy(active = active) else it
    }

    suspend fun finish(reviewOnly: Boolean): String {
        val batch = _inbox.value.active ?: return ""
        var saved = false
        if (!reviewOnly && batch.hasContent()) {
            app.store.edit { book ->
                if (book.fills.any { it.stop == batch.id }) {
                    saved = true
                    book
                } else {
                    val entries = batch.build(book)
                    if (entries == null) book
                    else {
                        saved = true
                        book.copy(fills = book.fills + entries)
                    }
                }
            }
        }
        change { old ->
            if (old.active?.id != batch.id) old
            else
                old.copy(
                    active = null,
                    pending =
                        if (!saved && batch.hasContent()) listOf(batch) + old.pending
                        else old.pending,
                )
        }
        return if (!batch.hasContent()) "" else if (saved) "saved" else "review"
    }

    fun permissions(): List<String> = buildList {
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) {
            add(Manifest.permission.READ_MEDIA_IMAGES)
            add(Manifest.permission.POST_NOTIFICATIONS)
        } else add(Manifest.permission.READ_EXTERNAL_STORAGE)
        if (Build.VERSION.SDK_INT >= 34) add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
    }

    fun allowed() =
        permissions()
            .filterNot { it == "android.permission.READ_MEDIA_VISUAL_USER_SELECTED" }
            .all { app.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    /**
     * Query only recent local camera photos. Images, OCR text, media URIs and per-image location
     * data never enter the synchronized log.
     */
    fun photos(stop: StopBatch): List<Long> {
        val media = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val id = MediaStore.Images.Media._ID
        val taken = MediaStore.Images.Media.DATE_TAKEN
        val added = MediaStore.Images.Media.DATE_ADDED
        @Suppress("DEPRECATION")
        val dir =
            if (Build.VERSION.SDK_INT >= 29) MediaStore.Images.Media.RELATIVE_PATH
            else MediaStore.Images.Media.DATA
        val args = arrayOf((stop.started / 1000).toString(), (stop.end / 1000).toString())
        val pending = if (Build.VERSION.SDK_INT >= 29) " AND is_pending=0" else ""
        val fields = arrayOf(id, taken, added, dir)
        val found = mutableListOf<Long>()
        app.contentResolver
            .query(
                media,
                fields,
                "$added >= ? AND $added <= ?$pending",
                args,
                "$added DESC, $id DESC",
            )
            ?.use { cursor ->
                while (cursor.moveToNext() && found.size < stop.limit) {
                    val path = "/" + cursor.getString(3).orEmpty().lowercase()
                    val camera =
                        "/dcim/camera" in path ||
                            "/pictures/camera" in path ||
                            ("/dcim/" in path && "screen" !in path && "thumbnail" !in path)
                    if (!camera) continue
                    val at = cursor.getLong(1).takeIf { it > 0 } ?: cursor.getLong(2) * 1000
                    if (
                        at < stop.started - 999 ||
                            at > stop.end ||
                            at > System.currentTimeMillis() + 2000
                    )
                        continue
                    found += cursor.getLong(0)
                }
            }
        return found
            .filterNot { it in stop.seen }
            .take((stop.limit - stop.seen.size).coerceAtLeast(0))
            .asReversed()
    }

    suspend fun inspect(id: Long): PhotoHit? {
        val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
        val cpu =
            app.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PitStop:scan")
        cpu.acquire(120_000)
        try {
            val bitmap = Scanner.photo(app.contentResolver, uri)
            try {
                val hit = Scanner.inspectStop(bitmap) ?: return null
                return PhotoHit(hit.receipt, hit.verifiedOdo, hit.choices.map { it.value })
            } finally {
                bitmap.recycle()
            }
        } finally {
            if (cpu.isHeld) cpu.release()
        }
    }
}
