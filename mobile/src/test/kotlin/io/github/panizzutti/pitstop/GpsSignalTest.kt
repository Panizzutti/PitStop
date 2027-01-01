package io.github.panizzutti.pitstop

import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import io.github.panizzutti.pitstop.data.Book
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
class GpsSignalTest {
    @Test
    fun rejectedGpsJumpCannotPublishAPhantomSpeedToTheDashboardAndObdIntegrator() {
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
            val clock = shadowOf(Looper.getMainLooper())
            val ctl = service.get()
            ctl.onStartCommand(Intent(app, TripService::class.java).putExtra("car", car.id), 0, 1)
            // Both the Android elapsed clock and the host's epoch clock participate
            // in freshness. Deliver three fixes from a single short batch.
            clock.idleFor(Duration.ofSeconds(9))
            var elapsed = SystemClock.elapsedRealtimeNanos() - 6_000_000_000L
            fun location(lat: Double, mps: Float) {
                ctl.onLocationChanged(
                    Location(LocationManager.GPS_PROVIDER).apply {
                        latitude = lat
                        longitude = 7.0
                        speed = mps
                        accuracy = 4f
                        elapsedRealtimeNanos = elapsed
                    }
                )
                elapsed += 3_000_000_000L
            }
            location(45.0, 0f)
            assertTrue(app.gps.value.fix)
            val accepted = app.gps.value.lastFix
            assertEquals(0.0, app.gps.value.speed!!, .0001)
            // Impossible 2.2 km lateral jump in 3 seconds. Its reported speed must not be trusted.
            location(45.02, 25f)
            assertEquals(0.0, app.gps.value.km, .0001)
            assertEquals(accepted, app.gps.value.lastFix)
            assertEquals(0.0, app.gps.value.speed ?: 0.0, .0001)
            location(45.0006, 11f)
            assertTrue(app.gps.value.km in .06..0.07)
            assertEquals(39.6, app.gps.value.speed!!, .0001)
        } finally {
            service.destroy()
        }
    }
}
