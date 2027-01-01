@file:Suppress("DEPRECATION")

package io.github.panizzutti.pitstop.obd

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.bluetooth.BluetoothDevice
import android.companion.CompanionDeviceManager
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import io.github.panizzutti.pitstop.GarageApp
import io.github.panizzutti.pitstop.MainActivity
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.i18n.appText
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal fun Context.canStartGpsInBackground() =
    Build.VERSION.SDK_INT < 29 ||
        checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

/** Only the head unit gets a companion association. Never unpair it from Android. */
internal fun Context.associationFor(address: String): Boolean {
    if (Build.VERSION.SDK_INT < 31) return true
    return runCatching {
            getSystemService(CompanionDeviceManager::class.java)?.associations?.any {
                it.equals(address, true)
            } == true
        }
        .getOrDefault(false)
}

internal fun Context.releaseRadio(address: String) {
    if (Build.VERSION.SDK_INT < 31) return
    try {
        getSystemService(CompanionDeviceManager::class.java)?.disassociate(address)
    } catch (_: RuntimeException) {
        /* Already removed by Android or revoked by the user. */
    }
}

/** Android sends protected ACL broadcasts. Ignore audio devices which the owner did not select. */
class RadioReceiver : BroadcastReceiver() {
    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (
            action != BluetoothDevice.ACTION_ACL_CONNECTED &&
                action != BluetoothDevice.ACTION_ACL_DISCONNECTED
        )
            return
        val app = context.applicationContext as? GarageApp ?: return
        val device =
            if (Build.VERSION.SDK_INT >= 33)
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            else intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
        if (device == null) return
        val address = device.address
        val id = app.adapters.match(address) ?: return
        if (action == BluetoothDevice.ACTION_ACL_DISCONNECTED) {
            if (app.adapters.starting.value == id) app.adapters.starting.value = null
            return
        }
        if (app.link.value.active || app.adapters.starting.value != null) return
        val adapter = app.adapters.saved.value[id] ?: return
        if (
            app.automaticAccess(adapter) != Search.IDLE ||
                runCatching { device.bondState }.getOrNull() != BluetoothDevice.BOND_BONDED
        )
            return
        if (!app.associationFor(address)) {
            promptOpen(app)
            return
        }
        app.adapters.resume(id)
        if (!app.adapters.eligible(id, adapter)) return
        app.adapters.starting.value = id
        try {
            checkNotNull(
                app.startForegroundService(
                    Intent(app, RadioStartService::class.java).putExtra("car", id)
                )
            )
        } catch (_: Exception) {
            app.adapters.starting.value = null
            promptOpen(app)
        }
    }
}

private fun GarageApp.radioNotification(waiting: Boolean): Notification {
    val channel = "radio"
    getSystemService(NotificationManager::class.java)
        .createNotificationChannel(
            NotificationChannel(
                channel,
                appText(R.string.obd_channel),
                NotificationManager.IMPORTANCE_LOW,
            )
        )
    val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    val show = PendingIntent.getActivity(this, 41, Intent(this, MainActivity::class.java), flags)
    return Notification.Builder(this, channel)
        .setSmallIcon(R.drawable.ic_obd)
        .setContentTitle(appText(R.string.radio_detected))
        .setContentText(appText(if (waiting) R.string.radio_search else R.string.radio_reopen))
        .setContentIntent(show)
        .setOnlyAlertOnce(true)
        .setOngoing(waiting)
        .setAutoCancel(!waiting)
        .setTimeoutAfter(120_000L)
        .apply {
            if (waiting) {
                val cancel =
                    PendingIntent.getService(
                        this@radioNotification,
                        42,
                        Intent(this@radioNotification, RadioStartService::class.java)
                            .setAction("STOP"),
                        flags,
                    )
                addAction(Notification.Action.Builder(null, appText(R.string.stop), cancel).build())
            }
        }
        .build()
}

@SuppressLint("MissingPermission")
private fun promptOpen(app: GarageApp) {
    try {
        app.getSystemService(NotificationManager::class.java)
            .notify(65, app.radioNotification(false))
    } catch (_: SecurityException) {
        /* User revoked notifications. */
    }
}

/**
 * A short-lived connected-device service bridges cold startup and the first ECU response. It hands
 * the same live transport to ObdService. No polling service runs between journeys.
 */
class RadioStartService : Service() {
    private val app
        get() = application as GarageApp

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var car = ""
    private var running: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") {
            app.adapters.pause(car)
            running?.cancel()
            stopSelf()
            return START_NOT_STICKY
        }
        if (running?.isActive == true) return START_NOT_STICKY
        car = intent?.getStringExtra("car").orEmpty()
        try {
            startForeground(64, app.radioNotification(true))
        } catch (_: Exception) {
            if (app.adapters.starting.value == car) app.adapters.starting.value = null
            promptOpen(app)
            stopSelf()
            return START_NOT_STICKY
        }
        running = scope.launch {
            val registry = app.adapters
            try {
                val target = registry.saved.value[car] ?: return@launch
                fun eligible(): Boolean {
                    val store = app.store.state.value
                    val trip = app.gps.value
                    return registry.starting.value == car &&
                        registry.eligible(car, target) &&
                        !app.link.value.active &&
                        !trip.awaitingForeground &&
                        (trip.car.isBlank() || trip.car == car) &&
                        store.ready &&
                        !store.failed &&
                        store.book.vehicles.any { it.id == car } &&
                        target.radio != null
                }
                withTimeoutOrNull(90_000L) {
                    app.store.state.first { it.ready || it.failed }
                    if (!eligible()) return@withTimeoutOrNull
                    val stop = launch {
                        combine(
                                registry.starting,
                                registry.saved,
                                registry.paused,
                                registry.editing,
                                app.link,
                            ) { _, _, _, _, _ ->
                                eligible()
                            }
                            .first { !it }
                        this@withTimeoutOrNull.cancel()
                    }
                    try {
                        registry.search(
                            car,
                            target,
                            { app.automaticAccess(target) },
                            { transport(app, target.endpoint) },
                            { app.settings.elmSession(car, it) },
                        ) { prepared ->
                            if (!eligible() || app.automaticAccess(target) != Search.IDLE) false
                            else {
                                app.store.select(car)
                                ObdService.start(
                                    app,
                                    car,
                                    target.endpoint,
                                    prepared,
                                    fromRadio = true,
                                )
                            }
                        }
                    } finally {
                        stop.cancel()
                    }
                }
            } finally {
                if (registry.starting.value == car) registry.starting.value = null
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
