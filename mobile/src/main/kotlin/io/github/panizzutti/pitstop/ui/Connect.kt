package io.github.panizzutti.pitstop.ui

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.obd.*
import kotlinx.coroutines.delay

private data class AdapterAction(
    val mode: String,
    val endpoint: Endpoint? = null,
    val name: String = "",
)

private fun GarageUi.settings(action: String) {
    val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (action == Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        intent.data = ("package:" + app.packageName).toUri()
    launchPicker({ message(t(R.string.ps_couldnt_open_settings)) }) { app.startActivity(intent) }
}

/** Ask only on a user gesture. A permission result belongs to the original car and selection. */
@SuppressLint("MissingPermission")
@Composable
private fun adapterAction(
    onChoice: () -> Unit = {},
    scan: (String) -> Unit = {},
): (AdapterAction) -> Unit {
    val u = LocalUi.current
    val app = u.app
    val car = LocalCar.current.id
    val t = LocalLang.current
    var pending by remember(car) { mutableStateOf<AdapterAction?>(null) }
    var denied by remember(car) { mutableStateOf(false) }
    fun perform(action: AdapterAction) {
        if (u.demo || u.car?.id != car || app.link.value.active) return
        val target = action.endpoint
        if (target == null) scan(action.mode)
        else if (target.valid()) {
            app.adapters.remember(car, target, action.name)
            onChoice()
            u.connect(car, target)
        }
    }
    val enable =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            val action = pending
            pending = null
            if (it.resultCode == android.app.Activity.RESULT_OK && action != null) perform(action)
            else u.message(t(R.string.obd_bt_off))
        }
    fun authorized(action: AdapterAction) {
        if (
            action.mode != "WIFI" &&
                runCatching {
                    app.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled
                }
                    .getOrNull() != true
        ) {
            pending = action
            launchPicker({
                pending = null
                u.settings(Settings.ACTION_BLUETOOTH_SETTINGS)
            }) {
                enable.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            }
        } else perform(action)
    }
    val grant =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            val action = pending
            pending = null
            if (action != null) {
                if (app.missingAccess(action.mode, action.endpoint == null).isEmpty())
                    authorized(action)
                else denied = true
            }
        }
    if (denied)
        AlertDialog(
            onDismissRequest = { denied = false },
            text = { Text(t(R.string.obd_permission_block)) },
            confirmButton = {
                TextButton({
                    denied = false
                    u.settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                }) {
                    Text(t(R.string.obd_access_btn))
                }
            },
            dismissButton = { TextButton({ denied = false }) { Text(t(R.string.ps_cancel)) } },
        )
    return { action ->
        if (pending == null) {
            val missing = app.missingAccess(action.mode, action.endpoint == null)
            if (missing.isEmpty()) authorized(action)
            else {
                pending = action
                grant.launch(missing.toTypedArray())
            }
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
private fun SavedAdapter.displayName(): String {
    val t = LocalLang.current
    if (name.isNotEmpty()) return name
    if (!bluetooth) return t(R.string.obd_wifi_name)
    val app = LocalUi.current.app
    val stage by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    return remember(endpoint, stage, t) {
        runCatching {
            app.getSystemService(BluetoothManager::class.java)
                ?.adapter
                ?.getRemoteDevice(endpoint.address)
                ?.name
        }
            .getOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() } ?: t(R.string.obd_saved_name)
    }
}

@Composable
internal fun AdapterShortcut() {
    val u = LocalUi.current
    val t = LocalLang.current
    val saved by u.app.adapters.saved.collectAsStateWithLifecycle()
    val adapter = saved[LocalCar.current.id]
    if (adapter == null) {
        Secondary(
            t(R.string.ps_connect_adapter),
            Icons.Rounded.BluetoothConnected,
            Modifier.fillMaxWidth(),
            Mint,
        ) {
            u.go(Page.CONNECT)
        }
    } else SavedControl(adapter, compact = true)
}

@Composable
private fun SavedControl(adapter: SavedAdapter, compact: Boolean = false) {
    val u = LocalUi.current
    val t = LocalLang.current
    val id = LocalCar.current.id
    val registry = u.app.adapters
    val paused by registry.paused.collectAsStateWithLifecycle()
    val status by registry.search.collectAsStateWithLifecycle()
    val phase =
        status.takeIf { it.car == id && adapter.canResume && id !in paused }?.phase ?: Search.IDLE
    val active = u.link.active && u.link.car == id
    val action = adapterAction()
    val name = adapter.displayName()
    val text =
        when {
            active && u.link.phase == LinkPhase.READING -> t(R.string.obd_recording)
            active -> phaseText(u.link.phase, t)
            !adapter.canResume -> t(R.string.obd_on_demand)
            id in paused -> t(if (compact) R.string.obd_paused else R.string.obd_stopped)
            phase == Search.SEARCHING -> t(R.string.obd_scanning)
            phase == Search.DISABLED -> t(R.string.obd_bt_off)
            phase == Search.PERMISSION -> t(R.string.obd_access_needed)
            phase == Search.UNPAIRED -> t(R.string.obd_pair_again)
            phase == Search.IGNITION -> t(R.string.obd_ignition)
            phase == Search.WAITING -> t(R.string.obd_no_answer)
            phase == Search.UNSUPPORTED -> t(R.string.obd_refused)
            else -> t(R.string.obd_auto_ready)
        }
    val icon = if (adapter.bluetooth) Icons.Rounded.Bluetooth else Icons.Rounded.Wifi
    val label =
        when {
            active -> R.string.obd_disconnect
            phase == Search.SEARCHING -> R.string.obd_pause
            phase == Search.PERMISSION -> R.string.obd_access
            phase == Search.DISABLED -> R.string.obd_turn_on
            phase == Search.UNPAIRED -> R.string.obd_pair
            phase in setOf(Search.WAITING, Search.IGNITION, Search.UNSUPPORTED) ->
                R.string.obd_reconnect
            else -> if (compact) R.string.obd_connect else R.string.obd_connect_now
        }
    val click: () -> Unit = {
        when {
            active -> ObdService.stop(u.app)
            phase == Search.SEARCHING -> registry.pause(id)
            phase == Search.UNPAIRED -> u.settings(Settings.ACTION_BLUETOOTH_SETTINGS)
            else -> action(AdapterAction(adapter.endpoint.type, adapter.endpoint, name))
        }
    }
    val tint = if (active || phase == Search.SEARCHING) Mint else Blue
    val wideAction = phase in setOf(Search.DISABLED, Search.UNPAIRED)
    Row(
        Modifier.fillMaxWidth()
            .then(
                if (compact)
                    Modifier.clip(SmallRadius)
                        .background(Raised)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                else Modifier
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.weight(1f)
                .then(
                    if (compact) Modifier.clip(SmallRadius).clickable { u.go(Page.CONNECT) }
                    else Modifier
                )
                .heightIn(min = 50.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (phase == Search.SEARCHING && !active)
                CircularProgressIndicator(Modifier.size(22.dp), color = Mint, strokeWidth = 2.dp)
            else Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f)) {
                Txt(name, if (compact) 14 else 17, White, FontWeight.Bold, lines = 1)
                if (!compact)
                    Hint(
                        if (adapter.bluetooth)
                            adapter.endpoint.type + " · " + adapter.endpoint.address
                        else adapter.endpoint.address + ":" + adapter.endpoint.port
                    )
                Txt(
                    text,
                    if (compact) 12 else 14,
                    if (active || phase == Search.SEARCHING) Mint else Muted,
                )
            }
        }
        if (compact) {
            if (!wideAction)
                TextButton(click, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Txt(t(label), 14, Mint, FontWeight.Bold)
                }
            IconButton({ u.go(Page.CONNECT) }) {
                Icon(Icons.Rounded.Settings, t(R.string.obd_adapter), tint = Muted)
            }
        }
    }
    if (compact && wideAction)
        Secondary(t(label), icon, Modifier.fillMaxWidth(), Mint, onClick = click)
    if (!compact) {
        if (active || phase == Search.SEARCHING)
            Secondary(
                t(label),
                Icons.Rounded.Stop,
                Modifier.fillMaxWidth(),
                Coral,
                enabled = u.link.phase != LinkPhase.STOPPING,
                onClick = click,
            )
        else Primary(t(label), icon, onClick = click)
    }
}

@Composable
fun Connect() {
    val u = LocalUi.current
    val car = LocalCar.current
    val t = LocalLang.current
    val prefs = u.app.settings
    val registry = u.app.adapters
    val saved by registry.saved.collectAsStateWithLifecycle()
    val adapter = saved[car.id]
    var changing by rememberSaveable(car.id) { mutableStateOf(false) }
    val other = u.link.active && u.link.car != car.id
    val choosing = (adapter == null || changing) && !u.link.active
    DisposableEffect(choosing, car.id) {
        if (choosing) registry.editing.value = car.id
        onDispose { if (registry.editing.value == car.id) registry.editing.value = null }
    }
    Screen(gap = 13) {
        Caption(car.name, Mint)
        if (other) Hint(t(R.string.obd_busy_other), Coral)
        else if (choosing) {
            if (adapter != null)
                TextButton({
                    changing = false
                    registry.resume(car.id)
                }) {
                    Text(t(R.string.obd_cancel_change))
                }
            PickAdapter(adapter) { changing = false }
        } else if (adapter != null) {
            Tile(gap = 9) {
                SavedControl(adapter)
                if (!u.link.active)
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton({
                            registry.pause(car.id)
                            changing = true
                        }) {
                            Text(t(R.string.obd_change))
                        }
                        TextButton({ registry.forget(car.id) }) {
                            Txt(t(R.string.obd_forget), 14, Muted)
                        }
                    }
            }
        } else if (u.link.active) {
            Secondary(
                t(R.string.obd_disconnect),
                Icons.Rounded.Stop,
                Modifier.fillMaxWidth(),
                Coral,
            ) {
                ObdService.stop(u.app)
            }
        }
        Tile(gap = 4) {
            if (adapter?.bluetooth == true && !choosing) {
                Setting(t(R.string.obd_auto), t(R.string.obd_auto_hint), adapter.automatic) {
                    registry.automatic(car.id, it)
                }
                HorizontalDivider(color = Line)
            }
            if (adapter?.canResume == true && !choosing && !other) {
                RadioSetting(adapter)
                HorizontalDivider(color = Line)
            }
            AutoGpsSetting()
            HorizontalDivider(color = Line)
            val gearKey = "manualSix." + car.id
            var manual by remember(gearKey) { mutableStateOf(prefs.shiftAdvice(car)) }
            Setting(
                t(R.string.enable_shift_advice),
                t(R.string.shift_advice_details),
                manual,
                !u.link.active,
            ) {
                manual = it
                prefs.edit { putBoolean(gearKey, it) }
            }
            HorizontalDivider(color = Line)
            val rpmKey = "rpmHistory." + car.id
            var saveRpm by remember(rpmKey) { mutableStateOf(prefs.getBoolean(rpmKey, false)) }
            Setting(
                t(R.string.ps_save_rpm_to_history),
                t(R.string.ps_rpm_always_updates_live_enable_to_keep),
                saveRpm,
            ) {
                saveRpm = it
                prefs.edit { putBoolean(rpmKey, it) }
            }
        }
        EngineProfile()
        Tile {
            Disc(Icons.Rounded.Visibility, Blue)
            Txt(t(R.string.ps_read_only_connection), 17, White, FontWeight.Bold)
            Hint(t(R.string.ps_park_the_vehicle_and_switch_the_ignition))
        }
    }
}

private val adapterHint =
    Regex(
        "ELM|OBD|VEEPEAK|V.?GATE|V.?LINK|VIECAR|CARISTA|KONNWEI|THINKDIAG|SCAN TOOL",
        RegexOption.IGNORE_CASE,
    )

@SuppressLint("MissingPermission")
@Composable
private fun PickAdapter(previous: SavedAdapter?, onChoice: () -> Unit) {
    val u = LocalUi.current
    val t = LocalLang.current
    val app = u.app
    val car = LocalCar.current.id
    val modes = listOf("BT", "BLE", "WIFI")
    var mode by
        rememberSaveable(car) {
            mutableIntStateOf(modes.indexOf(previous?.endpoint?.type).coerceAtLeast(0))
        }
    val type = modes[mode]
    val bt = remember { app.getSystemService(BluetoothManager::class.java)?.adapter }
    val stage by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    var manual by rememberSaveable(car, mode) { mutableStateOf(false) }
    var showAll by rememberSaveable(car, mode) { mutableStateOf(false) }
    var mac by rememberSaveable(car, mode) { mutableStateOf("") }
    var host by
        rememberSaveable(car) {
            mutableStateOf(
                previous?.endpoint?.takeIf { it.type == "WIFI" }?.address ?: "192.168.0.10"
            )
        }
    var port by
        rememberSaveable(car) { mutableStateOf((previous?.endpoint?.port ?: 35000).toString()) }
    var error by remember(mode) { mutableStateOf("") }
    var scanning by remember { mutableStateOf(false) }
    var scanned by remember(mode) { mutableStateOf(false) }
    val found = remember(mode) { mutableStateMapOf<String, String>() }
    val callback =
        remember(mode) {
            object : ScanCallback() {
                override fun onScanResult(kind: Int, result: ScanResult) {
                    if (!scanning) return
                    try {
                        val d = result.device
                        found[d.address] = d.name ?: result.scanRecord?.deviceName ?: "BLE"
                    } catch (_: SecurityException) {
                        error = t(R.string.ps_bluetooth_permission_needed)
                    }
                }

                override fun onScanFailed(errorCode: Int) {
                    scanning = false
                    error = t(R.string.ps_ble_scan_failed_check_bluetooth) + " (" + errorCode + ")"
                }
            }
        }
    fun stopScan() {
        if (scanning)
            try {
                bt?.bluetoothLeScanner?.stopScan(callback)
            } catch (_: RuntimeException) {
                /* Adapter disabled or permission revoked during the scan. */
            }
        scanning = false
    }
    fun devices(scan: Boolean) {
        stopScan()
        error = ""
        found.clear()
        if (mode == 2 || app.missingAccess(type, true).isNotEmpty()) return
        try {
            if (bt?.isEnabled != true) return
            for (device in bt.bondedDevices) {
                if (
                    mode == 0 && device.type != BluetoothDevice.DEVICE_TYPE_LE ||
                        mode == 1 && device.type != BluetoothDevice.DEVICE_TYPE_CLASSIC
                ) {
                    found[device.address] = device.name.orEmpty().ifBlank { t(R.string.obd_bluez) }
                }
            }
            if (mode == 1 && scan) {
                val scanner = bt.bluetoothLeScanner
                if (scanner == null) error = t(R.string.ps_ble_scanner_unavailable)
                else {
                    scanning = true
                    scanned = true
                    scanner.startScan(callback)
                }
            }
        } catch (_: Exception) {
            stopScan()
            error = t(R.string.ps_check_device_address_and_permissions)
        }
    }
    var refresh by remember { mutableIntStateOf(0) }
    val request =
        adapterAction(onChoice) { requested ->
            if (type == requested) {
                refresh++
                devices(true)
            }
        }
    DisposableEffect(callback) { onDispose { stopScan() } }
    LaunchedEffect(mode, stage) {
        if (stage == Lifecycle.State.RESUMED && !scanning) devices(false)
        else if (stage < Lifecycle.State.STARTED) stopScan()
    }
    LaunchedEffect(scanning) {
        if (scanning) {
            delay(12000)
            stopScan()
        }
    }
    Choose(listOf("Bluetooth", "BLE", "Wi-Fi"), mode) {
        stopScan()
        mode = it
    }
    if (mode == 2) {
        Tile {
            Hint(t(R.string.obd_use_wifi))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Input(host, { host = it }, t(R.string.ps_address), Modifier.weight(1.7f))
                Input(port, { port = it }, t(R.string.ps_port), Modifier.weight(.85f), true)
            }
            Primary(t(R.string.obd_connect), Icons.Rounded.Wifi) {
                val endpoint = Endpoint("WIFI", host.trim(), port.toIntOrNull() ?: 0)
                if (endpoint.valid()) request(AdapterAction(type, endpoint))
                else error = t(R.string.ps_use_the_adapters_private_ipv4_address_and)
            }
            TextButton({ u.settings(Settings.ACTION_WIFI_SETTINGS) }) {
                Text(t(R.string.ps_open_android_settings))
            }
        }
    } else {
        val missing = remember(type, stage, refresh) { app.missingAccess(type, true).isNotEmpty() }
        val disabled =
            remember(type, stage, refresh) {
                !missing && runCatching { bt?.isEnabled }.getOrNull() != true
            }
        Tile(gap = 7) {
            Txt(t(R.string.obd_choose), 17, White, FontWeight.Bold)
            Hint(
                t(
                    if (previous?.bluetooth == true && !previous.automatic)
                        R.string.obd_choose_manual
                    else R.string.obd_first
                )
            )
            when {
                manual -> {
                    Input(
                        mac,
                        { mac = it.uppercase().take(17) },
                        t(R.string.ps_adapter_address),
                        hint = "AA:BB:CC:DD:EE:FF",
                    )
                    Primary(t(R.string.obd_connect), Icons.Rounded.Bluetooth) {
                        val target = Endpoint(type, mac.trim().uppercase())
                        if (target.valid()) request(AdapterAction(type, target))
                        else error = t(R.string.ps_check_device_address_and_permissions)
                    }
                }
                missing || disabled -> {
                    Primary(
                        t(if (missing) R.string.obd_access_pick else R.string.obd_turn_on),
                        Icons.Rounded.Bluetooth,
                    ) {
                        request(AdapterAction(type))
                    }
                }
                else -> {
                    if (mode == 1) {
                        Secondary(
                            t(if (scanning) R.string.ps_stop_scan else R.string.ps_scan_nearby),
                            Icons.AutoMirrored.Rounded.BluetoothSearching,
                            Modifier.fillMaxWidth(),
                            Mint,
                        ) {
                            if (scanning) stopScan() else request(AdapterAction(type))
                        }
                        if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    val devices =
                        found
                            .toList()
                            .sortedWith(
                                compareBy(
                                    { !adapterHint.containsMatchIn(it.second) },
                                    { it.second.lowercase() },
                                    { it.first },
                                )
                            )
                    if (devices.isNotEmpty()) {
                        if (mode == 0) Caption(t(R.string.ps_paired_devices))
                        (if (showAll) devices else devices.take(3)).forEach { (address, name) ->
                            key(address) {
                                ActionRow(
                                    name,
                                    address,
                                    Icons.Rounded.Bluetooth,
                                    if (adapterHint.containsMatchIn(name)) Mint else Blue,
                                ) {
                                    stopScan()
                                    request(AdapterAction(type, Endpoint(type, address), name))
                                }
                            }
                        }
                        if (devices.size > 3)
                            TextButton({ showAll = !showAll }) {
                                Text(
                                    if (showAll) t(R.string.obd_hide_paired)
                                    else t(R.string.obd_more_paired, devices.size)
                                )
                            }
                    } else if (mode == 0) Hint(t(R.string.obd_no_match))
                    else if (scanned && !scanning && error.isBlank()) Hint(t(R.string.obd_no_ble))
                }
            }
            if (!manual)
                TextButton({ u.settings(Settings.ACTION_BLUETOOTH_SETTINGS) }) {
                    Text(t(R.string.obd_pair))
                }
            TextButton({
                stopScan()
                manual = !manual
                error = ""
            }) {
                Txt(t(if (manual) R.string.obd_use_list else R.string.obd_enter_mac), 14, Muted)
            }
        }
    }
    if (error.isNotBlank()) Hint(error, Coral)
}
