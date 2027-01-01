package io.github.panizzutti.pitstop.europe

import io.github.panizzutti.pitstop.BuildConfig
import io.github.panizzutti.pitstop.stops.*
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URL
import java.time.LocalDate
import javax.net.ssl.HttpsURLConnection

/**
 * Endpoints come only from the built-in providers. Never include a URL, coordinate or key in
 * errors.
 */
internal object PumpNetwork : PumpHttp {
    override fun get(url: String, maxBytes: Int): ByteArray {
        require(maxBytes in 1..25 * 1024 * 1024)
        val c = URL(url).openConnection() as HttpsURLConnection
        return try {
            c.connectTimeout = 12_000
            c.readTimeout = 30_000
            c.useCaches = false
            c.instanceFollowRedirects = false
            c.setRequestProperty(
                "User-Agent",
                "PitStop-Android/" +
                    BuildConfig.VERSION_NAME +
                    " (+https://github.com/Panizzutti/PitStop)",
            )
            if (c.responseCode != 200 || c.contentLengthLong > maxBytes) throw IOException()
            c.inputStream.buffered().use { input ->
                val out =
                    ByteArrayOutputStream(
                        c.contentLength.coerceIn(8192, maxBytes.coerceAtLeast(8192))
                    )
                val buf = ByteArray(32 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (out.size() + n > maxBytes) throw IOException()
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
        } catch (_: Exception) {
            throw IOException("HTTPS")
        } finally {
            c.disconnect()
        }
    }
}

/** Session-only cache for public national files. Never pass location or key based queries here. */
internal class NationalFiles(private val client: PumpHttp = PumpNetwork) : PumpHttp {
    private data class File(val fetched: Long, val data: ByteArray)

    private val cache = linkedMapOf<String, File>()

    @Synchronized
    override fun get(url: String, maxBytes: Int): ByteArray {
        val now = System.currentTimeMillis()
        cache.entries.removeAll { now - it.value.fetched !in 0..600_000L }
        cache[url]?.let {
            require(it.data.size <= maxBytes)
            return it.data
        }
        while (
            cache.isNotEmpty() &&
                cache.values.sumOf { it.data.size.toLong() } + maxBytes > 20 * 1024 * 1024
        ) cache.remove(cache.keys.first())
        val data = client.get(url, maxBytes)
        cache[url] = File(now, data)
        return data
    }
}

internal fun PumpQuote.age(today: LocalDate = LocalDate.now()): Long? = runCatching {
    today.toEpochDay() - LocalDate.parse(date).toEpochDay()
}
    .getOrNull()

internal fun italianQuotes(data: Stations, q: PumpQuery, ratio: Int): List<PumpQuote> = buildList {
    for (st in data.all) {
        if (!q.contains(st.lat, st.lon)) continue
        if (q.fuel == BOTH) {
            val diesel =
                st.prices.filter { it.kind == "Diesel" }.minByOrNull { it.mills } ?: continue
            val hvo = st.prices.filter { it.kind == "HVO" }.minByOrNull { it.mills } ?: continue
            val offer = Offer(st, hvo, diesel, ratio)
            val price = offer.cost ?: continue
            add(
                PumpQuote(
                    st.id,
                    st.name,
                    st.address,
                    st.lat,
                    st.lon,
                    BOTH,
                    "$ratio% HVO · " + hvo.label + " + " + diesel.label,
                    price,
                    "EUR",
                    offer.reported,
                    "MIMIT",
                    if (hvo.self == diesel.self) hvo.self else null,
                )
            )
        } else
            for (p in st.prices) if (p.kind == q.fuel && p.unit == "L") {
                add(
                    PumpQuote(
                        st.id,
                        st.name,
                        st.address,
                        st.lat,
                        st.lon,
                        q.fuel,
                        p.label,
                        p.amount,
                        "EUR",
                        p.reported ?: st.asOf,
                        "MIMIT",
                        p.self,
                    )
                )
            }
    }
}

internal fun Offer.forComparison(): PumpSite {
    val fuel = if (diesel == null) main?.kind.orEmpty() else BOTH
    val price = cost?.takeIf { main?.unit == "L" }
    val quote =
        if (price == null) emptyList()
        else
            listOf(
                PumpQuote(
                    station.id,
                    station.name,
                    station.address,
                    station.lat,
                    station.lon,
                    fuel,
                    if (diesel == null) main?.label.orEmpty()
                    else "$ratio% HVO · " + main?.label + " + " + diesel.label,
                    price,
                    "EUR",
                    reported,
                    "MIMIT",
                    main?.self?.takeIf { diesel == null || diesel.self == it },
                )
            )
    return PumpSite("IT", station, setOf(fuel), quote)
}
