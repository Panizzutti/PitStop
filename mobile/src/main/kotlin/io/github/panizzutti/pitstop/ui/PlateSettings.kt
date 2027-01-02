package io.github.panizzutti.pitstop.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.adr.*
import io.github.panizzutti.pitstop.data.ModelPhase
import io.github.panizzutti.pitstop.i18n.Language
import java.time.LocalDate
import kotlinx.coroutines.*

@Composable
internal fun PlateSettings(s: Spotter, v: PlateVoice) {
    val t = LocalLang.current
    val demo = LocalUi.current.demo
    val reader = v.reader
    val create =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json")
        ) {
            it?.let(s::save)
        }
    val open =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
            it?.let(s::inspect)
        }
    val pack by s.voicePack.state.collectAsState()
    val systemVoice = pack.phase != ModelPhase.READY || s.style.isEmpty()
    LaunchedEffect(reader, systemVoice) {
        if (systemVoice) reader.prepare() else reader.clearProblem()
    }
    DisposableEffect(reader) {
        onDispose { reader.stop() }
    }
    val choices =
        remember(reader.choices, s.readingLanguage) { reader.choices.ranked(s.readingLanguage) }
    val automatic = t(R.string.ps_best_available_offline)
    val index = choices.indexOfFirst { it.id == s.preferredVoice }
    fun onChange() {
        reader.stop()
        reader.clearProblem()
        s.issue = ""
    }
    fun name(i: Int): String {
        val candidate = choices.getOrNull(i) ?: return automatic
        val country = candidate.locale.getDisplayCountry(t.locale)
        return t(R.string.ps_voice) +
            " " +
            (i + 1) +
            (if (country.isEmpty()) "" else " · " + country)
    }
    Screen(gap = 13) {
        Tile {
            Caption(t(R.string.ps_listening_and_reading), Mint)
            LanguageChoices(
                listOf(t(R.string.ps_app)) + Language.entries.map { it.nativeName },
                s.voiceLanguage,
            ) {
                onChange()
                s.language(it)
            }
            Setting(
                t(R.string.ps_read_after_dictation),
                t(R.string.ps_identify_the_code_uses_and_general_hazards),
                s.readAloud,
                onChange = s::autoRead,
            )
            HorizontalDivider(color = Line)
            JingleSetting(s)
            HorizontalDivider(color = Line)
            Caption(t(R.string.ps_reading_speed))
            Choose(
                listOf(t(R.string.ps_relaxed), t(R.string.ps_natural), t(R.string.ps_brisk)),
                s.pace,
            ) {
                onChange()
                s.rate(it)
            }
        }
        NaturalVoices(s, reader, pack)
        if (systemVoice)
            Tile {
                Caption(t(R.string.natural_system_on), Mint)
                var expanded by remember { mutableStateOf(false) }
                Box(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(SmallRadius)
                            .background(Raised)
                            .clickable(enabled = choices.isNotEmpty()) { expanded = true }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Rounded.GraphicEq, null, tint = Mint)
                        Column(Modifier.weight(1f)) {
                            Txt(
                                if (reader.preparing) t(R.string.ps_finding_voices)
                                else name(index),
                                14,
                                White,
                                FontWeight.Bold,
                            )
                            if (choices.isNotEmpty())
                                Hint(if (index < 0) name(0) else choices[index].id)
                        }
                        if (choices.isNotEmpty()) Icon(Icons.Rounded.ExpandMore, null, tint = White)
                    }
                    DropdownMenu(expanded, { expanded = false }, containerColor = Raised) {
                        for (i in -1 until choices.size) DropdownMenuItem(
                            text = {
                                Column {
                                    Txt(name(i), 14, White, FontWeight.Bold)
                                    if (i >= 0) Hint(choices[i].id)
                                }
                            },
                            trailingIcon = {
                                if (index == i) Icon(Icons.Rounded.Check, null, tint = Mint)
                            },
                            onClick = {
                                expanded = false
                                onChange()
                                s.voice(choices.getOrNull(i)?.id.orEmpty())
                            },
                        )
                    }
                }
                Primary(
                    if (reader.talking && reader.sample == null) t(R.string.ps_stop)
                    else t(R.string.ps_preview_voice),
                    if (reader.talking && reader.sample == null) Icons.Rounded.Stop
                    else Icons.Rounded.PlayArrow,
                    enabled = !reader.preparing,
                ) {
                    if (reader.talking && reader.sample == null) reader.stop()
                    else s.announce(Plate("1203", "33"))
                }
                Hint(t(R.string.ps_uses_local_android_voices_the_preview_does))
                if (reader.ready && choices.isEmpty() && reader.problem == null) {
                    Hint(audioMessage(PlateAudio.Failure.LANGUAGE), Coral)
                    Secondary(
                        t(R.string.ps_install_voices),
                        Icons.Rounded.Download,
                        Modifier.fillMaxWidth(),
                        onClick = v.install,
                    )
                }
                if (reader.problem != null) VoiceStatus(s, v)
                if (!reader.preparing)
                    TextButton(onClick = reader::reload) {
                        Txt(t(R.string.ps_refresh_voices), 14, Mint)
                    }
            }
        Tile {
            Caption(t(R.string.ps_speech_input), Mint)
            Hint(t(R.string.ps_using_the_android_speech_dialog_on_this))
            Hint(t(R.string.ps_each_tap_listens_once_the_android_dialog))
        }
        Tile {
            Caption(t(R.string.ps_local_log), Mint)
            Txt(
                t(R.string.ps_sightings) + " · " + s.journal.history.size,
                18,
                White,
                FontWeight.Bold,
            )
            Hint(t(R.string.ps_only_codes_timestamps_and_a_random_entry))
            if (demo)
                Hint(
                    t(R.string.ps_log_transfer_is_disabled_in_demo_mode),
                    Orange,
                )
            else {
                Secondary(
                    t(R.string.ps_export_sightings),
                    Icons.Rounded.FileUpload,
                    Modifier.fillMaxWidth(),
                    enabled = !s.writing && s.journal.history.isNotEmpty(),
                ) {
                    try {
                        create.launch("PitStop-UN-" + LocalDate.now() + ".json")
                    } catch (_: RuntimeException) {
                        s.issue = t(R.string.ps_cannot_open_file_manager)
                    }
                }
                Secondary(
                    t(R.string.ps_import_sightings),
                    Icons.Rounded.FileDownload,
                    Modifier.fillMaxWidth(),
                    enabled = !s.writing,
                ) {
                    try {
                        open.launch(
                            arrayOf("application/json", "application/octet-stream", "text/plain")
                        )
                    } catch (_: RuntimeException) {
                        s.issue = t(R.string.ps_cannot_open_file_manager)
                    }
                }
                if (s.writing) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Mint)
            }
            if (s.issue.isNotEmpty()) Hint(s.issue, Coral)
        }
    }
    s.restore?.let { hits ->
        Confirm(
            t(R.string.ps_add_sightings),
            t.count(R.plurals.plate_visits, hits.size) + " · " + t(R.string.un_log_restore),
            t(R.string.ps_import),
            s::dismissImport,
        ) {
            s.merge(hits)
        }
    }
}

@Composable
internal fun PlateHelp() {
    val t = LocalLang.current
    Screen(gap = 14) {
        Tile(padding = 16, gap = 13) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                OrangePlate("1203", "33", 103)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Txt(t(R.string.ps_33_hazard), 14, Orange, FontWeight.Bold)
                    Hint(t(R.string.ps_also_called_kemler))
                    HorizontalDivider(color = Line)
                    Txt(t(R.string.ps_1203_un_number), 14, Mint, FontWeight.Bold)
                    Hint(t(R.string.ps_petrol))
                }
            }
            Txt(
                t(R.string.ps_say_one_two_zero_three_or_thirty),
                15,
            )
            Hint(t(R.string.ps_enter_the_lower_four_digits_optionally_enter))
            Hint(t(R.string.ps_a_clear_match_is_logged_immediately_the))
        }
        Tile {
            Caption(t(R.string.ps_your_collection), Mint)
            for (r in Rarity.entries) RarityLabel(r)
            Hint(t(R.string.ps_a_playful_estimate_unrelated_to_danger_it))
            Hint(t(R.string.ps_seeing_the_same_number_on_2_4))
        }
        Tile {
            Caption(t(R.string.ps_about_the_data), Orange)
            Txt(
                t(R.string.ps_enter_codes_while_parked_or_ask_a_1),
                15,
            )
            Hint(t(R.string.ps_adr_2025_table_a_and_selected_2027))
        }
    }
}

@Composable
internal fun JingleSetting(s: Spotter) {
    val t = LocalLang.current
    Column(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Caption(t(R.string.rarity_chimes))
        Choose(JingleMode.entries.map { t(it.label) }, s.jingle.ordinal) {
            s.setJingle(JingleMode.entries[it])
        }
    }
}
