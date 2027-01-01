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
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.key.*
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
internal fun PlateEntry(s: Spotter, catalog: Catalog, v: PlateVoice) {
    val t = LocalLang.current
    val editing = s.editing
    var upper by rememberSaveable { mutableStateOf(false) }
    var hin by rememberSaveable { mutableStateOf(editing?.plate?.hin.orEmpty()) }
    var un by rememberSaveable { mutableStateOf(editing?.plate?.un.orEmpty()) }
    var problem by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    fun clear() {
        problem = ""
        s.issue = ""
        v.mic.cancel()
        v.reader.stop()
        v.reader.clearProblem()
    }
    fun submit() {
        val g = catalog[un]
        when {
            un.length != 4 -> problem = t(R.string.ps_enter_all_four_digits_including_any_leading)
            g == null -> problem = t(R.string.ps_unknown_number_check_the_four_digits)
            !g.accepts(hin) -> problem = t(R.string.ps_the_two_rows_do_not_match_check)
            else -> s.record(Plate(un, hin))
        }
    }
    fun digit(key: String) {
        if (s.writing) return
        clear()
        if (upper) {
            if (hin == "1.5D") hin = ""
            if (hin.count(Char::isDigit) < 3) hin += key
        } else {
            if (un.length == 4) un = ""
            un += key
            if (un.length == 4 && editing == null) submit()
        }
    }
    fun erase() {
        clear()
        if (upper) hin = if (hin == "1.5D") "" else hin.dropLast(1) else un = un.dropLast(1)
    }
    fun doneUpper() {
        clear()
        if (Plate.of("0000", hin) == null) {
            problem = t(R.string.ps_use_2_or_3_digits_optionally_prefixed)
        } else {
            upper = false
            if (un.length == 4 && editing == null) submit()
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .focusRequester(focus)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || s.writing) return@onPreviewKeyEvent false
                when {
                    event.utf16CodePoint in 48..57 ->
                        digit(event.utf16CodePoint.toChar().toString())
                    event.key == Key.Backspace -> erase()
                    event.key == Key.Enter -> if (upper) doneUpper() else submit()
                    else -> return@onPreviewKeyEvent false
                }
                true
            }
            .focusable()
    ) {
        val wide = maxWidth >= 530.dp && maxHeight < 450.dp
        val short = maxHeight < 615.dp || wide
        val gap = if (short) 7.dp else 12.dp
        @Composable
        fun InputPanel(mod: Modifier) {
            Column(
                mod,
                verticalArrangement = Arrangement.spacedBy(gap),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (editing != null) Hint(t.time(editing.at), Blue)
                if (upper) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Secondary(
                            "X",
                            modifier = Modifier.weight(1f),
                            tint = if (hin.startsWith('X')) Orange else White,
                        ) {
                            clear()
                            hin =
                                if (hin.startsWith('X')) hin.drop(1)
                                else "X" + hin.takeUnless { it == "1.5D" }.orEmpty()
                        }
                        Secondary(
                            "1.5D",
                            modifier = Modifier.weight(1.3f),
                            tint = if (hin == "1.5D") Orange else White,
                        ) {
                            clear()
                            hin = "1.5D"
                        }
                        Secondary(t(R.string.ps_skip), modifier = Modifier.weight(1.3f)) {
                            hin = ""
                            doneUpper()
                        }
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(SmallRadius)
                            .background(Panel)
                            .clickable {
                                clear()
                                upper = true
                            }
                            .padding(vertical = 11.dp, horizontal = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            if (hin.isBlank()) Icons.Rounded.Add else Icons.Rounded.Edit,
                            null,
                            Modifier.size(20.dp),
                            tint = Orange,
                        )
                        Txt(
                            if (hin.isEmpty()) t(R.string.ps_top_row_optional) else "Kemler   $hin",
                            14,
                            White,
                            FontWeight.Bold,
                            Modifier.weight(1f),
                        )
                        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp), tint = Muted)
                    }
                }
                val value = if (upper) hin else un
                Column(
                    Modifier.fillMaxWidth()
                        .clip(SmallRadius)
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFFFFB258), Orange, Color(0xFFFF8B32))
                            )
                        )
                        .padding(horizontal = 13.dp, vertical = if (short) 11.dp else 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Caption(
                        if (upper) t(R.string.ps_kemler_top_row) else t(R.string.ps_un_bottom_row),
                        Ink,
                    )
                    val display = if (upper) hin.ifEmpty { "—" } else un.padEnd(4, '–')
                    Txt(
                        display,
                        if (short) 36 else 48,
                        Ink,
                        FontWeight.ExtraBold,
                        lines = 1,
                        tracking = 6.0,
                    )
                }
                when {
                    problem.isNotEmpty() ->
                        Txt(problem, 14, Coral, FontWeight.Bold, align = TextAlign.Center)
                    v.mic.phase != MicPhase.IDLE ||
                        s.issue.isNotEmpty() ||
                        v.reader.problem != null -> VoiceStatus(s, v)
                    else ->
                        Hint(
                            when {
                                upper -> t(R.string.ps_example_33_or_x423_then_enter_the)
                                editing != null || value.length == 4 ->
                                    catalog[un]?.name?.invoke(t.language)
                                        ?: t(R.string.ps_check_the_bottom_number)
                                else -> t(R.string.ps_saved_on_the_fourth_digit_you_can)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                }
            }
        }
        @Composable
        fun Pad(mod: Modifier) {
            Column(mod, verticalArrangement = Arrangement.spacedBy(gap)) {
                for (row in 0..3) Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                ) {
                    for (col in 0..2) {
                        val index = row * 3 + col + 1
                        val label = if (index == 11) "0" else index.toString()
                        val mic = index == 10 && !upper
                        val active = v.mic.phase != MicPhase.IDLE
                        val accent = mic || index == 10
                        Box(
                            Modifier.weight(1f)
                                .heightIn(min = if (short) 49.dp else 63.dp)
                                .clip(SmallRadius)
                                .background(
                                    if (accent) Mint.copy(alpha = .13f)
                                    else if (index == 12) Panel else Raised
                                )
                                .clickable(!s.writing, role = Role.Button) {
                                    when (index) {
                                        10 ->
                                            if (upper) doneUpper()
                                            else {
                                                problem = ""
                                                s.enteredHin = hin
                                                v.dictate()
                                            }
                                        12 -> erase()
                                        else -> digit(label)
                                    }
                                }
                                .padding(vertical = 5.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            when (index) {
                                10 ->
                                    Icon(
                                        if (upper) Icons.Rounded.Check
                                        else if (active) Icons.Rounded.Close else Icons.Rounded.Mic,
                                        if (upper) t(R.string.ps_confirm_top_row)
                                        else if (active) t(R.string.ps_cancel_dictation)
                                        else t(R.string.ps_dictate),
                                        Modifier.size(26.dp),
                                        tint = Mint,
                                    )
                                12 ->
                                    Icon(
                                        Icons.AutoMirrored.Rounded.Backspace,
                                        t(R.string.ps_delete_digit),
                                        Modifier.size(24.dp),
                                        tint = White,
                                    )
                                else -> Txt(label, 24, White, FontWeight.ExtraBold)
                            }
                        }
                    }
                }
                if (upper || editing != null || un.length == 4) {
                    Primary(
                        if (upper) t(R.string.ps_enter_un_number)
                        else if (editing == null) t(R.string.ps_save_sighting)
                        else t(R.string.ps_save_changes),
                        Icons.Rounded.Check,
                        enabled = !s.writing && (upper || un.length == 4),
                    ) {
                        if (upper) doneUpper() else submit()
                    }
                }
            }
        }
        if (wide)
            Row(
                Modifier.fillMaxSize().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                InputPanel(
                    Modifier.weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 18.dp)
                )
                Pad(
                    Modifier.weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 18.dp)
                )
            }
        else
            Column(
                Modifier.fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                InputPanel(Modifier.fillMaxWidth())
                Pad(Modifier.fillMaxWidth())
            }
    }
}
