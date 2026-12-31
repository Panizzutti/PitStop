package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.updates.*

/** A foreground invitation only. Do not steal focus or interrupt a drive or a stop review. */
@Composable
internal fun UpdateNotice(modifier: Modifier = Modifier) {
    val u = LocalUi.current
    val t = LocalLang.current
    val updates = u.updates
    val info = updates.offer ?: return
    if (
        u.demo ||
            u.busy ||
            u.link.active ||
            u.gps.car.isNotEmpty() ||
            u.inbox.active != null ||
            u.proposedStop.isNotBlank() ||
            u.csv != null ||
            u.restore != null
    )
        return
    UpdateInvitation(
        info,
        updates.phase,
        updates.percent,
        open = { u.go(Page.UPDATES) },
        later = {
            updates.later(info)
            u.message(t(R.string.ps_remind_tomorrow))
        },
        modifier = modifier,
    )
}

@Composable
private fun UpdateInvitation(
    info: Release,
    phase: UpdatePhase,
    progress: Int,
    open: () -> Unit,
    later: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = LocalLang.current
    Tile(
        modifier.semantics {
            if (phase != UpdatePhase.DOWNLOADING) liveRegion = LiveRegionMode.Polite
        },
        tone = Deep,
        padding = 13,
        gap = 9,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Disc(Icons.Rounded.SystemUpdate, Mint, 42)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Txt(t(R.string.ps_update_available), 16, Mint, FontWeight.ExtraBold)
                val detail =
                    when (phase) {
                        UpdatePhase.READY -> t(R.string.ps_ready_to_install)
                        UpdatePhase.DOWNLOADING -> t(R.string.ps_downloading) + " " + progress + "%"
                        else -> t.num(info.bytes / 1e6, 1) + " MB"
                    }
                Hint("PitStop " + info.versionName + "  ·  " + detail, White)
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextButton(later, Modifier.weight(.9f)) {
                Txt(t(R.string.ps_later), 14, Muted, FontWeight.Bold, align = TextAlign.Center)
            }
            Primary(t(R.string.ps_update_action), modifier = Modifier.weight(1.1f), onClick = open)
        }
    }
}
