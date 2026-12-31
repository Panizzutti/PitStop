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
                    error = t("Bluetooth permission needed.", "Serve il permesso Bluetooth.")
                }
            }

            override fun onScanFailed(errorCode: Int) {
                scanning = false
                error =
                    t(
                        "BLE scan failed. Check Bluetooth.",
                        "Ricerca BLE non riuscita. Controlla il Bluetooth.",
                    ) + " ($errorCode)"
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
            error =
                t(
                    "Turn on Bluetooth in Android settings.",
                    "Attiva il Bluetooth nelle impostazioni di Android.",
                )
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
                    if (scanner == null)
                        error = t("BLE scanner unavailable", "Scanner BLE non disponibile")
                    else {
                        scanner.startScan(callback)
                        scanning = true
                    }
                } else if (found.isEmpty())
                    error =
                        t(
                            "Pair the adapter in Android first.",
                            "Associa prima l’adattatore nelle impostazioni Android.",
                        )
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
                if (mode == 2)
                    t(
                        "Use the adapter’s private IPv4 address and TCP port.",
                        "Usa l’indirizzo IPv4 privato e la porta TCP dell’adattatore.",
                    )
                else t("Check device address and permissions.", "Controlla indirizzo e permessi.")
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
            else
                error =
                    t(
                        "Grant nearby device and notification access to continue.",
                        "Consenti i permessi richiesti per dispositivi e notifiche.",
                    )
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
            Hint(
                t(
                    "Join the adapter’s Wi-Fi in Android, then use its local address.",
                    "Collegati al Wi-Fi dell’adattatore in Android e inserisci il suo indirizzo locale.",
                )
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Input(host, { host = it }, t("Address", "Indirizzo"), Modifier.weight(1.7f))
                Input(port, { port = it }, t("Port", "Porta"), Modifier.weight(.85f), true)
            }
        } else {
            Hint(
                if (mode == 0)
                    t(
                        "Pair a classic ELM327 in Android’s Bluetooth settings first. Choose it from paired devices.",
                        "Associa prima l’ELM327 classico nelle impostazioni Bluetooth di Android, poi selezionalo.",
                    )
                else
                    t(
                        "Scan for BLE adapters with a serial GATT service. Older versions of Android require location for discovery.",
                        "Cerca adattatori BLE con servizio seriale GATT. Su Android meno recente la ricerca richiede la posizione.",
                    )
            )
            Secondary(
                if (scanning) t("Stop scan", "Ferma ricerca")
                else if (mode == 0) t("Paired devices", "Dispositivi associati")
                else t("Scan nearby", "Cerca nelle vicinanze"),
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
                t("Adapter address", "Indirizzo adattatore"),
                hint = "AA:BB:CC:DD:EE:FF",
            )
        }
        TextButton({
            val action =
                if (mode == 2) Settings.ACTION_WIFI_SETTINGS else Settings.ACTION_BLUETOOTH_SETTINGS
            try {
                app.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {
                error = t("Couldn’t open settings.", "Impossibile aprire le impostazioni.")
            }
        }) {
            Text(t("Open Android settings", "Apri impostazioni Android"))
        }
        Tile(gap = 4) {
            AutoGpsSetting()
            HorizontalDivider(color = Line)
            val rpmKey = "rpmHistory." + car.id
            var saveRpm by remember(rpmKey) { mutableStateOf(prefs.getBoolean(rpmKey, false)) }
            Setting(
                t("Save RPM to history", "Salva i giri nello storico"),
                t(
                    "RPM always updates live. Enable to keep a sample every 15 seconds too.",
                    "I giri si aggiornano sempre in diretta. Attiva per salvarli anche ogni 15 secondi.",
                ),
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
                t("Read-only connection", "Connessione in sola lettura"),
                17,
                White,
                FontWeight.Bold,
            )
            Hint(
                t(
                    "Park the vehicle and switch the ignition on. PitStop refreshes speed and RPM as the adapter responds. History is saved every 15 seconds, even with the screen off. Stop from the notification or OBD tab.",
                    "A veicolo fermo accendi il quadro. Velocità e giri si aggiornano alla risposta dell’adattatore. Lo storico si salva ogni 15 secondi anche a schermo spento. Per terminare usa la notifica o la scheda OBD.",
                )
            )
        }
        if (error.isNotBlank()) Hint(error, Coral)
        Primary(
            t("Connect and record", "Collega e registra"),
            Icons.Rounded.Sensors,
            enabled = !u.link.active,
        ) {
            request(true)
        }
    }
}
