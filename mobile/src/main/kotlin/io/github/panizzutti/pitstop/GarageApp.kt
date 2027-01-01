package io.github.panizzutti.pitstop

import android.app.Application
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.obd.Link
import io.github.panizzutti.pitstop.obd.releaseRadio
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

class GarageApp : Application() {
    internal val journal by lazy { io.github.panizzutti.pitstop.journal.JourneyStore(this) }
    internal val updates by lazy { io.github.panizzutti.pitstop.updates.Updates(this) }
    internal val roadLog by lazy { io.github.panizzutti.pitstop.adr.RoadLog(this) }
    val store by lazy { Store(this) }
    val connection by lazy { ConnectionPrefs(this) }
    internal val voices by lazy { VoicePack(this, scope) }
    internal val gemma by lazy { GemmaWeights(this, scope) }
    internal val nano by lazy { NanoAvailability(scope) }
    internal val scans by lazy { io.github.panizzutti.pitstop.stops.PhotoScans(this) }
    val watch by lazy { io.github.panizzutti.pitstop.stops.Watch(this) }
    val settings by lazy { getSharedPreferences("prefs", MODE_PRIVATE) }
    internal val adapters by lazy {
        io.github.panizzutti.pitstop.obd.AdapterRegistry(settings) { releaseRadio(it) }
    }
    val link = MutableStateFlow(Link())
    val gps = MutableStateFlow(io.github.panizzutti.pitstop.stops.GpsStatus())
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onTerminate() {
        scope.cancel()
        store.close()
        roadLog.close()
        journal.close()
        super.onTerminate()
    }

    override fun onCreate() {
        super.onCreate()
        if (android.os.Build.VERSION.SDK_INT >= 28 && getProcessName().endsWith(":vision")) return
        scope.launch(Dispatchers.Default) {
            store.state
                .filter { it.ready && !it.failed }
                .map { state ->
                    state.book.vehicles.map { it.id }.toSet() to
                        state.book.drives
                            .filter { it.source == "GPS" }
                            .map { it.car to it.id }
                            .toSet()
                }
                .distinctUntilChanged()
                .collect { journal.prune() }
        }
        scope.launch {
            runCatching { watch.open() }.onFailure { watch.status.value = "error" }
            store.open()
            adapters.migrate(store.state.value)
            store.state
                .filter { it.ready && !it.failed }
                .map { state -> state.book.vehicles.map { it.id }.toSet() }
                .distinctUntilChanged()
                .collect { cars ->
                    adapters.prune(cars)
                    runCatching { watch.prune(cars) }.onFailure { watch.status.value = "error" }
                }
        }
    }
}
