package io.github.panizzutti.pitstop.data

import kotlin.math.abs
import kotlin.math.round

/** Checks apply only to readings from photos, never to the user's historical ledger. */
internal object PumpValues {
    private val euroPerLitre =
        Regex("""(?:€|\beur)\s*/\s*(?:l|lt|litres?|litri)\b""", RegexOption.IGNORE_CASE)
    private val paid =
        Regex("""(?<![\d.,])(\d{1,5}[.,]\d{2})\h*(?:€|eur\b)(?!\s*/)""", RegexOption.IGNORE_CASE)
    private val displayed = Regex("""(?<![\d.,])(\d{1,5}(?:[.,]\d{1,4})?)(?![\d.,])""")
    private val amount =
        Regex("""(?:€|\beur)\h*(\d{1,5}[.,]\d{2})(?![\d.,])""", RegexOption.IGNORE_CASE)

    /**
     * Allow the last digit of a pump display to be rounded. Automatic ledger writes require the
     * stronger cent-for-cent test in StopCheck. Never replace a visible volume by total/price.
     */
    fun agrees(total: Double, quantity: Double, price: Double) =
        total.isFinite() &&
            quantity.isFinite() &&
            price.isFinite() &&
            total > 0 &&
            quantity > 0 &&
            price > 0 &&
            abs(total - quantity * price) <= .050001

    fun morePrecise(value: Receipt, display: Receipt): Boolean {
        val amount = value.total ?: return false
        val quantity = value.quantity ?: return false
        val price = value.price ?: return false
        val actual = display.quantity ?: return false
        return value.unit in listOf(null, "L") &&
            display.price == price &&
            display.total == amount &&
            abs(actual - quantity) <= .050001 &&
            abs(amount - quantity * price) > .005001 &&
            abs(amount - actual * price) <= .005001
    }

    fun complete(r: Receipt): Boolean =
        r.quantity != null &&
            r.total != null &&
            r.price != null &&
            agrees(r.total, r.quantity, r.price)

    /**
     * Reject contradictory prices, including an OCR unit price in mills mistaken for euros. Other
     * currencies (e.g. HUF) and non-litre units have unrelated numeric scales.
     */
    fun check(r: Receipt, defaultCurrency: String? = null): Receipt {
        val fixed = r.clean()
        if (
            (fixed.currency ?: defaultCurrency) != "EUR" ||
                (fixed.unit != null && fixed.unit != "L")
        )
            return fixed
        val raw = fixed.price ?: return fixed
        if (raw in .05..9.9999) return fixed
        val q = fixed.quantity
        val total = fixed.total
        val possibilities =
            listOf(10.0, 100.0, 1000.0, 10000.0)
                .map { round(raw / it * 10000.0) / 10000.0 }
                .filter { it in .1..9.9999 }
        val supported =
            if (q != null && total != null) possibilities.singleOrNull { agrees(total, q, it) }
            else null
        if (supported != null) return fixed.copy(price = supported)
        // Four digits adjacent to the €/L label are a common pump format.
        // With no second reliable reading, do not multiply them by an unverified volume.
        val mills = (raw / 1000).takeIf { raw == round(raw) && raw in 1000.0..9999.0 }
        return when {
            mills != null && total == null -> fixed.copy(price = mills, quantity = null)
            mills != null && q == null -> fixed.copy(price = mills)
            else -> fixed.copy(price = null, quantity = null)
        }
    }

    /**
     * A single missing decimal can be restored only when the two untouched readings agree and all
     * other single-field interpretations violate a physical or currency bound. This never changes
     * saved records. Unknown tank sizes and non-euro units are left alone.
     */
    fun withTankBounds(r: Receipt, currency: String?, capacityL: Double?): Receipt {
        if (
            capacityL == null ||
                complete(r) ||
                (r.currency ?: currency) != "EUR" ||
                r.unit !in listOf(null, "L") ||
                r.multiplePurchases
        )
            return r
        val q = r.quantity ?: return r
        val p = r.price ?: return r
        val total = r.total ?: return r
        if (p !in .05..9.9999 || q <= 0 || total <= 0) return r
        val options = mutableListOf<Receipt>()
        for (factor in listOf(10.0, 100.0, 1000.0, 10000.0)) {
            // The decimal can also have moved to the left on a unit price. Restoring
            // it must beat both alternative explanations: ten times the fuel would
            // overflow the tank and the smaller payment would require fractional cents.
            val raisedPrice = round(p * factor * 10000.0) / 10000.0
            if (
                p < .35 &&
                    raisedPrice in .65..3.99 &&
                    q <= capacityL &&
                    q * factor > capacityL &&
                    abs(total / factor * 100 - round(total / factor * 100)) > 1e-6 &&
                    agrees(total, q, raisedPrice)
            ) {
                options += r.copy(price = raisedPrice)
            }
            if (q > capacityL && q / factor <= capacityL && agrees(total, q / factor, p))
                options += r.copy(quantity = round(q / factor * 1e6) / 1e6)
            if (
                q <= capacityL &&
                    q * factor > capacityL &&
                    p * factor > 9.9999 &&
                    total > capacityL * p + .05 &&
                    agrees(total / factor, q, p)
            ) {
                val cents = round(total / factor * 100) / 100
                if (abs(cents - total / factor) < 1e-7) options += r.copy(total = cents)
            }
        }
        return options.singleOrNull()?.takeIf(::complete) ?: r
    }

    /**
     * Pump displays often have three aligned rows and no "Total" label. Only accept a missing
     * decimal when the *other* two rows agree.
     */
    fun fromOcr(parsed: Receipt, text: String): Receipt {
        if (
            parsed.multiplePurchases ||
                parsed.currency != "EUR" ||
                (parsed.unit != null && parsed.unit != "L") ||
                !euroPerLitre.containsMatchIn(text)
        )
            return check(parsed)
        val amounts =
            (paid.findAll(text) + amount.findAll(text))
                .mapNotNull { it.groupValues[1].decimal() }
                .distinct()
                .toList()
        val numbers = displayed.findAll(text).mapNotNull { it.value.decimal() }.take(12).toList()
        val total = parsed.total ?: amounts.singleOrNull()
        val price = parsed.price
        val candidate = parsed.copy(total = total)
        if (complete(candidate) && price != null && price < 10) return candidate
        val priceRows = if (price != null && price > 0) listOf(price) else numbers.takeLast(1)
        val matches = mutableSetOf<Triple<Double, Double, Double>>()
        for (raw in priceRows) {
            val p =
                when {
                    raw in .1..9.9999 -> raw
                    raw == round(raw) && raw in 100.0..9999.0 -> raw / 1000
                    else -> continue
                }
            val totals =
                if (total != null) listOf(total)
                else
                    numbers
                        .takeIf { it.size == 3 }
                        ?.let {
                            listOf(it.first(), it.first() / 100)
                        }
                        .orEmpty()
            val volumes =
                listOfNotNull(parsed.quantity) +
                    if (numbers.size == 3) listOf(numbers[1]) else emptyList()
            for (a in totals) for (value in volumes.distinct()) {
                val options =
                    if (value == round(value)) listOf(value, value / 10, value / 100, value / 1000)
                    else listOf(value)
                for (q in options) if (agrees(a, q, p)) matches.add(Triple(a, q, p))
            }
        }
        val answer = matches.singleOrNull()
        return if (answer != null)
            candidate.copy(total = answer.first, quantity = answer.second, price = answer.third)
        else check(candidate)
    }
}
