package io.github.panizzutti.pitstop.obd

import android.app.*
import android.content.*
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import io.github.panizzutti.pitstop.*
import io.github.panizzutti.pitstop.data.*
import java.net.SocketTimeoutException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*

enum class LinkPhase {
    IDLE,
    CONNECTING,
    READING,
    STOPPING,
    DONE,
    NO_CAR,
    UNSUPPORTED,
    TIMEOUT,
    FAILED,
    STORAGE,
}

data class Link(
    val phase: LinkPhase = LinkPhase.IDLE,
    val car: String = "",
    val drive: Drive? = null,
    val live: Reading? = null,
) {
    val active: Boolean
        get() = phase in listOf(LinkPhase.CONNECTING, LinkPhase.READING, LinkPhase.STOPPING)
}

class ObdService : Service() {
    private val app
        get() = application as GarageApp

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var channel: ElmChannel? = null
    private var job: Job? = null
    @Volatile private var stopping = false

    override fun onBind(intent: Intent?): IBinder? = null

    @OptIn(DelicateCoroutinesApi::class)
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") {
            if (job?.isActive == true) {
                stopping = true
                app.link.value = app.link.value.copy(phase = LinkPhase.STOPPING)
                scope.launch { channel?.close() }
                job?.cancel()
            } else stopSelf()
            return START_NOT_STICKY
        }
        if (job?.isActive == true || intent == null) return START_NOT_STICKY
        val car = intent.getStringExtra("car").orEmpty()
        if (app.store.state.value.book.vehicles.none { it.id == car }) {
            stopSelf()
            return START_NOT_STICKY
        }
        val mode = intent.getStringExtra("type").orEmpty()
        val target =
            Endpoint(
                mode,
                intent.getStringExtra("address").orEmpty(),
                intent.getIntExtra("port", 35000),
            )
        try {
            startForeground(61, notification())
        } catch (_: Exception) {
            app.link.value = Link(LinkPhase.FAILED, car)
            stopSelf()
            return START_NOT_STICKY
        }
        stopping = false
        app.link.value = Link(LinkPhase.CONNECTING, car)
        job =
            scope.launch(start = CoroutineStart.ATOMIC) {
                var drive: Drive? = null
                var latest: Reading? = null
                var outcome = LinkPhase.DONE
                val cpu =
                    getSystemService(PowerManager::class.java)
                        .newWakeLock(
                            PowerManager.PARTIAL_WAKE_LOCK,
                            "PitStop:obd",
                        )
                        .apply { setReferenceCounted(false) }
                val watchdog = Executors.newSingleThreadScheduledExecutor()
                val timeout = watchdog.schedule({ channel?.close() }, 48, TimeUnit.SECONDS)
                try {
                    ensureActive()
                    val wire = transport(this@ObdService, target)
                    channel = wire
                    ensureActive()
                    val elm = ElmSession(wire, app.settings.getBoolean("grandland.$car", false))
                    val integration = TripIntegrator()
                    elm.initialize()
                    timeout.cancel(false)
                    var empty = 0
                    var nextWake = 0L
                    while (isActive && !stopping) {
                        // Only while connected. The timeout also bounds a stalled reader.
                        val now = SystemClock.elapsedRealtime()
                        if (now >= nextWake || !cpu.isHeld) {
                            cpu.acquire(10 * 60_000L)
                            nextWake = now + 8 * 60_000L
                        }
                        val observation = elm.read()
                        if (!observation.hasValues()) {
                            if (++empty >= 3) throw NoVehicle()
                            delay(1000)
                            continue
                        }
                        empty = 0
                        val point = integration.record(observation)
                        latest = point
                        val prev = drive
                        if (prev == null || point.at - prev.end >= 15_000) {
                            val next =
                                if (prev == null || prev.samples.size >= 1024)
                                    Drive(
                                        car = car,
                                        source = mode,
                                        samples = listOfNotNull(prev?.samples?.lastOrNull(), point),
                                        codes = elm.dtcs,
                                    )
                                else prev.copy(samples = prev.samples + point)
                            try {
                                app.store.edit { it.copy(drives = it.drives.upsert(next)) }
                                drive = next
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                outcome = LinkPhase.STORAGE
                                break
                            }
                        }
                        if (!stopping) app.link.value = Link(LinkPhase.READING, car, drive, point)
                        delay(1000)
                    }
                } catch (_: CancellationException) {
                    outcome = LinkPhase.DONE
                } catch (_: SocketTimeoutException) {
                    outcome = LinkPhase.TIMEOUT
                } catch (_: NoVehicle) {
                    outcome = LinkPhase.NO_CAR
                } catch (_: UnsupportedAdapter) {
                    outcome = LinkPhase.UNSUPPORTED
                } catch (_: Exception) {
                    outcome = LinkPhase.FAILED
                } finally {
                    withContext(NonCancellable) {
                        watchdog.shutdownNow()
                        if (cpu.isHeld) cpu.release()
                        channel?.close()
                        channel = null
                        if (stopping) outcome = LinkPhase.DONE
                        val prev = drive
                        val last = latest
                        if (prev != null && last != null && last.at > prev.end) {
                            val next = prev.copy(samples = prev.samples + last)
                            try {
                                app.store.edit { it.copy(drives = it.drives.upsert(next)) }
                                drive = next
                            } catch (_: Exception) {
                                outcome = LinkPhase.STORAGE
                            }
                        }
                        withContext(Dispatchers.Main.immediate) {
                            app.link.value = Link(outcome, car, drive)
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            stopSelf()
                        }
                    }
                }
            }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                "obd",
                getString(R.string.obd_channel),
                NotificationManager.IMPORTANCE_LOW,
            )
        )
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val stop =
            PendingIntent.getService(
                this,
                1,
                Intent(this, ObdService::class.java).setAction("STOP"),
                flags,
            )
        val show =
            PendingIntent.getActivity(
                this,
                2,
                Intent(this, MainActivity::class.java).setAction("OBD"),
                flags,
            )
        return Notification.Builder(this, "obd")
            .setSmallIcon(R.drawable.ic_obd)
            .setContentTitle(getString(R.string.obd_notification))
            .setContentText(getString(R.string.obd_description))
            .setContentIntent(show)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.stop), stop).build())
            .build()
    }

    override fun onDestroy() {
        stopping = true
        channel?.close()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        fun start(app: GarageApp, car: String, e: Endpoint) {
            val command =
                Intent(app, ObdService::class.java)
                    .putExtra("type", e.type)
                    .putExtra("address", e.address)
                    .putExtra("port", e.port)
                    .putExtra("car", car)
            runCatching { app.startForegroundService(command) }
                .onFailure { app.link.value = Link(LinkPhase.FAILED, car) }
        }

        fun stop(context: Context) {
            context.startService(Intent(context, ObdService::class.java).setAction("STOP"))
        }
    }
}
