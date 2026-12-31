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
    } else if (s.issue.isNotEmpty() || problem != null) {
        Tile(padding = 13, gap = 8) {
            if (s.issue.isNotEmpty())
                Hint(s.issue, Coral, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (v.mic.fallback && s.issue.isNotEmpty()) {
                Secondary(
                    t(R.string.ps_use_system_dialog),
                    Icons.Rounded.Mic,
                    Modifier.fillMaxWidth(),
                    onClick = v.system,
                )
                Hint(t(R.string.ps_the_android_service_may_use_the_internet))
            }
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

@Composable
internal fun PlateResolution(s: Spotter, v: PlateVoice) {
    val t = LocalLang.current
    fun dismiss() {
        s.candidates = emptyList()
        s.issue = ""
        s.toRead = null
        v.reader.stop()
    }
    AlertDialog(
        onDismissRequest = ::dismiss,
        containerColor = Panel,
        title = { Txt(t(R.string.ps_which_number), 21, White, FontWeight.ExtraBold) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Hint(t(R.string.ps_nothing_saved_yet_select_the_panel_you))
                for (p in s.candidates) {
                    val g = s.catalog?.get(p.un) ?: continue
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(SmallRadius)
                            .background(Raised)
                            .clickable(!s.writing) {
                                dismiss()
                                s.record(p, spoken = true)
                            }
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OrangePlate(p.un, p.hin, 58)
                        Txt(
                            g.name(t.language),
                            14,
                            White,
                            FontWeight.Bold,
                            Modifier.weight(1f),
                            lines = 3,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton({
                dismiss()
                v.dictate()
            }) {
                Txt(t(R.string.ps_repeat), 15, Mint, FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(::dismiss) { Txt(t(R.string.ps_cancel), 15, Muted) } },
    )
}

/** A single read-out in the cockpit. Never persists an ambiguous result and never loops the mic. */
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
    val problem = v.reader.problem
    BackHandler { s.closeQuick() }
    LaunchedEffect(busy, hit, s.issue, s.failed) {
        if (!busy || s.failed) {
            delay(if (hit != null) 8500L else 15_000L)
            s.closeQuick()
        }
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
            if (hit != null && item != null) OrangePlate(hit.un, hit.hin, 59)
            else
                Icon(
                    if (listening) Icons.Rounded.GraphicEq else Icons.Rounded.Mic,
                    null,
                    Modifier.size(26.dp),
                    tint = Mint,
                )
            Column(Modifier.weight(1f)) {
                val title =
                    when {
                        s.failed -> t(R.string.ps_log_unavailable)
                        !s.canDictate || s.writing -> t(R.string.ps_un_numbers)
                        (listening || v.mic.external || s.listen) && s.dualCommand ->
                            remember(s.readingLanguage) {
                                Lang(uContext, s.readingLanguage)(R.string.j_voice)
                            }
                        listening -> micLabel(v.mic.phase)
                        s.candidates.isNotEmpty() -> t(R.string.ps_not_saved_try_again)
                        s.issue.isNotEmpty() -> s.issue
                        item != null -> item.name(t.language)
                        else -> micLabel(v.mic.phase)
                    }
                Txt(title, 15, White, FontWeight.ExtraBold, lines = 3)
                if (!listening && item != null) {
                    Hint(
                        if (s.justRepeated) t(R.string.ps_already_logged)
                        else t(R.string.ps_logged),
                        Mint,
                    )
                }
            }
            if (s.canDictate && !s.writing && !listening && !v.mic.external) {
                if (reading)
                    Disc(Icons.Rounded.Stop, Mint, 44, t(R.string.ps_stop_reading)) {
                        v.reader.stop()
                    }
                else if (hit != null && s.issue.isEmpty()) {
                    Disc(Icons.AutoMirrored.Rounded.VolumeUp, Mint, 44, t(R.string.ps_listen)) {
                        s.announce(hit)
                    }
                } else if (v.mic.fallback) {
                    Disc(
                        Icons.Rounded.Mic,
                        Orange,
                        44,
                        t(R.string.ps_use_system_dialog),
                        v.system,
                    )
                } else Disc(Icons.Rounded.Refresh, Mint, 44, t(R.string.ps_repeat), v.dictate)
            }
            Disc(Icons.Rounded.Close, White, 44, t(R.string.ps_close_voice_panel)) {
                s.closeQuick()
            }
        }
        if (problem != null) Hint(audioMessage(problem), Coral)
    }
}
