package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.obd.Link
import io.github.panizzutti.pitstop.stops.GpsStatus
import java.time.*
import kotlinx.coroutines.*

@Composable
internal fun rememberTotals(
    summary: Summary,
    link: Link,
    gps: GpsStatus,
    point: Reading?,
    motion: Motion?,
    extra: Double,
    rate: Double?,
    now: Long,
    driving: Boolean,
): TripTotals {
    val car = LocalCar.current
    val demo = LocalUi.current.demo
    val zone = ZoneId.systemDefault()
    val day = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val initial =
        motion?.let { it.copy(liters = it.liters + extra).burn(rate, point?.rate != null) }
            ?: Burn()
    if (demo) return TripTotals(initial, initial)
    // The instruments may update many times a second. Rebuild the timeline off the main
    // thread at most once per second, plus changes to storage, day or recording state.
    val obd = link.car == car.id && link.active
    val tracking = gps.car == car.id
    val live = link.live.takeIf { obd }
    val start =
        listOfNotNull(link.startedAt.takeIf { obd }, gps.startedAt.takeIf { tracking }).minOrNull()
    val snapshot =
        if (driving && start != null)
            CurrentRecording(
                start,
                link.drive.takeIf { obd },
                live,
                gps.recent.takeIf { tracking }.orEmpty(),
                extra,
            )
        else if (driving)
            CurrentRecording(now, latest = point?.copy(motion = motion), extraLiters = extra)
        else null
    val clock = if (driving) now / 1000 else 0L
    var value by
        remember(car.id, day, driving, link.session) {
            mutableStateOf(TripTotals(initial, initial))
        }
    LaunchedEffect(summary, car.id, day, zone, clock, driving, rate, link.session, obd, tracking) {
        value = withContext(Dispatchers.Default) { summary.tripTotals(now, rate, snapshot, zone) }
    }
    return value
}

private fun Burn.amount(t: Lang, units: Units): String {
    val prefix =
        when {
            liters == null -> ""
            partial -> "≥ "
            estimated -> "≈ "
            else -> ""
        }
    return prefix + t.num(liters?.div(units.liters), 2, true)
}

@Composable
private fun RowScope.Consumption(
    label: String,
    icon: ImageVector,
    tint: Color,
    burn: Burn,
    compact: Boolean,
    stacked: Boolean,
) {
    val t = LocalLang.current
    val units = LocalCar.current.units
    if (stacked) {
        Column(
            Modifier.weight(1f).padding(horizontal = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            InstrumentLabel(label, icon, tint, 13)
            InstrumentText(
                burn.amount(t, units) + " " + units.volume,
                if (compact) 19 else 22,
                tint,
            )
        }
        return
    }
    Row(
        Modifier.weight(1f).padding(horizontal = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            InstrumentLabel(label, icon, tint, 13)
        }
        Row(
            Modifier.weight(1.22f),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InstrumentText(
                burn.amount(t, units),
                if (compact) 19 else 22,
                tint,
                Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(3.dp))
            InstrumentText(units.volume, 12, Muted)
        }
    }
}

@Composable
internal fun UsageLine(totals: TripTotals, compact: Boolean, driving: Boolean = true) {
    val t = LocalLang.current
    val car = LocalCar.current
    val units = car.units
    val label = t(if (driving) R.string.ps_trip else R.string.burn_last)
    val today = t(R.string.burn_today)
    var show by remember(car.id) { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked =
            maxWidth <
                (if (driving) 222.dp else 308.dp) *
                    androidx.compose.ui.platform.LocalDensity.current.fontScale
        Row(
            Modifier.fillMaxWidth()
                .clip(SmallRadius)
                .background(if (driving) Color.Transparent else Panel)
                .clickable(onClickLabel = t(R.string.burn_title)) { show = true }
                .heightIn(min = if (compact) 38.dp else 44.dp)
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Consumption(label, Icons.Rounded.Route, Mint, totals.trip, compact, stacked)
            VerticalDivider(Modifier.height(20.dp), color = Line)
            Consumption(today, Icons.Rounded.Today, Blue, totals.today, compact, stacked)
        }
    }
    if (show)
        FullDialog(t(R.string.burn_title), { show = false }) {
            Screen {
                for ((title, burn) in listOf(label to totals.trip, today to totals.today)) {
                    Tile {
                        Caption(title)
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Txt(
                                burn.amount(t, units) + " " + units.volume,
                                29,
                                Mint,
                                FontWeight.ExtraBold,
                                Modifier.weight(1f),
                            )
                            Metric(
                                t(R.string.burn_recorded),
                                t.num(burn.km.takeIf { it > 0 }?.div(units.km), 1) +
                                    " " +
                                    units.distance,
                                size = 18,
                            )
                        }
                        if (burn.liters == null) Hint(t(R.string.burn_no_data))
                        else
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Metric(
                                    t(R.string.burn_obd),
                                    t.num(
                                        burn.measuredL
                                            .takeIf { it > 0 || !burn.estimated }
                                            ?.div(units.liters),
                                        2,
                                        true,
                                    ) + " " + units.volume,
                                    modifier = Modifier.weight(1f),
                                    size = 19,
                                )
                                if (burn.estimated)
                                    Metric(
                                        t(R.string.burn_estimate),
                                        t.num(
                                            (burn.liters - burn.measuredL) / units.liters,
                                            2,
                                            true,
                                        ) + " " + units.volume,
                                        unit =
                                            t.num(burn.estimatedKm / units.km, 1) +
                                                " " +
                                                units.distance,
                                        modifier = Modifier.weight(1f),
                                        tint = Blue,
                                        size = 19,
                                    )
                            }
                        if (burn.partial) Hint(t(R.string.burn_missing), Coral)
                    }
                }
                Hint(t(R.string.burn_scope))
                Hint(t(R.string.burn_help))
            }
        }
}
