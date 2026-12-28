package io.github.panizzutti.pitstop

import android.content.Intent
import android.location.Location
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
class StopServiceTest {
    @Test
    fun providersClockCannotMoveAStopOutsideThePhotoWindow() {
        val now = 1_790_000_000_000L
        val elapsed = 300_000_000_000L
        val p = Location("gps")
        p.time = now - 3_600_000L
        p.elapsedRealtimeNanos = elapsed - 1_500_000_000L
        assertEquals(now - 1500L, p.phoneTimeIfFresh(15_000, elapsed, now))
        p.time = now + 3_600_000L
        assertEquals(now - 1500L, p.phoneTimeIfFresh(120_000, elapsed, now))
        p.elapsedRealtimeNanos = elapsed - 30_000_000_000L
        assertEquals(now - 30_000L, p.phoneTimeIfFresh(30_000, elapsed, now))
        assertNull(p.phoneTimeIfFresh(15_000, elapsed, now))
        p.elapsedRealtimeNanos = elapsed - 120_000_000_001L
        assertNull(p.phoneTimeIfFresh(120_000, elapsed, now))
        p.elapsedRealtimeNanos = elapsed + 1
        assertNull(p.phoneTimeIfFresh(120_000, elapsed, now))
        p.elapsedRealtimeNanos = 0L
        assertNull(p.phoneTimeIfFresh(120_000, elapsed, now))
    }

    @Test
    fun foregroundServiceAutomaticallyClosesExpiredWindowWithoutFinishAction() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as GarageApp
        app.store.open()
        val vehicle = Vehicle("v1", "Test Garage")
        app.store.edit { Book(vehicles = listOf(vehicle)) }
        app.store.select(vehicle.id)
        val watch = app.watch
        shadowOf(app).grantPermissions(*watch.permissions().toTypedArray())
        assertTrue(watch.allowed())

        // Resume a stop just past the deadline. The exact cutoff is independent of
        // how long the service was suspended or whether the app was open.
        val start = System.currentTimeMillis() - 20 * 60_000L - 1
        val day = Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault()).toLocalDate()
        val station =
            Station(
                "11",
                "Example",
                "",
                45.0,
                10.0,
                listOf(Price("Gasolio", 2099, true), Price("HVOlution", 2079, true)),
                day.toString(),
            )
        watch.begin(start, listOf(station))
        val window = requireNotNull(watch.inbox.value.active)
        assertEquals(1_200_000L, window.end - window.started)
        val photos =
            listOf(
                PhotoHit(Receipt(quantity = 20.0, total = 41.98, price = 2.099)),
                PhotoHit(Receipt(quantity = 20.0, total = 41.58, price = 2.079)),
                PhotoHit(Receipt(odometer = 85394.0, distanceUnit = "km"), true),
            )
        watch.update(window.copy(hits = photos, seen = listOf(1, 2, 3, 4)))
        // The adapter kept logging as the driver left the pump, before the window expired.
        val drive =
            Drive(
                car = vehicle.id,
                source = "WIFI",
                samples =
                    listOf(
                        Reading(at = start - 60_000, odometer = 85393.8),
                        Reading(at = start + 60_000, odometer = 85394.0),
                        Reading(at = start + 16 * 60_000, odometer = 85408.5),
                    ),
            )
        app.store.edit { it.copy(drives = listOf(drive)) }
        val service = Robolectric.buildService(StopService::class.java).create()
        try {
            service.get().onStartCommand(Intent("START"), 0, 1)
            assertTrue(watch.running.value)
            val state = withTimeout(12_000) { watch.inbox.first { it.active == null } }
            assertTrue(state.pending.isEmpty())
            val rows = app.store.state.value.book.fills
            assertEquals(listOf("Gasolio", "HVOlution"), rows.map { it.fuel })
            assertEquals(listOf(4198L, 4158L), rows.map { it.cents })
            assertEquals(listOf(false, true), rows.map { it.full })
            assertTrue(rows.all { it.km == 85394.0 && it.stop == window.id })
            val current = app.store.state.value.book.summary(vehicle.id).progress(vehicle)
            assertEquals(14.5, current.distance!!, .001)
        } finally {
            service.destroy()
        }
    }
}
