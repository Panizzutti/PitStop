package io.github.panizzutti.pitstop.stops

import android.content.Context
import android.util.AtomicFile
import io.github.panizzutti.pitstop.data.*
import java.io.*
import java.net.URL
import java.time.*
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.*
import kotlinx.serialization.json.*

class Directory(context: Context) {
    private val cache = AtomicFile(File(context.noBackupFilesDir, "stations-v1"))
    private val mutex = Mutex()
    @Volatile private var stations: Stations? = null
    @Volatile private var nextRefresh = 0L

    private fun get(path: String, max: Int): ByteArray {
        val conn = URL(path).openConnection() as HttpsURLConnection
        return try {
            conn.connectTimeout = 12_000
            conn.readTimeout = 25_000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty(
                "User-Agent",
                "PitStop-Android/" + io.github.panizzutti.pitstop.BuildConfig.VERSION_NAME,
            )
            require(conn.responseCode == 200)
            conn.inputStream.bounded(max)
        } finally {
            conn.disconnect()
        }
    }

    private fun parse(a: ByteArray, b: ByteArray) =
        Stations.parse(a.decodeToString(), b.decodeToString()).also {
            require(it.all.size > 5000 && it.all.count { s -> s.prices.isNotEmpty() } > 5000)
        }

    private fun cached(): Stations? = runCatching {
        DataInputStream(BufferedInputStream(cache.openRead())).use { input ->
            fun part(): ByteArray {
                val n = input.readInt()
                require(n in 1..16000000)
                return ByteArray(n).also { input.readFully(it) }
            }
            parse(part(), part())
        }
    }
        .getOrNull()

    // The map can display its existing snapshot while a refresh is in flight.
    suspend fun snapshot(): Stations? =
        stations
            ?: withContext(Dispatchers.IO) {
                mutex.withLock { stations ?: cached().also { stations = it } }
            }

    // The full national index is downloaded, so looking up a position locally
    // discloses neither a coordinate nor a station to a map provider.
    suspend fun index(force: Boolean = false): Stations =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val previous = stations ?: cached().also { stations = it }
                val now = System.currentTimeMillis()
                if (
                    !force &&
                        previous != null &&
                        (now < nextRefresh ||
                            now - cache.baseFile.lastModified() in 0..(12 * 3600_000L))
                )
                    return@withLock previous
                if (!force && now < nextRefresh && previous == null) throw IOException()
                nextRefresh = now + 15 * 60_000
                try {
                    val root = "https://www.mimit.gov.it/images/exportCSV/"
                    val (a, b) =
                        coroutineScope {
                            val registry = async {
                                get(root + "anagrafica_impianti_attivi.csv", 16000000)
                            }
                            val prices = async { get(root + "prezzo_alle_8.csv", 16000000) }
                            registry.await() to prices.await()
                        }
                    val updated = parse(a, b)
                    val stream = cache.startWrite()
                    try {
                        val out = DataOutputStream(BufferedOutputStream(stream))
                        for (data in listOf(a, b)) {
                            out.writeInt(data.size)
                            out.write(data)
                        }
                        out.flush()
                        cache.finishWrite(stream)
                    } catch (e: Exception) {
                        cache.failWrite(stream)
                        throw e
                    }
                    stations = updated
                    updated
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (force || previous == null) throw e
                    previous
                }
            }
        }

    // Optional real-time lookup. Unlike the index, this sends a public
    // station identifier to Osservaprezzi. No image or GPS data goes with it.
    suspend fun live(station: Station): Station =
        withContext(Dispatchers.IO) {
            require(station.id.all { it.isDigit() } && station.id.isNotBlank())
            val path = "https://carburanti.mise.gov.it/ospzApi/registry/servicearea/" + station.id
            val obj = codec.parseToJsonElement(get(path, 512000).decodeToString()).jsonObject
            require(obj["id"]?.jsonPrimitive?.content == station.id)
            val now = Instant.now()
            val prices =
                obj.getValue("fuels").jsonArray.mapNotNull { item ->
                    val fuel = item.jsonObject
                    val price = fuel["price"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                    val name = fuel["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    val valid =
                        fuel["validityDate"]?.jsonPrimitive?.contentOrNull?.let {
                            runCatching { Instant.parse(it) }.getOrNull()
                        }
                    if (price !in .01..1000.0 || (valid != null && valid > now))
                        return@mapNotNull null
                    Price(
                        name.take(80),
                        Math.round(price * 1000).toInt(),
                        fuel["isSelf"]?.jsonPrimitive?.booleanOrNull == true,
                        valid
                            ?.atZone(ZoneId.of("Europe/Rome"))
                            ?.toLocalDate()
                            ?.toString()
                            .orEmpty(),
                    )
                }
            check(prices.isNotEmpty())
            station.copy(
                prices = prices,
                asOf = LocalDate.now(ZoneId.of("Europe/Rome")).toString(),
                live = true,
            )
        }
}
