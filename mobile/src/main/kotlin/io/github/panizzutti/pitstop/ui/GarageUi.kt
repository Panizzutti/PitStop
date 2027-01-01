package io.github.panizzutti.pitstop.ui

import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.panizzutti.pitstop.GarageApp
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.i18n.Language
import io.github.panizzutti.pitstop.journal.Mark
import io.github.panizzutti.pitstop.obd.Endpoint
import io.github.panizzutti.pitstop.obd.Link
import io.github.panizzutti.pitstop.obd.ObdService
import io.github.panizzutti.pitstop.stops.*
import io.github.panizzutti.pitstop.updates.Updates
import java.time.*
import kotlin.math.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.*

enum class Page {
    HOME,
    LOG,
    OBD,
    COCKPIT,
    MORE,
    GARAGE,
    CAR,
    FILL,
    COST,
    STATS,
    CONNECT,
    DRIVE,
    SYNC,
    TRANSFER,
    UPDATES,
    WATCH,
    REVIEW,
    TRIP,
    BLEND,
    FILTER,
    MAP,
    PLATES,
    JOURNEYS,
    MOMENT,
    REPLAY,
    DETOUR,
}

data class Route(val page: Page, val id: String = "") {
    // Keep a choice with the page that made it, including on the way back from HVO Lab.
    var tank by mutableStateOf<Int?>(null)
}

enum class Export {
    JSON,
    LOG,
    SENSORS,
}

internal data class FillPreset(
    val station: Station,
    val label: String? = null,
    val amount: Double? = null,
    val unit: String = "L",
)

@Stable
class GarageUi
internal constructor(val app: GarageApp, internal val updates: Updates = app.updates) :
    ViewModel() {
    private val saved = app.settings
    var t by mutableStateOf(Lang(app, Language.current(app)))
    private val stack = mutableStateListOf<Route>()
    var tab by mutableStateOf(Page.HOME)
        private set

    val current
        get() = stack.lastOrNull() ?: Route(tab)

    val root
        get() = stack.isEmpty()

    internal val spotter by lazy { Spotter(this, viewModelScope) }
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    var local by mutableStateOf(Local())
    var journeyTab by mutableIntStateOf(0)
    var journeyScroll = 0
    internal var detourOffer: Offer? = null
    internal var detourHere: Pin? = null

    internal fun compare(offer: Offer?, here: Pin?) {
        go(Page.DETOUR)
        detourOffer = offer
        detourHere = here
    }

    var link by mutableStateOf(Link())
    var inbox by mutableStateOf(Inbox())
    var reviewOnOpen by mutableStateOf(true)
    var proposedStop by mutableStateOf("")
    internal var photoVisit by mutableIntStateOf(0)
    internal var pickingPhotos by mutableStateOf(false)
    internal var capturingPhoto by mutableStateOf(false)
    internal var photoDay by mutableStateOf("")
    internal var dayProblem by mutableStateOf("")
    internal var dayChoices by mutableStateOf<Map<String, DayChoice>>(emptyMap())

    internal fun openDay(day: String = LocalDate.now().toString()) {
        proposedStop = ""
        reviewOnOpen = false
        photoDay = day
        dayProblem = ""
    }

    internal fun acceptDay(preview: DayPreview, choices: Map<String, DayChoice>) {
        task {
            try {
                app.watch.acceptDay(preview, choices)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                dayProblem = problem(e)
                return@task
            }
            local = app.store.state.value
            inbox = app.watch.inbox.value
            photoDay = ""
            reviewOnOpen = false
            dayChoices = emptyMap()
            switch(Page.LOG)
            message(t(if (preview.selected.isEmpty()) R.string.day_archived else R.string.day_done))
        }
    }

    internal fun presentStop(batch: StopBatch) {
        if (batch.photoFill(book) == null) reviewStop(batch)
        else {
            reviewOnOpen = false
            proposedStop = batch.id
        }
    }

    fun reviewStop(batch: StopBatch) {
        proposedStop = ""
        reviewOnOpen = false
        if (book.vehicles.any { it.id == batch.car }) select(batch.car)
        go(Page.REVIEW, batch.id)
    }

    // Recording a trip while parked at the pump is not the same as a moving vehicle.
    internal fun deferPhotoPrompt(): Boolean {
        val speed = link.live?.speed
        if ((speed ?: 0.0) > 0) return true
        if (gps.car.isBlank()) return false
        if (gps.fresh(System.currentTimeMillis()) && gps.speed != null) return gps.speed!! > 1.0
        return speed == null
    }

    fun offerPendingStop() {
        if (!reviewOnOpen || !local.ready || local.failed) return
        reviewOnOpen = false
        proposedStop = ""
        if (
            demo ||
                busy ||
                csv != null ||
                restore != null ||
                car == null ||
                !(root || current.page == Page.WATCH) ||
                spotter.quick ||
                current.page == Page.OBD ||
                deferPhotoPrompt() ||
                !saved.getBoolean("reviewOnOpen", true)
        )
            return
        val queue = app.watch.inbox.value
        if (queue.active != null) return
        val available = queue.pending.filter { stop -> book.vehicles.any { it.id == stop.car } }
        proposedStop =
            (available.firstOrNull { it.car == car?.id } ?: available.firstOrNull())?.id.orEmpty()
    }

    internal fun acceptPhotos(
        batch: StopBatch,
        displayed: PhotoFill,
        full: Boolean,
        swapped: Boolean,
    ) {
        task {
            var accepted = false
            app.store.edit { book ->
                val latest = app.watch.inbox.value.pending.singleOrNull { it.id == batch.id }
                if (latest != batch || latest.photoFill(book) != displayed) return@edit book
                val entries = displayed.entries(full, swapped)
                accepted = true
                book.copy(fills = book.fills + entries)
            }
            if (!accepted) {
                proposedStop = ""
                message(t(R.string.ps_data_changed_check_the_stop_again))
            } else {
                app.watch.dismiss(batch.id, displayed.station?.id)
                proposedStop = ""
                select(batch.car)
                switch(Page.LOG)
                message(t(R.string.ps_stop_saved))
            }
        }
    }

    /** Re-check immediately before writing, even if a sync landed while the card was open. */
    fun acceptVerified(batch: StopBatch) {
        task {
            var accepted = false
            app.store.edit { book ->
                val latest = app.watch.inbox.value.pending.singleOrNull { it.id == batch.id }
                if (latest != batch) return@edit book
                val result = batch.check(book)
                if (!result.justConfirm) return@edit book
                accepted = true
                book.copy(fills = book.fills + result.entries)
            }
            if (!accepted) {
                reviewStop(batch)
                message(t(R.string.ps_data_changed_check_the_stop_again))
            } else {
                app.watch.dismiss(batch.id, batch.matchingStation()?.id)
                proposedStop = ""
                select(batch.car)
                switch(Page.LOG)
                message(t(R.string.ps_stop_saved))
            }
        }
    }

    var gps by mutableStateOf(GpsStatus())
    var demo by mutableStateOf(false)
    private var sample by mutableStateOf(Book())
    var demoId by mutableStateOf("")
    val book
        get() = if (demo) sample else local.book

    val car
        get() =
            if (demo) sample.vehicles.find { it.id == demoId } ?: sample.vehicles.firstOrNull()
            else local.car

    var lastBackupAt by mutableLongStateOf(saved.getLong("lastBackupAt", 0))
        private set

    var busy by mutableStateOf(false)
    var csv by mutableStateOf<Migration?>(null)
    var restore by mutableStateOf<Book?>(null)
    internal var fillPreset by mutableStateOf<FillPreset?>(null)
        private set

    internal fun startFill(preset: FillPreset) {
        go(Page.FILL)
        fillPreset = preset
    }

    var pickedBlend by mutableStateOf<Offer?>(null)

    private val services = combine(app.link, app.gps) { obd, trip -> obd to trip }
    private val foregroundState = services.filterNot { (obd, trip) ->
        obd.awaitingForeground || trip.awaitingForeground
    }
    private var starting by mutableStateOf(false)

    internal val recording: Boolean
        get() = starting || link.active || gps.car.isNotEmpty() || inbox.active != null

    internal fun protectsVehicle(id: String, latest: Boolean = false): Boolean {
        if (demo || id.isBlank()) return false
        val obd = if (latest) app.link.value else link
        val trip = if (latest) app.gps.value else gps
        val photos = if (latest) app.watch.inbox.value else inbox
        return (!latest && starting) ||
            obd.awaitingForeground ||
            trip.awaitingForeground ||
            (obd.active && obd.car == id) ||
            trip.car == id ||
            photos.active?.car == id ||
            photos.pending.any { it.car == id }
    }

    // Permission prompts, dialogs and network I/O can outlive the UI snapshot.
    internal fun recordingNow(): Boolean {
        val obd = app.link.value
        val trip = app.gps.value
        return obd.active ||
            obd.awaitingForeground ||
            trip.awaitingForeground ||
            trip.car.isNotEmpty() ||
            app.watch.inbox.value.active != null
    }

    init {
        viewModelScope.launch { app.store.state.collect { local = it } }
        viewModelScope.launch {
            services.collect { (obd, trip) ->
                starting = obd.awaitingForeground || trip.awaitingForeground
                if (!starting) {
                    link = obd
                    gps = trip
                }
            }
        }
        viewModelScope.launch { app.watch.inbox.collect { inbox = it } }
    }

    /**
     * Both services are requested from the button press. Wait for their foreground notifications
     * before composing the gauges. A slow first frame can otherwise occupy the main thread while
     * Android is waiting to dispatch onStartCommand.
     */
    fun connect(id: String, endpoint: Endpoint) {
        if (demo || app.link.value.active || car?.id != id) return
        if (current.page !in setOf(Page.CONNECT, Page.HOME, Page.OBD, Page.COCKPIT)) return
        ObdService.start(app, id, endpoint)
        if (current.page != Page.CONNECT) return
        val session = app.link.value.session
        viewModelScope.launch {
            val (state, _) = foregroundState.first()
            if (
                demo ||
                    current.page != Page.CONNECT ||
                    car?.id != id ||
                    (state.active && state.session != session)
            )
                return@launch
            switch(Page.OBD)
            if (state.active) go(Page.COCKPIT)
        }
    }

    fun language(it: Boolean) = language(Language.legacy(it))

    fun language(next: Language) {
        if (t.language == next) return
        val previous = t
        next.save(app)
        t = Lang(app, next)
        if (demo)
            sample =
                sample.copy(
                    costs =
                        sample.costs.map { cost ->
                            if (cost.id == "cost")
                                cost.copy(
                                    title =
                                        if (cost.title == previous(R.string.demo_oil))
                                            t(R.string.demo_oil)
                                        else cost.title,
                                    category =
                                        if (cost.category == previous(R.string.ps_service))
                                            t(R.string.ps_service)
                                        else cost.category,
                                )
                            else cost
                        }
                )
    }

    internal fun markMoment(
        at: Long = System.currentTimeMillis(),
        session: String = app.link.value.session,
    ) {
        val link = app.link.value
        val carId = car?.id
        val result =
            if (
                !demo &&
                    carId != null &&
                    link.car == carId &&
                    link.phase == io.github.panizzutti.pitstop.obd.LinkPhase.READING
            )
                app.journal.moments.mark(carId, session, at, System.currentTimeMillis())
            else Mark.NO_SIGNAL
        message(
            t(
                when (result) {
                    Mark.OK -> R.string.j_marked
                    Mark.NO_SIGNAL -> R.string.j_no_obd
                    Mark.RECENT -> R.string.j_recent
                }
            )
        )
    }

    fun message(s: String) {
        messages.tryEmit(s)
    }

    fun go(page: Page, id: String = "", tank: Int? = null) {
        if (current == Route(page, id)) return
        if (spotter.quick) spotter.closeQuick()
        if (demo && page in setOf(Page.SYNC, Page.WATCH, Page.CONNECT, Page.TRANSFER)) {
            message(t(R.string.ps_exit_the_demo_to_use_this_feature))
            return
        }
        if (page == Page.DETOUR) {
            detourOffer = null
            detourHere = null
        }
        if (page == Page.JOURNEYS) {
            journeyTab =
                when (id) {
                    "moments" -> 1
                    "trends" -> 2
                    "hvo" -> 3
                    else -> 0
                }
            journeyScroll = 0
        }
        if (page == Page.PLATES) spotter.enter(requestVoice = id == "voice")
        if (page == Page.BLEND) pickedBlend = null
        if (page == Page.FILL) {
            fillPreset = null
        }
        stack.add(Route(page, id).also { it.tank = tank })
    }

    fun switch(page: Page) {
        if (spotter.quick) spotter.closeQuick()
        stack.clear()
        tab = page
    }

    fun back() {
        if (spotter.quick) {
            spotter.closeQuick()
            return
        }
        if (current.page == Page.PLATES && spotter.back()) return
        if (!root) stack.removeAt(stack.lastIndex)
        else if (tab != Page.HOME) tab = Page.HOME else if (demo) demo(false)
    }

    fun demo(enable: Boolean) {
        if (spotter.quick) spotter.closeQuick()
        demo = enable
        sample = if (enable) sampleBook(t) else Book()
        demoId = ""
        switch(Page.HOME)
    }

    fun select(id: String) {
        if (demo) demoId = id else app.store.select(id)
    }

    fun problem(e: Exception): String =
        when {
            e is ApiError && e.status in listOf(401, 403) -> t(R.string.ps_check_the_server_token)
            e is ApiError && e.status == 412 || e.message == "stale" ->
                t(R.string.ps_data_changed_refresh_the_preview)
            e is ApiError && e.status == 413 || e.message == "limit" ->
                t(R.string.ps_the_file_is_too_large)
            e is ApiError && e.status == 422 -> t(R.string.backup_server_old)
            e is ApiError -> t(R.string.ps_server_error) + " · " + e.status
            e is javax.net.ssl.SSLException -> t(R.string.ps_could_not_verify_the_https_certificate)
            e is java.io.IOException -> t(R.string.ps_check_the_connection_and_the_server_url)
            else -> t(R.string.ps_could_not_complete_the_operation_check_your)
        }

    fun task(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message(problem(e))
            } finally {
                busy = false
            }
        }
    }

    fun edit(success: String, after: () -> Unit = { back() }, change: (Book) -> Book) {
        task {
            if (demo) sample = change(sample).checked()
            else {
                app.store.edit(change)
                local = app.store.state.value
            }
            after()
            if (success.isNotEmpty()) message(success)
        }
    }

    // A provider can return after another operation has started, or after process recreation.
    // A newly created document already exists at this point, so never drop its result.
    private fun documentTask(block: suspend () -> Unit) {
        viewModelScope.launch {
            snapshotFlow { !busy && (demo || local.ready || local.failed) }.first { it }
            task {
                check(demo || !local.failed)
                block()
            }
        }
    }

    fun importFile(uri: Uri, kind: String) {
        if (demo) return
        documentTask {
            try {
                val (migration, backup) =
                    withContext(Dispatchers.IO) {
                        val raw =
                            requireNotNull(app.contentResolver.openInputStream(uri))
                                .bounded()
                                .decodeToString(throwOnInvalidSequence = true)
                        if (kind == "csv") Fuelio.parse(raw) to null
                        else {
                            val json =
                                codec.parseToJsonElement(raw)
                                    as kotlinx.serialization.json.JsonObject
                            require(
                                json.keys.containsAll(
                                    listOf("schema", "vehicles", "fills", "costs", "drives")
                                )
                            )
                            null to codec.decodeFromString<Book>(raw).checked()
                        }
                    }
                csv = migration
                restore = backup
            } catch (_: Exception) {
                message(t(R.string.ps_unrecognized_or_invalid_file_use_a_single))
            }
        }
    }

    fun saveFile(uri: Uri, type: Export, vehicleId: String?) {
        documentTask {
            val snapshot = book
            val vehicle = snapshot.vehicles.find { it.id == vehicleId }
            check(type == Export.JSON || vehicle != null) { "stale" }
            withContext(Dispatchers.IO) {
                val bytes =
                    when (type) {
                        Export.JSON -> codec.encodeToString(snapshot).toByteArray()
                        Export.LOG ->
                            Fuelio.export(vehicle!!, snapshot.summary(vehicle.id)).toByteArray()
                        Export.SENSORS ->
                            Fuelio.readingsCsv(snapshot.summary(vehicle!!.id)).toByteArray()
                    }
                if (type == Export.JSON) require(bytes.size <= MAX_BYTES) { "limit" }
                requireNotNull(app.contentResolver.openOutputStream(uri, "wt")).use {
                    it.write(bytes)
                }
            }
            if (type == Export.JSON && !demo) {
                lastBackupAt = System.currentTimeMillis()
                saved.edit().putLong("lastBackupAt", lastBackupAt).apply()
            }
            message(t(R.string.ps_file_exported))
        }
    }
}

fun sampleBook(t: Lang? = null): Book {
    val car = Vehicle("demo", "Aurora GT", "Diesel", "EUR", capacityL = 55.0)
    val now = LocalDate.now()
    val fills =
        (0..10).map { i ->
            val v = listOf(40.2, 38.1, 41.7, 36.4, 39.6, 42.1, 35.6, 37.4, 39.9, 36.6, 35.8)[i]
            val price = 1.709 + (i % 4) * .03
            Fill(
                "fill$i",
                car.id,
                now.minusDays((10 - i) * 15L + 2).toString(),
                52460.0 + i * 641,
                v,
                totalCents(v, price),
                fuel = if (i % 4 == 0) "HVO" else "Diesel",
                station = listOf("Enilive · Torino", "Q8 · Milano", "IP · Bologna")[i % 3],
                pricePerLiter = price,
            )
        }
    val costs =
        listOf(
            Cost(
                "cost",
                car.id,
                now.minusDays(24).toString(),
                t?.invoke(R.string.demo_oil) ?: "Oil & filters",
                t?.invoke(R.string.ps_service) ?: "Service",
                16500,
                57800.0,
                dueOn = now.plusMonths(11).toString(),
                dueKm = 72800.0,
            )
        )
    val drives =
        (1..8).map { d ->
            val start =
                now.minusDays((9 - d) * 4L - 3L)
                    .atTime(10, 45)
                    .atZone(ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()
            val distanceSinceFill = listOf(132, 304, 477, 5, 177, 348, 518, 326)[d - 1]
            val fill = fills[if (d <= 3) 8 else if (d <= 7) 9 else 10]
            val samples =
                (0..48).map { j ->
                    val speed =
                        if (j in 2..44) 64.0 + 25.0 * sin(j * .52) + 9.0 * sin(j * .18) else 0.0
                    Reading(
                        start + j * 15_000L,
                        round(850 + speed * 21),
                        round(speed),
                        min(89.0, 42 + j * 2.50) + round(2 * sin(j * .4)),
                        14.15 + sin(j * .51) * .22,
                        100.0 - (distanceSinceFill + j * .23) * 6.0 / car.capacityL!!,
                        fill.km + distanceSinceFill + j * .23,
                        18 + speed * .32,
                        24.0 + round(sin(j * .3) * 3),
                        10 + speed * .21,
                        min(96.0, 49 + j * 2.25),
                        .8 + speed * .055,
                        false,
                        filter =
                            FilterReading(
                                sootG = 5.1 + d * .81 + j * .013,
                                openGL = 1.0 + d * .17 + j * .002,
                                closedGL = 1.0 + d * .14 + j * .003,
                                pressureMbar = round(8 + speed * .32),
                                sinceKm = d * 36.0 + j * .23,
                                mean10Km = 403.0,
                                ashPercent = 12.4,
                                requested = false,
                                allowed = true,
                                running = false,
                                threshold = 64.0,
                                inletC = round(140 + speed * 2.7),
                                outletC = round(130 + speed * 2.3),
                                psaPressure = true,
                            ),
                    )
                }
            Drive("drive$d", car.id, "BLE", samples, if (d == 1) listOf("P0301") else emptyList())
        }
    val demoFills = fills.flatMapIndexed { i, f ->
        if (i !in listOf(1, 3, 5, 8)) listOf(f)
        else {
            val stop = "sample-$i"
            val hvo = round(f.liters * 300) / 1000.0
            val diesel = f.liters - hvo
            val amount = totalCents(hvo, f.pricePerLiter!!)!!
            listOf(
                f.copy(
                    id = "hvo$i",
                    stop = stop,
                    full = false,
                    fuel = "HVO",
                    liters = hvo,
                    cents = amount,
                ),
                f.copy(stop = stop, fuel = "Diesel", liters = diesel, cents = f.cents!! - amount),
            )
        }
    }
    return Book(vehicles = listOf(car), fills = demoFills, costs = costs, drives = drives)
}
