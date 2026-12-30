package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.panizzutti.pitstop.data.*

internal class TankEntry(
    val visible: Boolean,
    val addedL: Double,
    val capacityL: Double?,
    val units: Units,
    textState: MutableState<String>,
    beforeState: MutableState<Boolean>,
) {
    var text by textState
    var before by beforeState
    val afterL: Double?
        get() =
            if (!visible) null
            else
                text.decimal()?.let {
                    tankLevelAfter(it, before, addedL, capacityL, units)
                }

    val invalid: Boolean
        get() = visible && text.isNotBlank() && afterL == null
}

@Composable
internal fun rememberTankEntry(
    active: Boolean,
    addedL: Double,
    tank: Int,
    initialL: Double? = null,
): TankEntry {
    val c = LocalCar.current
    val t = LocalLang.current
    val text =
        rememberSaveable(c.id, tank, initialL) {
            mutableStateOf(t.plain(initialL?.div(c.units.liters), 6))
        }
    val before = rememberSaveable(c.id, tank, initialL) { mutableStateOf(false) }
    return TankEntry(active, addedL, c.capacityFor(tank), c.units, text, before)
}

private fun Lang.amountL(liters: Double, unit: Units) =
    num(liters / unit.liters, 2) + " " + unit.volume

@Composable
internal fun TankField(entry: TankEntry) {
    if (!entry.visible) return
    val t = LocalLang.current
    val u = entry.units
    val cap = entry.capacityL
    val after = entry.afterL
    Column(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Caption(t("Fuel left · optional", "Carburante rimasto · facoltativo"), Mint)
        Choose(
            listOf(t("After filling", "Dopo il rabbocco"), t("Before", "Prima")),
            if (entry.before) 1 else 0,
        ) {
            entry.before = it == 1
        }
        Input(
            entry.text,
            { entry.text = it },
            if (entry.before) t("In tank before filling", "Residuo prima del rabbocco")
            else t("Total in tank after filling", "Totale dopo il rabbocco"),
            numeric = true,
            suffix = u.volume,
        )
        when {
            entry.invalid ->
                Hint(
                    if (
                        cap != null &&
                            (entry.text.decimal() ?: -1.0) * u.liters +
                                (if (entry.before) entry.addedL else 0.0) > cap
                    )
                        t("Tank capacity exceeded", "Superi la capacità del serbatoio") +
                            " · " +
                            t.amountL(cap, u)
                    else if (entry.before) t("Enter zero or more.", "Inserisci zero o più.")
                    else
                        t(
                            "Include at least the fuel just added.",
                            "Includi almeno il carburante appena aggiunto.",
                        ),
                    Danger,
                )
            after != null -> {
                TankBar(after, cap)
                Hint(
                    t("After filling", "Dopo il rabbocco") +
                        " · " +
                        t.amountL(after, u) +
                        (cap?.let {
                            "   ·   " +
                                t.amountL((it - after).coerceAtLeast(0.0), u) +
                                t(" to full", " al pieno")
                        } ?: ""),
                    Mint,
                )
                if (cap == null)
                    Hint(
                        t(
                            "To calculate a refill, set the tank size in Garage.",
                            "Per calcolare quanto manca al pieno, imposta la capacità in Garage.",
                        )
                    )
            }
            else ->
                Hint(
                    t(
                        "Enter the total fuel in the tank, including both fuels if mixed. Leave blank if unknown.",
                        "Indica tutto il carburante nel serbatoio, inclusi gasolio e HVO. Se non lo sai, lascia vuoto.",
                    )
                )
        }
    }
}

@Composable
private fun TankBar(liters: Double, capacity: Double?) {
    if (capacity != null)
        LinearProgressIndicator(
            progress = { (liters / capacity).toFloat().coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(6.dp),
            color = Mint,
            trackColor = Line,
        )
}

@Composable
internal fun TankBalance(p: FuelProgress) {
    val t = LocalLang.current
    val u = LocalCar.current.units
    val mark = p.lastLevel ?: return
    val left = p.remainingL
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        if (left != null) {
            val atPump =
                p.odoKm == mark.km &&
                    p.source != FuelSource.METER &&
                    p.source != FuelSource.COUNTER &&
                    p.source != FuelSource.FLOW
            Hint(
                (if (atPump) t("In tank", "Nel serbatoio")
                else t("Estimated left", "Residuo stimato")) +
                    " · " +
                    t.amountL(left, u) +
                    (p.tankCapacityL?.let { " / " + t.amountL(it, u) } ?: ""),
                Mint,
            )
            TankBar(left, p.tankCapacityL)
        } else {
            Hint(
                t("After the last top-up", "Dopo l’ultimo rabbocco") +
                    " · " +
                    t.amountL(mark.tankAfterL!!, u)
            )
        }
    }
}
