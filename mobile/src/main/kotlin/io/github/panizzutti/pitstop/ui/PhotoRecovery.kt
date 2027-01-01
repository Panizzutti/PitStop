package io.github.panizzutti.pitstop.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*
import kotlinx.coroutines.delay

@Composable
internal fun rememberPhotoAccess(granted: () -> Unit): () -> Unit {
    val u = LocalUi.current
    val watch = u.app.watch
    fun unavailable() {
        if (u.photoDay.isNotBlank()) u.dayProblem = u.t(R.string.photo_missing)
        else u.message(u.t(R.string.photo_missing))
    }
    val request =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (watch.canReadPhotos()) {
                if (!watch.allPhotos()) u.message(u.t(R.string.photo_partial))
                granted()
            } else unavailable()
        }
    return {
        if (watch.canReadPhotos() && u.app.canReadGeotags()) granted()
        else
            try {
                val ask = buildList {
                    if (!watch.canReadPhotos()) addAll(watch.photoPermissions())
                    if (Build.VERSION.SDK_INT >= 29 && !u.app.canReadGeotags())
                        add(Manifest.permission.ACCESS_MEDIA_LOCATION)
                }
                request.launch(ask.toTypedArray())
            } catch (_: RuntimeException) {
                unavailable()
            }
    }
}

@Composable
internal fun RecentPhotoSettings() {
    val u = LocalUi.current
    val t = u.t
    val watch = u.app.watch
    val enabled by watch.onOpen.collectAsStateWithLifecycle()
    val stage by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val allowed = remember(stage, enabled, u.photoVisit) { watch.canReadPhotos() }
    val request = rememberPhotoAccess {
        watch.photosOnOpen(true)
        if (watch.enabled.value == null) watch.enable(false)
        u.photoVisit++
    }
    Setting(t(R.string.photo_open), t(R.string.photo_open_body), enabled && allowed) {
        if (it) request() else watch.photosOnOpen(false)
    }
    if (allowed && !watch.allPhotos()) Hint(t(R.string.photo_partial), Coral)
}

internal fun Engine.label(t: Lang) =
    when (this) {
        Engine.NANO -> "Gemini Nano"
        Engine.GEMMA -> "Gemma 4"
        Engine.DISPLAY -> t(R.string.ps_display)
        Engine.OCR -> "OCR"
        Engine.OPENAI -> "OpenAI"
    }

private fun PhotoMatch.label(t: Lang) =
    t(
        when (this) {
            PhotoMatch.GPS -> R.string.photo_station_gps
            PhotoMatch.STOP -> R.string.photo_station_time
            PhotoMatch.SELECTION -> R.string.photo_selected
        }
    )

@Composable
internal fun ScanOrigin(batch: StopBatch) {
    val t = LocalLang.current
    val engines = batch.windowHits.mapNotNull { it.engine?.label(t) }.distinct()
    val origin = batch.photoMatch?.label(t) ?: t(R.string.photo_source).takeIf { batch.recovered }
    val label = listOfNotNull(origin) + engines
    if (label.isNotEmpty()) Hint(label.joinToString(" · "), Mint)
}

/** Use the system picker even without access to the rest of the library. */
internal class StationPhotoPicker : ActivityResultContracts.PickMultipleVisualMedia(PICK_LIMIT) {
    override fun createIntent(context: Context, input: PickVisualMediaRequest): Intent =
        super.createIntent(context, input).apply {
            // New pickers offer an opt-in to share EXIF. Older implementations ignore this extra.
            if (Build.VERSION.SDK_INT >= 33 && action == MediaStore.ACTION_PICK_IMAGES)
                putExtra("android.provider.extra.REQUEST_LOCATION_METADATA_ACCESS", true)
        }
}

@Composable
internal fun PickStopPhotos(
    modifier: Modifier = Modifier,
    onSelection: () -> Unit = {},
    onSingle: ((android.net.Uri) -> Unit)? = null,
) {
    val u = LocalUi.current
    val t = u.t
    val scans = u.app.scans
    var owner by rememberSaveable { mutableStateOf("") }
    val status by scans.status.collectAsStateWithLifecycle()
    val contract = remember { StationPhotoPicker() }
    val picker =
        rememberLauncherForActivityResult(contract) { uris ->
            u.pickingPhotos = false
            val car = u.app.store.state.value.car
            if (uris.isEmpty()) return@rememberLauncherForActivityResult
            if (car == null || car.id != owner || u.demo) u.message(t(R.string.photo_other_car))
            else if (uris.size > PICK_LIMIT) u.message(t(R.string.photo_limit))
            else if (uris.size == 1 && onSingle != null) onSingle(uris.first())
            else if (scans.start(car, PhotoMode.PICKED, uris.distinct())) onSelection()
            else u.message(t(R.string.photo_processing))
        }
    Secondary(
        t(R.string.photo_select),
        Icons.Rounded.PhotoLibrary,
        modifier,
        tint = Mint,
        enabled = !u.busy && !u.pickingPhotos && status == null,
    ) {
        owner = u.car?.id.orEmpty()
        u.pickingPhotos = true
        launchPicker({
            u.pickingPhotos = false
            u.message(t(R.string.ps_cannot_open_file_manager))
        }) {
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }
}

@Composable
internal fun RecentPhotoButton() {
    val u = LocalUi.current
    val car = u.car ?: return
    if (u.demo) return
    val t = u.t
    val watch = u.app.watch
    val status by u.app.scans.status.collectAsStateWithLifecycle()
    val active = u.inbox.active
    val request = rememberPhotoAccess {
        if (car.id != u.car?.id) u.message(t(R.string.photo_other_car))
        else if (watch.inbox.value.active != null && watch.running.value)
            StopService.action(u.app, "RESCAN")
        else u.app.scans.start(car, PhotoMode.RECENT)
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        if (u.current.page == Page.FILL) Hint(t(R.string.photo_bundle))
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PickStopPhotos(Modifier.weight(1f).fillMaxHeight())
            Secondary(
                t(if (active != null) R.string.photo_check_stop else R.string.photo_recent),
                Icons.Rounded.ImageSearch,
                Modifier.weight(1.35f).fillMaxHeight(),
                enabled = status == null && !u.busy && !u.pickingPhotos,
                onClick = request,
            )
        }
        if (u.current.page == Page.HOME) DayButton()
        val allowed by watch.onOpen.collectAsStateWithLifecycle()
        val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
        if (
            allowed &&
                remember(lifecycle, u.photoVisit) {
                    watch.canReadPhotos() && !u.app.canReadGeotags()
                }
        ) {
            val ask = rememberPhotoAccess { u.photoVisit++ }
            Hint(t(R.string.photo_exif_why))
            TextButton(onClick = ask) { Txt(t(R.string.photo_exif), 14, Mint, FontWeight.Bold) }
        }
    }
}

@Composable
internal fun ScanHeader() {
    val u = LocalUi.current
    val scans = u.app.scans
    val status by scans.status.collectAsStateWithLifecycle()
    val live by u.app.watch.reading.collectAsStateWithLifecycle()
    val ticket = status
    val s = ticket?.progress ?: live ?: return
    var showSearch by remember(ticket?.id) { mutableStateOf(false) }
    LaunchedEffect(ticket?.id, s.total == 0) {
        if (s.total == 0) {
            delay(700)
            showSearch = true
        }
    }
    if (
        (ticket?.car ?: u.inbox.active?.car) != u.car?.id ||
            u.deferPhotoPrompt() ||
            ticket?.mode == PhotoMode.AUTO && s.total == 0 && !showSearch
    )
        return
    val t = u.t
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Txt(
                    s.station ?: s.match?.label(t) ?: t(R.string.photo_processing),
                    14,
                    White,
                    FontWeight.Bold,
                    lines = 1,
                )
                val step =
                    when {
                        s.total == 0 -> t(R.string.photo_searching)
                        s.current >= s.total -> t(R.string.photo_done)
                        else -> t(R.string.photo_in_progress, s.current + 1, s.total)
                    }
                Txt(listOfNotNull(s.engine?.label(t), step).joinToString(" · "), 13, Mint)
            }
            if (ticket != null)
                IconButton({ scans.stop(ticket.id) }) {
                    Icon(Icons.Rounded.Close, t(R.string.photo_abort), tint = Muted)
                }
        }
        if (s.current == 0) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Mint)
        else
            LinearProgressIndicator(
                progress = { s.current.toFloat() / s.total },
                modifier = Modifier.fillMaxWidth(),
                color = Mint,
            )
    }
}

private fun GarageUi.showPhotos(notice: PhotoNotice) {
    if (notice.car != car?.id) return
    val report = notice.result
    val id =
        report
            ?.drafts
            ?.firstOrNull { draft ->
                app.watch.inbox.value.pending.any { it.id == draft.id }
            }
            ?.id
    if (notice.mode == PhotoMode.AUTO) {
        if (id != null) reviewOnOpen = true
        if (report != null && report.saved > 0) message(t(R.string.ps_stop_saved))
        return
    }
    if (id != null) {
        proposedStop = id
        reviewOnOpen = false
        if (report.errors > 0) message(t(R.string.photo_partial_read))
        return
    }
    message(
        t(
            when {
                report == null || report.errors > 0 -> R.string.photo_failed
                report.noStation -> R.string.photo_no_station
                report.count == 0 && notice.mode == PhotoMode.RECENT -> R.string.photo_none
                else -> R.string.photo_no_match
            }
        )
    )
}

/** The UI starts a job once. It never owns the recognition coroutine or its work list. */
@Composable
internal fun CheckPhotosOnOpen() {
    val u = LocalUi.current
    val watch = u.app.watch
    val scans = u.app.scans
    val stage by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val foreground = stage == Lifecycle.State.RESUMED
    val enabled by watch.onOpen.collectAsStateWithLifecycle()
    val weights by u.app.gemma.state.collectAsStateWithLifecycle()
    val ready = weights.phase == ModelPhase.READY
    val consent by watch.enabled.collectAsStateWithLifecycle()
    val running by watch.running.collectAsStateWithLifecycle()
    val status by scans.status.collectAsStateWithLifecycle()
    val notice by scans.notice.collectAsStateWithLifecycle()
    val car = u.car?.takeIf { u.local.ready && !u.local.failed && !u.demo }
    val active = u.inbox.active?.id
    val visit = u.photoVisit
    val locked =
        u.busy ||
            u.csv != null ||
            u.restore != null ||
            u.spotter.quick ||
            u.current.page == Page.REVIEW ||
            u.proposedStop.isNotBlank() ||
            u.pickingPhotos ||
            u.capturingPhoto
    val driving = u.deferPhotoPrompt()
    var completed by remember(car?.id, ready) { mutableIntStateOf(-1) }
    DisposableEffect(foreground, car?.id) {
        watch.visible = foreground && car != null
        onDispose { watch.visible = false }
    }
    LaunchedEffect(
        foreground,
        car?.id,
        enabled,
        consent,
        visit,
        active,
        running,
        locked,
        driving,
        ready,
        status?.id,
        notice,
        u.reviewOnOpen,
        u.photoDay,
    ) {
        if (!foreground || car == null) return@LaunchedEffect
        if (status?.mode == PhotoMode.DAY || notice?.mode == PhotoMode.DAY) {
            completed = visit
            if (driving || locked || status != null) return@LaunchedEffect
            val finished = notice ?: return@LaunchedEffect
            if (scans.notice.compareAndSet(finished, null) && finished.car == car.id) {
                val result = finished.result?.day
                if (result != null) {
                    u.openDay(result.date)
                    u.dayChoices =
                        u.dayChoices.filterKeys { id ->
                            id != result.refreshed && result.visits.any { it.batch.id == id }
                        }
                } else if (u.photoDay.isNotBlank()) u.dayProblem = u.t(R.string.day_problem)
                else u.message(u.t(R.string.day_problem))
            }
            return@LaunchedEffect
        }
        if (locked || u.photoDay.isNotBlank()) return@LaunchedEffect
        if (status != null) {
            completed = visit
            return@LaunchedEffect
        }
        if (driving) return@LaunchedEffect
        val result = notice
        if (result != null && scans.notice.compareAndSet(result, null)) {
            completed = visit
            u.showPhotos(result)
            if (u.proposedStop.isNotBlank()) return@LaunchedEffect
        }
        if (completed != visit) {
            val saved =
                watch.inbox.value.scan?.takeIf {
                    it.car == car.id &&
                        it.valid(System.currentTimeMillis()) &&
                        (it.mode != PhotoMode.AUTO || enabled && consent != null)
                }
            val canLook = enabled && consent != null && watch.canReadPhotos()
            if (saved != null || canLook) {
                delay(350)
                if (scans.status.value != null || u.pickingPhotos) return@LaunchedEffect
                if (
                    active == null ||
                        saved?.mode == PhotoMode.PICKED ||
                        saved?.mode == PhotoMode.DAY
                ) {
                    if (scans.start(car, saved?.mode ?: PhotoMode.AUTO)) {
                        completed = visit
                        return@LaunchedEffect
                    }
                } else if (running) StopService.action(u.app, "RESCAN")
            }
            completed = visit
        }
        if (active == null && scans.status.value == null) u.offerPendingStop()
    }
}
