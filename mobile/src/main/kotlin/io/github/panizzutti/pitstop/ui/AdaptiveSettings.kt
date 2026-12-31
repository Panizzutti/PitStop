package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.stops.*
import kotlin.math.*

private fun minutes(ms: Long) = (ms / 60_000.0).roundToInt().coerceAtLeast(1).toString() + " min"

@Composable
internal fun WindowStatus(batch: StopBatch, now: Long) {
    val t = LocalLang.current
    val policy = batch.timing
    val left = ((batch.end - now).coerceAtLeast(0) + 999) / 1000
    val elapsed = (now - batch.started).coerceAtLeast(0)
    val color = if (policy?.departure != null) Blue else Mint
    val status =
        when {
            policy == null -> t(R.string.ps_photo_window)
            policy.extraUntil > now -> t(R.string.ps_extended_manually)
            policy.departure != null -> t(R.string.ps_leaving_the_station)
            policy.outsideAt != null -> t(R.string.ps_checking_departure)
            now - policy.nearAt > policy.signalWait -> t(R.string.ps_waiting_for_gps)
            policy.extended || elapsed >= policy.estimate -> t(R.string.ps_long_stop)
            else -> t(R.string.ps_at_the_pump)
        }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Disc(
            if (policy?.departure != null) Icons.Rounded.DirectionsCar
            else Icons.Rounded.LocalGasStation,
            color,
        )
        Column(Modifier.weight(1f)) {
            Caption(status, color)
            Txt("%02d:%02d".format(left / 60, left % 60), 28, color, FontWeight.ExtraBold)
        }
        Tag(t(R.string.ps_until) + t.time(batch.end, false).take(5), color)
    }
    val total = (batch.end - batch.started).coerceAtLeast(1)
    LinearProgressIndicator(
        progress = { ((batch.end - now).toFloat() / total).coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth(),
        color = color,
        trackColor = Line,
    )
    if (policy != null) {
        val explanation =
            when {
                policy.extraUntil > now -> t(R.string.ps_new_photos_are_included_until_the_time)
                policy.departure != null ->
                    t(R.string.ps_finishing_the_photos_taken_before_departure)
                policy.outsideAt != null ->
                    t(R.string.ps_another_position_will_confirm_whether_you_left)
                now - policy.nearAt > policy.signalWait ->
                    t(R.string.ps_without_a_new_position_the_timer_will)
                batch.seen.size >= batch.limit ->
                    t(R.string.ps_photo_limit_reached_review_this_stop_or)
                batch.missingProduct && batch.purchases.isNotEmpty() ->
                    t(R.string.ps_you_usually_buy_more_than_one_product)
                policy.extended -> t(R.string.ps_still_nearby_there_is_time_for_more)
                policy.localCount >= 2 -> t(R.string.ps_based_on_past_fills_here_the_time)
                policy.learned > 0 -> t(R.string.ps_based_on_your_previous_stops_the_time)
                else -> t(R.string.ps_the_timer_adjusts_as_you_stop_or)
            }
        Hint(explanation)
    }
}

@Composable
internal fun AdaptiveSettings(enabled: Boolean, active: Boolean, change: (Boolean) -> Unit) {
    val t = LocalLang.current
    val u = LocalUi.current
    val car = LocalCar.current
    var reset by remember { mutableStateOf(false) }
    val visits =
        remember(u.inbox.visits, car.id) {
            u.inbox.visits.recent(car.id, System.currentTimeMillis())
        }
    val fills = visits.filter { it.filled }
    val learned = Habits.from(visits, "")
    Tile {
        Setting(
            t(R.string.ps_adaptive_window),
            if (enabled) t(R.string.ps_extends_a_long_stop_and_closes_after)
            else t(R.string.ps_fixed_20_minutes_no_new_visits_are),
            enabled,
        ) {
            change(it)
        }
        if (active)
            Hint(
                t(R.string.ps_changes_apply_from_your_next_stop),
                Blue,
            )
        if (enabled || visits.isNotEmpty()) {
            androidx.compose.material3.HorizontalDivider(color = Line)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Caption(t(R.string.ps_stop_history), Blue)
                    Txt(car.name, 16, White, FontWeight.Bold)
                }
                Tag(t(R.string.ps_on_device), Mint, Icons.Rounded.Lock)
            }
            if (visits.isNotEmpty()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Caption(t(R.string.ps_refuels), Muted)
                        Txt(fills.size.toString(), 20, Mint, FontWeight.ExtraBold)
                    }
                    Column(Modifier.weight(1f)) {
                        Caption(t(R.string.ps_other_stops), Muted)
                        Txt((visits.size - fills.size).toString(), 20, White, FontWeight.ExtraBold)
                    }
                    Column(Modifier.weight(1f)) {
                        Caption(t(R.string.ps_estimate), Muted)
                        Txt(minutes(learned.expected), 18, White, FontWeight.ExtraBold)
                    }
                }
                val recent = visits.take(12).asReversed()
                val longest = recent.maxOf { it.duration }.coerceAtLeast(1)
                Row(
                    Modifier.fillMaxWidth().height(40.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    for (v in recent) Box(
                        Modifier.weight(1f)
                            .fillMaxHeight((v.duration.toFloat() / longest).coerceAtLeast(.12f))
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (v.filled) Mint else Muted.copy(alpha = .52f))
                    )
                    repeat(12 - recent.size) {
                        Box(Modifier.weight(1f).height(2.dp).background(Line))
                    }
                }
                Hint(t(R.string.ps_recent_durations_green_for_refuels))
                if (enabled && fills.isEmpty())
                    Hint(t(R.string.ps_the_first_estimate_is_20_minutes))
            } else Hint(t(R.string.ps_starts_at_20_minutes_after_a_few))
            if (enabled) Hint(t(R.string.ps_uses_recent_gps_fixes_in_memory_up))
            if (visits.isNotEmpty())
                Secondary(
                    t(R.string.ps_forget_stop_history),
                    Icons.Rounded.History,
                    Modifier.fillMaxWidth(),
                    Muted,
                ) {
                    reset = true
                }
        }
    }
    if (reset)
        Confirm(
            t(R.string.ps_forget_stop_history_1),
            t(R.string.ps_pitstop_will_learn_your_stops_again_fill),
            t(R.string.ps_forget),
            { reset = false },
            true,
        ) {
            u.task { u.app.watch.forget(car.id) }
        }
}
