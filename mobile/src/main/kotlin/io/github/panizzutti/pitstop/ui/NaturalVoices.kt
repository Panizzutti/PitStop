package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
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
import io.github.panizzutti.pitstop.i18n.Language

private fun sample(style: String, it: Boolean) =
    when (style) {
        "M1" -> if (it) R.raw.voice_it_m1 else R.raw.voice_en_m1
        "M4" -> if (it) R.raw.voice_it_m4 else R.raw.voice_en_m4
        "F1" -> if (it) R.raw.voice_it_f1 else R.raw.voice_en_f1
        else -> if (it) R.raw.voice_it_f4 else R.raw.voice_en_f4
    }

private fun timbre(style: String) =
    when (style) {
        "M1" -> R.string.natural_desc_m1
        "M4" -> R.string.natural_desc_m4
        "F1" -> R.string.natural_desc_f1
        else -> R.string.natural_desc_f4
    }

@Composable
internal fun NaturalVoices(s: Spotter, reader: PlateAudio, state: ModelState) {
    if (state.phase == ModelPhase.UNSUPPORTED) return
    val t = LocalLang.current
    val browse = rememberViewer()
    val demo = LocalUi.current.demo
    val pack = s.voicePack
    val ready = state.phase == ModelPhase.READY
    val active = ready && s.style.isNotEmpty()
    val chosen = s.naturalStyle
    var remove by remember { mutableStateOf(false) }
    fun select(style: String) {
        reader.stop()
        reader.clearProblem()
        s.style(style)
    }
    Tile(gap = 10) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Icon(Icons.Rounded.GraphicEq, null, tint = Mint)
            Txt(t(R.string.natural_title), 18, White, FontWeight.Bold, Modifier.weight(1f))
            if (active) Hint(t(R.string.natural_active, chosen), Mint)
        }
        Hint(t(R.string.natural_preview) + " · " + s.readingLanguage.nativeName)
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            for (style in voiceIds) key(style) {
                val on = if (ready) s.style == style else chosen == style
                val playing = reader.sample == style
                Row(
                    Modifier.fillMaxWidth()
                        .clip(SmallRadius)
                        .background(if (on) Mint.copy(alpha = .10f) else Raised)
                        .selectable(on, role = Role.RadioButton) { select(style) }
                        .padding(start = 12.dp, end = 3.dp, top = 3.dp, bottom = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        if (on) Icons.Rounded.RadioButtonChecked
                        else Icons.Rounded.RadioButtonUnchecked,
                        null,
                        Modifier.size(19.dp),
                        tint = if (on) Mint else Muted,
                    )
                    Column(Modifier.weight(1f)) {
                        Txt(style, 15, if (on) Mint else White, FontWeight.Bold)
                        Hint(t(timbre(style)))
                    }
                    IconButton(
                        onClick = {
                            if (playing) reader.stop()
                            else
                                reader.preview(
                                    style,
                                    sample(style, s.readingLanguage == Language.IT),
                                )
                        }
                    ) {
                        Icon(
                            if (playing) Icons.Rounded.StopCircle else Icons.Rounded.PlayCircle,
                            if (playing) t(R.string.ps_stop) else t(R.string.natural_try, style),
                            Modifier.size(29.dp),
                            tint = if (playing || on) Mint else White,
                        )
                    }
                }
            }
        }
        if (ready) {
            Hint(t(R.string.natural_local))
            Setting(t(R.string.natural_system), checked = !active) {
                select(if (it) "" else chosen)
            }
            if (active) {
                val speaking = reader.talking && reader.sample == null
                Primary(
                    if (speaking) t(R.string.ps_stop) else t(R.string.ps_preview_voice),
                    if (speaking) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                ) {
                    if (speaking) reader.stop()
                    else s.announce(io.github.panizzutti.pitstop.adr.Plate("1203", "33"))
                }
                if (reader.fallback || reader.problem != null) {
                    if (reader.fallback) Hint(t(R.string.natural_error), Orange)
                    reader.problem?.let { Hint(audioMessage(it), Coral) }
                }
            }
        } else {
            if (state.phase in setOf(ModelPhase.GETTING, ModelPhase.CHECKING)) {
                val fraction = (state.bytes.toFloat() / pack.total).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth(),
                    color = Mint,
                    trackColor = Line,
                )
                Hint(
                    if (state.phase == ModelPhase.CHECKING) t(R.string.natural_check)
                    else t(R.string.natural_progress) + " · " + state.percent(pack.total) + "%",
                    Mint,
                )
                Secondary(t(R.string.gemma_pause), Icons.Rounded.Pause, Modifier.fillMaxWidth()) {
                    pack.pause()
                }
            } else {
                if (state.phase == ModelPhase.SPACE) Hint(t(R.string.natural_space), Coral)
                if (state.phase == ModelPhase.FAILED) Hint(t(R.string.gemma_retry), Orange)
                Hint(t(R.string.natural_install))
                Primary(
                    if (state.bytes > 0) t(R.string.gemma_resume) else t(R.string.natural_download),
                    Icons.Rounded.Download,
                    enabled = !demo,
                ) {
                    select(chosen)
                    pack.download()
                }
            }
            Hint(t(R.string.natural_notice))
        }
        TextButton(onClick = { browse(VOICE_LICENSE) }) {
            Txt(t(R.string.natural_info), 13, Blue, FontWeight.Bold, Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(17.dp), tint = Blue)
        }
        if (
            !demo &&
                state.bytes > 0 &&
                state.phase !in setOf(ModelPhase.GETTING, ModelPhase.CHECKING)
        ) {
            TextButton(onClick = { remove = true }) { Txt(t(R.string.natural_remove), 13, Muted) }
        }
    }
    if (remove)
        Confirm(
            t(R.string.natural_remove),
            t(R.string.natural_remove_body),
            t(R.string.natural_remove),
            { remove = false },
        ) {
            remove = false
            reader.stop()
            pack.remove()
        }
}
