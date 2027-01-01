package io.github.panizzutti.pitstop

import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import io.github.panizzutti.pitstop.data.Book
import io.github.panizzutti.pitstop.data.Reading
import io.github.panizzutti.pitstop.data.TripIntegrator
import io.github.panizzutti.pitstop.data.Vehicle
import io.github.panizzutti.pitstop.stops.TripService
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class GpsStationaryTest {
    @Test
    fun repeatedlyFrozenGpsCoordinatesMustNotDriveTheObdOdometerAtNinetyKph() {
        val app = RuntimeEnvironment.getApplication() as GarageApp
        val car = Vehicle("v1", "Grandland")
        runBlocking {
            app.store.open()
            app.store.edit { Book(vehicles = listOf(car)) }
            app.store.select(car.id)
        }
        shadowOf(app).grantPermissions(*TripService.permissions())
        shadowOf(app.getSystemService(LocationManager::class.java))
            .setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        val service = Robolectric.buildService(TripService::class.java).create()
        try {
            val ctl = service.get()
            ctl.onStartCommand(Intent(app, TripService::class.java).putExtra("car", car.id), 0, 1)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(11))
            val first = SystemClock.elapsedRealtimeNanos() - 9_000_000_000L
            val integrator = TripIntegrator()
            val observed =
                (0..3).map { i ->
                    ctl.onLocationChanged(
                        Location(LocationManager.GPS_PROVIDER).apply {
                            latitude = 45.0
                            longitude = 7.0
                            accuracy = 4f
                            speed = if (i == 0) 0f else 25f
                            elapsedRealtimeNanos = first + i * 3_000_000_000L
                        }
                    )
                    val gps = app.gps.value
                    val at = System.currentTimeMillis() - (3 - i) * 3_000L
                    val speed = gps.speed?.takeIf { gps.car == car.id && gps.fresh(at) }
                    integrator.record(Reading(at, rate = 3.6), speed).motion!!.km
                }
            assertTrue(app.gps.value.fix)
            assertEquals(0.0, app.gps.value.km, .001)
            // Allow one ambiguous fix. Three identical positions 3 s apart at 25 m/s
            // cannot corroborate the 150 m of travel being attributed to the car.
            assertEquals(
                "OBD distances = $observed, GPS speed = ${app.gps.value.speed}",
                observed[1],
                observed.last(),
                .01,
            )
        } finally {
            service.destroy()
        }
    }
}
