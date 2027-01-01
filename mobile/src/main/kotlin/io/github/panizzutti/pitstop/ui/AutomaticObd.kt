package io.github.panizzutti.pitstop.ui

import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.stops.TripService
import kotlinx.coroutines.delay

/**
 * Look up only the vehicle selected in the real, loaded garage. A live session owns its service.
 */
internal fun GarageUi.mayStartObd(id: String): Boolean {
    val latest = app.store.state.value
    val gps = app.gps.value
    return latest.ready &&
        !latest.failed &&
        latest.car?.id == id &&
        car?.id == id &&
        !demo &&
        !busy &&
        csv == null &&
        restore == null &&
        current.page !in setOf(Page.CAR, Page.GARAGE, Page.SYNC, Page.TRANSFER) &&
        !app.link.value.active &&
        !link.active &&
        !gps.awaitingForeground &&
        (gps.car.isEmpty() || gps.car == id) &&
        app.link.value.let { it.car != id || it.phase != LinkPhase.STORAGE }
}

@Composable
internal fun ResumeObd() {
    val u = LocalUi.current
    val app = u.app
    val registry = app.adapters
    val saved by registry.saved.collectAsStateWithLifecycle()
    val paused by registry.paused.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val id = u.car?.id ?: return
    val phase by lifecycle.currentStateFlow.collectAsState()
    val link = u.link
    LaunchedEffect(phase, id, link.session, link.phase) {
        if (
            phase == Lifecycle.State.RESUMED &&
                !u.demo &&
                link.phase == LinkPhase.READING &&
                link.car == id &&
                link.session == registry.deferredGps &&
                app.link.value.session == link.session &&
                app.settings.getBoolean(TripService.key(id), false) &&
                TripService.allowed(app)
        ) {
            registry.deferredGps = null
            TripService.start(app, id, link.session)
        }
    }
    val starting by registry.starting.collectAsStateWithLifecycle()
    val editing by registry.editing.collectAsStateWithLifecycle()
    if (starting != null || editing == id) return
    val adapter = saved[id]?.takeIf { it.canResume } ?: return
    if (id in paused || !u.mayStartObd(id) || u.gps.car.let { it.isNotEmpty() && it != id }) return
    LaunchedEffect(lifecycle, id, adapter, u.photoVisit) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // Avoid a tight connection loop if the adapter dropped a previously live session.
            val link = app.link.value
            if (link.car == id && link.phase !in setOf(LinkPhase.IDLE, LinkPhase.DONE)) delay(4_000)
            if (!u.mayStartObd(id)) return@repeatOnLifecycle
            registry.search(
                id,
                adapter,
                access = { app.automaticAccess(adapter) },
                open = { transport(app, adapter.endpoint) },
                session = { app.settings.elmSession(id, it) },
            ) { prepared ->
                lifecycle.currentState == Lifecycle.State.RESUMED &&
                    u.mayStartObd(id) &&
                    app.automaticAccess(adapter) == Search.IDLE &&
                    ObdService.start(app, id, adapter.endpoint, prepared)
            }
        }
    }
}

@Composable
internal fun inactiveObdLabel(): String {
    val registry = LocalUi.current.app.adapters
    val car = LocalCar.current.id
    val saved by registry.saved.collectAsStateWithLifecycle()
    val paused by registry.paused.collectAsStateWithLifecycle()
    return if (saved[car]?.canResume == true && car !in paused) "OBD · AUTO" else "OBD · OFF"
}
