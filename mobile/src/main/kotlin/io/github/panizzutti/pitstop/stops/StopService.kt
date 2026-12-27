package io.github.panizzutti.pitstop.stops

import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.location.*
import android.os.*
import io.github.panizzutti.pitstop.*
import io.github.panizzutti.pitstop.data.*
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
    private val signals = Channel<String>(Channel.UNLIMITED)
    @Volatile private var stopRequested = false
    @Volatile private var fix: Fix? = null
    private val gate = StopGate()
    private val location by lazy { getSystemService(LocationManager::class.java) }
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: "START"
        if (action == "STOP") stopRequested = true
        if (job?.isActive == true) {
            signals.trySend(action)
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
                    getString(R.string.watch_channel),
                    NotificationManager.IMPORTANCE_LOW,
                )
            )
            notifications.createNotificationChannel(
                NotificationChannel(
                    "review",
                    getString(R.string.watch_review),
                    NotificationManager.IMPORTANCE_DEFAULT,
                )
            )
            startForeground(81, notification(R.string.watch_idle, true))
            var providers = 0
            for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
                if (p !in location.allProviders) continue
                location.requestLocationUpdates(p, 20_000, 0f, this, Looper.getMainLooper())
                providers++
            }
            check(providers > 0)
        } catch (_: Exception) {
            watch.status.value = "error"
            stopSelf()
            return START_NOT_STICKY
        }
        watch.running.value = true
        watch.status.value = "loading"
        if (action != "START") signals.trySend(action)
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
        if (SystemClock.elapsedRealtimeNanos() - p.elapsedRealtimeNanos > 120_000_000_000L) return
        fix = Fix(p.time, p.latitude, p.longitude, p.accuracy, if (p.hasSpeed()) p.speed else null)
        signals.trySend("FIX")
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
        var next = "INIT"
        var lastFix = 0L
        while (currentCoroutineContext().isActive) {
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
            val f = fix?.takeIf { now - it.at in -2000..120000 }
            var active = watch.inbox.value.active
            if (active == null) {
                if (next == "INIT") {
                    val ok = runCatching { watch.directory.index() }.isSuccess
                    watch.status.value = if (ok) "ready" else "offline"
                }
                if (next == "MANUAL") {
                    watch.begin(now, if (f != null) latest(nearby(f)) else emptyList())
                } else if (f != null && f.at != lastFix) {
                    lastFix = f.at
                    val near = nearby(f)
                    gate.observe(f, near.isNotEmpty())?.let { time ->
                        watch.begin(time, latest(near))
                    }
                }
                if (watch.status.value !in setOf("offline", "local"))
                    watch.status.value = if (f == null) "location" else "ready"
                active = watch.inbox.value.active
            }
            if (active != null) {
                watch.status.value = "window"
                notifications.notify(81, notification(R.string.watch_busy, true))
                var batch: StopBatch = active
                val ids = if (stopRequested) emptyList() else watch.photos(batch)
                for (id in ids) {
                    currentCoroutineContext().ensureActive()
                    if (stopRequested || !watch.allowed()) break
                    val hit =
                        try {
                            watch.inspect(id)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // A camera may still be writing a JPEG. Retry next pass.
                            if (now < batch.end && next != "FINISH") continue
                            batch = batch.copy(needsReview = true)
                            null
                        }
                    batch =
                        batch.copy(seen = batch.seen + id, hits = batch.hits + listOfNotNull(hit))
                    watch.update(batch)
                }
                if (stopRequested || !watch.allowed()) continue
                if (now >= batch.end || next == "FINISH") {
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
            next =
                withTimeoutOrNull(if (watch.inbox.value.active == null) 60_000L else 15_000L) {
                    signals.receive()
                } ?: "POLL"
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
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(label))
                .setContentIntent(open)
                .setOngoing(ongoing)
                .setOnlyAlertOnce(ongoing)
                .setAutoCancel(!ongoing)
        if (ongoing)
            b.addAction(Notification.Action.Builder(null, getString(R.string.stop), stop).build())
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
            val command = Intent(app, StopService::class.java).setAction(action)
            runCatching {
                if (action == "START" || action == "MANUAL") app.startForegroundService(command)
                else app.startService(command)
            }
                .onFailure { app.watch.status.value = "error" }
        }
    }
}
