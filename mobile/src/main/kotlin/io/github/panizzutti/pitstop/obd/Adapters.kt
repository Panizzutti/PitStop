package io.github.panizzutti.pitstop.obd

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.edit
import io.github.panizzutti.pitstop.data.Local
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable internal data class CarRadio(val address: String, val name: String)

@Serializable
internal data class SavedAdapter(
    val endpoint: Endpoint,
    val name: String,
    val automatic: Boolean,
    val radio: CarRadio? = null,
) {
    val bluetooth
        get() = endpoint.type != "WIFI"

    val canResume
        get() = bluetooth && automatic
}

internal fun Endpoint.valid(): Boolean =
    when (type) {
        "BT",
        "BLE" -> BluetoothAdapter.checkBluetoothAddress(address)
        "WIFI" -> port in 1..65535 && runCatching { privateAddress(address) }.isSuccess
        else -> false
    }

internal enum class Search {
    IDLE,
    SEARCHING,
    WAITING,
    IGNITION,
    PERMISSION,
    DISABLED,
    UNPAIRED,
    UNSUPPORTED,
}

internal data class SearchStatus(val car: String = "", val phase: Search = Search.IDLE)

/** All state changes run on the main thread. The adapter address stays out of exports and sync. */
internal class AdapterRegistry(
    private val prefs: SharedPreferences,
    private val releaseRadio: (String) -> Unit = {},
) {
    private val key = "adapter."
    private val entries =
        MutableStateFlow(
            prefs.all
                .mapNotNull { (k, v) ->
                    if (!k.startsWith(key) || v !is String) return@mapNotNull null
                    val adapter = runCatching { Json.decodeFromString<SavedAdapter>(v) }.getOrNull()
                    if (adapter == null || !adapter.endpoint.valid()) null
                    else k.removePrefix(key) to adapter
                }
                .toMap()
        )
    val saved = entries.asStateFlow()
    private val pausedCars = MutableStateFlow(emptySet<String>())
    val paused = pausedCars.asStateFlow()
    private val status = MutableStateFlow(SearchStatus())
    val search = status.asStateFlow()
    private val radio = Mutex()
    val starting = MutableStateFlow<String?>(null)
    var deferredGps: String? = null
    val editing = MutableStateFlow<String?>(null)

    private var pending: Pair<String, PreparedElm>? = null

    /** Older releases had one phone-wide endpoint. Never guess which of several cars owns it. */
    fun migrate(local: Local) {
        if (
            !local.ready || local.failed || !prefs.contains("mode") || local.book.vehicles.isEmpty()
        )
            return
        val car = local.book.vehicles.singleOrNull()?.id
        if (car != null && car !in entries.value) {
            val endpoint =
                when (prefs.getInt("mode", -1)) {
                    0,
                    1 ->
                        Endpoint(
                            if (prefs.getInt("mode", 0) == 1) "BLE" else "BT",
                            prefs.getString("bt", null).orEmpty().trim().uppercase(),
                        )
                    2 ->
                        Endpoint(
                            "WIFI",
                            prefs.getString("ip", null).orEmpty().trim(),
                            prefs.getString("port", null)?.toIntOrNull() ?: 0,
                        )
                    else -> null
                }
            if (endpoint != null && endpoint.valid()) remember(car, endpoint, "")
        }
        clearLegacy()
    }

    private fun clearLegacy() {
        prefs.edit {
            remove("mode")
            remove("bt")
            remove("ip")
            remove("port")
        }
    }

    fun prune(cars: Set<String>) {
        (entries.value.keys - cars).forEach { forget(it) }
    }

    fun remember(car: String, endpoint: Endpoint, name: String): SavedAdapter {
        require(endpoint.valid() && car.isNotBlank())
        val auto =
            endpoint.type != "WIFI" &&
                (entries.value[car]?.takeIf { it.bluetooth }?.automatic ?: true)
        val paired =
            entries.value[car]?.radio?.takeIf {
                endpoint.type != "WIFI" && endpoint.address != it.address
            }
        val adapter = SavedAdapter(endpoint, name.trim().take(64), auto, paired)
        save(car, adapter)
        resume(car)
        return adapter
    }

    private fun save(car: String, adapter: SavedAdapter) {
        val old = entries.value[car]?.radio
        if (old != null && old.address != adapter.radio?.address) releaseRadio(old.address)
        prefs.edit { putString(key + car, Json.encodeToString(adapter)) }
        entries.value += car to adapter
    }

    fun automatic(car: String, enabled: Boolean) {
        val adapter = entries.value[car]?.takeIf { it.bluetooth } ?: return
        save(car, adapter.copy(automatic = enabled))
        if (enabled) resume(car)
    }

    fun bindRadio(car: String, device: CarRadio?): Boolean {
        val adapter = entries.value[car] ?: return false
        if (
            device != null &&
                (!adapter.bluetooth ||
                    device.address == adapter.endpoint.address ||
                    !BluetoothAdapter.checkBluetoothAddress(device.address) ||
                    entries.value.any { (id, it) ->
                        id != car && it.radio?.address == device.address
                    })
        )
            return false
        save(car, adapter.copy(radio = device, automatic = device != null || adapter.automatic))
        if (device != null) resume(car)
        return true
    }

    fun match(address: String): String? =
        entries.value.entries
            .singleOrNull { (_, adapter) ->
                adapter.canResume &&
                    adapter.radio?.address == address &&
                    adapter.endpoint.address != address
            }
            ?.key

    fun forget(car: String) {
        entries.value[car]?.radio?.let { releaseRadio(it.address) }
        prefs.edit { remove(key + car) }
        entries.value -= car
        resume(car)
    }

    fun onOpen() {
        pausedCars.value = emptySet()
    }

    fun pause(car: String) {
        if (car.isNotBlank()) pausedCars.value += car
    }

    fun resume(car: String) {
        pausedCars.value -= car
    }

    fun eligible(car: String, adapter: SavedAdapter) =
        adapter.canResume &&
            entries.value[car] == adapter &&
            car !in pausedCars.value &&
            car != editing.value

    // A prepared connection can only be claimed by the service invocation it belongs to.
    fun offer(session: String, prepared: PreparedElm) {
        check(pending == null)
        pending = session to prepared
    }

    fun take(session: String): PreparedElm? {
        val handoff = pending?.takeIf { it.first == session } ?: return null
        pending = null
        return handoff.second
    }

    /**
     * Serialized even across a configuration change while a Bluetooth connect() is being closed.
     */
    suspend fun search(
        car: String,
        adapter: SavedAdapter,
        access: () -> Search,
        open: () -> ElmChannel,
        session: (ElmChannel) -> ElmSession,
        ready: (PreparedElm) -> Boolean,
    ) = radio.withLock {
        if (!eligible(car, adapter)) return@withLock
        fun show(phase: Search) {
            status.value = SearchStatus(car, phase)
        }
        var retries = 0
        try {
            while (currentCoroutineContext().isActive && eligible(car, adapter)) {
                val check = access()
                if (check != Search.IDLE) {
                    show(check)
                    delay(if (check == Search.DISABLED) 3000 else 10_000)
                    continue
                }
                show(Search.SEARCHING)
                val failure =
                    probeAdapter(open, session) {
                        eligible(car, adapter) && ready(it)
                    } ?: return@withLock
                show(failure)
                if (failure == Search.UNSUPPORTED) {
                    awaitCancellation()
                }
                delay(retryDelay(retries++))
            }
        } finally {
            status.value = SearchStatus()
        }
    }
}

internal fun retryDelay(failures: Int): Long =
    when (failures) {
        0 -> 5_000L
        1 -> 15_000L
        2 -> 30_000L
        else -> 60_000L
    }

internal fun connectionPermissions(type: String, scan: Boolean = false): List<String> = buildList {
    if (type == "WIFI") {
        if (Build.VERSION.SDK_INT >= 37) add(Manifest.permission.ACCESS_LOCAL_NETWORK)
    } else if (Build.VERSION.SDK_INT >= 31) {
        add(Manifest.permission.BLUETOOTH_CONNECT)
        if (type == "BLE" && scan) add(Manifest.permission.BLUETOOTH_SCAN)
    } else if (type == "BLE" && scan) add(Manifest.permission.ACCESS_FINE_LOCATION)
    if (!scan && Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
}

internal fun Context.missingAccess(type: String, scan: Boolean = false) =
    connectionPermissions(type, scan).filter {
        checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
    }

@SuppressLint("MissingPermission")
internal fun Context.automaticAccess(adapter: SavedAdapter): Search {
    if (!adapter.canResume || missingAccess(adapter.endpoint.type).isNotEmpty())
        return Search.PERMISSION
    return try {
        val bt = getSystemService(BluetoothManager::class.java)?.adapter
        when {
            bt?.isEnabled != true -> Search.DISABLED
            adapter.endpoint.type == "BT" &&
                bt.getRemoteDevice(adapter.endpoint.address).bondState !=
                    BluetoothDevice.BOND_BONDED -> Search.UNPAIRED
            else -> Search.IDLE
        }
    } catch (_: SecurityException) {
        Search.PERMISSION
    }
}

internal fun SharedPreferences.elmSession(car: String, wire: ElmChannel) =
    ElmSession(
        wire,
        getBoolean("grandland." + car, false),
        getBoolean("md1Session." + car, false),
        getBoolean("reverseSoot." + car, false),
    )

internal data class PreparedElm(
    val channel: ElmChannel,
    val elm: ElmSession,
    val poller: LivePoller = LivePoller(elm),
    val first: io.github.panizzutti.pitstop.data.Reading? = null,
)

/**
 * Check the saved adapter and ECU before handing them to the recording service. Do not start a
 * trip, a GPS service or a notification just because the user opened the app away from their car.
 * Socket.connect and GATT waits block, so actively close the wire on cancellation.
 */
internal suspend fun probeAdapter(
    open: () -> ElmChannel,
    session: (ElmChannel) -> ElmSession,
    timeout: Long = 48_000L,
    ready: (PreparedElm) -> Boolean,
): Search? = supervisorScope {
    val wire = AtomicReference<ElmChannel?>()
    var handedOff = false
    val job =
        async(Dispatchers.IO) {
            val channel = open()
            wire.set(channel)
            ensureActive()
            val elm = session(channel)
            elm.initialize()
            // Some ELM clones advertise a CAN protocol even when the ECU is asleep.
            // Pass the first real measurement and polling cache to the recorder without
            // reconnecting.
            val poller = LivePoller(elm)
            var first = poller.next()
            while (!first.hasValues()) {
                ensureActive()
                first = poller.next()
            }
            PreparedElm(channel, elm, poller, first)
        }
    try {
        val prepared =
            withTimeoutOrNull(timeout) { job.await() } ?: return@supervisorScope Search.WAITING
        ensureActive()
        handedOff = ready(prepared)
        null
    } catch (e: CancellationException) {
        throw e
    } catch (_: NoVehicle) {
        Search.IGNITION
    } catch (_: UnsupportedAdapter) {
        Search.UNSUPPORTED
    } catch (_: SecurityException) {
        Search.PERMISSION
    } catch (_: Exception) {
        Search.WAITING
    } finally {
        if (!handedOff) {
            job.cancel()
            withContext(NonCancellable + Dispatchers.IO) {
                wire.getAndSet(null)?.close()
                job.join()
                // If cancellation won the race with open(), the late socket still needs closing.
                wire.getAndSet(null)?.close()
            }
        }
    }
}
