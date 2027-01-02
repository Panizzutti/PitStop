package io.github.panizzutti.pitstop.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.adr.*
import kotlinx.coroutines.*

@Composable
private fun micLabel(phase: MicPhase): String {
    val t = LocalLang.current
    return when (phase) {
        MicPhase.STARTING -> t(R.string.ps_starting_microphone)
        MicPhase.LISTENING -> t(R.string.ps_listening_say_the_4_digits)
        MicPhase.DECODING -> t(R.string.ps_checking_the_number)
        MicPhase.IDLE -> t(R.string.ps_dictate_un_number)
    }
}

@Composable
internal fun audioMessage(problem: PlateAudio.Failure): String {
    val t = LocalLang.current
    return when (problem) {
        PlateAudio.Failure.MISSING -> t(R.string.ps_no_speech_engine_is_ready_on_this)
        PlateAudio.Failure.LANGUAGE -> t(R.string.ps_install_a_local_voice_in_the_selected)
        PlateAudio.Failure.AUDIO -> t(R.string.ps_audio_busy_try_listening_later)
        PlateAudio.Failure.ENGINE -> t(R.string.ps_playback_failed_try_another_local_voice)
    }
}

@Composable
internal fun VoiceStatus(s: Spotter, v: PlateVoice) {
    val t = LocalLang.current
    val current = v.mic.phase
    val problem = v.reader.problem
    if (current != MicPhase.IDLE) {
        Row(
            Modifier.fillMaxWidth()
                .clip(SmallRadius)
                .background(Mint.copy(alpha = .09f))
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.GraphicEq, null, tint = Mint)
            Txt(
                micLabel(current),
                15,
                Mint,
                FontWeight.Bold,
                Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    } else if (s.issue.isNotEmpty() || problem != null || v.reader.fallback) {
        Tile(padding = 13, gap = 8) {
            if (v.reader.fallback) Hint(t(R.string.natural_error), Orange)
            if (s.issue.isNotEmpty())
                Hint(s.issue, Coral, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (problem != null) {
                Hint(audioMessage(problem), Coral)
                if (problem in setOf(PlateAudio.Failure.MISSING, PlateAudio.Failure.LANGUAGE))
                    Secondary(
                        t(R.string.ps_install_voices),
                        Icons.Rounded.Download,
                        Modifier.fillMaxWidth(),
                        onClick = v.install,
                    )
            }
        }
    }
}

/** One match per tap. Leave the dashboard visible and keep Undo within reach. */
@Composable
internal fun PlateQuick(s: Spotter, modifier: Modifier = Modifier) {
    val uContext = androidx.compose.ui.platform.LocalContext.current
    val t = LocalLang.current
    val v = rememberPlateVoice(s)
    val hit = s.selected
    val item = hit?.let { s.catalog?.get(it.un) }
    val listening = v.mic.phase != MicPhase.IDLE
    val reading = v.reader.talking
    val busy =
        s.writing ||
            listening ||
            reading ||
            s.toRead != null ||
            s.listen ||
            v.mic.external ||
            !s.canDictate
    val matched = s.issue.isEmpty() && !s.failed && hit != null && item != null
    BackHandler { s.closeQuick() }
    // A pending reading, playback or another dictation cancels the previous countdown.
    LaunchedEffect(busy, s.voiceEpoch, matched, s.issue, s.failed) {
        if (!busy || s.failed) {
            delay(if (matched) 30_000L else 15_000L)
            s.closeQuick()
        }
    }
    if (matched) {
        key(s.voiceEpoch) { QuickResult(s, hit, item, v, modifier) }
        return
    }
    Column(
        modifier
            .padding(12.dp)
            .widthIn(max = 522.dp)
            .fillMaxWidth()
            .shadow(14.dp, Radius)
            .clip(Radius)
            .background(Panel)
            .border(1.dp, Line, Radius)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                if (listening) Icons.Rounded.GraphicEq else Icons.Rounded.Mic,
                null,
                Modifier.size(26.dp),
                tint = Mint,
            )
            val title =
                when {
                    s.failed -> t(R.string.ps_log_unavailable)
                    !s.canDictate || s.writing -> t(R.string.ps_un_numbers)
                    (listening || v.mic.external || s.listen) && s.dualCommand ->
                        remember(s.readingLanguage) {
                            Lang(uContext, s.readingLanguage)(R.string.j_voice)
                        }
                    s.issue.isNotEmpty() -> s.issue
                    else -> micLabel(v.mic.phase)
                }
            Txt(title, 15, White, FontWeight.ExtraBold, Modifier.weight(1f), lines = 3)
            if (s.canDictate && !s.writing && !listening && !v.mic.external) {
                if (reading)
                    Disc(Icons.Rounded.Stop, Mint, 44, t(R.string.ps_stop_reading)) {
                        v.reader.stop()
                    }
                else Disc(Icons.Rounded.Refresh, Mint, 44, t(R.string.ps_repeat), v.dictate)
            }
            Disc(Icons.Rounded.Close, White, 44, t(R.string.ps_close_voice_panel)) {
                s.closeQuick()
            }
        }
        v.reader.problem?.let { Hint(audioMessage(it), Coral) }
    }
}

@Composable
private fun QuickResult(s: Spotter, plate: Plate, item: Good, v: PlateVoice, modifier: Modifier) {
    val t = LocalLang.current
    val rank = s.journal.rank(item)
    val risks =
        remember(item, plate, t) {
            item
                .report(plate.hin, t.language)
                .labels
                .map { riskName(it, t.language) }
                .distinct()
                .joinToString(" · ")
        }
    val cockpit = LocalUi.current.current.page == Page.COCKPIT
    // The wide dashboard puts both dials in its left column.
    BoxWithConstraints(modifier.widthIn(max = if (cockpit) 1040.dp else 680.dp).fillMaxWidth()) {
        val wide = maxWidth >= 540.dp && maxWidth > maxHeight
        val bounds =
            if (wide) Modifier.align(Alignment.BottomEnd).fillMaxWidth(.5f).fillMaxHeight()
            else Modifier.fillMaxWidth().fillMaxHeight(.55f)
        val short = (if (wide) maxHeight else maxHeight * .55f) < 356.dp
        // Block taps on dashboard controls behind the card, leaving the rest interactive.
        Surface(bounds.padding(8.dp), shape = Radius, color = Panel, shadowElevation = 12.dp) {
            CollectorSurface(rank, hero = true) {
                Column(
                    Modifier.fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = if (short) 8.dp else 14.dp),
                    verticalArrangement = Arrangement.spacedBy(if (short) 6.dp else 10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OrangePlate(plate.un, plate.hin, if (short) 60 else 76)
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            RarityLabel(rank)
                            Hint(
                                t(
                                    if (s.justRepeated) R.string.ps_already_logged
                                    else R.string.ps_logged
                                )
                            )
                        }
                        Disc(Icons.Rounded.Close, White, 48, t(R.string.ps_close_voice_panel)) {
                            s.closeQuick()
                        }
                    }
                    Column(
                        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(
                                Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Txt(
                                    item.name(t.language),
                                    if (short) 22 else 26,
                                    White,
                                    FontWeight.ExtraBold,
                                    Modifier.semantics { heading() },
                                )
                                Txt(risks, 14, Orange, FontWeight.Bold)
                            }
                            PlateIllustrations {
                                CargoArt(
                                    item.illustration,
                                    rank.tint,
                                    Modifier.size(if (short) 72.dp else 102.dp),
                                )
                            }
                        }
                        Txt(item.use(t.language), if (short) 14 else 16, White)
                        v.reader.problem?.let { Hint(audioMessage(it), Coral) }
                    }
                    HorizontalDivider(color = rank.tint.copy(alpha = .24f))
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(Modifier.weight(1f)) {
                            s.lastAdded?.let { last ->
                                TextButton(
                                    onClick = {
                                        v.reader.stop()
                                        s.remove(last, undo = true)
                                    },
                                    enabled = !s.writing,
                                ) {
                                    Txt(t(R.string.ps_undo), 14, White, FontWeight.Bold)
                                }
                            }
                        }
                        if (v.reader.talking)
                            Disc(Icons.Rounded.Stop, rank.tint, 48, t(R.string.ps_stop_reading)) {
                                v.reader.stop()
                            }
                        else
                            Disc(
                                Icons.AutoMirrored.Rounded.VolumeUp,
                                rank.tint,
                                48,
                                t(R.string.ps_listen),
                            ) {
                                s.announce(plate)
                            }
                        Button(
                            onClick = v.dictate,
                            enabled = !s.writing,
                            modifier = Modifier.heightIn(min = 48.dp),
                            colors =
                                ButtonDefaults.buttonColors(
                                    containerColor = Orange,
                                    contentColor = Ink,
                                ),
                            contentPadding = PaddingValues(horizontal = 14.dp),
                        ) {
                            Icon(Icons.Rounded.Mic, null, Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Txt(t(R.string.ps_dictate), 15, Ink, FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }
    }
}
