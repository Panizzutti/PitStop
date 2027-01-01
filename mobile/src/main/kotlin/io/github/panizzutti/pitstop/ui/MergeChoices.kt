package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*

/** Only show differences. Price, quantity and amount form an indivisible measurement. */
@Composable
internal fun MergeChoices(
    item: DayItem,
    car: Vehicle,
    choice: DayChoice,
    waiting: Boolean,
    change: (DayChoice) -> Unit,
) {
    val t = LocalLang.current
    for (delta in item.differences) {
        HorizontalDivider(color = Line)
        val title =
            when (delta.field) {
                MergeField.DISTANCE -> t(R.string.ps_odometer)
                MergeField.STATION -> t(R.string.merge_site)
                MergeField.FUELS -> t(R.string.merge_product)
                MergeField.PURCHASE ->
                    listOf(t(R.string.merge_price), t.fuel(delta.scanned.first().fuel))
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                MergeField.BREAKDOWN -> t(R.string.merge_breakdown)
            }
        Txt(title, 15, White, FontWeight.Bold)
        Row(
            Modifier.selectableGroup().fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (origin in MergeSource.entries) {
                val picked = delta.picked == origin
                val suggested = delta.recommended == origin
                val tone = if (picked || suggested && delta.picked == null) Mint else Muted
                val highlight =
                    if (picked || suggested) Mint
                    else if (delta.recommended != null) Coral else White
                Column(
                    Modifier.weight(1f)
                        .fillMaxHeight()
                        .clip(SmallRadius)
                        .background(if (picked) Mint.copy(alpha = .07f) else Ink)
                        .border(
                            if (picked) 1.5.dp else 1.dp,
                            if (picked || suggested && delta.picked == null) Mint else Line,
                            SmallRadius,
                        )
                        .selectable(
                            selected = picked,
                            role = Role.RadioButton,
                            enabled = !waiting,
                        ) {
                            change(choice.copy(picks = choice.picks + (delta.key to origin)))
                        }
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            if (picked) Icons.Rounded.CheckCircle
                            else Icons.Rounded.RadioButtonUnchecked,
                            null,
                            Modifier.size(17.dp),
                            tint = tone,
                        )
                        Txt(
                            t(
                                if (origin == MergeSource.LOG) R.string.merge_logged
                                else R.string.merge_detected
                            ),
                            13,
                            tone,
                            FontWeight.Bold,
                        )
                    }
                    val rows = if (origin == MergeSource.LOG) delta.logged else delta.scanned
                    when (delta.field) {
                        MergeField.DISTANCE ->
                            for (km in rows.map { it.km }.distinct()) {
                                Txt(
                                    t.num(km / car.units.km, 1) + " " + car.units.distance,
                                    16,
                                    White,
                                    FontWeight.ExtraBold,
                                )
                            }
                        MergeField.STATION ->
                            for (row in rows.distinctBy { it.stationId }) {
                                Txt(
                                    row.station.ifBlank { row.stationId },
                                    15,
                                    White,
                                    FontWeight.Bold,
                                )
                                if (row.stationId.firstOrNull()?.isDigit() == true)
                                    Hint("MIMIT · " + row.stationId)
                                if (origin == MergeSource.PHOTO)
                                    item.plan
                                        ?.station
                                        ?.address
                                        ?.takeIf { it.isNotBlank() }
                                        ?.let { Hint(it) }
                            }
                        MergeField.PURCHASE -> {
                            val row = rows.single()
                            val left = delta.logged.single()
                            val right = delta.scanned.single()
                            @Composable
                            fun Value(text: String, different: Boolean) {
                                Txt(
                                    text,
                                    if (different) 16 else 14,
                                    if (different) highlight else Muted,
                                    if (different) FontWeight.ExtraBold else FontWeight.Medium,
                                )
                            }
                            Value(t.num(row.liters, 3) + " L", left.liters != right.liters)
                            if (row.price != null)
                                Value(
                                    t.num(row.price, 3, true) +
                                        " " +
                                        t.currency(car.currency) +
                                        "/L",
                                    t.num(left.price, 3) != t.num(right.price, 3),
                                )
                            Value(t.money(row.cents, car.currency), left.cents != right.cents)
                        }
                        MergeField.FUELS,
                        MergeField.BREAKDOWN ->
                            for (row in rows) {
                                Txt(t.num(row.liters, 3) + " L", 15, White, FontWeight.Bold)
                                Hint(t.fuel(row.fuel))
                            }
                    }
                    if (suggested) Txt(t(R.string.merge_advice), 12, Mint, FontWeight.Bold)
                }
            }
        }
        val explanation =
            when (delta.reason) {
                Advice.DECIMAL -> R.string.merge_decimal
                Advice.TANK -> R.string.merge_tank
                Advice.TOTAL -> R.string.merge_amount
                Advice.UNIT_PRICE -> R.string.merge_scale
                Advice.MILEAGE -> R.string.merge_odometer
                Advice.POSITION -> R.string.merge_position
                Advice.LABEL ->
                    if (delta.recommended == MergeSource.LOG) R.string.merge_estimate
                    else R.string.merge_label
                Advice.BREAKDOWN -> R.string.merge_sum
                Advice.CONSUMPTION -> R.string.merge_consumption
                null -> R.string.merge_select
            }
        if (delta.reason != null || delta.picked == null) {
            val row =
                if (delta.recommended == MergeSource.PHOTO) delta.scanned.first()
                else delta.logged.first()
            val formula =
                if (delta.reason == Advice.DECIMAL && row.price != null && row.cents != null)
                    " " +
                        t.num(row.liters, 3) +
                        " L × " +
                        t.num(row.price, 3, true) +
                        " " +
                        t.currency(car.currency) +
                        "/L ≈ " +
                        t.money(row.cents, car.currency)
                else ""
            Hint(t(explanation) + formula, if (delta.selection == null) Coral else Muted)
        }
    }
    val recommended = item.differences.filter { it.picked == null && it.recommended != null }
    if (item.enabled && recommended.isNotEmpty() && choice.include != true) {
        Secondary(
            t(R.string.merge_apply),
            Icons.Rounded.Done,
            Modifier.fillMaxWidth(),
            tint = Mint,
            enabled = !waiting,
        ) {
            change(
                choice.copy(
                    picks = choice.picks + recommended.associate { it.key to it.recommended!! },
                    include = true,
                )
            )
        }
    }
}
