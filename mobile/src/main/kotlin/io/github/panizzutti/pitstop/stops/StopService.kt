package io.github.panizzutti.pitstop.stops

import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.location.*
import android.os.*
import io.github.panizzutti.pitstop.*
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.i18n.appText
import java.time.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.selects.*

class StopService : Service(), LocationListener {
    private val app
        get() = application as GarageApp

    private val watch
        get() = app.watch

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    private data class Event(val action: String, val point: Fix? = null)

    private val signals = Channel<Event>(Channel.UNLIMITED)
    private val detector = ArrivalDetector()
    @Volatile private var stopRequested = false
    private var fix: Fix? = null
    private val gate = StopGate()
    private val location by lazy { getSystemService(LocationManager::class.java) }
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: "START"
        if (action == "STOP") {
            watch.enable(false)
            stopRequested = true
        }
        // Never revive an explicitly stopped watcher with an old sticky restart.
        if (action == "START" && watch.enabled.value == false) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (job?.isActive == true) {
            signals.trySend(Event(action))
            return START_STICKY
        }
        if (action == "STOP" || !watch.allowed()) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            notifications.createNotificationChannel(
                NotificationChannel(
                    "watch",
                    appText(R.string.watch_channel),
                    NotificationManager.IMPORTANCE_LOW,
                )
            )
            notifications.createNotificationChannel(
                NotificationChannel(
                    "review",
                    appText(R.string.watch_review),
                    NotificationManager.IMPORTANCE_DEFAULT,
                )
            )
            startForeground(81, notification(R.string.watch_idle, true))
            var providers = 0
            for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
                if (p !in location.allProviders) continue
                location.requestLocationUpdates(
                    p,
                    if (watch.adaptive) 12_000L else 20_000L,
                    0f,
                    this,
                    Looper.getMainLooper(),
                )
                providers++
            }
            check(providers > 0)
        } catch (_: Exception) {
            watch.status.value = "error"
            stopSelf()
            return START_NOT_STICKY
        }
        watch.enable(true)
        watch.running.value = true
        watch.status.value = "loading"
        if (action != "START") signals.trySend(Event(action))
        job = scope.launch {
            try {
                app.store.state.first { it.ready || it.failed }
                check(app.store.state.value.ready)
                loop()
            } catch (_: CancellationException) {
                // Restart is governed by Android. The in-progress window is on disk.
            } catch (_: Exception) {
                watch.status.value = "error"
                try {
                    notifications.notify(82, notification(R.string.watch_problem, false))
                } catch (_: SecurityException) {
                    /* Notifications may have been revoked. */
                }
            } finally {
                stopSelf()
            }
        }
        return START_STICKY
    }

    override fun onLocationChanged(p: Location) {
        val stamp = p.phoneTimeIfFresh(120_000) ?: return
        val point =
            Fix(stamp, p.latitude, p.longitude, p.accuracy, if (p.hasSpeed()) p.speed else null)
        if (point.usable()) signals.trySend(Event("FIX", point))
    }

    @Deprecated("Legacy listener")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

    override fun onProviderEnabled(provider: String) = Unit

    override fun onProviderDisabled(provider: String) = Unit

    private suspend fun nearby(f: Fix): List<Station> {
        val personal = watch.nearbyPlaces(f.lat, f.lon)
        if (f.lat !in 35.0..48.0 || f.lon !in 6.0..19.0) {
            watch.status.value = "local"
            return personal
        }
        val idx = runCatching { watch.directory.index() }.getOrNull()
        watch.status.value = if (idx == null) "offline" else "ready"
        return (personal + idx?.nearby(f.lat, f.lon).orEmpty()).sortedBy {
            it.distance(f.lat, f.lon)
        }
    }

    private suspend fun latest(stations: List<Station>): List<Station> {
        if (!app.settings.getBoolean("livePrices", false) || stations.any { it.personal })
            return stations
        return stations.take(6).map { station ->
            runCatching { watch.directory.live(station) }.getOrDefault(station)
        } + stations.drop(6)
    }

    @SuppressLint("MissingPermission")
    private suspend fun loop() {
        var event = Event("INIT")
        var lastFix = 0L
        var context: Pair<String?, Boolean>? = null
        while (currentCoroutineContext().isActive) {
            val next = event.action
            val vehicle = app.store.state.value.car?.id to watch.adaptive
            if (vehicle != context) {
                detector.reset()
                context = vehicle
            }
            if (
                stopRequested ||
                    next == "STOP" ||
                    !watch.allowed() ||
                    app.store.state.value.car == null
            ) {
                watch.finish(true)
                watch.status.value = ""
                break
            }
            val now = System.currentTimeMillis()
            val point =
                event.point?.takeIf { now - it.at in -2000..120000 && it.at > (fix?.at ?: 0L) }
            if (point != null) fix = point
            val f = fix?.takeIf { now - it.at in -2000..120000 }
            var active = watch.inbox.value.active
            if (active == null) {
                if (next == "INIT") {
                    val ok = runCatching { watch.directory.index() }.isSuccess
                    watch.status.value = if (ok) "ready" else "offline"
                }
                if (next == "MANUAL") {
                    watch.begin(
                        now,
                        if (f != null) latest(nearby(f)) else emptyList(),
                        expectedCar = vehicle.first,
                    )
                } else if (f != null && f.at != lastFix) {
                    lastFix = f.at
                    val local = nearby(f)
                    if (watch.adaptive) {
                        val near = detector.candidates(f, local)
                        val h = near.firstOrNull()?.let { watch.habits(it.id, now) } ?: Habits()
                        detector.observe(f, near, h)?.let { arrival ->
                            watch.begin(arrival.at, latest(near), arrival.timing, vehicle.first)
                        }
                    } else
                        gate.observe(f, local.isNotEmpty())?.let { time ->
                            watch.begin(time, latest(local), expectedCar = vehicle.first)
                        }
                }
                if (watch.status.value !in setOf("offline", "local"))
                    watch.status.value = if (f == null) "location" else "ready"
                active = watch.inbox.value.active
            }
            if (active != null && active.car != app.store.state.value.car?.id) {
                watch.finish(true)
                notifications.notify(81, notification(R.string.watch_idle, true))
                active = null
            }
            if (active != null && next == "SKIP") {
                watch.skip(active.id, now)
                detector.suppress(active.stations.firstOrNull())
                watch.status.value = "ready"
                notifications.notify(81, notification(R.string.watch_idle, true))
                active = null
            }
            if (active != null) {
                watch.status.value = "window"
                notifications.notify(81, notification(R.string.watch_busy, true))
                var batch: StopBatch = active
                if (point != null) {
                    batch = batch.observe(point)
                    lastFix = point.at
                }
                batch.timing?.let { t ->
                    val settled = t.settle(now)
                    if (t != settled) batch = batch.copy(timing = settled)
                }
                if (next == "EXTEND" && now < batch.end) batch = batch.extend()
                if (batch != active) watch.update(batch)
                // Revisit missing and incomplete background reads when the driver opens
                // PitStop. An already checked photo must not consume another slot.
                val revisit = next == "RESCAN" && watch.visible
                val pictures =
                    if (stopRequested) emptyList()
                    else if (revisit) {
                        val done =
                            batch.hits
                                .filter {
                                    it.verifiedOdo ||
                                        it.engine in listOf(Engine.GEMMA, Engine.NANO) ||
                                        PumpValues.complete(it.receipt) && it.receipt.fuel != null
                                }
                                .mapNotNull { it.source }
                                .toSet()
                        watch.photos(batch.copy(seen = emptyList())).filter { it !in done }
                    } else watch.photos(batch)
                for ((id, taken) in pictures) {
                    currentCoroutineContext().ensureActive()
                    if (
                        stopRequested ||
                            !watch.allowed() ||
                            batch.car != app.store.state.value.car?.id
                    )
                        break
                    if (id !in batch.seen && batch.seen.size >= batch.limit) continue
                    val hit =
                        try {
                            watch.inspect(id, taken)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // A camera may still be writing a JPEG. Retry next pass.
                            if (now < batch.end && next != "FINISH") continue
                            batch = batch.copy(needsReview = true)
                            null
                        }
                    batch = batch.scanned(id, taken, hit)
                    watch.update(batch)
                }
                if (stopRequested || !watch.allowed()) continue
                if (now >= batch.end || next == "FINISH") {
                    if (batch.timing != null)
                        detector.suppress(
                            if (batch.timing.departure == null) batch.stations.firstOrNull()
                            else null
                        )
                    val result = watch.finish(false)
                    watch.status.value = "ready"
                    notifications.notify(81, notification(R.string.watch_idle, true))
                    if (result.isNotBlank())
                        notifications.notify(
                            82,
                            notification(
                                if (result == "saved") R.string.watch_saved
                                else R.string.watch_review,
                                false,
                            ),
                        )
                }
            }
            val poll =
                watch.inbox.value.active?.let {
                    (it.end - System.currentTimeMillis()).coerceIn(250L, 15_000L)
                } ?: 60_000L
            event = withTimeoutOrNull(poll) { signals.receive() } ?: Event("POLL")
        }
    }

    private fun notification(label: Int, ongoing: Boolean): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val stop =
            PendingIntent.getService(
                this,
                13,
                Intent(this, StopService::class.java).setAction("STOP"),
                flags,
            )
        val open =
            PendingIntent.getActivity(
                this,
                14,
                Intent(this, MainActivity::class.java).setAction("WATCH"),
                flags,
            )
        val b =
            Notification.Builder(this, if (ongoing) "watch" else "review")
                .setSmallIcon(R.drawable.ic_obd)
                .setContentTitle(appText(R.string.app_name))
                .setContentText(appText(label))
                .setContentIntent(open)
                .setOngoing(ongoing)
                .setOnlyAlertOnce(ongoing)
                .setAutoCancel(!ongoing)
        if (ongoing)
            b.addAction(Notification.Action.Builder(null, appText(R.string.stop), stop).build())
        return b.build()
    }

    override fun onDestroy() {
        scope.cancel()
        location.removeUpdates(this)
        watch.running.value = false
        super.onDestroy()
    }

    companion object {
        fun action(app: GarageApp, action: String) {
            if (action == "STOP") app.watch.enable(false)
            if (action == "START" || action == "MANUAL") {
                app.watch.enable(true)
                app.watch.status.value = "starting"
            }
            val command = Intent(app, StopService::class.java).setAction(action)
            runCatching {
                if (action == "START" || action == "MANUAL") app.startForegroundService(command)
                else app.startService(command)
            }
                .onFailure { app.watch.status.value = "error" }
        }
    }
}
