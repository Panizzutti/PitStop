package io.github.panizzutti.pitstop.ui

import android.graphics.Typeface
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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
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

internal val Orange = Color(0xFFFF9C42)
private val plateInk = Color(0xFF15160F)
private val platePrint = Typeface.create("sans-serif-condensed", Typeface.BOLD)

internal val Rarity.tint
    get() =
        when (this) {
            Rarity.COMMON -> Mint
            Rarity.UNCOMMON -> Blue
            Rarity.RARE -> Color(0xFFC9AEFF)
            Rarity.EPIC -> Color(0xFFFFA0D4)
            Rarity.LEGENDARY -> Color(0xFFFFCC62)
        }

@Composable
internal fun RarityLabel(level: Rarity, modifier: Modifier = Modifier) {
    val t = LocalLang.current
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        GradeGem(level)
        Txt(level.title(t.language), 12, level.tint, FontWeight.Bold)
    }
}

/** Miniature of the two rows. A blank top row means that only the UN number is known. */
@Composable
internal fun OrangePlate(
    un: String,
    hin: String = "",
    width: Int = 66,
) {
    val t = LocalLang.current
    val desc =
        if (un.isEmpty()) t(R.string.ps_four_digits)
        else (if (hin.isEmpty()) "" else "Kemler $hin. ") + t(R.string.ps_un) + un
    val line = (width * .033f).dp
    val radius = RoundedCornerShape((width * .057f).dp)
    val ink = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = plateInk.toArgb()
            typeface = platePrint
            textAlign = android.graphics.Paint.Align.CENTER
            letterSpacing = .045f
            fontFeatureSettings = "tnum"
        }
    }
    val bounds = remember { android.graphics.Rect() }
    val rim = Brush.linearGradient(listOf(Color(0xFFFFB253), Color(0xFFFF9632), Color(0xFFF78321)))
    Column(
        Modifier.size(width.dp, (width * .773f).dp)
            .clearAndSetSemantics { contentDescription = desc }
            .clip(radius)
            .background(rim)
            .padding((width * .024f).dp)
            .border(line, plateInk, RoundedCornerShape((width * .04f).dp))
            .padding(line)
    ) {
        @Composable
        fun ColumnScope.number(label: String) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (label.isNotEmpty()) {
                    Canvas(Modifier.fillMaxSize()) {
                        ink.textSize = size.height * .96f
                        ink.getTextBounds(label, 0, label.length, bounds)
                        drawContext.canvas.nativeCanvas.drawText(
                            label,
                            center.x,
                            center.y - bounds.exactCenterY(),
                            ink,
                        )
                    }
                } else if (un.isEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy((width * .04f).dp)) {
                        repeat(4) {
                            Box(
                                Modifier.size((width * .102f).dp, (width * .031f).dp)
                                    .background(plateInk, Capsule)
                            )
                        }
                    }
                }
            }
        }
        number(hin.ifEmpty { if (un.isEmpty()) "+" else "" })
        Box(Modifier.fillMaxWidth().height(line).background(plateInk))
        number(un)
    }
}

@Composable
internal fun PlateShortcut() {
    val t = LocalLang.current
    val u = LocalUi.current
    Row(
        Modifier.fillMaxWidth()
            .clip(Radius)
            .background(Brush.horizontalGradient(listOf(Color(0xFF22303B), Panel)))
            .border(1.dp, Line, Radius)
            .clickable { u.go(Page.PLATES) }
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OrangePlate("1203", "33", 54)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Txt(t(R.string.ps_un_numbers_1), 16, White, FontWeight.ExtraBold)
            Hint(t(R.string.ps_sightings_and_catalogue))
        }
        Disc(Icons.Rounded.Mic, Mint, 48, t(R.string.ps_dictate_un_number)) {
            u.go(Page.PLATES, "voice")
        }
    }
}

@Composable
internal fun PlateLoading(s: Spotter) {
    val t = LocalLang.current
    Column(
        Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (s.failed) {
            Hint(
                t(R.string.ps_cannot_open_the_local_catalogue_or_log),
                Coral,
            )
            Secondary(t(R.string.ps_retry), Icons.Rounded.Refresh) { s.retry() }
        } else CircularProgressIndicator(Modifier.size(28.dp), color = Mint)
    }
}

@Composable
internal fun PlateScreen() {
    val s = LocalUi.current.spotter
    val v = rememberPlateVoice(s)
    val holder = rememberSaveableStateHolder()
    if (!s.ready) {
        PlateLoading(s)
        return
    }
    val catalog = s.catalog ?: return
    LaunchedEffect(s.page) {
        if (s.page != PlatePage.DETAIL && s.toRead == null) v.reader.stop()
        v.reader.clearProblem()
        if (s.page != PlatePage.SHELVES && s.page != PlatePage.ENTRY) v.mic.cancel()
    }
    PlateIllustrations {
        when (s.page) {
            PlatePage.SHELVES ->
                holder.SaveableStateProvider("shelves") { PlateShelves(s, catalog, v) }
            PlatePage.DETAIL ->
                s.selected?.let { p ->
                    catalog[p.un]?.let { g -> key(p.un) { PlateDetail(s, g, p, v) } }
                }
            PlatePage.ENTRY -> PlateEntry(s, catalog, v)
            PlatePage.SETTINGS -> PlateSettings(s, v)
            PlatePage.HELP -> PlateHelp()
        }
        if (s.candidates.isNotEmpty()) PlateResolution(s, v)
    }
}

@Composable
private fun PlateActions(s: Spotter, v: PlateVoice) {
    val t = LocalLang.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.weight(1f)
                .heightIn(min = 82.dp)
                .clip(Radius)
                .background(Brush.horizontalGradient(listOf(Color(0xFF29343D), Raised)))
                .border(1.dp, Line, Radius)
                .clickable(enabled = !s.writing) {
                    v.mic.cancel()
                    s.entry()
                }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OrangePlate("", width = 57)
            Column(Modifier.weight(1f)) {
                Txt(t(R.string.ps_enter_code), 17, White, FontWeight.ExtraBold)
                Hint(t(R.string.ps_4_digits))
            }
        }
        Column(
            Modifier.widthIn(min = 92.dp)
                .heightIn(min = 82.dp)
                .clip(Radius)
                .background(Mint)
                .clickable(enabled = !s.writing, onClick = v.dictate)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            val on = v.mic.phase != MicPhase.IDLE
            Icon(
                if (on) Icons.Rounded.Close else Icons.Rounded.Mic,
                null,
                Modifier.size(28.dp),
                tint = Ink,
            )
            Txt(
                if (on) t(R.string.ps_stop_1) else t(R.string.ps_dictate),
                15,
                Ink,
                FontWeight.ExtraBold,
            )
        }
    }
}

@Composable
private fun PlateShelves(s: Spotter, catalog: Catalog, v: PlateVoice) {
    val t = LocalLang.current
    val journal = s.journal
    var progress by rememberSaveable { mutableStateOf(false) }
    val stats = remember(journal, catalog) { CollectionStats(catalog, journal) }
    if (progress) ProgressSheet(stats, catalog) { progress = false }
    var search by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableIntStateOf(-1) }
    var unseen by rememberSaveable { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var showFilters by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val seenState = rememberLazyListState()
    val logState = rememberLazyListState()
    val allState = rememberLazyListState()
    val state =
        when (s.shelf) {
            Shelf.SEEN -> seenState
            Shelf.LOG -> logState
            Shelf.ALL -> allState
        }
    val all = s.shelf == Shelf.ALL
    val history = s.shelf == Shelf.LOG
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val matches =
        remember(search, catalog, journal, filter, unseen, all, searching) {
            if (!all && !searching) null
            else
                catalog.search(search).filter {
                    !all ||
                        ((filter < 0 || journal.rank(it).ordinal == filter) &&
                            (!unseen || it.un !in journal.seen))
                }
        }
    val matchingNumbers = remember(matches) { matches?.mapTo(hashSetOf()) { it.un } }
    val exactPanel =
        remember(search, searching) {
            if (searching) PlateReader.read(search)?.takeIf { it.hin.isNotEmpty() } else null
        }
    val log =
        remember(journal, matchingNumbers, exactPanel) {
            if (matchingNumbers == null) journal.history
            else
                journal.history.filter {
                    it.plate.un in matchingNumbers && (exactPanel == null || it.plate == exactPanel)
                }
        }
    val seen =
        remember(journal, matchingNumbers, exactPanel) {
            if (exactPanel != null) listOfNotNull(log.takeIf { it.isNotEmpty() }?.let { Seen(it) })
            else
                journal.seen.values.filter {
                    matchingNumbers == null || it.last.plate.un in matchingNumbers
                }
        }
    val total =
        when (s.shelf) {
            Shelf.SEEN -> seen.size
            Shelf.LOG -> log.size
            Shelf.ALL -> matches?.size ?: 0
        }
    val labels = listOf(t(R.string.ps_found), t(R.string.ps_log), t(R.string.ps_catalogue))
    fun top() {
        scope.launch { state.scrollToItem(0) }
    }
    fun reset() {
        search = ""
        filter = -1
        unseen = false
        top()
    }
    fun select(next: Shelf) {
        if (s.shelf == next) top()
        else {
            searching = false
            search = ""
            s.shelf = next
            focus.clearFocus()
        }
    }
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    @Composable
    fun tabs() {
        if (!typing) {
            Row(
                Modifier.fillMaxWidth().clip(SmallRadius).background(Deep).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                labels.forEachIndexed { i, label ->
                    val active = s.shelf.ordinal == i
                    Box(
                        Modifier.weight(1f)
                            .heightIn(min = 41.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (active) Raised else Color.Transparent)
                            .semantics {
                                selected = active
                                role = Role.Tab
                            }
                            .clickable { select(Shelf.entries[i]) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Txt(
                            label,
                            13,
                            if (active) White else Muted,
                            FontWeight.Bold,
                            align = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
    @Composable
    fun controls(wide: Boolean) {
        val voiceActive =
            v.mic.phase != MicPhase.IDLE || s.issue.isNotEmpty() || v.reader.problem != null
        if (!typing && ((!all && !searching) || voiceActive)) {
            if (wide) {
                Secondary(
                    t(R.string.ps_enter_code),
                    Icons.Rounded.Dialpad,
                    Modifier.fillMaxWidth(),
                    enabled = !s.writing,
                ) {
                    v.mic.cancel()
                    s.entry()
                }
                Primary(
                    if (v.mic.phase != MicPhase.IDLE) t(R.string.ps_stop_1)
                    else t(R.string.ps_dictate),
                    Icons.Rounded.Mic,
                    enabled = !s.writing,
                    onClick = v.dictate,
                )
            } else PlateActions(s, v)
        }
        if (voiceActive && s.candidates.isEmpty()) VoiceStatus(s, v)
        if (!wide) tabs()
        if (all || searching) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    search,
                    {
                        search = it.take(96)
                        top()
                    },
                    Modifier.weight(1f),
                    shape = SmallRadius,
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Search, null, tint = Muted) },
                    placeholder = {
                        Txt(
                            if (all) t(R.string.ps_name_un_or_kemler)
                            else t(R.string.ps_search_sightings),
                            14,
                            Muted,
                            lines = 1,
                        )
                    },
                    trailingIcon =
                        if (search.isNotEmpty() || searching)
                            ({
                                IconButton({
                                    if (search.isNotEmpty()) {
                                        search = ""
                                        top()
                                    } else {
                                        searching = false
                                        focus.clearFocus()
                                    }
                                }) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        t(R.string.ps_clear_search),
                                        tint = Muted,
                                    )
                                }
                            })
                        else null,
                    keyboardOptions =
                        androidx.compose.foundation.text.KeyboardOptions(
                            imeAction = androidx.compose.ui.text.input.ImeAction.Search
                        ),
                    keyboardActions =
                        androidx.compose.foundation.text.KeyboardActions(
                            onSearch = { keyboard?.hide() }
                        ),
                )
                if (all)
                    Box {
                        Disc(
                            Icons.Rounded.Tune,
                            if (filter >= 0 || unseen) Orange else Mint,
                            48,
                            t(R.string.ps_filter_catalogue),
                        ) {
                            showFilters = true
                        }
                        DropdownMenu(
                            showFilters,
                            { showFilters = false },
                            containerColor = Raised,
                        ) {
                            DropdownMenuItem(
                                text = { Txt(t(R.string.ps_all_rarities)) },
                                onClick = {
                                    filter = -1
                                    top()
                                    showFilters = false
                                },
                            )
                            for (rank in Rarity.entries) DropdownMenuItem(
                                text = { RarityLabel(rank) },
                                onClick = {
                                    filter = rank.ordinal
                                    top()
                                    showFilters = false
                                },
                            )
                            HorizontalDivider(color = Line)
                            DropdownMenuItem(
                                text = { Txt(t(R.string.ps_only_undiscovered)) },
                                trailingIcon = {
                                    if (unseen) Icon(Icons.Rounded.Check, null, tint = Mint)
                                },
                                onClick = {
                                    unseen = !unseen
                                    top()
                                    showFilters = false
                                },
                            )
                        }
                    }
            }
        }
        if (!typing && !all && !searching && !history && seen.isNotEmpty()) {
            CollectionSummary(stats, log.size, { progress = true }, { searching = true })
        } else if (!typing)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 32.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val count = t.num(total.toDouble(), 0)
                val summary =
                    when {
                        all -> t.count(R.plurals.entries, total)
                        searching -> t(R.string.ps_results_1_s, count)
                        else ->
                            t.count(R.plurals.unique_plates, seen.size) +
                                "  ·  " +
                                t.count(R.plurals.plate_visits, log.size)
                    }
                Txt(summary, 14, White, FontWeight.Bold, Modifier.weight(1f), lines = 2)
                if (all && (filter >= 0 || unseen)) {
                    Txt(
                        listOfNotNull(
                                Rarity.entries.getOrNull(filter)?.title?.invoke(t.language),
                                t(R.string.ps_new).takeIf { unseen },
                            )
                            .joinToString(" · "),
                        12,
                        Orange,
                        FontWeight.Bold,
                    )
                    Disc(Icons.Rounded.Close, Orange, 34, t(R.string.ps_clear_filters)) {
                        filter = -1
                        unseen = false
                        top()
                    }
                } else if (all) Hint(t(R.string.ps_offline_1))
                else if (!searching && journal.history.isNotEmpty())
                    Disc(
                        Icons.Rounded.Search,
                        Muted,
                        36,
                        t(R.string.ps_find_in_sightings),
                    ) {
                        searching = true
                    }
            }
    }
    @Composable
    fun ColumnScope.listArea() {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            state = state,
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            when {
                total == 0 && !all && !searching ->
                    item {
                        FirstSighting(s, { select(Shelf.ALL) })
                    }
                total == 0 ->
                    item {
                        Tile {
                            Txt(t(R.string.ps_no_matches), 17, White, FontWeight.Bold)
                            Hint(t(R.string.ps_try_a_name_or_the_four_digits))
                            Secondary(t(R.string.ps_clear_filters), Icons.Rounded.Refresh) {
                                reset()
                            }
                        }
                    }
                all ->
                    items(matches.orEmpty(), key = { it.un }) { g ->
                        val parsed = remember(search) { PlateReader.read(search) }
                        val p = parsed?.takeIf { it.un == g.un && g.accepts(it.hin) } ?: Plate(g.un)
                        PlateItem(s, g, p, found = g.un in journal.seen)
                    }
                history ->
                    items(log, key = { it.id }) { hit ->
                        catalog[hit.plate.un]?.let { g ->
                            PlateItem(s, g, hit.plate, date = t.time(hit.at), log = hit)
                        }
                    }
                else ->
                    items(seen, key = { it.last.plate.un }) { entry ->
                        val hit = entry.last
                        catalog[hit.plate.un]?.let { g ->
                            PlateItem(
                                s,
                                g,
                                hit.plate,
                                count = entry.items.size,
                                date = t.time(hit.at).substringBefore(" ·"),
                            )
                        }
                    }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        if (maxWidth >= 530.dp && maxHeight <= 410.dp) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(
                    Modifier.width(232.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    controls(true)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    tabs()
                    listArea()
                }
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                // Large fonts, voice errors or the keyboard can use the entire viewport.
                // Reserve part of it for the user's sightings, even on a short phone.
                Column(
                    Modifier.fillMaxWidth()
                        .heightIn(max = this@BoxWithConstraints.maxHeight * .64f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(11.dp),
                ) {
                    controls(false)
                }
                listArea()
            }
        }
    }
}

@Composable
private fun FirstSighting(s: Spotter, all: () -> Unit) {
    val t = LocalLang.current
    Tile(padding = 18, gap = 15) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Caption(t(R.string.ps_your_collection), Mint)
                Txt(t(R.string.ps_your_first_orange_panel), 21, White, FontWeight.ExtraBold)
            }
            CargoArt(0, Mint, Modifier.size(90.dp))
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OrangePlate("1203", "33", 92)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Hint(t(R.string.ps_top_hazard_optional))
                HorizontalDivider(color = Line)
                Txt(
                    t(R.string.ps_bottom_say_the_4_digits),
                    14,
                    White,
                    FontWeight.Bold,
                )
            }
        }
        Txt(
            t(R.string.ps_try_one_two_zero_three_a_clear),
            14,
            Muted,
        )
        Secondary(
            t(R.string.ps_preview_this_example),
            Icons.Rounded.Visibility,
            Modifier.fillMaxWidth(),
        ) {
            s.view(Plate("1203", "33"))
        }
        TextButton(all, Modifier.fillMaxWidth()) {
            Txt(
                t(R.string.ps_browse_all_2_351_entries),
                14,
                Mint,
                FontWeight.Bold,
            )
        }
    }
    Hint(
        t(R.string.ps_enter_codes_while_parked_or_ask_a),
        modifier = Modifier.padding(10.dp),
    )
}

@Composable
private fun PlateItem(
    s: Spotter,
    g: Good,
    plate: Plate,
    count: Int? = null,
    date: String? = null,
    found: Boolean = false,
    log: Sighting? = null,
) {
    val t = LocalLang.current
    val rank = s.journal.rank(g)
    CollectorSurface(rank, onClick = { s.view(plate, log) }) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = maxWidth < 310.dp
            val artSize = if (compact) 64.dp else 82.dp
            Row(
                Modifier.fillMaxWidth()
                    .padding(
                        start = if (compact) 10.dp else 14.dp,
                        end = 8.dp,
                        top = 9.dp,
                        bottom = 9.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 9.dp else 12.dp),
            ) {
                OrangePlate(plate.un, plate.hin, if (compact) 53 else 61)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    RarityLabel(rank)
                    Txt(g.name(t.language), if (compact) 14 else 16, White, FontWeight.ExtraBold)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        if (count != null && count > 1) {
                            Txt(
                                "×$count",
                                11,
                                rank.tint,
                                FontWeight.ExtraBold,
                                Modifier.background(rank.tint.copy(.13f), Capsule)
                                    .padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                        if (found)
                            Icon(
                                Icons.Rounded.CheckCircle,
                                t(R.string.ps_found_1),
                                Modifier.size(14.dp),
                                tint = Mint,
                            )
                        Txt(
                            date ?: (t(R.string.ps_class) + g.adrClass),
                            11,
                            White.copy(alpha = .74f),
                            modifier = Modifier.weight(1f),
                            lines = 2,
                        )
                    }
                }
                CargoArt(g.illustration, rank.tint, Modifier.size(artSize))
            }
        }
    }
}
