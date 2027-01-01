package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*

internal class TankEntry(
    val visible: Boolean,
    val addedL: Double,
    val capacityL: Double?,
    val units: Units,
    textState: MutableState<String>,
    beforeState: MutableState<Boolean>,
    private val initialL: Double?,
    private val initialText: String,
) {
    var text by textState
    var before by beforeState
    val afterL: Double?
        get() =
            if (!visible) null
            else if (!before && text == initialText)
                initialL?.takeIf { validTankLevel(it, addedL, capacityL) }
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
    val initialText = t.plain(initialL?.div(c.units.liters), 6)
    val text =
        rememberSaveable(c.id, tank, initialL) {
            mutableStateOf(initialText)
        }
    val before = rememberSaveable(c.id, tank, initialL) { mutableStateOf(false) }
    return TankEntry(
        active,
        addedL,
        c.capacityFor(tank),
        c.units,
        text,
        before,
        initialL,
        initialText,
    )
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
        Caption(t(R.string.ps_fuel_left_optional), Mint)
        Choose(
            listOf(t(R.string.ps_after_filling), t(R.string.ps_before)),
            if (entry.before) 1 else 0,
        ) {
            entry.before = it == 1
        }
        Input(
            entry.text,
            { entry.text = it },
            if (entry.before) t(R.string.ps_in_tank_before_filling)
            else t(R.string.ps_total_in_tank_after_filling),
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
                        t(R.string.ps_tank_capacity_exceeded) + " · " + t.amountL(cap, u)
                    else if (entry.before) t(R.string.ps_enter_zero_or_more)
                    else t(R.string.ps_include_at_least_the_fuel_just_added),
                    Danger,
                )
            after != null -> {
                TankBar(after, cap)
                Hint(
                    t(R.string.ps_after_filling) +
                        " · " +
                        t.amountL(after, u) +
                        (cap?.let {
                            "   ·   " +
                                t.amountL((it - after).coerceAtLeast(0.0), u) +
                                t(R.string.ps_to_full)
                        } ?: ""),
                    Mint,
                )
                if (cap == null) Hint(t(R.string.ps_to_calculate_a_refill_set_the_tank))
            }
            else -> Hint(t(R.string.ps_enter_the_total_fuel_in_the_tank))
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
                (if (atPump) t(R.string.ps_in_tank) else t(R.string.ps_estimated_left)) +
                    " · " +
                    t.amountL(left, u) +
                    (p.tankCapacityL?.let { " / " + t.amountL(it, u) } ?: ""),
                Mint,
            )
            TankBar(left, p.tankCapacityL)
        } else {
            Hint(t(R.string.ps_after_the_last_top_up) + " · " + t.amountL(mark.tankAfterL!!, u))
        }
    }
}
