package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.genai.common.FeatureStatus
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.NanoState
import kotlinx.coroutines.delay

internal fun NanoState.label() =
    when {
        checking -> R.string.nano_checking
        status == FeatureStatus.AVAILABLE -> R.string.nano_ready
        status == FeatureStatus.DOWNLOADABLE -> R.string.nano_get
        status == FeatureStatus.DOWNLOADING -> R.string.nano_pending
        status == FeatureStatus.UNAVAILABLE -> R.string.nano_na
        else -> R.string.nano_unknown
    }

@Composable
internal fun NanoSettings() {
    val t = LocalLang.current
    val nano = LocalUi.current.app.nano
    val state by nano.state.collectAsStateWithLifecycle()
    val stage by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    LaunchedEffect(stage) {
        if (stage == Lifecycle.State.RESUMED) nano.refresh()
    }
    LaunchedEffect(stage, state.status) {
        if (stage == Lifecycle.State.RESUMED && state.status == FeatureStatus.DOWNLOADING) {
            delay(6000)
            nano.refresh()
        }
    }
    HorizontalDivider(color = Line)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Txt("Gemini Nano", 16, White, FontWeight.Bold)
            Txt(
                t(state.label()),
                15,
                if (state.status == FeatureStatus.AVAILABLE) Mint else Coral,
                FontWeight.Bold,
            )
        }
        IconButton(onClick = nano::refresh, enabled = !state.checking) {
            Icon(Icons.Rounded.Refresh, t(R.string.nano_refresh), tint = Muted)
        }
    }
    when (state.status) {
        FeatureStatus.DOWNLOADABLE -> {
            Hint(t(R.string.ps_the_optional_model_can_require_a_large))
            Secondary(
                t(R.string.ps_download_model),
                Icons.Rounded.Download,
                Modifier.fillMaxWidth(),
                onClick = nano::install,
            )
        }
        FeatureStatus.DOWNLOADING -> {
            if (state.size > 0) {
                val ratio = (state.received.toFloat() / state.size).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { ratio },
                    modifier = Modifier.fillMaxWidth(),
                    color = Mint,
                )
                Hint("${state.received / 1_048_576} / ${state.size / 1_048_576} MiB")
            } else LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        FeatureStatus.AVAILABLE -> Hint(t(R.string.nano_desc_ready))
        FeatureStatus.UNAVAILABLE -> Hint(t(R.string.nano_fallback))
    }
    if (state.failed) Hint(t(R.string.nano_error), Coral)
}
