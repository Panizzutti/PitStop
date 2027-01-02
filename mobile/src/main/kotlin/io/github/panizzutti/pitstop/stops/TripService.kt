package io.github.panizzutti.pitstop.stops

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.location.*
import android.os.*
import io.github.panizzutti.pitstop.*
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.i18n.appText
import io.github.panizzutti.pitstop.journal.TracePoint
import io.github.panizzutti.pitstop.journal.traceKey
import io.github.panizzutti.pitstop.obd.Link
import io.github.panizzutti.pitstop.obd.LinkPhase
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first

data class GpsStatus(
    val car: String = "",
    val km: Double = 0.0,
    val fix: Boolean = false,
    val error: Boolean = false,
    val linked: Boolean = false,
    val lastFix: Long = 0L,
    val speed: Double? = null,
    val awaitingForeground: Boolean = false,
    val startedAt: Long? = null,
    val recent: List<Reading> = emptyList(),
    val gradePercent: Double? = null,
) {
    fun fresh(now: Long) = fix && now - lastFix in 0L..12_000L
}

internal fun Link.keepsGps(carId: String, owner: String) =
    owner.isNotBlank() &&
        session == owner &&
        car == carId &&
        (phase == LinkPhase.CONNECTING || phase == LinkPhase.READING)

/** Explicitly started, independent from photo monitoring. Only cumulative distances go to disk. */
class TripService : Service(), LocationListener {
    private val app
        get() = application as GarageApp

    private val lm by lazy { getSystemService(LocationManager::class.java) }
    private var car = ""
    private var startedNanos = 0L
    private val trip = GpsRecorder()
    private val road = RoadGrade()

    private data class Batch(val readings: List<Reading>, val positions: List<TracePoint>)

    private val points = Channel<Batch>(Channel.UNLIMITED)

    private fun enqueue(batch: List<Reading>) {
        if (batch.isNotEmpty()) points.trySend(Batch(batch, trip.drain(batch.last().at)))
    }

    private var finishing = false
    private var linkedJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    private fun finish() {
        if (finishing) return
        finishing = true
        linkedJob?.cancel()
        lm.removeUpdates(this)
        enqueue(trip.finish())
        points.close()
        if (car.isEmpty()) {
            if (app.gps.value.awaitingForeground) app.gps.value = GpsStatus()
            stopSelf()
        }
    }

    private fun notification(): Notification {
        val n = getSystemService(NotificationManager::class.java)
        n.createNotificationChannel(
            NotificationChannel(
                "trips",
                appText(R.string.gps_label),
                NotificationManager.IMPORTANCE_LOW,
            )
        )
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val stop =
            PendingIntent.getService(
                this,
                75,
                Intent(this, TripService::class.java).setAction("STOP"),
                flags,
            )
        val show =
            PendingIntent.getActivity(
                this,
                76,
                Intent(this, MainActivity::class.java).setAction("TRIP"),
                flags,
            )
        return Notification.Builder(this, "trips")
            .setSmallIcon(R.drawable.ic_obd)
            .setContentTitle(appText(R.string.gps_label))
            .setContentText(appText(R.string.gps_info))
            .setContentIntent(show)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, appText(R.string.stop), stop).build())
            .build()
    }

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") {
            finish()
            return START_NOT_STICKY
        }
        if (car.isNotEmpty() || finishing) {
            if (app.gps.value.awaitingForeground) app.gps.value = GpsStatus(error = true)
            return START_NOT_STICKY
        }
        val selected = app.store.state.value.car
        val owner = intent?.getStringExtra("owner").orEmpty()
        try {
            startForeground(75, notification())
            if (
                selected == null ||
                    selected.id != intent?.getStringExtra("car") ||
                    (owner.isNotEmpty() && !app.link.value.keepsGps(selected.id, owner))
            ) {
                app.gps.value = GpsStatus()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            check(lm.isProviderEnabled(LocationManager.GPS_PROVIDER))
            startedNanos = SystemClock.elapsedRealtimeNanos()
            lm.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                3000,
                0f,
                this,
                Looper.getMainLooper(),
            )
        } catch (_: Exception) {
            app.gps.value = GpsStatus(error = true)
            stopSelf()
            return START_NOT_STICKY
        }
        car = selected.id
        trip.keepRoute = app.settings.getBoolean(traceKey(car), false)
        app.gps.value = GpsStatus(car, linked = owner.isNotEmpty())
        if (owner.isNotEmpty()) {
            linkedJob =
                app.scope.launch {
                    app.link.first { !it.keepsGps(car, owner) }
                    finish()
                }
        }
        // Drain the final update on a user-initiated stop; Store serializes all writers.
        app.scope.launch {
            var drive: Drive? = null
            var error = false
            try {
                var lastPosition: TracePoint? = null
                for ((batch, positions) in points) {
                    val old = drive
                    val next =
                        when {
                            old == null -> Drive(car = car, source = "GPS", samples = batch)
                            batch.first().at <= old.end -> continue
                            old.samples.size + batch.size > 1024 ->
                                Drive(
                                    car = car,
                                    source = "GPS",
                                    samples = listOf(old.samples.last()) + batch,
                                )
                            else -> old.copy(samples = old.samples + batch)
                        }
                    app.store.edit { it.copy(drives = it.drives.upsert(next)) }
                    if (positions.isNotEmpty()) {
                        val overlap = lastPosition?.takeIf {
                            old != null && old.id != next.id && it.at == old.end
                        }
                        app.journal.append(
                            car,
                            next.id,
                            if (overlap == null) positions else listOf(overlap) + positions,
                        )
                        lastPosition = positions.last()
                    }
                    drive = next
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = true
            } finally {
                finish()
                app.gps.value = GpsStatus(error = error || app.gps.value.error)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onLocationChanged(p: Location) {
        if (finishing || car.isEmpty() || p.accuracy !in .1f..30f) return
        if (p.elapsedRealtimeNanos < startedNanos) return
        val stamp = p.phoneTimeIfFresh(12_000) ?: return
        if (stamp <= app.gps.value.lastFix) return
        val batch =
            trip.push(
                Fix(stamp, p.latitude, p.longitude, p.accuracy, if (p.hasSpeed()) p.speed else null)
            )
        // A rejected fix can still flush valid pending samples. It must not refresh
        // the dashboard or supply a fictitious velocity to the OBD integrator.
        if (trip.lastAcceptedAt != stamp) {
            enqueue(batch)
            return
        }
        app.gps.value =
            app.gps.value.copy(
                km = trip.km,
                startedAt = app.gps.value.startedAt ?: stamp,
                recent = trip.recentMotion(),
                fix = true,
                lastFix = stamp,
                gradePercent =
                    road.update(
                        stamp,
                        trip.km * 1000,
                        if (p.hasAltitude() && p.accuracy <= 15f) p.altitude else null,
                        if (p.hasVerticalAccuracy()) p.verticalAccuracyMeters.toDouble() else null,
                    ),
                speed =
                    p.speed.takeIf { p.hasSpeed() && it in 0f..72f }?.times(3.6)
                        ?: trip.inferredKph,
            )
        enqueue(batch)
    }

    @Deprecated("Legacy listener")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

    override fun onProviderEnabled(provider: String) = Unit

    override fun onProviderDisabled(provider: String) {
        app.gps.value = GpsStatus(error = true)
        finish()
    }

    override fun onDestroy() {
        finish()
        super.onDestroy()
    }

    companion object {
        fun key(car: String) = "gpsWithObd.$car"

        fun permissions() = buildList {
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }
            .toTypedArray()

        fun allowed(app: GarageApp) =
            permissions().all { app.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

        fun start(app: GarageApp, car: String, owner: String = "") {
            // A manual recording (even on another car) keeps its original owner.
            if (app.gps.value.car.isNotEmpty() || app.gps.value.awaitingForeground) return
            app.gps.value = GpsStatus(awaitingForeground = true)
            runCatching {
                check(allowed(app))
                app.startForegroundService(
                    Intent(app, TripService::class.java)
                        .putExtra("car", car)
                        .putExtra("owner", owner)
                )
            }
                .onFailure { app.gps.value = GpsStatus(error = true) }
        }

        fun stop(app: GarageApp) {
            app.startService(Intent(app, TripService::class.java).setAction("STOP"))
        }
    }
}
