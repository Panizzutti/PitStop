package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*

internal fun Lang.sizeOf(bytes: Long): String =
    when {
        bytes >= 1_000_000_000 -> num(bytes / 1_000_000_000.0, 2) + "\u00a0GB"
        bytes >= 1_000_000 ->
            num(bytes / 1_000_000.0, if (bytes < 10_000_000) 1 else 0) + "\u00a0MB"
        bytes > 0 -> num((bytes / 1_000.0).coerceAtLeast(1.0), 0) + "\u00a0kB"
        else -> "0 MB"
    }

internal val ModelPhase.downloading
    get() = this == ModelPhase.GETTING || this == ModelPhase.CHECKING
internal val ModelPhase.canResume
    get() = this == ModelPhase.PAUSED || this == ModelPhase.FAILED || this == ModelPhase.SPACE

/** Keep controls in the same place across pages. Each service owns its own progress and pause. */
@Composable
internal fun DownloadHeader() {
    val u = LocalUi.current
    val app = u.app
    DownloadRow(app.gemma, voice = false, app.gemma::download)
    DownloadRow(app.voices, voice = true, app.voices::download)
    if (u.local.ready && !u.local.failed && u.car == null && u.current.page == Page.HOME) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) { SetupSuggestions() }
    }
}

@Composable
internal fun DownloadRow(
    model: ModelTransfer,
    voice: Boolean,
    resume: () -> Unit,
    inline: Boolean = false,
) {
    val t = LocalLang.current
    val u = LocalUi.current
    val state by model.state.collectAsStateWithLifecycle()
    val key = if (voice) "voice" else "gemma"
    var hidden by androidx.compose.runtime.saveable.rememberSaveable(key) { mutableStateOf(false) }
    var running by androidx.compose.runtime.saveable.rememberSaveable(key) { mutableStateOf(false) }
    val phase = state.phase
    LaunchedEffect(phase) {
        if (phase.downloading) {
            running = true
            hidden = false
        } else if (phase == ModelPhase.READY && running) {
            running = false
            if (!inline)
                u.message(t(if (voice) R.string.setup_voice_ready else R.string.gemma_ready))
        }
    }
    if (
        !phase.downloading &&
            (!phase.canResume ||
                hidden ||
                u.current.page == Page.COCKPIT ||
                u.link.active ||
                u.gps.car.isNotEmpty())
    )
        return
    val name = t(if (voice) R.string.download_voice else R.string.download_model)
    val color =
        when {
            phase == ModelPhase.FAILED || phase == ModelPhase.SPACE -> Coral
            voice -> Blue
            else -> Mint
        }
    val percent = state.percent(model.total)
    val progress = (state.bytes.toFloat() / model.total).coerceIn(0f, 1f)
    val title =
        when (phase) {
            ModelPhase.CHECKING -> t(R.string.download_check)
            ModelPhase.PAUSED -> t(R.string.download_paused)
            ModelPhase.FAILED -> t(R.string.download_error)
            ModelPhase.SPACE -> t(R.string.download_space)
            else -> ""
        }
    Row(
        Modifier.fillMaxWidth()
            .background(Panel)
            .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(name, 14, White, FontWeight.Bold, Modifier.weight(1f))
                Txt(percent.toString() + "%", 14, color, FontWeight.ExtraBold)
            }
            if (phase == ModelPhase.CHECKING)
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = color, trackColor = Line)
            else
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                    color = color,
                    trackColor = Line,
                )
            val sizes = t.sizeOf(state.bytes) + " / " + t.sizeOf(model.total)
            Txt(
                if (title.isNotEmpty()) title + " · " + sizes else sizes,
                12,
                if (title.isEmpty()) Muted else color,
            )
        }
        if (phase != ModelPhase.CHECKING) {
            IconButton(if (phase.downloading) model::pause else resume) {
                Icon(
                    when {
                        phase.downloading -> Icons.Rounded.PauseCircle
                        phase == ModelPhase.PAUSED -> Icons.Rounded.PlayCircle
                        else -> Icons.Rounded.Refresh
                    },
                    t(
                        if (phase.downloading) R.string.download_pause
                        else R.string.download_resume,
                        name,
                    ),
                    Modifier.size(29.dp),
                    tint = color,
                )
            }
        }
        if (phase.canResume)
            IconButton({ hidden = true }) {
                Icon(Icons.Rounded.Close, t(R.string.download_hide, name), tint = Muted)
            }
    }
}

@Composable
internal fun GemmaSettings(quick: Boolean = false) {
    val t = LocalLang.current
    val model = LocalUi.current.app.gemma
    val state by model.state.collectAsStateWithLifecycle()
    var remove by remember { mutableStateOf(false) }
    if (!quick) {
        HorizontalDivider(color = Line)
        Txt("Gemma 4 E2B-it", 16, White, FontWeight.Bold)
    }
    when (state.phase) {
        ModelPhase.READY -> {
            Txt(t(R.string.nano_ready), 15, Mint, FontWeight.Bold)
            Hint(t(R.string.gemma_first))
        }
        ModelPhase.UNSUPPORTED -> Hint(t(R.string.gemma_missing))
        ModelPhase.GETTING,
        ModelPhase.CHECKING ->
            if (quick) DownloadRow(model, false, model::download, inline = true)
            else Hint(t(R.string.gemma_progress), Mint)
        else -> {
            if (!quick) {
                Hint(t(R.string.gemma_why))
                Hint(t(R.string.gemma_footprint))
            }
            if (!model.recommended) Hint(t(R.string.gemma_memory), Coral)
            if (state.phase == ModelPhase.SPACE) Hint(t(R.string.gemma_space), Coral)
            if (state.phase == ModelPhase.FAILED) Hint(t(R.string.gemma_retry), Coral)
            Secondary(
                t(if (state.bytes > 0) R.string.gemma_resume else R.string.gemma_cta),
                Icons.Rounded.Download,
                Modifier.fillMaxWidth(),
                onClick = model::download,
            )
        }
    }
    if (
        !quick && state.bytes > 0 && state.phase !in listOf(ModelPhase.GETTING, ModelPhase.CHECKING)
    )
        TextButton(onClick = { remove = true }) { Txt(t(R.string.gemma_remove), 14, Muted) }
    if (remove)
        Confirm(
            t(R.string.gemma_remove),
            t(R.string.gemma_remove_body),
            t(R.string.ps_delete),
            { remove = false },
            true,
        ) {
            model.remove()
        }
}
