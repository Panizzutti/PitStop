package io.github.panizzutti.pitstop.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

@Composable
internal fun rememberPhotoAccess(granted: () -> Unit): () -> Unit {
    val u = LocalUi.current
    val watch = u.app.watch
    val request =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (watch.canReadPhotos()) {
                if (!watch.allPhotos()) u.message(u.t(R.string.photo_partial))
                granted()
            } else u.message(u.t(R.string.photo_missing))
        }
    return {
        if (watch.canReadPhotos()) granted()
        else
            try {
                request.launch(watch.photoPermissions().toTypedArray())
            } catch (_: RuntimeException) {
                u.message(u.t(R.string.photo_missing))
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
    val allowed = remember(stage, enabled) { watch.canReadPhotos() }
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

@Composable
internal fun ScanOrigin(batch: StopBatch) {
    val t = LocalLang.current
    val engines = batch.windowHits.mapNotNull { it.engine?.label(t) }.distinct()
    val label = listOfNotNull(t(R.string.photo_source).takeIf { batch.recovered }) + engines
    if (label.isNotEmpty()) Hint(label.joinToString(" · "), Mint)
}

@Composable
internal fun RecentPhotoButton() {
    val u = LocalUi.current
    if (u.demo || u.car == null) return
    val t = u.t
    val s = u.photoProgress
    val active = u.inbox.active
    val request = rememberPhotoAccess {
        if (active == null) u.manualScan++
        else {
            if (u.app.watch.running.value) StopService.action(u.app, "RESCAN")
            if (u.current.page != Page.WATCH) u.go(Page.WATCH)
        }
    }
    if (s != null) {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(
                    s.engine?.label(t) ?: t(R.string.photo_searching),
                    14,
                    Mint,
                    FontWeight.Bold,
                    Modifier.weight(1f),
                )
                if (s.total > 0) Txt(s.current.toString() + " / " + s.total, 14, White)
                IconButton({ u.cancelScan++ }) {
                    Icon(Icons.Rounded.Close, t(R.string.photo_abort), tint = Muted)
                }
            }
            if (s.total > 0)
                LinearProgressIndicator(
                    progress = { s.current.toFloat() / s.total },
                    modifier = Modifier.fillMaxWidth(),
                    color = Mint,
                )
            else LinearProgressIndicator(Modifier.fillMaxWidth(), color = Mint)
        }
    } else if (active == null || u.current.page == Page.WATCH) {
        Secondary(
            t(if (active != null) R.string.photo_check_stop else R.string.photo_recent),
            Icons.Rounded.PhotoLibrary,
            Modifier.fillMaxWidth(),
            enabled = !u.busy,
            onClick = request,
        )
    }
}

/**
 * Run only while the driver can see the app. A service owns any in-progress stop. A previous visit
 * is consumed only on completion, so a permission dialog or opening the camera cannot drop photos.
 * The inbox deduplicates across process restarts.
 */
@Composable
internal fun CheckPhotosOnOpen() {
    val u = LocalUi.current
    val watch = u.app.watch
    val stage by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val foreground = stage == Lifecycle.State.RESUMED
    val enabled by watch.onOpen.collectAsStateWithLifecycle()
    val weights by u.app.gemma.state.collectAsStateWithLifecycle()
    val ready = weights.phase == ModelPhase.READY
    val consent by watch.enabled.collectAsStateWithLifecycle()
    val running by watch.running.collectAsStateWithLifecycle()
    val car = u.car?.takeIf { u.local.ready && !u.local.failed && !u.demo }
    val active = u.inbox.active?.id
    val visit = u.photoVisit
    val request = u.manualScan
    val cancel = u.cancelScan
    val locked =
        u.busy ||
            u.csv != null ||
            u.restore != null ||
            u.spotter.quick ||
            u.current.page == Page.REVIEW ||
            u.proposedStop.isNotBlank()
    val driving = u.gps.car.isNotEmpty() || (u.link.live?.speed ?: 0.0) > 0.0
    var completed by remember(car?.id, ready) { mutableIntStateOf(-1) }

    val deferReview =
        enabled &&
            consent != null &&
            car != null &&
            visit != completed &&
            !locked &&
            !driving &&
            active == null &&
            watch.canReadPhotos()
    LaunchedEffect(
        u.reviewOnOpen,
        u.local.ready,
        deferReview,
        foreground,
        active,
        locked,
        driving,
    ) {
        if (foreground && !deferReview && !locked && !driving && active == null)
            u.offerPendingStop()
    }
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
        request,
        cancel,
        active,
        running,
        locked,
        driving,
        ready,
    ) {
        if (cancel != u.cancelledPhotos) {
            u.cancelledPhotos = cancel
            completed = visit
            u.handledPhotos = request
            return@LaunchedEffect
        }
        val manual = request != u.handledPhotos
        if (!foreground || locked || car == null || !watch.canReadPhotos()) return@LaunchedEffect
        if (!manual && (!enabled || consent == null || visit == completed || driving))
            return@LaunchedEffect
        if (active != null) {
            if (running) {
                StopService.action(u.app, "RESCAN")
                completed = visit
                u.handledPhotos = request
            }
            return@LaunchedEffect
        }
        val origin = u.current
        if (!manual) delay(500)
        val state = MutableStateFlow(ScanProgress(0, 0))
        val progress = launch { state.collect { u.photoProgress = it } }
        try {
            val result = RecentPhotos(u.app).find(car, manual) { state.value = it }
            ensureActive()
            if (car.id != u.car?.id || u.demo) return@LaunchedEffect
            completed = visit
            u.handledPhotos = request
            val draft =
                result.drafts.firstOrNull()
                    ?: if (manual) watch.inbox.value.pending.firstOrNull { it.car == car.id }
                    else null
            when {
                draft != null && manual && u.current == origin && !u.spotter.quick ->
                    u.reviewStop(draft)
                draft != null &&
                    (u.current.page == Page.HOME || u.current.page == Page.WATCH) &&
                    !u.spotter.quick &&
                    u.proposedStop.isEmpty() -> {
                    u.reviewOnOpen = true
                    u.offerPendingStop()
                }
                draft != null && !driving && !u.spotter.quick ->
                    u.message(u.t(R.string.photo_discovered))
                manual ->
                    u.message(
                        u.t(
                            when {
                                result.errors > 0 -> R.string.photo_failed
                                result.count == 0 -> R.string.photo_none
                                else -> R.string.photo_nothing
                            }
                        )
                    )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (manual) u.message(u.t(R.string.photo_failed))
            completed = visit
            u.handledPhotos = request
        } finally {
            progress.cancel()
            u.photoProgress = null
        }
    }
}
