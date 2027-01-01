package io.github.panizzutti.pitstop.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.stops.TripService

private enum class Tip(
    val title: Int,
    val detail: Int,
    val action: Int,
    val icon: ImageVector,
    val tint: Color,
) {
    PHOTOS(
        R.string.setup_gemma,
        R.string.setup_gemma_detail,
        R.string.gemma_cta,
        Icons.Rounded.AutoAwesome,
        Mint,
    ),
    VOICES(
        R.string.setup_voice,
        R.string.setup_voice_detail,
        R.string.setup_voice_install,
        Icons.Rounded.GraphicEq,
        Blue,
    ),
    RADIO(
        R.string.radio_title,
        R.string.setup_radio_detail,
        R.string.radio_choose,
        Icons.Rounded.DirectionsCar,
        Mint,
    ),
    GPS(
        R.string.ps_start_gps_with_obd,
        R.string.setup_gps_detail,
        R.string.setup_gps_enable,
        Icons.Rounded.MyLocation,
        Blue,
    ),
    GPS_ACCESS(
        R.string.radio_gps,
        R.string.radio_gps_body,
        R.string.ps_grant_access,
        Icons.Rounded.GpsFixed,
        Blue,
    );

    fun key(id: String?) =
        when (this) {
            PHOTOS -> "hideGemma"
            VOICES -> "skipVoice"
            else -> "skip." + name + "." + id
        }
}

@Composable
private fun Suggestion(
    tip: Tip,
    start: () -> Unit,
    dismiss: () -> Unit,
    more: () -> Unit,
    voice: () -> Unit,
) {
    val t = LocalLang.current
    Column(
        Modifier.fillMaxWidth()
            .clip(Radius)
            .background(Deep)
            .border(1.dp, Line, Radius)
            .padding(start = 13.dp, end = 6.dp, top = 3.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(tip.icon, null, Modifier.size(21.dp), tint = tip.tint)
            Txt(t(tip.title), 16, White, FontWeight.ExtraBold, Modifier.weight(1f))
            IconButton(dismiss) {
                Icon(
                    Icons.Rounded.Close,
                    t(R.string.setup_notnow),
                    Modifier.size(19.dp),
                    tint = Muted,
                )
            }
        }
        Hint(t(tip.detail), Muted, Modifier.padding(end = 8.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                start,
                Modifier.weight(1f).heightIn(min = 46.dp),
                colors = ButtonDefaults.buttonColors(containerColor = tip.tint, contentColor = Ink),
                shape = SmallRadius,
                contentPadding = PaddingValues(horizontal = 7.dp, vertical = 7.dp),
            ) {
                Txt(
                    t(tip.action),
                    14,
                    Ink,
                    FontWeight.ExtraBold,
                    align = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
            if (tip == Tip.VOICES)
                IconButton(voice) {
                    Icon(Icons.Rounded.PlayCircle, t(R.string.setup_voice_preview), tint = Blue)
                }
            TextButton(more, contentPadding = PaddingValues(horizontal = 6.dp)) {
                Txt(t(R.string.setup_all), 14, White, FontWeight.Bold)
            }
        }
    }
}

/** Show one useful action at a time. Never cover the gauges or ask for permission on launch. */
@Composable
internal fun SetupSuggestions() {
    val u = LocalUi.current
    val app = u.app
    if (
        u.demo ||
            u.link.active ||
            u.gps.car.isNotEmpty() ||
            u.spotter.quick ||
            u.inbox.active != null ||
            u.proposedStop.isNotBlank()
    )
        return
    val car = u.car?.id
    val prefs = app.settings
    val gemma by app.gemma.state.collectAsStateWithLifecycle()
    val voices by app.voices.state.collectAsStateWithLifecycle()
    val saved by app.adapters.saved.collectAsStateWithLifecycle()
    val adapter = car?.let { saved[it] }
    var all by rememberSaveable(car) { mutableStateOf(false) }
    var showRadio by rememberSaveable(car) { mutableStateOf(false) }
    var showVoices by rememberSaveable(car) { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    val stage by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    fun enableGps(allowed: Boolean) {
        if (car != null && u.car?.id == car && !u.demo) {
            if (allowed) {
                prefs.edit { putBoolean(TripService.key(car), true) }
                refresh++
            } else all = true
        }
    }
    val grant =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            enableGps(TripService.allowed(app))
        }
    val candidate =
        remember(car, adapter, stage, refresh, gemma.phase, voices.phase, all, showRadio) {
            buildList {
                if (gemma.phase == ModelPhase.ABSENT) add(Tip.PHOTOS)
                if (
                    adapter?.canResume == true &&
                        (adapter.radio == null || !app.associationFor(adapter.radio.address))
                )
                    add(Tip.RADIO)
                if (voices.phase == ModelPhase.ABSENT) add(Tip.VOICES)
                if (car != null && adapter != null) {
                    val gps = prefs.getBoolean(TripService.key(car), false)
                    if (!gps || !TripService.allowed(app)) add(Tip.GPS)
                    else if (
                        adapter.canResume && adapter.radio != null && !app.canStartGpsInBackground()
                    )
                        add(Tip.GPS_ACCESS)
                }
            }
                .firstOrNull { !prefs.getBoolean(it.key(car), false) }
        }
    if (candidate != null) {
        Suggestion(
            candidate,
            start = {
                when (candidate) {
                    Tip.PHOTOS -> app.gemma.download()
                    Tip.VOICES -> {
                        u.spotter.style(u.spotter.naturalStyle)
                        app.voices.download()
                    }
                    Tip.RADIO -> showRadio = true
                    Tip.GPS ->
                        if (TripService.allowed(app)) enableGps(true)
                        else grant.launch(TripService.permissions())
                    Tip.GPS_ACCESS -> all = true
                }
            },
            dismiss = {
                prefs.edit { putBoolean(candidate.key(car), true) }
                refresh++
            },
            more = { all = true },
            voice = { showVoices = true },
        )
    }
    if (showRadio && adapter != null) PickCarRadio(adapter) { showRadio = false }
    if (showVoices) VoiceChoiceSheet { showVoices = false }
    if (all)
        SetupSheet(
            { all = false },
            {
                all = false
                showVoices = true
            },
            {
                all = false
                showRadio = true
            },
        )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VoiceChoiceSheet(close: () -> Unit) {
    val u = LocalUi.current
    val scope = rememberCoroutineScope()
    val reader = remember { PlateAudio(u.app, scope) }
    val owner = LocalLifecycleOwner.current
    val stage by owner.lifecycle.currentStateFlow.collectAsState()
    LaunchedEffect(stage) { if (stage < Lifecycle.State.STARTED) reader.stop() }
    DisposableEffect(reader) { onDispose { reader.close() } }
    val state by u.app.voices.state.collectAsStateWithLifecycle()
    ModalBottomSheet(
        onDismissRequest = close,
        containerColor = Ink,
        sheetState =
            rememberBottomSheetState(
                SheetValue.Hidden,
                setOf(SheetValue.Hidden, SheetValue.Expanded),
            ),
    ) {
        Column(
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp)
                .padding(bottom = 18.dp)
        ) {
            NaturalVoices(u.spotter, reader, state)
            TextButton(close) { Text(u.t(R.string.setup_done)) }
        }
    }
}

@Composable
internal fun SetupShortcut() {
    val u = LocalUi.current
    if (u.demo || u.link.active || u.gps.car.isNotEmpty()) return
    val t = LocalLang.current
    var open by rememberSaveable { mutableStateOf(false) }
    var voices by rememberSaveable { mutableStateOf(false) }
    var radio by rememberSaveable { mutableStateOf(false) }
    val saved by u.app.adapters.saved.collectAsStateWithLifecycle()
    val adapter = saved[LocalCar.current.id]
    ActionRow(t(R.string.setup_name), t(R.string.setup_more), Icons.Rounded.Tune, Blue) {
        open = true
    }
    if (open)
        SetupSheet(
            { open = false },
            {
                open = false
                voices = true
            },
            {
                open = false
                radio = true
            },
        )
    if (voices) VoiceChoiceSheet { voices = false }
    if (radio && adapter != null) PickCarRadio(adapter) { radio = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SetupSheet(close: () -> Unit, voice: () -> Unit, radio: () -> Unit) {
    val t = LocalLang.current
    val u = LocalUi.current
    val app = u.app
    val voices by app.voices.state.collectAsStateWithLifecycle()
    val saved by app.adapters.saved.collectAsStateWithLifecycle()
    val adapter = u.car?.id?.let { saved[it] }
    fun open(page: Page) {
        close()
        u.go(page)
    }
    ModalBottomSheet(
        onDismissRequest = close,
        containerColor = Ink,
        sheetState =
            rememberBottomSheetState(
                SheetValue.Hidden,
                setOf(SheetValue.Hidden, SheetValue.Expanded),
            ),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 17.dp).padding(bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(t(R.string.setup_name), 22, White, FontWeight.ExtraBold, Modifier.weight(1f))
                IconButton(close) {
                    Icon(Icons.Rounded.Close, t(R.string.setup_done), tint = White)
                }
            }
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (u.car != null) {
                    Tile(gap = 5) {
                        ActionRow(
                            t(R.string.obd_adapter),
                            adapter?.name?.takeIf { it.isNotBlank() }
                                ?: t(
                                    if (adapter == null) R.string.setup_auto_detail
                                    else R.string.setup_profile
                                ),
                            Icons.Rounded.BluetoothConnected,
                            Blue,
                        ) {
                            open(Page.CONNECT)
                        }
                        if (adapter?.canResume == true) {
                            HorizontalDivider(color = Line)
                            ActionRow(
                                t(R.string.radio_title),
                                adapter.radio?.name ?: t(R.string.setup_radio_detail),
                                Icons.Rounded.DirectionsCar,
                            ) {
                                radio()
                            }
                        }
                        HorizontalDivider(color = Line)
                        AutoGpsSetting(includeRoutes = false)
                    }
                }
                Tile(gap = 9) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Disc(Icons.Rounded.AutoAwesome, Mint)
                        Column(Modifier.weight(1f)) {
                            Txt("Gemma 4 · " + t(R.string.setup_gemma), 15, White, FontWeight.Bold)
                            Hint(t(R.string.setup_gemma_detail))
                        }
                    }
                    GemmaSettings(quick = true)
                }
                if (voices.phase != ModelPhase.UNSUPPORTED)
                    Tile(gap = 4) {
                        ActionRow(
                            t(R.string.setup_voice),
                            if (voices.phase == ModelPhase.READY) t(R.string.setup_voices)
                            else t(R.string.setup_voice_detail),
                            Icons.Rounded.GraphicEq,
                            Blue,
                            click = voice,
                        )
                        if (voices.phase.downloading)
                            DownloadRow(app.voices, true, app.voices::download, inline = true)
                        else if (voices.phase != ModelPhase.READY) {
                            if (voices.phase == ModelPhase.SPACE)
                                Hint(t(R.string.natural_space), Coral)
                            if (voices.phase == ModelPhase.FAILED)
                                Hint(t(R.string.gemma_retry), Coral)
                            Secondary(
                                t(
                                    if (voices.bytes > 0L) R.string.gemma_resume
                                    else R.string.natural_download
                                ),
                                Icons.Rounded.Download,
                                Modifier.fillMaxWidth(),
                                Blue,
                            ) {
                                u.spotter.style(u.spotter.naturalStyle)
                                app.voices.download()
                            }
                        }
                    }
                if (u.car != null)
                    Tile(gap = 2) {
                        ActionRow(
                            t(R.string.setup_photo_manage),
                            t(R.string.stop_start),
                            Icons.Rounded.AddLocationAlt,
                        ) {
                            open(Page.WATCH)
                        }
                        ActionRow(
                            t(R.string.setup_profile),
                            t(R.string.obd_settings_intro),
                            Icons.Rounded.Sensors,
                            Blue,
                        ) {
                            open(Page.CONNECT)
                        }
                    }
            }
        }
    }
}
