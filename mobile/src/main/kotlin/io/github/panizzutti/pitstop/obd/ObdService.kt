package io.github.panizzutti.pitstop.obd

import android.app.*
import android.content.*
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import io.github.panizzutti.pitstop.*
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.i18n.appText
import io.github.panizzutti.pitstop.journal.Mark
import io.github.panizzutti.pitstop.stops.TripService
import java.net.SocketTimeoutException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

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
    val session: String = "",
    val profile: ProfileReport = ProfileReport(),
    val litersWithoutDistance: Double = 0.0,
    val awaitingForeground: Boolean = false,
    val startedAt: Long? = null,
    val gear: GearHint? = null,
) {
    fun fresh(now: Long): Reading? = live?.takeIf {
        phase == LinkPhase.READING && now - it.at in 0L..4_000L
    }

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
        if (intent?.action == "MARK") {
            val link = app.link.value
            val result =
                if (link.phase == LinkPhase.READING)
                    app.journal.moments.mark(link.car, link.session, System.currentTimeMillis())
                else Mark.NO_SIGNAL
            if (job?.isActive != true) stopSelf()
            else
                android.widget.Toast.makeText(
                        this,
                        appText(
                            when (result) {
                                Mark.OK -> R.string.j_marked
                                Mark.RECENT -> R.string.j_recent
                                Mark.NO_SIGNAL -> R.string.j_no_obd
                            }
                        ),
                        android.widget.Toast.LENGTH_SHORT,
                    )
                    .show()
            return START_NOT_STICKY
        }
        if (intent?.action == "STOP") {
            app.adapters.pause(app.link.value.car)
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
        val session = intent.getStringExtra("session").orEmpty()
        val prepared = app.adapters.take(session)
        // Promote first, before validation, channel setup or any screen transition.
        try {
            startForeground(61, notification())
        } catch (_: Exception) {
            prepared?.let { app.scope.launch(Dispatchers.IO) { it.channel.close() } }
            app.link.value = Link(LinkPhase.FAILED, car)
            stopSelf()
            return START_NOT_STICKY
        }
        if (
            app.store.state.value.book.vehicles.none { it.id == car } ||
                (intent.getBooleanExtra("prepared", false) && prepared == null)
        ) {
            prepared?.let { app.scope.launch(Dispatchers.IO) { it.channel.close() } }
            app.link.value = Link(LinkPhase.FAILED, car)
            stopForeground(STOP_FOREGROUND_REMOVE)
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
        stopping = false
        channel = prepared?.channel
        app.link.value = Link(LinkPhase.CONNECTING, car, session = session)
        job =
            scope.launch(start = CoroutineStart.ATOMIC) {
                val recorder =
                    DriveRecorder(car, mode, app.settings.getBoolean("rpmHistory.$car", false))
                val pending = Channel<Drive>(2)
                val failed = AtomicBoolean()
                // Keep disk commits off the serial polling loop. Always drain the tail on stop.
                val writer =
                    app.scope.launch {
                        try {
                            for (snapshot in pending) app.store.edit {
                                it.copy(drives = it.drives.upsert(snapshot))
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            failed.set(true)
                            app.journal.moments.finish(session)
                            app.journal.flush()
                            pending.close()
                            channel?.close()
                        }
                    }
                val ratiosKey = "sixSpeedRatios." + car
                val advisor =
                    app.store.state.value.book.vehicles
                        .firstOrNull { it.id == car }
                        ?.takeIf { app.settings.shiftAdvice(it) }
                        ?.let { GearAdvisor(app.settings.getString(ratiosKey, null)) }
                var profile = ProfileReport()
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
                    val wire = prepared?.channel ?: transport(this@ObdService, target)
                    channel = wire
                    ensureActive()
                    val elm = prepared?.elm ?: app.settings.elmSession(car, wire)
                    val integration = TripIntegrator()
                    var firstSample: Long? = null
                    if (prepared == null) elm.initialize()
                    timeout.cancel(false)
                    profile = elm.profile
                    val polls = prepared?.poller ?: LivePoller(elm)
                    var firstObservation = prepared?.first
                    var lastPublished = 0L
                    var nextWake = 0L
                    while (isActive && !stopping && !failed.get()) {
                        // Only while connected. The timeout also bounds a stalled reader.
                        val now = SystemClock.elapsedRealtime()
                        if (now >= nextWake || !cpu.isHeld) {
                            cpu.acquire(10 * 60_000L)
                            nextWake = now + 8 * 60_000L
                        }
                        val observation = firstObservation ?: polls.next()
                        firstObservation = null
                        ensureActive()
                        profile = elm.profile
                        val gps = app.gps.value
                        val grade =
                            gps.gradePercent?.takeIf {
                                gps.car == car &&
                                    gps.fix &&
                                    observation.at - gps.lastFix in 0L..6000L
                            }
                        val gear = advisor?.let { polls.gear(it, observation, grade) }
                        if (!observation.hasValues()) {
                            if (!stopping)
                                app.link.value = app.link.value.copy(live = null, profile = profile)
                            continue
                        }
                        val gpsKph =
                            gps.speed?.takeIf { gps.car == car && gps.fresh(observation.at) }
                        if (firstSample == null) firstSample = observation.at
                        val point = integration.record(observation, gpsKph)
                        val snapshot = recorder.push(point, elm.dtcs)
                        app.journal.moments.push(car, session, recorder.drive?.id, point)
                        // Avoid repainting for each auxiliary reply in a fast startup burst.
                        val tick = SystemClock.elapsedRealtime()
                        if (
                            !stopping &&
                                (snapshot != null ||
                                    lastPublished == 0L ||
                                    tick - lastPublished >= 65L)
                        ) {
                            app.link.value =
                                Link(
                                    LinkPhase.READING,
                                    car,
                                    recorder.drive,
                                    point,
                                    session,
                                    profile,
                                    integration.litersWithoutDistance,
                                    startedAt = firstSample,
                                    gear = gear,
                                )
                            lastPublished = tick
                        }
                        if (snapshot != null) pending.send(snapshot)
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
                        if (advisor != null && app.link.value.live != null)
                            app.settings.edit().putString(ratiosKey, advisor.calibration()).apply()
                        watchdog.shutdownNow()
                        if (cpu.isHeld) cpu.release()
                        channel?.close()
                        channel = null
                        if (stopping) outcome = LinkPhase.DONE
                        recorder.finish()?.let { tail ->
                            if (runCatching { pending.send(tail) }.isFailure) failed.set(true)
                        }
                        app.journal.moments.finish(session)
                        app.journal.flush()
                        pending.close()
                        writer.join()
                        if (failed.get()) outcome = LinkPhase.STORAGE
                        withContext(Dispatchers.Main.immediate) {
                            app.link.value = Link(outcome, car, recorder.drive, profile = profile)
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
                appText(R.string.obd_channel),
                NotificationManager.IMPORTANCE_LOW,
            )
        )
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val mark =
            PendingIntent.getService(
                this,
                3,
                Intent(this, ObdService::class.java).setAction("MARK"),
                flags,
            )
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
            .setContentTitle(appText(R.string.obd_notification))
            .setContentText(appText(R.string.obd_description))
            .setContentIntent(show)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, appText(R.string.j_mark), mark).build())
            .addAction(Notification.Action.Builder(null, appText(R.string.stop), stop).build())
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
            if (app.link.value.active) return
            app.adapters.resume(car)
            start(app, car, e, null)
        }

        internal fun start(
            app: GarageApp,
            car: String,
            e: Endpoint,
            prepared: PreparedElm?,
            fromRadio: Boolean = false,
        ): Boolean {
            if (app.link.value.active) return false
            val session = uuid()
            val command =
                Intent(app, ObdService::class.java)
                    .putExtra("session", session)
                    .putExtra("prepared", prepared != null)
                    .putExtra("type", e.type)
                    .putExtra("address", e.address)
                    .putExtra("port", e.port)
                    .putExtra("car", car)
            app.link.value =
                Link(LinkPhase.CONNECTING, car, session = session, awaitingForeground = true)
            if (prepared != null) app.adapters.offer(session, prepared)
            try {
                checkNotNull(app.startForegroundService(command))
            } catch (_: Exception) {
                app.adapters.take(session)
                app.link.value = Link(LinkPhase.FAILED, car)
                return false
            }
            if (prepared != null)
                app.scope.launch {
                    delay(15_000)
                    val stale = app.adapters.take(session) ?: return@launch
                    if (app.link.value.session == session)
                        app.link.value = Link(LinkPhase.FAILED, car)
                    withContext(Dispatchers.IO) { stale.channel.close() }
                }
            // Android restricts location access when only the radio woke the app.
            app.adapters.deferredGps = null
            if (app.settings.getBoolean(TripService.key(car), false)) {
                if (fromRadio && !app.canStartGpsInBackground()) app.adapters.deferredGps = session
                else TripService.start(app, car, session)
            }
            return true
        }

        fun stop(context: Context) {
            context.startService(Intent(context, ObdService::class.java).setAction("STOP"))
        }
    }
}
