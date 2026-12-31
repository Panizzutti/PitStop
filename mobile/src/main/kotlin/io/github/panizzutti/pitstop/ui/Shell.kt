package io.github.panizzutti.pitstop.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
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

@Composable
fun GarageRoot(u: GarageUi) {
    val t = u.t
    val current = u.current
    val car = u.car
    val book = u.book
    val summary = remember(book, car?.id) { book.summary(car?.id.orEmpty()) }
    val snack = remember { SnackbarHostState() }
    val open =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) u.importFile(uri, u.importType)
        }
    val save =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
            val kind = u.export
            if (uri != null && kind != null) u.saveFile(uri, kind, u.car)
            u.export = null
        }
    val loadFile: (String) -> Unit = { kind ->
        u.importType = kind
        open.launch(arrayOf("*/*"))
    }
    val writeFile: (Export) -> Unit = { kind ->
        u.export = kind
        val ext = if (kind == Export.JSON) "json" else "csv"
        save.launch("PitStop-" + kind.name.lowercase() + "-" + LocalDate.now() + "." + ext)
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
                    when {
                        !u.local.ready && !u.demo ->
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                if (u.local.failed)
                                    Txt(
                                        t(
                                            "Could not read the database. Your files have been kept.",
                                            "Impossibile leggere il database. I file sono stati conservati.",
                                        ),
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
                                        current.page == Page.MORE -> More()
                                        car == null -> Welcome { loadFile("csv") }
                                        current.page == Page.HOME -> Home()
                                        current.page == Page.LOG -> Logbook()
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
                if (u.busy)
                    LinearProgressIndicator(
                        Modifier.fillMaxWidth().align(Alignment.TopCenter),
                        color = Mint,
                    )
            }
        }
        if (u.csv != null || u.restore != null) ImportPreview()
        LaunchedEffect(u.reviewOnOpen, u.local.ready) { u.offerPendingStop() }
        if (!u.demo && u.proposedStop.isNotBlank()) {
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
            t("Demo · sample data", "Demo · dati di esempio"),
            12,
            Mint,
            FontWeight.Bold,
            Modifier.weight(1f),
        )
        Txt(
            t("Exit", "Esci") + "  ×",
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
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 22.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Branding()
            Spacer(Modifier.weight(1f))
            Tag(if (t.italian) "IT" else "EN", Muted, Icons.Rounded.Language) {
                u.language(!t.italian)
            }
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).clip(Radius).background(Deep)) {
            Crossfade(xray, label = "Car view") { inside ->
                Image(
                    painterResource(if (inside) R.drawable.cutaway else R.drawable.exterior),
                    t("Vehicle illustration", "Illustrazione del veicolo"),
                    Modifier.fillMaxWidth().aspectRatio(1.5f).clickable { xray = !xray },
                    contentScale = ContentScale.Fit,
                )
            }
            Box(Modifier.align(Alignment.BottomEnd).padding(10.dp)) {
                Disc(
                    if (xray) Icons.Rounded.Layers else Icons.Rounded.LayersClear,
                    Mint,
                    42,
                    t("Switch view", "Cambia vista"),
                ) {
                    xray = !xray
                }
            }
        }
        Column(
            Modifier.padding(horizontal = 22.dp).padding(top = 23.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Caption(t("Fuel log  /  OBD-II", "Rifornimenti  /  OBD-II"), Mint)
            Txt(
                t("Your car, in detail.", "La tua auto, in dettaglio."),
                31,
                White,
                FontWeight.ExtraBold,
            )
            Txt(
                t(
                    "Track fill-ups, compare costs and explore your engine’s history. Everything starts on this phone.",
                    "Registra i pieni, confronta le spese e segui i dati del motore. I dati restano sul telefono finché non li sincronizzi.",
                ),
                15,
                Muted,
            )
            Spacer(Modifier.height(2.dp))
            Primary(t("Add a vehicle", "Aggiungi veicolo"), Icons.Rounded.Add) { u.go(Page.CAR) }
            Secondary(
                t("Import from Fuelio", "Importa da Fuelio"),
                Icons.Rounded.FileUpload,
                Modifier.fillMaxWidth(),
                onClick = onImport,
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton({ u.demo(true) }) {
                    Txt(t("Explore demo", "Prova la demo"), 14, Mint, FontWeight.Bold)
                }
                TextButton({ u.go(Page.TRANSFER) }) {
                    Txt(t("Restore data", "Ripristina dati"), 14, Muted, FontWeight.Bold)
                }
            }
            TextButton({ u.go(Page.UPDATES) }) {
                Txt(
                    t("App updates", "Aggiornamenti") +
                        (u.app.updates.release?.let { " · " + it.versionName } ?: ""),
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
            Page.GARAGE -> t("Garage", "Garage")
            Page.CAR ->
                if (route.id.isBlank()) t("Add vehicle", "Nuovo veicolo")
                else t("Edit vehicle", "Modifica veicolo")
            Page.FILL ->
                if (route.id.isBlank()) t("New fill-up", "Nuovo pieno")
                else t("Edit fill-up", "Modifica rifornimento")
            Page.COST ->
                if (route.id.isBlank()) t("New cost", "Nuova spesa")
                else t("Edit cost", "Modifica spesa")
            Page.STATS -> t("Statistics", "Statistiche")
            Page.CONNECT -> t("Connect OBD-II", "Connetti OBD-II")
            Page.DRIVE -> t("Session details", "Dettagli sessione")
            Page.UPDATES -> t("App updates", "Aggiornamenti")
            Page.SYNC -> t("Personal server", "Server personale")
            Page.TRANSFER -> t("Import & export", "Importa ed esporta")
            Page.WATCH -> t("Fuel stop detection", "Rileva rifornimenti")
            Page.REVIEW -> t("Review stop", "Verifica sosta")
            Page.TRIP -> t("Since last fill", "Dall’ultimo pieno")
            Page.BLEND -> t("HVO & diesel", "HVO e gasolio")
            Page.FILTER -> t("Particulate filter", "Filtro antiparticolato")
            Page.MAP -> t("Station map", "Mappa distributori")
            else -> "PitStop"
        }
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 18.dp, top = 5.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton({ u.back() }, enabled = !u.busy) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, t("Back", "Indietro"), tint = White)
        }
        Txt(title, 21, White, FontWeight.ExtraBold, Modifier.weight(1f), lines = 2)
    }
}

@Composable
fun NavBar() {
    val u = LocalUi.current
    val t = LocalLang.current
    Column(Modifier.fillMaxWidth().background(Color(0xFF0B1A28))) {
        HorizontalDivider(color = Line)
        Row(
            Modifier.fillMaxWidth().height(78.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            @Composable
            fun RowScope.item(page: Page, name: String, image: ImageVector) {
                val on = u.tab == page
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(SmallRadius).clickable {
                        u.switch(page)
                    },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(image, name, Modifier.size(24.dp), tint = if (on) Mint else Muted)
                    Spacer(Modifier.height(5.dp))
                    Txt(
                        name,
                        11,
                        if (on) Mint else Muted,
                        if (on) FontWeight.ExtraBold else FontWeight.Medium,
                        lines = 1,
                    )
                }
            }
            item(Page.HOME, t("Home", "Home"), Icons.Rounded.Dashboard)
            item(Page.LOG, t("Log", "Registro"), Icons.AutoMirrored.Rounded.ReceiptLong)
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
                    t("New fill-up", "Nuovo rifornimento"),
                    Modifier.size(31.dp),
                    tint = Ink,
                )
            }
            item(Page.OBD, "OBD-II", Icons.Rounded.MonitorHeart)
            item(Page.MORE, t("More", "Altro"), Icons.Rounded.MoreHoriz)
        }
    }
}
