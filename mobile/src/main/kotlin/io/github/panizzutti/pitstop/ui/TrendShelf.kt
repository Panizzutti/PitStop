package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.insights.*
import io.github.panizzutti.pitstop.insights.Metric as TrendMetric
import io.github.panizzutti.pitstop.journal.*
import kotlin.math.*
import kotlinx.coroutines.*

@Composable
internal fun TrendShelf(data: Insights) {
    val t = LocalLang.current
    LazyColumn(
        contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { DpfOutlook(data.dpf) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Head(t(R.string.j_normal))
                Hint(t(if (data.trends.isEmpty()) R.string.j_learn else R.string.j_trend_how))
            }
        }
        items(data.trends) { trend ->
            val units = LocalCar.current.units
            val (name, unit, icon) =
                when (trend.metric) {
                    TrendMetric.CONSUMPTION ->
                        Triple(
                            t(R.string.j_average_fuel),
                            units.efficiency,
                            InstrumentSymbols.Road,
                        )
                    TrendMetric.COOLANT -> Triple(t(R.string.j_coolant), "°C", Sensor.TEMP.icon)
                    TrendMetric.VOLTAGE -> Triple(Sensor.VOLT.name(t), "V", Sensor.VOLT.icon)
                }
            fun show(v: Double) =
                t.num(
                    if (trend.metric == TrendMetric.CONSUMPTION) units.efficiency(100.0, v) else v,
                    if (trend.metric == TrendMetric.VOLTAGE) 2 else 1,
                )
            val color = if (trend.notable) Coral else Blue
            Tile(padding = 15) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Disc(icon, color, 36)
                    Txt(name, 16, White, FontWeight.Bold, Modifier.weight(1f))
                    if (trend.notable) Hint(t(R.string.j_changed), Coral)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Metric(
                        t(R.string.j_recent_value),
                        show(trend.recent),
                        unit,
                        Modifier.weight(1f),
                        color,
                    )
                    Metric(t(R.string.j_usual), show(trend.usual), unit, Modifier.weight(1f))
                }
                Hint(t(R.string.j_observations, trend.samples))
            }
        }
    }
}

@Composable
private fun DpfOutlook(d: DpfForecast?) {
    val t = LocalLang.current
    val c = LocalCar.current
    val units = c.units
    val u = LocalUi.current
    fun km(value: Double?) = t.num(value?.div(units.km), 0)
    Tile(tone = Deep, padding = 16, modifier = Modifier.border(1.dp, Line, Radius), gap = 12) {
        Caption(t(R.string.j_dpf), Mint)
        if (d == null) {
            Hint(t(R.string.j_no_dpf))
            Secondary(t(R.string.ps_particulate_filter), InstrumentSymbols.Filter) {
                u.go(Page.FILTER)
            }
            return@Tile
        }
        Hint(t.time(d.at))
        val interval = d.intervalKm
        if (interval != null && !d.running) {
            val proportion = (d.sinceKm / interval).toFloat().coerceIn(0f, 1f)
            if (d.remainingKm != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(13.dp),
                ) {
                    Canvas(Modifier.size(85.dp)) {
                        val stroke = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round)
                        val p = Offset(stroke.width, stroke.width)
                        val size =
                            Size(size.width - stroke.width * 2, size.height - stroke.width * 2)
                        drawArc(Line, 135f, 270f, false, p, size, style = stroke)
                        if (proportion > 0f)
                            drawArc(Mint, 135f, 270f * proportion, false, p, size, style = stroke)
                        val a = Math.toRadians(135.0 + 270.0 * proportion)
                        drawCircle(
                            White,
                            4.dp.toPx(),
                            center + Offset(cos(a).toFloat(), sin(a).toFloat()) * (size.width / 2f),
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Txt(
                            "≈ " + km(d.remainingKm) + " " + units.distance,
                            29,
                            White,
                            FontWeight.ExtraBold,
                        )
                        Hint(t(R.string.j_left))
                    }
                }
            } else
                Hint(
                    t(
                        if (d.sinceKm >= interval) R.string.j_past_interval
                        else R.string.j_no_interval
                    ),
                    Blue,
                )
        }
        if (d.running) Tag(t(R.string.j_running), Coral)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Metric(t(R.string.j_since), km(d.sinceKm), units.distance, Modifier.weight(1f), Blue)
            Metric(t(R.string.j_interval), km(interval), units.distance, Modifier.weight(1f))
        }
        HorizontalDivider(color = Line)
        Hint(
            when (d.basis) {
                DpfBasis.HISTORY -> t.count(R.plurals.j_history, d.intervals)
                DpfBasis.ECU -> t(R.string.j_ecu)
                DpfBasis.NONE -> t(R.string.j_no_interval)
            },
            Blue,
        )
        Hint(t(R.string.j_indicative))
    }
}

@Composable
internal fun LabShelf(lab: HvoLab, tank: Int) {
    val u = LocalUi.current
    val t = LocalLang.current
    val units = LocalCar.current.units
    var matched by rememberSaveable { mutableStateOf(false) }
    val groups = if (matched) lab.comparableGroups else lab.groups
    val values = groups.map { units.efficiency(100.0, it.l100) }
    val high = values.maxOrNull()?.takeIf { it > 0 } ?: 1.0
    fun km(km: Double?) = t.num(km?.div(units.km), 1)
    LazyColumn(
        contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Tile(
                tone = Deep,
                modifier = Modifier.border(1.dp, Line, Radius),
                padding = 16,
                gap = 12,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Disc(Icons.Rounded.Science, Mint, 42)
                    Column(Modifier.weight(1f)) {
                        Txt(t(R.string.j_lab), 20, White, FontWeight.ExtraBold)
                        Hint(
                            t(R.string.j_cycles, lab.cycles) +
                                " · " +
                                t(R.string.j_excluded, lab.skipped)
                        )
                    }
                }
                Hint(t(R.string.j_hvo_how))
                AdaptiveSegments(
                    listOf(t(R.string.j_all), t(R.string.j_matched)),
                    if (matched) 1 else 0,
                ) {
                    matched = it == 1
                }
                if (matched) Hint(t(R.string.j_limit), Blue)
                if (groups.isEmpty() && !matched) Hint(t(R.string.j_hvo_empty), Blue)
                if (groups.isNotEmpty()) {
                    Caption(t(R.string.j_average_fuel) + " · " + units.efficiency, Muted)
                    groups.forEachIndexed { index, g ->
                        val color =
                            lerp(Blue, Mint, (g.hvoPercent / 100.0).toFloat().coerceIn(0f, 1f))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Txt(
                                t.num(g.hvoPercent, 0) + "%",
                                13,
                                color,
                                FontWeight.Bold,
                                Modifier.width(49.dp),
                            )
                            Box(
                                Modifier.weight(1f).height(11.dp).clip(Capsule).background(Raised)
                            ) {
                                Box(
                                    Modifier.fillMaxHeight()
                                        .fillMaxWidth(
                                            (values[index] / high).toFloat().coerceIn(.02f, 1f)
                                        )
                                        .clip(Capsule)
                                        .background(color)
                                )
                            }
                            Txt(t.num(values[index], 2), 16, White, FontWeight.Bold)
                        }
                    }
                }
                Hint(t(R.string.j_hvo_caution))
            }
        }
        items(groups) { g ->
            Tile(padding = 16) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Tag(t.num(g.hvoPercent, 0) + "% HVO", Mint, Icons.Rounded.Eco)
                    Hint(
                        t(R.string.j_cycles, g.cycles) + " · " + km(g.km) + " " + units.distance,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Metric(
                        t(R.string.j_average_fuel),
                        t.num(units.efficiency(100.0, g.l100), 2),
                        units.efficiency,
                        Modifier.weight(1f),
                        Mint,
                        20,
                    )
                    Metric(
                        t(R.string.j_mean_trip),
                        km(g.meanTripKm),
                        units.distance,
                        Modifier.weight(1f),
                        White,
                        20,
                    )
                    Metric(
                        t(R.string.j_average),
                        km(g.averageKph),
                        units.distance + "/h",
                        Modifier.weight(1f),
                        White,
                        20,
                    )
                }
                if (g.observedKm > 0) {
                    HorizontalDivider(color = Line)
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Metric(
                            t(R.string.j_coolant),
                            t.num(g.coolantC, 0),
                            "°C",
                            Modifier.weight(1f),
                            Blue,
                            20,
                        )
                        Metric(
                            t(R.string.j_exhaust),
                            t.num(g.exhaustC, 0),
                            "°C",
                            Modifier.weight(1f),
                            Blue,
                            20,
                        )
                        Metric(
                            t(R.string.j_regen_gap),
                            km(g.regenerationKm),
                            units.distance,
                            Modifier.weight(1f),
                            Blue,
                            20,
                        )
                    }
                    if (g.dpfObservedKm > 0) Hint(t(R.string.j_regen_events, g.regenerations))
                    Hint(
                        t(R.string.j_coverage) +
                            " · OBD " +
                            km(g.observedKm) +
                            " " +
                            units.distance +
                            " · DPF " +
                            km(g.dpfObservedKm) +
                            " " +
                            units.distance
                    )
                }
            }
        }
        item {
            Secondary(t(R.string.ps_hvo_diesel), Icons.Rounded.WaterDrop) {
                u.go(Page.BLEND, tank.toString())
            }
        }
    }
}
