@file:Suppress("DEPRECATION")

package io.github.panizzutti.pitstop.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.*
import android.companion.*
import android.content.*
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.obd.*
import kotlinx.coroutines.*

@Composable
internal fun RadioSetting(
    adapter: SavedAdapter,
    open: Boolean = false,
    onDismiss: () -> Unit = {},
) {
    val u = LocalUi.current
    val t = LocalLang.current
    val app = u.app
    val id = LocalCar.current.id
    var choose by rememberSaveable(id) { mutableStateOf(false) }
    val radio = adapter.radio
    val stage by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val allowed = remember(stage, radio) { radio != null && app.associationFor(radio.address) }
    ActionRow(
        t(R.string.radio_title),
        when {
            radio == null -> t(R.string.radio_prompt)
            !allowed -> t(R.string.radio_missing)
            else -> t(R.string.radio_saved, radio.name)
        },
        Icons.Rounded.DirectionsCar,
        if (allowed) Mint else Blue,
    ) {
        choose = true
    }
    if (open || choose)
        PickCarRadio(adapter) {
            choose = false
            onDismiss()
        }
}

@Composable
internal fun RadioGps() {
    val u = LocalUi.current
    val app = u.app
    val t = LocalLang.current
    if (Build.VERSION.SDK_INT < 29) return
    val stage by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    var refresh by remember { mutableIntStateOf(0) }
    val allowed = remember(stage, refresh) { app.canStartGpsInBackground() }
    val request =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }
    if (allowed) Hint(t(R.string.radio_gps_ok), Mint)
    else {
        Txt(t(R.string.radio_gps), 14, White, FontWeight.Bold)
        Hint(t(R.string.radio_gps_body))
        TextButton({
            if (Build.VERSION.SDK_INT == 29)
                request.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            else
                launchPicker({ u.message(t(R.string.ps_couldnt_open_settings)) }) {
                    app.startActivity(
                        Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                ("package:" + app.packageName).toUri(),
                            )
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
        }) {
            Text(t(R.string.radio_gps_allow))
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
internal fun PickCarRadio(adapter: SavedAdapter, close: () -> Unit) {
    val u = LocalUi.current
    val t = LocalLang.current
    val app = u.app
    val car = LocalCar.current.id
    val scope = rememberCoroutineScope()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val currentClose by rememberUpdatedState(close)
    var address by rememberSaveable(car) { mutableStateOf("") }
    var name by rememberSaveable(car) { mutableStateOf("") }
    var error by rememberSaveable(car) { mutableIntStateOf(0) }
    var refresh by remember { mutableIntStateOf(0) }
    var waitingForSystem by rememberSaveable(car) { mutableStateOf(false) }
    val bt = remember { app.getSystemService(BluetoothManager::class.java)?.adapter }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            refresh++
            if (app.missingAccess("BT").isNotEmpty()) error = R.string.obd_permission_block
        }
    val missing = remember(lifecycle, refresh) { app.missingAccess("BT") }
    val radios =
        remember(lifecycle, refresh, adapter) {
            if (missing.isNotEmpty()) emptyList()
            else
                runCatching {
                        bt?.bondedDevices
                            .orEmpty()
                            .filter {
                                it.address != adapter.endpoint.address &&
                                    it.type != BluetoothDevice.DEVICE_TYPE_LE
                            }
                            .sortedWith(
                                compareBy(
                                    {
                                        it.bluetoothClass?.deviceClass !=
                                            BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO
                                    },
                                    {
                                        it.bluetoothClass?.majorDeviceClass !=
                                            BluetoothClass.Device.Major.AUDIO_VIDEO
                                    },
                                    { it.name.orEmpty().lowercase() },
                                )
                            )
                            .map {
                                CarRadio(
                                    it.address,
                                    it.name?.takeIf { it.isNotBlank() }?.take(64)
                                        ?: t(R.string.obd_bluez),
                                )
                            }
                    }
                    .getOrDefault(emptyList())
        }
    fun complete(ok: Boolean) {
        waitingForSystem = false
        val target = address
        address = ""
        if (!ok || target.isBlank() || !app.associationFor(target)) {
            error = R.string.radio_retry
            return
        }
        if (
            u.demo ||
                u.car?.id != car ||
                app.adapters.saved.value[car]?.endpoint != adapter.endpoint
        )
            return
        if (app.adapters.bindRadio(car, CarRadio(target, name))) currentClose()
        else error = R.string.radio_busy
    }
    val consent =
        rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
            complete(it.resultCode == Activity.RESULT_OK)
        }
    fun choose(device: CarRadio) {
        if (address.isNotEmpty()) return
        if (
            app.adapters.saved.value.any { (id, value) ->
                id != car && value.radio?.address == device.address
            }
        ) {
            error = R.string.radio_busy
            return
        }
        address = device.address
        name = device.name
        error = 0
        if (app.associationFor(address)) {
            complete(true)
            return
        }
        try {
            val request =
                AssociationRequest.Builder()
                    .addDeviceFilter(
                        BluetoothDeviceFilter.Builder().setAddress(device.address).build()
                    )
                    .setSingleDevice(true)
                    .build()
            val manager = checkNotNull(app.getSystemService(CompanionDeviceManager::class.java))
            manager.associate(
                request,
                object : CompanionDeviceManager.Callback() {
                    @Deprecated("Required for compatibility with Android 12 and earlier.")
                    override fun onDeviceFound(chooserLauncher: IntentSender) {
                        scope.launch {
                            if (address != device.address || waitingForSystem) return@launch
                            waitingForSystem = true
                            try {
                                consent.launch(IntentSenderRequest.Builder(chooserLauncher).build())
                            } catch (_: Exception) {
                                complete(false)
                            }
                        }
                    }

                    override fun onFailure(reason: CharSequence?) {
                        scope.launch { if (address == device.address) complete(false) }
                    }
                },
                null,
            )
        } catch (_: Exception) {
            complete(false)
        }
    }
    LaunchedEffect(address, waitingForSystem) {
        if (address.isNotEmpty() && !waitingForSystem) {
            delay(45_000)
            complete(false)
        }
    }
    AlertDialog(
        containerColor = Panel,
        onDismissRequest = close,
        title = { Txt(t(R.string.radio_stereo), 21, White, FontWeight.ExtraBold) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Hint(t(R.string.radio_select))
                when {
                    address.isNotBlank() -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth(), color = Mint)
                        Txt(t(R.string.radio_wait), 15, Mint, FontWeight.Bold)
                        Hint(t(R.string.radio_auth))
                    }
                    missing.isNotEmpty() && error == 0 ->
                        Primary(t(R.string.obd_access_pick), Icons.Rounded.Bluetooth) {
                            permission.launch(missing.toTypedArray())
                        }
                    else -> {
                        if (radios.isEmpty() && missing.isEmpty()) Hint(t(R.string.radio_empty))
                        radios.forEach { device ->
                            val chosen = adapter.radio?.address == device.address
                            ActionRow(
                                device.name,
                                device.address,
                                if (chosen) Icons.Rounded.CheckCircle
                                else Icons.Rounded.DirectionsCar,
                                if (chosen) Mint else Blue,
                            ) {
                                choose(device)
                            }
                        }
                        if (error != 0) Hint(t(error), Coral)
                        if (radios.isNotEmpty() && error == 0) Hint(t(R.string.radio_help))
                        TextButton({
                            launchPicker({ error = R.string.ps_couldnt_open_settings }) {
                                val intent =
                                    if (missing.isEmpty())
                                        Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                                    else
                                        Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            ("package:" + app.packageName).toUri(),
                                        )
                                app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        }) {
                            Text(
                                t(
                                    if (missing.isEmpty()) R.string.obd_pair
                                    else R.string.obd_access_btn
                                )
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text(t(R.string.ps_cancel)) } },
        dismissButton = {
            if (adapter.radio != null)
                TextButton({
                    app.adapters.bindRadio(car, null)
                    close()
                }) {
                    Txt(t(R.string.radio_remove), 14, Coral)
                }
        },
    )
}
