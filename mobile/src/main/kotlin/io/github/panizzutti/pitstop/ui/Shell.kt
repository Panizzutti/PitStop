package io.github.panizzutti.pitstop.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.stops.*
import java.time.*
import kotlin.math.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest

internal inline fun launchPicker(failed: () -> Unit, launch: () -> Unit) {
    try {
        launch()
    } catch (_: android.content.ActivityNotFoundException) {
        failed()
    } catch (_: SecurityException) {
        failed()
    }
}

@Composable
fun GarageRoot(u: GarageUi) {
    val t = u.t
    val current = u.current
    val car = u.car
    val book = u.book
    val summary = remember(book, car?.id) { book.summary(car?.id.orEmpty()) }
    val snack = remember { SnackbarHostState() }
    val logState = key(car?.id, u.demo, u.tab) { rememberSaveableStateHolder() }
    var pendingImport by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingExport by rememberSaveable { mutableStateOf<Export?>(null) }
    var exportVehicle by rememberSaveable { mutableStateOf<String?>(null) }
    val pickerFailed = {
        pendingImport = null
        pendingExport = null
        exportVehicle = null
        u.message(t(R.string.ps_cannot_open_file_manager))
    }
    val open =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            val kind = pendingImport
            pendingImport = null
            if (uri != null && kind != null) u.importFile(uri, kind)
        }
    val save =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
            val kind = pendingExport
            if (uri != null && kind != null) u.saveFile(uri, kind, exportVehicle)
            pendingExport = null
            exportVehicle = null
        }
    val loadFile: (String) -> Unit = { kind ->
        if (!u.busy && pendingExport == null && pendingImport == null) {
            pendingImport = kind
            launchPicker(pickerFailed) { open.launch(arrayOf("*/*")) }
        }
    }
    val writeFile: (Export) -> Unit = { kind ->
        if (!u.busy && pendingExport == null && pendingImport == null) {
            pendingExport = kind
            exportVehicle = u.car?.id
            val ext = if (kind == Export.JSON) "json" else "csv"
            launchPicker(pickerFailed) {
                save.launch("PitStop-" + kind.name.lowercase() + "-" + LocalDate.now() + "." + ext)
            }
        }
    }
    BackHandler(!u.root || u.tab != Page.HOME || u.demo) { if (!u.busy) u.back() }
    LaunchedEffect(u) { u.messages.collectLatest { snack.showSnackbar(it) } }
    CompositionLocalProvider(
        LocalUi provides u,
        LocalLang provides t,
        LocalSummary provides summary,
        LocalCar provides (car ?: Vehicle(id = "blank", name = "")),
    ) {
        Surface(Modifier.fillMaxSize(), color = Ink) {
            Box(
                Modifier.fillMaxSize().safeDrawingPadding().imePadding(),
                contentAlignment = Alignment.TopCenter,
            ) {
                val cockpit = current.page == Page.COCKPIT
                Column(Modifier.widthIn(max = if (cockpit) 1040.dp else 680.dp).fillMaxSize()) {
                    if (u.demo) DemoBar()
                    else {
                        DownloadHeader()
                        ScanHeader()
                    }
                    when {
                        !u.local.ready && !u.demo ->
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                if (u.local.failed)
                                    Txt(
                                        t(R.string.ps_could_not_read_the_database_your_files),
                                        modifier = Modifier.padding(28.dp),
                                    )
                                else CircularProgressIndicator(color = Mint)
                            }
                        else -> {
                            if (!u.root && !cockpit) TopBar(current)
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                key(current, car?.id, u.demo) {
                                    when {
                                        u.root && car == null -> Welcome { loadFile("csv") }
                                        current.page == Page.CAR -> CarEditor(current.id)
                                        current.page == Page.GARAGE -> Garage()
                                        current.page == Page.TRANSFER ->
                                            Transfer(loadFile, writeFile)
                                        current.page == Page.UPDATES -> UpdateScreen()
                                        current.page == Page.SYNC -> Synchronization()
                                        current.page == Page.MORE -> More { writeFile(Export.JSON) }
                                        current.page == Page.PLATES -> PlateScreen()
                                        car == null -> Welcome { loadFile("csv") }
                                        current.page == Page.HOME -> Home()
                                        current.page == Page.LOG ->
                                            logState.SaveableStateProvider("log") { Logbook() }
                                        current.page == Page.STATS -> Statistics()
                                        current.page == Page.OBD -> Diagnostics()
                                        cockpit -> DrivingScreen()
                                        current.page == Page.CONNECT -> Connect()
                                        current.page == Page.DRIVE -> DriveDetail(current.id)
                                        current.page == Page.FILL -> FillEditor(current.id)
                                        current.page == Page.COST -> CostEditor(current.id)
                                        current.page == Page.WATCH -> WatchSettings()
                                        current.page == Page.REVIEW -> Review(current.id)
                                        current.page == Page.TRIP -> TripScreen()
                                        current.page == Page.BLEND -> BlendScreen(current.id)
                                        current.page == Page.FILTER -> FilterScreen(current.id)
                                        current.page == Page.MAP -> StationMap()
                                        current.page == Page.DETOUR -> DetourScreen()
                                        current.page == Page.JOURNEYS -> Journeys()
                                        current.page == Page.MOMENT -> MomentDetail(current.id)
                                        current.page == Page.REPLAY -> TripReplay(current.id)
                                    }
                                }
                            }
                            if (u.root && car != null) NavBar()
                        }
                    }
                }
                SnackbarHost(
                    snack,
                    Modifier.align(Alignment.BottomCenter)
                        .padding(bottom = 86.dp)
                        .padding(horizontal = 14.dp),
                )
                if (u.spotter.quick && (cockpit || current.page == Page.HOME)) {
                    PlateQuick(
                        u.spotter,
                        Modifier.align(Alignment.BottomCenter)
                            .padding(bottom = if (cockpit) 0.dp else 76.dp),
                    )
                }
                if (u.busy)
                    LinearProgressIndicator(
                        Modifier.fillMaxWidth().align(Alignment.TopCenter),
                        color = Mint,
                    )
            }
        }
        if (u.csv != null || u.restore != null) ImportPreview()
        ResumeObd()
        ResumeStopDetection()
        CheckPhotosOnOpen()
        if (!u.demo && u.photoDay.isNotBlank() && u.car != null) DayReviewDialog()
        else if (!u.demo && u.proposedStop.isNotBlank()) {
            u.inbox.pending.firstOrNull { it.id == u.proposedStop }?.let { ReviewPrompt(it) }
        }
    }
}

@Composable
fun DemoBar() {
    val u = LocalUi.current
    val t = LocalLang.current
    Row(
        Modifier.fillMaxWidth()
            .background(Color(0xFF14332F))
            .padding(horizontal = 20.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt(
            t(R.string.ps_demo_sample_data),
            12,
            Mint,
            FontWeight.Bold,
            Modifier.weight(1f),
        )
        Txt(
            t(R.string.ps_exit) + "  ×",
            13,
            Mint,
            FontWeight.ExtraBold,
            Modifier.clickable { u.demo(false) }.padding(4.dp),
        )
    }
}

@Composable
fun Branding() {
    val t = LocalLang.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(37.dp), contentAlignment = Alignment.Center) {
            Image(painterResource(R.drawable.brand), null, Modifier.requiredSize(57.dp))
        }
        Spacer(Modifier.width(6.dp))
        Txt("PitStop", 25, White, FontWeight.ExtraBold)
    }
}

@Composable
fun Welcome(onImport: () -> Unit) {
    val t = LocalLang.current
    val u = LocalUi.current
    var xray by rememberSaveable { mutableStateOf(true) }
    var preferences by rememberSaveable { mutableStateOf(false) }
    if (preferences) {
        AlertDialog(
            onDismissRequest = { preferences = false },
            containerColor = Panel,
            title = { Txt(t(R.string.ps_settings), 21, White, FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Caption(t(R.string.ps_language))
                    LanguageChoices(
                        io.github.panizzutti.pitstop.i18n.Language.entries.map { it.nativeName },
                        t.language.ordinal,
                    ) {
                        u.language(io.github.panizzutti.pitstop.i18n.Language.entries[it])
                    }
                }
            },
            confirmButton = {
                TextButton({ preferences = false }) {
                    Txt(t(R.string.ps_close), 15, Mint, FontWeight.Bold)
                }
            },
        )
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 22.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Branding()
            Spacer(Modifier.weight(1f))
            Disc(Icons.Rounded.Settings, Muted, 44, t(R.string.ps_settings)) { preferences = true }
        }
        UpdateNotice(Modifier.padding(horizontal = 14.dp).padding(bottom = 14.dp))
        Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).clip(Radius).background(Deep)) {
            Crossfade(xray, label = "Car view") { inside ->
                Image(
                    painterResource(if (inside) R.drawable.cutaway else R.drawable.exterior),
                    t(R.string.ps_vehicle_illustration),
                    Modifier.fillMaxWidth().aspectRatio(1.5f).clickable { xray = !xray },
                    contentScale = ContentScale.Fit,
                )
            }
            Box(Modifier.align(Alignment.BottomEnd).padding(10.dp)) {
                Disc(
                    if (xray) Icons.Rounded.Layers else Icons.Rounded.LayersClear,
                    Mint,
                    42,
                    t(R.string.ps_switch_view),
                ) {
                    xray = !xray
                }
            }
        }
        Column(
            Modifier.padding(horizontal = 22.dp).padding(top = 23.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Caption(t(R.string.ps_fuel_log_obd_ii), Mint)
            Txt(
                t(R.string.ps_your_car_in_detail),
                31,
                White,
                FontWeight.ExtraBold,
            )
            Txt(
                t(R.string.ps_track_fill_ups_compare_costs_and_explore),
                15,
                Muted,
            )
            Spacer(Modifier.height(2.dp))
            Primary(t(R.string.ps_add_a_vehicle), Icons.Rounded.Add) { u.go(Page.CAR) }
            Secondary(
                t(R.string.ps_import_from_fuelio),
                Icons.Rounded.FileUpload,
                Modifier.fillMaxWidth(),
                enabled = !u.busy,
                onClick = onImport,
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton({ u.demo(true) }) {
                    Txt(t(R.string.ps_explore_demo), 14, Mint, FontWeight.Bold)
                }
                TextButton({ u.go(Page.TRANSFER) }) {
                    Txt(t(R.string.ps_restore_data), 14, Muted, FontWeight.Bold)
                }
            }
            PlateShortcut()
            TextButton({ u.go(Page.UPDATES) }) {
                Txt(
                    t(R.string.ps_app_updates) +
                        (u.updates.release?.let { " · " + it.versionName } ?: ""),
                    14,
                    Blue,
                    FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
fun TopBar(route: Route) {
    val t = LocalLang.current
    val u = LocalUi.current
    val title =
        when (route.page) {
            Page.GARAGE -> t(R.string.ps_garage)
            Page.CAR ->
                if (route.id.isBlank()) t(R.string.ps_add_vehicle_1)
                else t(R.string.ps_edit_vehicle)
            Page.FILL ->
                if (route.id.isBlank()) t(R.string.ps_new_fill_up) else t(R.string.ps_edit_fill_up)
            Page.COST ->
                if (route.id.isBlank()) t(R.string.ps_new_cost) else t(R.string.ps_edit_cost)
            Page.STATS -> t(R.string.ps_statistics)
            Page.CONNECT -> t(R.string.obd_adapter)
            Page.DRIVE -> t(R.string.ps_session_details)
            Page.UPDATES -> t(R.string.ps_app_updates)
            Page.SYNC -> t(R.string.ps_personal_server)
            Page.TRANSFER -> t(R.string.ps_import_export)
            Page.WATCH -> t(R.string.ps_fuel_stop_detection)
            Page.REVIEW -> t(R.string.ps_review_stop)
            Page.TRIP -> t(R.string.ps_since_last_fill)
            Page.BLEND -> t(R.string.ps_hvo_diesel)
            Page.FILTER -> t(R.string.ps_particulate_filter)
            Page.PLATES ->
                when (u.spotter.page) {
                    PlatePage.SHELVES -> t(R.string.ps_un_numbers_1)
                    PlatePage.DETAIL -> t(R.string.ps_un_fact_sheet)
                    PlatePage.ENTRY ->
                        if (u.spotter.editing == null) t(R.string.ps_new_sighting)
                        else t(R.string.ps_edit_sighting)
                    PlatePage.SETTINGS -> t(R.string.ps_voice_log)
                    PlatePage.HELP -> t(R.string.ps_reading_a_panel)
                }
            Page.MAP -> t(R.string.ps_station_map)
            Page.DETOUR -> t(R.string.d_title)
            Page.JOURNEYS -> t(R.string.j_title)
            Page.MOMENT -> t(R.string.j_moment)
            Page.REPLAY -> t(R.string.j_replay)
            else -> "PitStop"
        }
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 18.dp, top = 5.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton({ u.back() }, enabled = !u.busy) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, t(R.string.ps_back), tint = White)
        }
        Txt(title, 21, White, FontWeight.ExtraBold, Modifier.weight(1f), lines = 2)
        if (route.page == Page.MAP) {
            TextButton({ u.go(Page.DETOUR, "find") }) {
                Icon(Icons.Rounded.Public, t(R.string.d_link), tint = Mint)
                Spacer(Modifier.width(6.dp))
                Text("EU", color = Mint)
            }
        }
        if (route.page == Page.PLATES && u.spotter.page == PlatePage.SHELVES) {
            IconButton({ u.spotter.navigate(PlatePage.HELP) }, enabled = !u.spotter.writing) {
                Icon(
                    Icons.AutoMirrored.Rounded.HelpOutline,
                    t(R.string.ps_how_it_works),
                    tint = Muted,
                )
            }
        }
        if (
            route.page == Page.PLATES &&
                u.spotter.page in setOf(PlatePage.SHELVES, PlatePage.DETAIL)
        ) {
            val detail = u.spotter.page == PlatePage.DETAIL
            IconButton({ u.spotter.navigate(PlatePage.SETTINGS) }, enabled = !u.spotter.writing) {
                Icon(
                    if (detail) Icons.Rounded.GraphicEq else Icons.Rounded.Tune,
                    if (detail) t(R.string.natural_change)
                    else t(R.string.ps_voice_and_log_settings),
                    tint = Mint,
                )
            }
        }
    }
}

@Composable
fun NavBar() {
    val u = LocalUi.current
    val t = LocalLang.current
    Column(Modifier.fillMaxWidth().background(Color(0xFF0B1A28))) {
        HorizontalDivider(color = Line)
        Row(
            Modifier.fillMaxWidth().height(78.dp).padding(horizontal = 6.dp).selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            @Composable
            fun RowScope.item(page: Page, name: String, image: ImageVector) {
                val on = u.tab == page
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(SmallRadius).selectable(
                        on,
                        role = Role.Tab,
                    ) {
                        u.switch(page)
                    },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(image, name, Modifier.size(24.dp), tint = if (on) Mint else Muted)
                    Spacer(Modifier.height(5.dp))
                    InstrumentText(
                        name,
                        11,
                        if (on) Mint else Muted,
                        weight = if (on) FontWeight.ExtraBold else FontWeight.Medium,
                    )
                }
            }
            item(Page.HOME, t(R.string.ps_home), Icons.Rounded.Dashboard)
            item(Page.LOG, t(R.string.ps_log_1), Icons.AutoMirrored.Rounded.ReceiptLong)
            Box(
                Modifier.padding(horizontal = 7.dp)
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(Mint)
                    .clickable { u.go(Page.FILL) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Add,
                    t(R.string.ps_new_fill_up_1),
                    Modifier.size(31.dp),
                    tint = Ink,
                )
            }
            item(Page.OBD, "OBD-II", Icons.Rounded.MonitorHeart)
            item(Page.MORE, t(R.string.ps_more_2), Icons.Rounded.MoreHoriz)
        }
    }
}
