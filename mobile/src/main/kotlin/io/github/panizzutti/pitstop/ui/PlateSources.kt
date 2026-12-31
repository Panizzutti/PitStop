package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
import io.github.panizzutti.pitstop.i18n.Language
import kotlinx.coroutines.*

@Composable
private fun ReferenceLink(
    title: String,
    external: Boolean = true,
    action: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .clip(SmallRadius)
            .background(Raised)
            .clickable(role = Role.Button, onClick = action)
            .heightIn(min = 50.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt(title, 14, White, FontWeight.Bold, Modifier.weight(1f))
        Icon(
            if (external) Icons.AutoMirrored.Rounded.OpenInNew else Icons.Rounded.ChevronRight,
            null,
            Modifier.size(18.dp),
            tint = Blue,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlateSources(g: Good, reading: Reading?) {
    val t = LocalLang.current
    val browse = rememberViewer()
    var expanded by rememberSaveable(g.un) { mutableStateOf(false) }
    var original by rememberSaveable(g.un) { mutableStateOf(false) }
    val paper = g.tablePage?.let { Sources.TABLE + "#page=" + it }
    val version = if (paper == null) "ADR 2027" else "ADR 2025"
    val english = remember(reading) { reading?.articles(Language.EN)?.firstOrNull() }
    Row(
        Modifier.fillMaxWidth()
            .clip(SmallRadius)
            .clickable(role = Role.Button) { expanded = true }
            .heightIn(min = 48.dp)
            .padding(horizontal = 3.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.AutoMirrored.Rounded.LibraryBooks, null, Modifier.size(20.dp), tint = Blue)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Txt(t(R.string.un_data), 15, White, FontWeight.Bold)
            Txt(
                listOfNotNull(version, if (g.guides.isNotEmpty()) "ERG 2024" else null)
                    .joinToString("  ·  "),
                12,
                Muted,
            )
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = Muted)
    }
    if (!expanded) return
    if (original && english != null) {
        IntroductionSheet(english, browse) { original = false }
        return
    }
    val state =
        rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scroll = rememberScrollState()
    fun close() {
        expanded = false
    }
    ModalBottomSheet(
        onDismissRequest = ::close,
        sheetState = state,
        containerColor = Ink,
        contentColor = White,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OrangePlate(g.un, "", 64)
            Txt(t(R.string.un_data), 19, White, FontWeight.ExtraBold, Modifier.weight(1f))
            IconButton(onClick = ::close) { Icon(Icons.Rounded.Close, t(R.string.ps_close)) }
        }
        Column(
            Modifier.fillMaxWidth()
                .verticalScroll(scroll)
                .padding(horizontal = 20.dp)
                .padding(top = 14.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Caption(t(R.string.un_table), Mint)
            if (paper != null) {
                ReferenceLink("ADR 2025  ·  " + t(R.string.un_table_a) + "  ·  UN " + g.un) {
                    browse(paper)
                }
            }
            if (g.status in setOf("new", "change", "old")) {
                ReferenceLink("ADR 2027  ·  " + t(R.string.un_updated)) {
                    browse(Sources.NEXT + "#page=14")
                }
            }
            if (g.un == "1202") {
                ReferenceLink("ADR 2027  ·  681  ·  EN 15940") { browse(Sources.DIESEL_SUPPLEMENT) }
                Hint(t(R.string.un_diesel_note))
            }
            Hint(t(R.string.un_source_note))
            HorizontalDivider(color = Line)
            Caption(t(R.string.un_info_short), Mint)
            Hint(t(R.string.un_pit_text))
            for (key in g.references) {
                when (key) {
                    "A" -> Txt(t(R.string.un_technical), 14, White, FontWeight.Bold)
                    "W" ->
                        if (english != null) {
                            ReferenceLink(
                                "Wikipedia  ·  " + english.title + "  ·  EN",
                                external = false,
                            ) {
                                original = true
                            }
                        }
                    else ->
                        Sources.materials[key]?.let { ref ->
                            ReferenceLink(ref.title) { browse(ref.url) }
                        }
                }
            }
            HorizontalDivider(color = Line)
            Caption(t(R.string.un_risk_ref), Mint)
            ReferenceLink(t(R.string.un_adr_hazards) + "  ·  § 5.4.3.4") {
                browse(Sources.TABLE + "#page=960")
            }
            if (g.hazards.isNotEmpty()) {
                ReferenceLink("ADR  ·  § 5.3.2.3  ·  " + g.hazards.joinToString(", ")) {
                    browse(Sources.TABLE + "#page=941")
                }
            }
            for (guide in g.guides) {
                ReferenceLink("ERG 2024  ·  " + t(R.string.un_guide) + " " + guide) {
                    browse(Sources.ergUrl(guide))
                }
            }
            if (g.un == "1203") ReferenceLink("ATSDR  ·  Gasoline") { browse(Sources.GASOLINE) }
            HorizontalDivider(color = Line)
            Caption(t(R.string.un_rating_ref) + "  ·  " + g.base.title(t.language), Mint)
            if (g.destination > 0)
                ReferenceLink("DESTINATION 2015  ·  " + t.num(g.destination.toDouble(), 0)) {
                    browse(Sources.DESTINATION)
                }
            if (g.ticino > 0)
                ReferenceLink("A2  ·  Coldrerio 2016  ·  " + t.num(g.ticino.toDouble(), 0)) {
                    browse(Sources.TICINO)
                }
            if (g.ticino == 0 && g.destination == 0)
                Txt(t(R.string.un_group_grade), 14, White, FontWeight.Bold)
            else Hint(t(R.string.un_figures))
            Hint(t(R.string.un_rating_hint))
        }
    }
}
