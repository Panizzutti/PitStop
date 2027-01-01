package io.github.panizzutti.pitstop.data

import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlinx.serialization.Serializable

@Serializable
data class Receipt(
    val date: String? = null,
    val station: String? = null,
    val fuel: String? = null,
    val quantity: Double? = null,
    val unit: String? = null,
    val price: Double? = null,
    val total: Double? = null,
    val currency: String? = null,
    val odometer: Double? = null,
    val distanceUnit: String? = null,
    val multiplePurchases: Boolean = false,
) {
    fun clean() =
        copy(
            date =
                date?.let {
                    runCatching { LocalDate.parse(it) }
                        .getOrNull()
                        ?.takeIf { d -> d.year in 1900..2100 }
                        ?.toString()
                },
            station =
                station?.trim()?.takeIf {
                    it.isNotBlank() && it.length <= 120 && !it.contains('\n')
                },
            fuel =
                fuel?.trim()?.takeIf { it.isNotBlank() && it.length <= 64 && !it.contains('\n') },
            quantity = quantity?.takeIf { it > 0 && it <= 100000 },
            unit = unit?.uppercase()?.takeIf { it in listOf("L", "US_GAL", "UK_GAL", "KG", "KWH") },
            price = price?.takeIf { it > 0 && it <= 100000 },
            total = total?.takeIf { it in 0.0..1.0e8 },
            currency = currency?.uppercase()?.takeIf { Regex("[A-Z]{3}").matches(it) },
            odometer = odometer?.takeIf { it in 0.0..1e8 },
            distanceUnit = distanceUnit?.lowercase()?.takeIf { it == "km" || it == "mi" },
        )

    fun withFallback(other: Receipt) =
        Receipt(
            date ?: other.date,
            station ?: other.station,
            fuel ?: other.fuel,
            quantity ?: other.quantity,
            unit ?: other.unit,
            price ?: other.price,
            total ?: other.total,
            currency ?: other.currency,
            odometer ?: other.odometer,
            distanceUnit ?: other.distanceUnit,
            multiplePurchases || other.multiplePurchases,
        )

    fun hasDetails() = quantity != null || total != null || price != null || odometer != null

    fun mismatch() =
        quantity != null &&
            price != null &&
            total != null &&
            abs(quantity * price - total) > maxOf(0.06, total * 0.005)

    fun measure() =
        when (unit) {
            "KG" -> "kg"
            "KWH" -> "kWh"
            else -> "L"
        }

    fun foreignTo(car: Vehicle) = currency != null && !currency.equals(car.currency, true)

    // The log has a single currency per vehicle. Never relabel a foreign amount or
    // infer a conversion rate. The source receipt remains available during review.
    fun forEntry(car: Vehicle): Receipt {
        val converted = forVehicle(car)
        return if (foreignTo(car)) converted.copy(total = null, price = null) else converted
    }

    fun forVehicle(car: Vehicle): Receipt {
        val factor =
            when (unit) {
                "L" -> 1.0
                "KG",
                "KWH" -> car.units.liters
                "US_GAL" -> Units.US.liters
                "UK_GAL" -> Units.UK.liters
                else -> car.units.liters
            }
        val dist =
            when (distanceUnit) {
                "km" -> 1.0
                "mi" -> Units.US.km
                else -> car.units.km
            }
        return copy(
            quantity = quantity?.times(factor)?.div(car.units.liters),
            price = price?.div(factor)?.times(car.units.liters),
            odometer = odometer?.times(dist)?.div(car.units.km),
        )
    }
}

object ReceiptParser {
    private val datePattern = Regex("""\b(\d{1,4})[./-](\d{1,2})[./-](\d{2,4})\b""")
    private val hvoLabel = Regex("""\b(?:[a-z]*hvo[a-z0-9]*|hvo\s*100)\b""")
    private val fuelNames =
        Regex(
            """\b(hvolution|hvo100|diesel hvo|hvo eco diesel|hvo|super senza piombo|senza piombo|benzina|benzin|super benzin|essence|sans plomb|sp95|sp98|gazole|gasoil|gasolio|diesel|gpl|lpg|autogas|erdgas|gnv|petrol|gasoline|unleaded|premium|e5|e10|b7|metano|gnl|cng|lng)\b"""
        )
    private val brands =
        Regex(
            """\b(eni|agip|enilive|q8|esso|shell|tamoil|ip|api|repsol|bp|totalenergies|total|aral|texaco|chevron|exxon|mobil)\b"""
        )
    private val money = Regex("""(?<![\d.,])(\d{1,7}[.,]\d{2})(?!\d)""")
    // OCR can turn PREZZO into PREZZ0. A digit inside a label is not a value.
    private val nums = Regex("""(?<![\p{L}\d.,])(\d{1,7}(?:[.,]\d{1,4})?)(?![\d.,])""")
    private val volume =
        Regex(
            """\b(\d{1,6}(?:[.,]\d{1,3})?)\s*(litri|liters?|litres?|lt|l|kg|kwh|gal(?:lons?)?)\b"""
        )
    private val quantityLabel =
        Regex("""\b(litri|litres?|liters?|gallons?|quantit[aàé]|menge|volume|qty|lt)\b""")
    private val unitLabel =
        Regex(
            """(?:€|\b(?:eur|usd|gbp|chf|pln|czk|sek|dkk|nok|huf|ron|rsd|bam|bgn|isk|mkd)|\$|£)\s*/\s*(?:l|lt|gal|kg|kwh)\b|(?:prezz[o0]|price|preis|einzelpreis|prix|p\.u\.|unitario|costo unitario)"""
        )
    private val currencyCode =
        Regex(
            """(?<!\p{L})(eur|usd|gbp|chf|pln|czk|sek|dkk|nok|huf|rsd|bam|bgn|isk|mkd)(?!\p{L})"""
        )
    // RON can also mean an octane grade, as in "95 RON".
    private val lei = Regex("""\d[.,]\d{2,4}\s*ron\b|\bron\b\s*(?:/|\d+[.,]\d)""")
    private val amountLabel =
        Regex(
            """\b(totale|total|betrag|gesamtbetrag|summe|gesamt|montant|payé|importo|pagato|amount|erogato|corrispettivo|da pagare|vendita)\b"""
        )
    private val minimumLabel =
        Regex(
            """\b(?:mmq|min(?:imum|ima|imo)?\.?\s*(?:delivery|quantity|dispenser|erogazion\w*|vendita)|(?:erogazione|quantit[aà]|vendita)\s+min(?:ima)?|minimum\s+measured\s+quantity)\b"""
        )
    private val dashboard =
        Regex(
            """(?:l(?:itri|itres?|iters?)?|kg|kwh)\s*/\s*(?:100\s*)?(?:km|mi|h)\b|\b(?:km|mi)\s*/\s*(?:l|gal)\b|\b(?:mpg|km/h|mph)\b"""
        )
    private val distanceLabel = Regex("""\b\d[\d '’.,]*\s*(?:km|mi|miles?|chilometri)\b""")
    private val promotion =
        Regex(
            """\b(?:prova|scopri|sconto|promo(?:zione)?|punti|coupon|try|discover|discount|points|save\s+on)\b"""
        )
    private val productLabel =
        Regex("""\b(?:prodotto|carburante|product|fuel|produit|kraftstoff)\s*[:=]""")
    private val odoLabel =
        Regex(
            """\b(odo(?:meter)?|km|miglia|chilometri|contachilometri|kilometerstand|kilométrage|compteur|mileage|miles)\b\s*[:=]?\s*(\d{1,9})\b"""
        )

    private fun toDate(text: String): String? {
        val (a, b, c) = datePattern.find(text)?.destructured ?: return null
        return runCatching {
            when {
                a.length == 4 -> LocalDate.of(a.toInt(), b.toInt(), c.toInt())
                b.toInt() > 12 ->
                    LocalDate.of(c.toInt() + if (c.length == 2) 2000 else 0, a.toInt(), b.toInt())
                else ->
                    LocalDate.of(c.toInt() + if (c.length == 2) 2000 else 0, b.toInt(), a.toInt())
            }.toString()
        }
            .getOrNull()
    }

    fun parse(text: String): Receipt {
        val lines = text.take(16000).lines().map { it.trim() }.filter { it.isNotEmpty() }
        val lower = lines.map { it.lowercase(Locale.ROOT) }
        val all = lower.joinToString("\n")
        var qty: Double? = null
        var price: Double? = null
        var total: Double? = null
        var odo: Double? = null
        var station: String? = null
        val products = mutableListOf<Pair<String, Boolean>>()
        var volumes = 0
        var totals = 0
        for ((i, s) in lower.withIndex()) {
            if (odo == null) odo = odoLabel.find(s)?.groupValues?.get(2)?.decimal()
            if (minimumLabel.containsMatchIn(s) || dashboard.containsMatchIn(s)) continue
            if (
                distanceLabel.containsMatchIn(s) &&
                    !unitLabel.containsMatchIn(s) &&
                    !volume.containsMatchIn(s) &&
                    !s.contains('€')
            )
                continue
            val next =
                lower
                    .getOrNull(i + 1)
                    .orEmpty()
                    .takeIf {
                        it.length < 24 &&
                            !it.contains(':') &&
                            !dashboard.containsMatchIn(it) &&
                            !distanceLabel.containsMatchIn(it) &&
                            !minimumLabel.containsMatchIn(it)
                    }
                    .orEmpty()
            fun values() =
                nums
                    .findAll(s)
                    .mapNotNull { it.value.decimal() }
                    .toList()
                    .ifEmpty {
                        nums.findAll(next).mapNotNull { it.value.decimal() }.toList()
                    }
            val isAmount =
                amountLabel.containsMatchIn(s) &&
                    (nums.containsMatchIn(s) ||
                        next.firstOrNull()?.isDigit() == true ||
                        next.startsWith("€"))
            if (
                station == null &&
                    !isAmount &&
                    (brands.containsMatchIn(s) ||
                        s.startsWith("stazione ") ||
                        s.startsWith("station "))
            ) {
                station =
                    lines[i].takeIf {
                        it.length <= 60 &&
                            it.none { ch -> ch == '@' } &&
                            !Regex("""\d{5,}""").containsMatchIn(it)
                    }
            }
            val vol = volume.find(s)
            val named = productLabel.containsMatchIn(s)
            if (named || vol != null || !promotion.containsMatchIn(s)) {
                val label =
                    if (hvoLabel.containsMatchIn(s)) "HVO"
                    else fuelNames.find(s)?.value?.replaceFirstChar { it.uppercase() }
                if (label != null)
                    products += label to (named || vol != null || unitLabel.containsMatchIn(s))
            }
            if (vol != null) {
                qty = vol.groupValues[1].decimal()
                volumes += volume.findAll(s).count()
            }
            if (quantityLabel.containsMatchIn(s) && !unitLabel.containsMatchIn(s) && qty == null)
                qty = values().firstOrNull()
            if (unitLabel.containsMatchIn(s)) {
                price =
                    values().let { vals -> vals.firstOrNull { it != qty } ?: vals.singleOrNull() }
            }
            if (isAmount && !s.contains("iva") && !s.contains("tax")) {
                totals++
                total =
                    money.findAll(s).lastOrNull()?.value?.decimal()
                        ?: values().lastOrNull()
                        ?: total
            }
        }
        val currencies = buildSet {
            currencyCode.findAll(all).forEach { add(it.value.trim().uppercase(Locale.ROOT)) }
            if (
                lower.any {
                    lei.containsMatchIn(it) ||
                        it == "ron" ||
                        it.contains("ron") &&
                            amountLabel.containsMatchIn(it) &&
                            Regex("""\bron\b""").containsMatchIn(it)
                }
            )
                add("RON")
            if ('€' in all) add("EUR")
            if ('£' in all) add("GBP")
            if ('$' in all) add("USD")
            if ("zł" in all) add("PLN")
            if ("kč" in all) add("CZK")
        }
        // A dual-currency ticket needs a choice before any amount is copied.
        val currency = if (currencies.size > 1) "XXX" else currencies.singleOrNull()
        val unit =
            when {
                Regex("""(?<!\p{L})kwh\b""").containsMatchIn(all) -> "KWH"
                Regex("""(?<!\p{L})kg\b""").containsMatchIn(all) -> "KG"
                "uk gal" in all || "imp gal" in all -> "UK_GAL"
                Regex("""(?<!\p{L})gal(?:lons?)?\b""").containsMatchIn(all) -> "US_GAL"
                Regex("""(?<!\p{L})(?:litri|liters?|litres?|lt|l)\b""").containsMatchIn(all) -> "L"
                else -> null
            }
        // A product line is stronger evidence than a promotional footer. A tie stays unknown.
        val labels =
            products
                .filter { it.second }
                .ifEmpty { products }
                .map { it.first }
                .distinctBy { io.github.panizzutti.pitstop.stops.fuelKind(it) }
        val parsed =
            Receipt(
                    toDate(all),
                    station,
                    labels.singleOrNull(),
                    qty,
                    unit,
                    price,
                    total,
                    currency,
                    odo,
                    if (odo == null) null
                    else if ("miles" in all || "miglia" in all) "mi" else "km",
                    multiplePurchases = labels.size > 1 || volumes > 1 || totals > 1,
                )
                .clean()
        return PumpValues.fromOcr(parsed, all)
    }
}
