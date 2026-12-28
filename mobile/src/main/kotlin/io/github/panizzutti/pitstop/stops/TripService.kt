package io.github.panizzutti.pitstop.stops

import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.location.*
import android.os.*
import io.github.panizzutti.pitstop.*
import io.github.panizzutti.pitstop.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

data class GpsStatus(
    val car: String = "",
    val km: Double = 0.0,
    val fix: Boolean = false,
    val error: Boolean = false,
)

/** Explicitly started, independent from photo monitoring. Only cumulative distances go to disk. */
class TripService : Service(), LocationListener {
    private val app
        get() = application as GarageApp

    private val lm by lazy { getSystemService(LocationManager::class.java) }
    private var car = ""
    private val trip = GpsRecorder()
    private val points = Channel<List<Reading>>(Channel.UNLIMITED)
    private var finishing = false

    override fun onBind(intent: Intent?): IBinder? = null

    private fun finish() {
        if (finishing) return
        finishing = true
        lm.removeUpdates(this)
        trip.finish().takeIf { it.isNotEmpty() }?.let { points.trySend(it) }
        points.close()
        if (car.isEmpty()) stopSelf()
    }

    private fun notification(): Notification {
        val n = getSystemService(NotificationManager::class.java)
        n.createNotificationChannel(
            NotificationChannel(
                "trips",
                getString(R.string.gps_label),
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
            .setContentTitle(getString(R.string.gps_label))
            .setContentText(getString(R.string.gps_info))
            .setContentIntent(show)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.stop), stop).build())
            .build()
    }

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") {
            finish()
            return START_NOT_STICKY
        }
        if (car.isNotEmpty() || finishing) return START_NOT_STICKY
        val selected = app.store.state.value.car
        if (selected == null || selected.id != intent?.getStringExtra("car")) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            startForeground(75, notification())
            check(lm.isProviderEnabled(LocationManager.GPS_PROVIDER))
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
        app.gps.value = GpsStatus(car)
        // Drain the final update on a user-initiated stop; Store serializes all writers.
        app.scope.launch {
            var drive: Drive? = null
            var error = false
            try {
                for (batch in points) {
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
        if (
            finishing ||
                car.isEmpty() ||
                p.accuracy !in .1f..30f ||
                SystemClock.elapsedRealtimeNanos() - p.elapsedRealtimeNanos !in 0L..30_000_000_000L
        )
            return
        val stamp = p.time
        if (stamp <= 0) return
        val batch =
            trip.push(
                Fix(stamp, p.latitude, p.longitude, p.accuracy, if (p.hasSpeed()) p.speed else null)
            )
        app.gps.value = GpsStatus(car, trip.km, true)
        if (batch.isNotEmpty()) points.trySend(batch)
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
        fun start(app: GarageApp, car: String) {
            runCatching {
                    app.startForegroundService(
                        Intent(app, TripService::class.java).putExtra("car", car)
                    )
                }
                .onFailure { app.gps.value = GpsStatus(error = true) }
        }

        fun stop(app: GarageApp) {
            app.startService(Intent(app, TripService::class.java).setAction("STOP"))
        }
    }
}
