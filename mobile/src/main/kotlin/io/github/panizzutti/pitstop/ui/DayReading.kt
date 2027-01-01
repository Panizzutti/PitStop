package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*

/** Require the displayed volume. Only an absent total can be calculated from the other two. */
internal fun editedPump(
    car: Vehicle,
    volume: String,
    unitPrice: String,
    amount: String,
    fuel: String?,
): Receipt? {
    val q = volume.decimal()?.takeIf { it > 0 && it <= 100000 } ?: return null
    if (car.capacityL != null && q > car.capacityL + .02) return null
    val p = unitPrice.decimal()?.takeIf { it > 0 && it <= 100000 } ?: return null
    if (car.currency == "EUR" && p !in .05..9.9999) return null
    val total =
        if (amount.isBlank()) {
            (q * p).toString().toCents()?.div(100.0)
        } else amount.decimal()?.takeIf { it == amount.toCents()?.div(100.0) }
    if (total == null || total > 1e8 || !PumpValues.agrees(total, q, p)) return null
    return Receipt(
        fuel = fuel,
        quantity = q,
        unit = "L",
        price = p,
        total = total,
        currency = car.currency,
    )
}

@Composable
internal fun DayReading(
    car: Vehicle,
    initial: Receipt?,
    close: () -> Unit,
    apply: (Receipt) -> Unit,
) {
    val t = LocalLang.current
    val money = t.currency(car.currency)
    var pump by rememberSaveable { mutableStateOf(initial?.odometer == null) }
    var km by rememberSaveable {
        val n =
            initial?.odometer?.let {
                PhotoContext(car.units).km(OdoChoice(it, initial.distanceUnit, 0)) / car.units.km
            }
        mutableStateOf(t.plain(n, 2))
    }
    var liters by rememberSaveable { mutableStateOf(t.plain(initial?.quantity, 4)) }
    var price by rememberSaveable { mutableStateOf(t.plain(initial?.price, 4)) }
    var total by rememberSaveable { mutableStateOf(t.plain(initial?.total, 2)) }
    val products = listOf("Diesel", "HVO")
    var label by rememberSaveable {
        mutableStateOf(initial?.fuel?.let(::fuelKind)?.takeIf { it in products })
    }
    val blend = fuelKind(car.fuel) in products
    val candidate =
        if (pump) editedPump(car, liters, price, total, if (blend) label else initial?.fuel)
        else
            km.decimal()
                ?.takeIf { it > 0 && it * car.units.km <= 9999999 }
                ?.let {
                    Receipt(odometer = it, distanceUnit = car.units.distance)
                }
    Column(
        Modifier.fillMaxWidth().heightIn(max = 350.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tag(t(R.string.day_pump), if (pump) Mint else Muted, Icons.Rounded.LocalGasStation) {
                pump = true
            }
            Tag(t(R.string.ps_odometer), if (!pump) Mint else Muted, Icons.Rounded.Speed) {
                pump = false
            }
        }
        if (pump) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Input(
                    liters,
                    { liters = it },
                    t(R.string.ps_quantity),
                    Modifier.weight(1f),
                    numeric = true,
                    suffix = "L",
                )
                Input(
                    price,
                    { price = it },
                    t(R.string.ps_price),
                    Modifier.weight(1f),
                    numeric = true,
                    suffix = money + "/L",
                )
            }
            Input(total, { total = it }, t(R.string.ps_total), numeric = true, suffix = money)
            if (blend)
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Tag(t(R.string.day_photo_auto), if (label == null) Mint else Muted) {
                        label = null
                    }
                    for (product in products) Tag(
                        t.fuel(product),
                        if (label == product) Mint else Muted,
                    ) {
                        label = product
                    }
                }
            if (total.isBlank() && candidate != null)
                Hint(
                    t(
                        R.string.day_total_from_price,
                        t.money(candidate.total?.toString()?.toCents(), car.currency),
                    ),
                    Mint,
                )
            else if (candidate == null && liters.isNotBlank() && price.isNotBlank())
                Hint(t(R.string.day_amount_check), Coral)
        } else
            Input(
                km,
                { km = it },
                t(R.string.ps_odometer),
                numeric = true,
                suffix = car.units.distance,
            )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextButton(onClick = close) { Txt(t(R.string.ps_cancel), 14, Muted, FontWeight.Bold) }
            Primary(
                t(R.string.ps_apply),
                Icons.Rounded.Check,
                Modifier.weight(1f),
                enabled = candidate != null,
            ) {
                candidate?.let(apply)
            }
        }
        Hint(t(R.string.day_change_warning))
    }
}
