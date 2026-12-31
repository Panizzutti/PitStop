package io.github.panizzutti.pitstop.ui

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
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
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.core.content.edit
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.stops.*
import java.time.*
import kotlin.math.*
import kotlinx.coroutines.*

@SuppressLint("MissingPermission")
@Composable
fun Connect() {
    val u = LocalUi.current
    val car = LocalCar.current
    val t = LocalLang.current
    val app = u.app
    val prefs = app.settings
    val bluetooth = remember { app.getSystemService(BluetoothManager::class.java)?.adapter }
    val modes = listOf("BT", "BLE", "WIFI")
    var mode by rememberSaveable { mutableIntStateOf(prefs.getInt("mode", 0)) }
    var host by rememberSaveable { mutableStateOf(prefs.getString("ip", "192.168.0.10").orEmpty()) }
    var port by rememberSaveable { mutableStateOf(prefs.getString("port", "35000").orEmpty()) }
    var address by rememberSaveable { mutableStateOf(prefs.getString("bt", "").orEmpty()) }
    var error by rememberSaveable { mutableStateOf("") }
    var scanning by remember { mutableStateOf(false) }
    var connectAfter by remember { mutableStateOf(false) }
    val found = remember { mutableStateMapOf<String, String>() }
    val callback = remember {
        object : ScanCallback() {
            override fun onScanResult(type: Int, result: ScanResult) {
                val d = result.device
                try {
                    found[d.address] = d.name ?: result.scanRecord?.deviceName ?: "BLE"
                } catch (_: SecurityException) {
                    scanning = false
                    error = t(R.string.ps_bluetooth_permission_needed)
                }
            }

            override fun onScanFailed(errorCode: Int) {
                scanning = false
                error = t(R.string.ps_ble_scan_failed_check_bluetooth) + " ($errorCode)"
            }
        }
    }

    fun stopScan() {
        if (scanning)
            try {
                bluetooth?.bluetoothLeScanner?.stopScan(callback)
            } catch (_: SecurityException) {
                /* Bluetooth permission revoked while scanning. */
            }
        scanning = false
    }
    DisposableEffect(Unit) { onDispose { stopScan() } }
    LaunchedEffect(scanning) {
        if (scanning) {
            delay(12000)
            stopScan()
        }
    }
    fun needed(connect: Boolean) = buildList {
        if (mode == 2) {
            if (Build.VERSION.SDK_INT >= 37) add(Manifest.permission.ACCESS_LOCAL_NETWORK)
        } else if (Build.VERSION.SDK_INT >= 31) {
            add(Manifest.permission.BLUETOOTH_CONNECT)
            if (mode == 1 && !connect) add(Manifest.permission.BLUETOOTH_SCAN)
        } else if (mode == 1 && !connect) add(Manifest.permission.ACCESS_FINE_LOCATION)
        if (connect && Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }

    fun perform(connect: Boolean) {
        error = ""
        stopScan()
        if (mode != 2 && bluetooth?.isEnabled != true) {
            error = t(R.string.ps_turn_on_bluetooth_in_android_settings)
            return
        }
        try {
            if (!connect) {
                found.clear()
                bluetooth
                    ?.bondedDevices
                    ?.sortedBy { it.name }
                    ?.forEach { d ->
                        if (
                            mode == 1 && d.type != BluetoothDevice.DEVICE_TYPE_CLASSIC ||
                                mode == 0 && d.type != BluetoothDevice.DEVICE_TYPE_LE
                        )
                            found[d.address] = d.name ?: "ELM327"
                    }
                if (mode == 1) {
                    val scanner = bluetooth?.bluetoothLeScanner
                    if (scanner == null) error = t(R.string.ps_ble_scanner_unavailable)
                    else {
                        scanner.startScan(callback)
                        scanning = true
                    }
                } else if (found.isEmpty()) error = t(R.string.ps_pair_the_adapter_in_android_first)
            } else {
                val endpoint =
                    if (mode == 2) {
                        privateAddress(host.trim())
                        val tcp = port.toInt()
                        require(tcp in 1..65535)
                        Endpoint("WIFI", host.trim(), tcp)
                    } else {
                        val mac = address.trim().uppercase()
                        require(BluetoothAdapter.checkBluetoothAddress(mac))
                        Endpoint(modes[mode], mac)
                    }
                prefs.edit {
                    putInt("mode", mode)
                    putString("ip", host)
                    putString("port", port)
                    putString("bt", address)
                }
                u.connect(car.id, endpoint)
            }
        } catch (_: Exception) {
            error =
                if (mode == 2) t(R.string.ps_use_the_adapters_private_ipv4_address_and)
                else t(R.string.ps_check_device_address_and_permissions)
        }
    }
    val grant =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (
                needed(connectAfter).all { perm ->
                    app.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED
                }
            )
                perform(connectAfter)
            else error = t(R.string.ps_grant_nearby_device_and_notification_access_to)
        }
    fun request(connect: Boolean) {
        val missing =
            needed(connect).filter {
                app.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
            }
        if (missing.isEmpty()) perform(connect)
        else {
            connectAfter = connect
            grant.launch(missing.toTypedArray())
        }
    }

    Screen {
        Caption(car.name, Mint)
        Choose(listOf("Bluetooth", "BLE", "Wi-Fi"), mode) {
            stopScan()
            mode = it
            found.clear()
            address = ""
            error = ""
        }
        if (mode == 2) {
            Hint(t(R.string.ps_join_the_adapters_wi_fi_in_android))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Input(host, { host = it }, t(R.string.ps_address), Modifier.weight(1.7f))
                Input(port, { port = it }, t(R.string.ps_port), Modifier.weight(.85f), true)
            }
        } else {
            Hint(
                if (mode == 0) t(R.string.ps_pair_a_classic_elm327_in_androids_bluetooth)
                else t(R.string.ps_scan_for_ble_adapters_with_a_serial)
            )
            Secondary(
                if (scanning) t(R.string.ps_stop_scan)
                else if (mode == 0) t(R.string.ps_paired_devices) else t(R.string.ps_scan_nearby),
                Icons.AutoMirrored.Rounded.BluetoothSearching,
                Modifier.fillMaxWidth(),
                Mint,
            ) {
                if (scanning) stopScan() else request(false)
            }
            if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (found.isNotEmpty())
                Tile(padding = 12, gap = 2) {
                    found.toList().take(40).forEach { (mac, name) ->
                        ActionRow(
                            name,
                            mac,
                            if (address == mac) Icons.Rounded.CheckCircle
                            else Icons.Rounded.Bluetooth,
                            if (address == mac) Mint else Muted,
                        ) {
                            address = mac
                            stopScan()
                        }
                    }
                }
            Input(
                address,
                { address = it.uppercase().take(17) },
                t(R.string.ps_adapter_address),
                hint = "AA:BB:CC:DD:EE:FF",
            )
        }
        TextButton({
            val action =
                if (mode == 2) Settings.ACTION_WIFI_SETTINGS else Settings.ACTION_BLUETOOTH_SETTINGS
            try {
                app.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {
                error = t(R.string.ps_couldnt_open_settings)
            }
        }) {
            Text(t(R.string.ps_open_android_settings))
        }
        Tile(gap = 4) {
            AutoGpsSetting()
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
            Txt(
                t(R.string.ps_read_only_connection),
                17,
                White,
                FontWeight.Bold,
            )
            Hint(t(R.string.ps_park_the_vehicle_and_switch_the_ignition))
        }
        if (error.isNotBlank()) Hint(error, Coral)
        Primary(
            t(R.string.ps_connect_and_record),
            Icons.Rounded.Sensors,
            enabled = !u.link.active,
        ) {
            request(true)
        }
    }
}
