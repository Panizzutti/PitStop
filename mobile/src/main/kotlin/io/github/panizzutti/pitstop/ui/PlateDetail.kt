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
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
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
private fun InfoBlock(
    icon: ImageVector,
    heading: String,
    body: String,
    tint: Color,
    category: String? = null,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Disc(icon, tint, 37)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (category != null) Caption(category, tint)
            Txt(
                heading,
                if (category != null) 17 else 15,
                if (category != null) White else tint,
                FontWeight.ExtraBold,
            )
            Txt(body, 15, White)
        }
    }
}

@Composable
private fun SightingTools(s: Spotter, hit: Sighting, confirm: (Sighting) -> Unit) {
    val t = LocalLang.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Txt(t.time(hit.at), 14, White, FontWeight.Bold)
            Hint(if (hit.plate.hin.isEmpty()) t(R.string.ps_un) + hit.plate.un else hit.plate.shown)
        }
        IconButton({ s.entry(hit) }, enabled = !s.writing) {
            Icon(Icons.Rounded.Edit, t(R.string.ps_edit_sighting), tint = Mint)
        }
        IconButton({ confirm(hit) }, enabled = !s.writing) {
            Icon(
                Icons.Rounded.DeleteOutline,
                t(R.string.ps_remove_sighting),
                tint = Muted,
            )
        }
    }
}

@Composable
internal fun PlateDetail(s: Spotter, g: Good, p: Plate, v: PlateVoice) {
    val t = LocalLang.current
    val language = t.language
    val r = remember(g, p, t) { g.report(p.hin, language) }
    val j = s.journal
    val seen = j.seen[g.un]
    val last = s.lastAdded
    val focused = s.focused
    val rank = j.rank(g)
    var remove by remember { mutableStateOf<Sighting?>(null) }
    val state = rememberLazyListState()
    val playing = v.reader.talking
    val header = t(R.string.ps_un) + p.un
    val first = remember(seen, focused) { seen?.items.orEmpty().filter { it.id != focused?.id } }
    LaunchedEffect(last) { if (last != null) state.scrollToItem(0) }
    LazyColumn(
        Modifier.fillMaxSize(),
        state = state,
        verticalArrangement = Arrangement.spacedBy(13.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
    ) {
        item {
            CollectorSurface(rank, hero = true) {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val compact = maxWidth < 308.dp
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(
                                Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                RarityLabel(rank)
                                OrangePlate(p.un, p.hin, if (compact) 91 else 104)
                            }
                            CargoArt(
                                g.illustration,
                                rank.tint,
                                Modifier.size(if (compact) 124.dp else 144.dp),
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(11.dp),
                    ) {
                        Txt(header, 13, rank.tint, FontWeight.ExtraBold)
                        Box(Modifier.size(3.dp).background(White.copy(.7f), CircleShape))
                        Txt(
                            t(R.string.ps_adr_class) + g.adrClass,
                            13,
                            White.copy(.82f),
                            FontWeight.Bold,
                        )
                    }
                    Txt(g.name(language), 24, White, FontWeight.ExtraBold)
                    val names = r.labels.map { riskName(it, language) }.distinct()
                    Txt(names.joinToString("  ·  "), 14, Orange, FontWeight.Bold)
                    g.statusNote(language)?.let { Hint(it, Coral) }
                    if (g.generic || r.uncertain) {
                        Hint(t(R.string.ps_several_products_may_share_this_code_the))
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Primary(
                            if (playing) t(R.string.ps_stop) else t(R.string.ps_listen),
                            if (playing) Icons.Rounded.Stop
                            else Icons.AutoMirrored.Rounded.VolumeUp,
                            Modifier.weight(1f),
                        ) {
                            if (playing) v.reader.stop() else s.announce(p)
                        }
                        if (last == null && focused == null) {
                            Secondary(
                                t(R.string.ps_log_it),
                                Icons.Rounded.Add,
                                Modifier.weight(1f),
                                enabled = !s.writing,
                            ) {
                                s.record(p)
                            }
                        } else if (last != null) {
                            Secondary(
                                t(R.string.ps_undo),
                                Icons.AutoMirrored.Rounded.Undo,
                                Modifier.weight(1f),
                                enabled = !s.writing,
                            ) {
                                v.reader.stop()
                                s.remove(last, undo = true)
                            }
                        } else {
                            Secondary(
                                t(R.string.ps_new_code),
                                Icons.Rounded.Add,
                                Modifier.weight(1f),
                                enabled = !s.writing,
                            ) {
                                s.entry()
                            }
                        }
                    }
                    when {
                        s.justRepeated -> {
                            Hint(
                                t(R.string.ps_just_logged_no_duplicate_added),
                                Mint,
                            )
                            Secondary(
                                t(R.string.ps_log_another_pass),
                                Icons.Rounded.Add,
                                Modifier.fillMaxWidth(),
                                enabled = !s.writing,
                            ) {
                                s.record(p, another = true)
                            }
                        }
                        last != null ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                val firstTime = seen?.items?.size == 1
                                Icon(
                                    if (firstTime) Icons.Rounded.AutoAwesome
                                    else Icons.Rounded.CheckCircle,
                                    null,
                                    Modifier.size(17.dp),
                                    tint = if (firstTime) rank.tint else Mint,
                                )
                                Txt(
                                    (if (firstTime) t(R.string.un_new) else t(R.string.ps_logged)) +
                                        "  ·  " +
                                        t.time(last.at),
                                    13,
                                    Mint,
                                    FontWeight.Bold,
                                )
                            }
                        focused != null -> SightingTools(s, focused) { remove = it }
                    }
                }
            }
        }
        if (v.reader.problem != null || v.reader.fallback || s.issue.isNotEmpty())
            item { VoiceStatus(s, v) }
        item {
            Tile(padding = 16, gap = 16) {
                InfoBlock(
                    if (g.industry != null) Icons.Rounded.Factory else Icons.Rounded.Inventory2,
                    g.industry?.title?.invoke(language) ?: t(R.string.un_what),
                    g.use(language),
                    Blue,
                    if (g.industry == null) null
                    else t(if (g.generic) R.string.industry_eg else R.string.industry_use),
                )
                HorizontalDivider(color = Line)
                InfoBlock(
                    Icons.Rounded.WarningAmber,
                    t(R.string.ps_main_hazards),
                    r.risks.joinToString(" "),
                    Orange,
                )
                HorizontalDivider(color = Line)
                InfoBlock(
                    Icons.Rounded.LocalFireDepartment,
                    t(R.string.ps_can_it_explode),
                    r.explosion,
                    Danger,
                )
            }
        }
        item {
            Hint(
                t(R.string.ps_the_panel_identifies_a_substance_or_group),
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        s.reading[g.un]?.let { article -> item { PlateReading(article) } }
        if (seen != null) {
            item {
                Caption(
                    t(R.string.ps_your_sightings) + "  ·  " + seen.items.size,
                    Mint,
                    Modifier.padding(top = 6.dp, start = 3.dp),
                )
            }
            if (focused != null && last != null || focused != null && s.justRepeated)
                item {
                    Tile(padding = 12) { SightingTools(s, focused) { remove = it } }
                }
            items(first, key = { it.id }) { hit ->
                Tile(padding = 12) { SightingTools(s, hit) { remove = it } }
            }
            if (focused != null && last == null && !s.justRepeated)
                item {
                    Hint(
                        t(R.string.ps_selected_pass_shown_at_the_top),
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
        }
        item {
            Tile(gap = 10, padding = 15) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    RarityLabel(rank)
                    Hint(t(R.string.ps_collection_estimate))
                }
                val explanation =
                    when {
                        g.destination > 0 -> t(R.string.ps_among_the_ten_most_frequent_codes_in)
                        g.ticino > 0 -> t(R.string.ps_1_s_recorded_on_the_a2_near, g.ticino)
                        else -> t(R.string.ps_estimated_from_the_type_of_goods_and)
                    }
                Hint(explanation)
                if (seen != null)
                    Hint(
                        t(R.string.ps_days_spotted) +
                            " · " +
                            seen.days +
                            "     " +
                            t(R.string.ps_starting_grade) +
                            " · " +
                            g.base.title(language)
                    )
                HorizontalDivider(color = Line)
                if (g.hazards.isNotEmpty())
                    Hint(
                        t(R.string.ps_possible_upper_rows) + "  ·  " + g.hazards.joinToString(", ")
                    )
                PlateSources(g, s.reading[g.un])
            }
        }
        item {
            Secondary(
                t(R.string.ps_next_sighting),
                Icons.Rounded.Add,
                Modifier.fillMaxWidth(),
            ) {
                s.entry()
            }
        }
    }
    remove?.let { hit ->
        Confirm(
            t(R.string.ps_delete_sighting),
            g.name(language) + "\n" + t.time(hit.at),
            t(R.string.ps_delete),
            { remove = null },
            destructive = true,
        ) {
            s.remove(hit)
        }
    }
}
