package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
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

private fun CollectionStats.title() =
    when (level) {
        1 -> R.string.un_road
        2 -> R.string.un_voyager
        3 -> R.string.un_tracker
        4 -> R.string.un_scout
        5 -> R.string.un_enthusiast
        6 -> R.string.un_master
        else -> R.string.un_archivist
    }

@Composable
private fun ProgressMedal(stats: CollectionStats, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val extent = size.minDimension
            val radius = extent * .45f
            val stroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(Mint.copy(.08f), radius)
            drawCircle(Mint.copy(.14f), radius, style = stroke)
            if (stats.fraction > 0f)
                drawArc(
                    Brush.sweepGradient(listOf(Mint, Blue, Mint)),
                    -90f,
                    360f * stats.fraction,
                    useCenter = false,
                    topLeft = Offset(center.x - radius, center.y - radius),
                    size = Size(radius * 2f, radius * 2f),
                    style = stroke,
                )
        }
        Icon(Icons.Rounded.EmojiEvents, null, tint = Mint, modifier = Modifier.fillMaxSize(.54f))
    }
}

@Composable
internal fun CollectionSummary(
    stats: CollectionStats,
    visits: Int,
    open: () -> Unit,
    search: () -> Unit,
) {
    val t = LocalLang.current
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            Modifier.weight(1f)
                .clip(SmallRadius)
                .clickable(
                    onClickLabel = t(R.string.un_progress),
                    role = Role.Button,
                    onClick = open,
                )
                .padding(vertical = 4.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ProgressMedal(stats, Modifier.size(42.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Txt(
                    t(stats.title()) + "  ·  " + t(R.string.un_title, stats.level),
                    14,
                    White,
                    FontWeight.ExtraBold,
                )
                Txt(
                    t.count(R.plurals.unique_plates, stats.distinct) +
                        "  ·  " +
                        t.count(R.plurals.plate_visits, visits),
                    12,
                    Muted,
                )
            }
            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), tint = Muted)
        }
        Disc(Icons.Rounded.Search, Muted, 42, t(R.string.ps_find_in_sightings), search)
    }
}

@Composable
private fun Badge(
    icon: ImageVector,
    label: String,
    n: Int,
    goal: Int,
    tint: Color,
    modifier: Modifier,
) {
    val t = LocalLang.current
    val earned = n >= goal
    val tone = if (earned) tint else Muted
    Column(
        modifier
            .clip(SmallRadius)
            .background(if (earned) tone.copy(.10f) else Panel)
            .border(1.dp, if (earned) tone.copy(.36f) else Line, SmallRadius)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Disc(icon, tone, 35)
            Spacer(Modifier.weight(1f))
            if (earned)
                Icon(
                    Icons.Rounded.CheckCircle,
                    t(R.string.un_badge_done),
                    Modifier.size(18.dp),
                    tone,
                )
            else Txt("${n.coerceAtMost(goal)} / $goal", 12, tone, FontWeight.ExtraBold)
        }
        Txt(label, 14, if (earned) White else Muted, FontWeight.Bold)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProgressSheet(stats: CollectionStats, catalog: Catalog, close: () -> Unit) {
    val t = LocalLang.current
    val state =
        rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = state,
        containerColor = Ink,
        contentColor = White,
    ) {
        Column(
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 34.dp),
            verticalArrangement = Arrangement.spacedBy(15.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ProgressMedal(stats, Modifier.size(56.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Caption(t(R.string.un_title, stats.level), Mint)
                    Head(t(stats.title()))
                }
                IconButton(onClick = close) { Icon(Icons.Rounded.Close, t(R.string.ps_close)) }
            }
            Tile(padding = 14, gap = 10) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Txt(t(R.string.un_book), 15, White, FontWeight.Bold, Modifier.weight(1f))
                    Txt(
                        "${stats.distinct} / ${t.num(catalog.goods.size.toDouble(),0)}",
                        15,
                        Mint,
                        FontWeight.ExtraBold,
                    )
                }
                LinearProgressIndicator(
                    progress = { stats.fraction },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(Capsule),
                    color = Mint,
                    trackColor = Line,
                    drawStopIndicator = {},
                )
                Hint(stats.target?.let { t.count(R.plurals.un_next, it) } ?: t(R.string.un_max))
            }
            Caption(t(R.string.un_badges), Mint)
            Row(
                Modifier.height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Badge(
                    Icons.Rounded.Bookmark,
                    t(R.string.un_badge_first),
                    stats.distinct,
                    1,
                    Mint,
                    Modifier.weight(1f).fillMaxHeight(),
                )
                Badge(
                    Icons.Rounded.LocalGasStation,
                    t(R.string.un_badge_fuel),
                    stats.fuels,
                    2,
                    Orange,
                    Modifier.weight(1f).fillMaxHeight(),
                )
            }
            Row(
                Modifier.height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Badge(
                    Icons.Rounded.Layers,
                    t(R.string.un_badge_series),
                    stats.distinct,
                    10,
                    Blue,
                    Modifier.weight(1f).fillMaxHeight(),
                )
                Badge(
                    Icons.Rounded.AcUnit,
                    t(R.string.un_badge_family),
                    stats.cold,
                    3,
                    Blue,
                    Modifier.weight(1f).fillMaxHeight(),
                )
            }
            Row(
                Modifier.height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Badge(
                    Icons.Rounded.Widgets,
                    t(R.string.un_badge_variety),
                    stats.classes,
                    5,
                    Rarity.EPIC.tint,
                    Modifier.weight(1f).fillMaxHeight(),
                )
                Badge(
                    Icons.Rounded.AutoAwesome,
                    t(R.string.un_badge_rainbow),
                    stats.baseGrades,
                    5,
                    Rarity.LEGENDARY.tint,
                    Modifier.weight(1f).fillMaxHeight(),
                )
            }
            Caption(t(R.string.un_rarities), Mint)
            Tile(padding = 14, gap = 13) {
                for (rank in Rarity.entries) Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RarityLabel(rank, Modifier.weight(1f))
                    Txt("${stats.grades[rank]?:0}", 14, rank.tint, FontWeight.ExtraBold)
                }
            }
            Hint(t(R.string.un_stats_hint))
        }
    }
}
