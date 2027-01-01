package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*

@Composable
internal fun GemmaHeader() {
    val u = LocalUi.current
    val t = LocalLang.current
    val model = u.app.gemma
    val state by model.state.collectAsStateWithLifecycle()
    val prefs = u.app.settings
    var hide by remember { mutableStateOf(prefs.getBoolean("hideGemma", false)) }
    val downloading = state.phase == ModelPhase.GETTING || state.phase == ModelPhase.CHECKING
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(downloading, state.phase) {
        if (downloading) {
            started = true
            hide = false
            prefs.edit { remove("hideGemma") }
        } else if (started && state.phase == ModelPhase.READY) {
            started = false
            u.message(t(R.string.gemma_ready))
        }
    }
    if (downloading) {
        val progress = (state.bytes.toFloat() / GEMMA_BYTES).coerceIn(0f, 1f)
        Column(Modifier.fillMaxWidth().background(Panel)) {
            Row(
                Modifier.padding(start = 16.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Txt(
                    t(
                        if (state.phase == ModelPhase.CHECKING) R.string.gemma_check
                        else R.string.gemma_progress
                    ),
                    14,
                    White,
                    FontWeight.Bold,
                    Modifier.weight(1f),
                    lines = 2,
                )
                Txt((progress * 100).toInt().toString() + "%", 14, Mint, FontWeight.Bold)
                IconButton(onClick = model::pause) {
                    Icon(Icons.Rounded.Pause, t(R.string.gemma_pause), tint = Mint)
                }
            }
            if (state.phase == ModelPhase.CHECKING)
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = Mint)
            else
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                    color = Mint,
                )
        }
    } else if (
        !hide &&
            u.local.ready &&
            u.current.page == Page.HOME &&
            !u.link.active &&
            u.gps.car.isEmpty() &&
            state.phase !in listOf(ModelPhase.READY, ModelPhase.UNSUPPORTED)
    ) {
        Row(
            Modifier.fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .clip(SmallRadius)
                .background(Mint.copy(alpha = .1f)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f)
                    .clickable(onClick = model::download)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Download, null, tint = Mint)
                Column(Modifier.weight(1f)) {
                    Txt(
                        t(if (state.bytes > 0) R.string.gemma_resume else R.string.gemma_cta),
                        15,
                        Mint,
                        FontWeight.ExtraBold,
                    )
                    Hint(
                        t(
                            when (state.phase) {
                                ModelPhase.SPACE -> R.string.gemma_space
                                ModelPhase.FAILED -> R.string.gemma_retry
                                else -> R.string.gemma_mobile
                            }
                        )
                    )
                }
            }
            IconButton(
                onClick = {
                    hide = true
                    prefs.edit { putBoolean("hideGemma", true) }
                }
            ) {
                Icon(Icons.Rounded.Close, t(R.string.ps_hide), tint = Muted)
            }
        }
    }
}

@Composable
internal fun GemmaSettings() {
    val t = LocalLang.current
    val model = LocalUi.current.app.gemma
    val state by model.state.collectAsStateWithLifecycle()
    var remove by remember { mutableStateOf(false) }
    HorizontalDivider(color = Line)
    Txt("Gemma 4 E2B-it", 16, White, FontWeight.Bold)
    when (state.phase) {
        ModelPhase.READY -> {
            Txt(t(R.string.nano_ready), 15, Mint, FontWeight.Bold)
            Hint(t(R.string.gemma_first))
        }
        ModelPhase.UNSUPPORTED -> Hint(t(R.string.gemma_missing))
        ModelPhase.GETTING,
        ModelPhase.CHECKING -> Hint(t(R.string.gemma_progress), Mint)
        else -> {
            Hint(t(R.string.gemma_why))
            Hint(t(R.string.gemma_footprint))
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
    if (state.bytes > 0 && state.phase !in listOf(ModelPhase.GETTING, ModelPhase.CHECKING))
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
