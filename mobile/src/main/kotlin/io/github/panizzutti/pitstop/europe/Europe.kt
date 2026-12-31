package io.github.panizzutti.pitstop.europe

import io.github.panizzutti.pitstop.stops.Pin
import java.util.Locale

/** Initial viewport only. A country centre is never a route origin or a claim about the user. */
internal data class Region(
    val code: String,
    val capital: Pin,
    val currency: String = "EUR",
    val guide: String = "",
) {
    fun name(locale: Locale): String =
        Locale.Builder().setRegion(code).build().getDisplayCountry(locale).takeUnless {
            it.isBlank() || it == code
        } ?: if (code == "XK") "Kosovo" else code
}

internal val regions =
    listOf(
            Region("AD", Pin(42.51, 1.52)),
            Region("AL", Pin(41.33, 19.82), "ALL"),
            Region("AM", Pin(40.18, 44.51), "AMD"),
            Region("AT", Pin(48.21, 16.37), guide = "https://www.spritpreisrechner.at/"),
            Region("AZ", Pin(40.41, 49.87), "AZN"),
            Region("BA", Pin(43.86, 18.41), "BAM"),
            Region("BE", Pin(50.85, 4.35)),
            Region("BG", Pin(42.70, 23.32)),
            Region("BY", Pin(53.90, 27.56), "BYN"),
            Region("CH", Pin(46.95, 7.45), "CHF", "https://benzin.tcs.ch/"),
            Region("CY", Pin(35.17, 33.38)),
            Region("CZ", Pin(50.08, 14.43), "CZK"),
            Region("DE", Pin(52.52, 13.405), guide = "https://www.tankerkoenig.de/"),
            Region("DK", Pin(55.68, 12.57), "DKK"),
            Region("EE", Pin(59.44, 24.75)),
            Region("ES", Pin(40.42, -3.70)),
            Region("FI", Pin(60.17, 24.94)),
            Region("FO", Pin(62.01, -6.77), "DKK"),
            Region("FR", Pin(48.857, 2.352)),
            Region("GE", Pin(41.72, 44.79), "GEL"),
            Region("GR", Pin(37.98, 23.73), guide = "https://www.fuelprices.gr/"),
            Region("HR", Pin(45.81, 15.98)),
            Region("HU", Pin(47.50, 19.04), "HUF"),
            Region("IE", Pin(53.35, -6.26)),
            Region("IS", Pin(64.15, -21.94), "ISK"),
            Region("IT", Pin(41.90, 12.49)),
            Region("KZ", Pin(51.23, 51.37), "KZT"),
            Region("LI", Pin(47.14, 9.52), "CHF"),
            Region("LT", Pin(54.69, 25.28), guide = "https://degalukainos.ena.lt/"),
            Region("LU", Pin(49.61, 6.13)),
            Region("LV", Pin(56.95, 24.11)),
            Region("MC", Pin(43.74, 7.42)),
            Region("MD", Pin(47.02, 28.83), "MDL"),
            Region("ME", Pin(42.44, 19.26)),
            Region("MK", Pin(42.00, 21.43), "MKD"),
            Region("MT", Pin(35.90, 14.51)),
            Region(
                "NL",
                Pin(52.37, 4.90),
                guide = "https://www.anwb.nl/auto/brandstof/tankstation-in-de-buurt",
            ),
            Region("NO", Pin(59.91, 10.75), "NOK"),
            Region("PL", Pin(52.23, 21.01), "PLN"),
            Region("PT", Pin(38.72, -9.14)),
            Region("RO", Pin(44.43, 26.10), "RON"),
            Region("RS", Pin(44.81, 20.46), "RSD"),
            Region("RU", Pin(55.75, 37.62), "RUB"),
            Region("SE", Pin(59.33, 18.07), "SEK"),
            Region("SI", Pin(46.06, 14.51), guide = "https://goriva.si/"),
            Region("SK", Pin(48.15, 17.11)),
            Region("SM", Pin(43.94, 12.45)),
            Region("TR", Pin(39.93, 32.86), "TRY"),
            Region("UA", Pin(50.45, 30.52), "UAH"),
            Region("VA", Pin(41.90, 12.45)),
            Region("XK", Pin(42.66, 21.16)),
        )
        .associateBy { it.code }

internal const val ITALY_PRICES =
    "https://www.mimit.gov.it/it/open-data/elenco-dataset/carburanti-prezzi-praticati-e-anagrafica-degli-impianti"
internal const val ECB_SITE =
    "https://www.ecb.europa.eu/stats/policy_and_exchange_rates/euro_reference_exchange_rates/html/index.en.html"
internal val integratedFeeds by lazy {
    (centralFeeds + northernFeeds + westernFeeds + germanFeed("")).associateBy { it.country }
}
internal val pumpFuels = listOf("Diesel", "HVO", "Benzina", "GPL", "E85")
