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
            policy == null -> t("Photo window", "Finestra foto")
            policy.extraUntil > now -> t("Extended manually", "Prolungata a mano")
            policy.departure != null -> t("Leaving the station", "Ripartenza rilevata")
            policy.outsideAt != null -> t("Checking departure", "Verifico la ripartenza")
            now - policy.nearAt > policy.signalWait -> t("Waiting for GPS", "In attesa del GPS")
            policy.extended || elapsed >= policy.estimate -> t("Long stop", "Sosta lunga")
            else -> t("At the pump", "Alla pompa")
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
        Tag(t("Until ", "Fino alle ") + t.time(batch.end, false).take(5), color)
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
                policy.extraUntil > now ->
                    t(
                        "New photos are included until the time above.",
                        "Nuovi scatti inclusi fino all’orario indicato.",
                    )
                policy.departure != null ->
                    t(
                        "Finishing the photos taken before departure.",
                        "Completo la lettura delle foto scattate prima di ripartire.",
                    )
                policy.outsideAt != null ->
                    t(
                        "Another position will confirm whether you left.",
                        "Attendo un’altra posizione prima di chiudere.",
                    )
                now - policy.nearAt > policy.signalWait ->
                    t(
                        "Without a new position, the timer will end this stop.",
                        "Senza nuove posizioni la sosta si chiuderà allo scadere del tempo.",
                    )
                batch.seen.size >= batch.limit ->
                    t(
                        "Photo limit reached. Review this stop or add a purchase by hand.",
                        "Limite foto raggiunto. Controlla la sosta o aggiungi l’acquisto a mano.",
                    )
                batch.missingProduct && batch.purchases.isNotEmpty() ->
                    t(
                        "You usually buy more than one product. Waiting for the next picture.",
                        "Di solito fai più carburanti. Aspetto la prossima foto.",
                    )
                policy.extended ->
                    t(
                        "Still nearby. There is time for more photos.",
                        "Sei ancora in zona. C’è tempo per altre foto.",
                    )
                policy.localCount >= 2 ->
                    t(
                        "Based on past fills here. The time can change.",
                        "Durata basata sui pieni fatti qui. L’orario può cambiare.",
                    )
                policy.learned > 0 ->
                    t(
                        "Based on your previous stops. The time can change.",
                        "Stima dalle tue soste precedenti. L’orario può cambiare.",
                    )
                else ->
                    t(
                        "The timer adjusts as you stop or drive away.",
                        "L’orario si adatta alla durata della sosta e alla ripartenza.",
                    )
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
            t("Adaptive window", "Finestra intelligente"),
            if (enabled)
                t(
                    "Extends a long stop and closes after you drive away.",
                    "Si allunga se resti alla pompa e si chiude dopo la ripartenza.",
                )
            else
                t(
                    "Fixed 20 minutes. No new visits are learned.",
                    "Durata fissa di 20 minuti. Nessun nuovo apprendimento.",
                ),
            enabled,
        ) {
            change(it)
        }
        if (active)
            Hint(
                t(
                    "Changes apply from your next stop.",
                    "Le modifiche valgono dalla prossima sosta.",
                ),
                Blue,
            )
        if (enabled || visits.isNotEmpty()) {
            androidx.compose.material3.HorizontalDivider(color = Line)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Caption(t("Stop history", "Storico soste"), Blue)
                    Txt(car.name, 16, White, FontWeight.Bold)
                }
                Tag(t("On device", "Sul telefono"), Mint, Icons.Rounded.Lock)
            }
            if (visits.isNotEmpty()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Caption(t("Refuels", "Rifornimenti"), Muted)
                        Txt(fills.size.toString(), 20, Mint, FontWeight.ExtraBold)
                    }
                    Column(Modifier.weight(1f)) {
                        Caption(t("Other stops", "Altre soste"), Muted)
                        Txt((visits.size - fills.size).toString(), 20, White, FontWeight.ExtraBold)
                    }
                    Column(Modifier.weight(1f)) {
                        Caption(t("Estimate", "Stima"), Muted)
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
                Hint(
                    t(
                        "Recent durations · green for refuels",
                        "Durata delle ultime soste · in verde i rifornimenti",
                    )
                )
                if (enabled && fills.isEmpty())
                    Hint(
                        t("The first estimate is 20 minutes.", "La stima iniziale è di 20 minuti.")
                    )
            } else
                Hint(
                    t(
                        "Starts at 20 minutes. After a few stops it learns your routine at each station.",
                        "Parte da 20 minuti. Con le soste impara i tuoi tempi per ogni distributore.",
                    )
                )
            if (enabled)
                Hint(
                    t(
                        "Uses recent GPS fixes in memory. Up to 48 visits per vehicle for 90 days stay here, with station ID, day, approximate distance, elapsed times and result. No route or sync. Automatic windows last up to 90 minutes.",
                        "Usa in memoria le posizioni GPS recenti. Qui restano fino a 48 soste per veicolo per 90 giorni con ID impianto, giorno, distanza indicativa, tempi ed esito. Nessun percorso né sincronizzazione. Durata automatica massima 90 minuti.",
                    )
                )
            if (visits.isNotEmpty())
                Secondary(
                    t("Forget stop history", "Cancella storico soste"),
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
            t("Forget stop history?", "Cancellare lo storico soste?"),
            t(
                "PitStop will learn your stops again. Fill-ups, trips and photos are unaffected.",
                "PitStop imparerà di nuovo i tempi delle soste. Rifornimenti, viaggi e foto restano invariati.",
            ),
            t("Forget", "Cancella"),
            { reset = false },
            true,
        ) {
            u.task { u.app.watch.forget(car.id) }
        }
}
