package io.github.panizzutti.pitstop.europe

import io.github.panizzutti.pitstop.stops.meters

internal data class PumpQuote(
    val id: String, // lowercase country prefix, e.g. fr-1234
    val name: String,
    val address: String,
    val lat: Double,
    val lon: Double,
    val fuel: String, // Diesel, HVO, Benzina, GPL, E85
    val product: String,
    val price: Double, // per litre, in currency
    val currency: String,
    val date: String, // ISO date of last report, "" when unknown
    val source: String, // short provider name
    val self: Boolean? = null,
    val isOpen: Boolean? = null,
)

internal data class PumpQuery(
    val lat: Double,
    val lon: Double,
    val fuel: String,
    val radiusKm: Double = 15.0,
) {
    fun contains(y: Double, x: Double) =
        y in -90.0..90.0 && x in -180.0..180.0 && meters(lat, lon, y, x) <= radiusKm * 1000
}

internal fun interface PumpHttp {
    /** Runs on IO. Downloads bounded HTTPS responses without redirects. */
    fun get(url: String, maxBytes: Int): ByteArray
}

internal interface PumpFeed {
    val country: String // ISO alpha-2 e.g. FR
    val name: String // short display name
    val website: String // public HTTPS credit link
    val sharesArea: Boolean // whether a request transmits an area or coordinates
    val fuels: Set<String>

    fun lookup(query: PumpQuery, http: PumpHttp): List<PumpQuote> // blocking, called on IO
}
