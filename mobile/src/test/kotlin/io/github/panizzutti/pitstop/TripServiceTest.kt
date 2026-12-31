package io.github.panizzutti.pitstop

import android.content.Intent
import android.location.LocationManager
import android.os.Looper
import io.github.panizzutti.pitstop.data.Book
import io.github.panizzutti.pitstop.data.Vehicle
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.stops.*
import io.github.panizzutti.pitstop.ui.GarageUi
import io.github.panizzutti.pitstop.ui.Page
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class TripServiceTest {
    private val car = Vehicle("v1", "Test Garage")
    private val app
        get() = RuntimeEnvironment.getApplication() as GarageApp

    private val manager
        get() = app.getSystemService(LocationManager::class.java)

    private fun command(owner: String) =
        Intent(app, TripService::class.java).putExtra("car", car.id).putExtra("owner", owner)

    @Before
    fun prepare() {
        runBlocking {
            app.store.open()
            app.store.edit { Book(vehicles = listOf(car)) }
            app.store.select(car.id)
        }
        shadowOf(app).grantPermissions(*TripService.permissions())
        shadowOf(manager).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
    }

    @Test
    fun connectLaunchesOnlyWithPerCarOptInAndSameOwnerToken() {
        val endpoint = Endpoint("WIFI", "192.168.0.10")
        val shadow = shadowOf(app)
        ObdService.start(app, car.id, endpoint)
        assertEquals(ObdService::class.java.name, shadow.nextStartedService.component!!.className)
        assertNull(shadow.nextStartedService)
        app.link.value = Link()
        app.settings.edit().putBoolean(TripService.key(car.id), true).commit()
        ObdService.start(app, car.id, endpoint)
        val adapter = shadow.nextStartedService
        val gps = shadow.nextStartedService
        assertEquals(TripService::class.java.name, gps.component!!.className)
        assertEquals(adapter.getStringExtra("session"), gps.getStringExtra("owner"))
        assertTrue(app.link.value.keepsGps(car.id, gps.getStringExtra("owner")!!))
        assertNull(shadow.nextStartedService)
    }

    @Test
    fun waitForBothForegroundNotificationsBeforeComposingTheCockpit() {
        val ui = GarageUi(app)
        val main = shadowOf(Looper.getMainLooper())
        main.idle()
        ui.go(Page.CONNECT)
        app.settings.edit().putBoolean(TripService.key(car.id), true).commit()
        ui.connect(car.id, Endpoint("WIFI", "192.168.0.10"))
        main.idle()
        assertTrue(app.link.value.awaitingForeground)
        assertTrue(app.gps.value.awaitingForeground)
        assertEquals(Page.CONNECT, ui.current.page)
        app.link.value = app.link.value.copy(awaitingForeground = false)
        main.idle()
        assertEquals(Page.CONNECT, ui.current.page)
        assertFalse(ui.link.active)
        app.gps.value = GpsStatus(car.id, linked = true)
        main.idle()
        assertEquals(Page.COCKPIT, ui.current.page)
        assertTrue(ui.link.active)
        assertTrue(ui.gps.linked)
    }

    @Test
    fun failedOrCancelledLaunchDoesNotTakeOverAnotherScreen() {
        val ui = GarageUi(app)
        val main = shadowOf(Looper.getMainLooper())
        main.idle()
        ui.go(Page.CONNECT)
        ui.connect(car.id, Endpoint("WIFI", "192.168.0.10"))
        app.link.value = Link(LinkPhase.FAILED, car.id)
        main.idle()
        assertEquals(Page.OBD, ui.current.page)
        ui.go(Page.CONNECT)
        ui.connect(car.id, Endpoint("WIFI", "192.168.0.10"))
        ui.switch(Page.LOG)
        app.link.value = app.link.value.copy(awaitingForeground = false)
        main.idle()
        assertEquals(Page.LOG, ui.current.page)
    }

    @Test
    fun deniedLocationKeepsTheAdapterUsableAndReportsNoGps() {
        shadowOf(app).denyPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION)
        app.settings.edit().putBoolean(TripService.key(car.id), true).commit()
        ObdService.start(app, car.id, Endpoint("WIFI", "192.168.0.10"))
        assertEquals(LinkPhase.CONNECTING, app.link.value.phase)
        assertEquals(
            ObdService::class.java.name,
            shadowOf(app).nextStartedService.component!!.className,
        )
        assertNull(shadowOf(app).nextStartedService)
        assertTrue(app.gps.value.error)
        assertTrue(app.gps.value.car.isEmpty())
    }

    @Test
    fun cachedGpsPointFromBeforeThisTripDoesNotTurnOnRecordingIndicator() {
        val service = Robolectric.buildService(TripService::class.java).create()
        try {
            val clock = shadowOf(Looper.getMainLooper())
            clock.idleFor(java.time.Duration.ofSeconds(2))
            val point =
                android.location.Location(LocationManager.GPS_PROVIDER).apply {
                    latitude = 45.0
                    longitude = 7.0
                    speed = 10f
                    accuracy = 4f
                    elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos()
                }
            clock.idleFor(java.time.Duration.ofSeconds(1))
            service.get().onStartCommand(command(""), 0, 1)
            service.get().onLocationChanged(point)
            assertFalse(app.gps.value.fix)
            point.elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos()
            service.get().onLocationChanged(point)
            assertTrue(app.gps.value.fix)
            assertEquals(36.0, app.gps.value.speed!!, .01)
        } finally {
            service.destroy()
        }
    }

    @Test
    fun interruptedConnectionStopsOnlyItsCompanionGps() {
        val service = Robolectric.buildService(TripService::class.java).create()
        try {
            app.link.value = Link(LinkPhase.CONNECTING, car.id, session = "first")
            service.get().onStartCommand(command("first"), 0, 1)
            assertTrue(app.gps.value.linked)
            assertEquals(car.id, app.gps.value.car)
            app.link.value = Link(LinkPhase.FAILED, car.id)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(app.gps.value.car.isEmpty())
            assertTrue(app.store.state.value.book.drives.isEmpty())
        } finally {
            service.destroy()
        }
    }

    @Test
    fun existingManualTripIsUnaffectedByConnectAndDisconnect() {
        val service = Robolectric.buildService(TripService::class.java).create()
        try {
            service.get().onStartCommand(command(""), 0, 1)
            assertEquals(car.id, app.gps.value.car)
            app.settings.edit().putBoolean(TripService.key(car.id), true).commit()
            ObdService.start(app, car.id, Endpoint("WIFI", "192.168.0.10"))
            assertEquals(
                ObdService::class.java.name,
                shadowOf(app).nextStartedService.component!!.className,
            )
            assertNull(shadowOf(app).nextStartedService)
            app.link.value = Link(LinkPhase.DONE, car.id)
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(app.gps.value.linked)
            assertEquals(car.id, app.gps.value.car)
        } finally {
            service.destroy()
        }
    }

    @Test
    fun delayedStartCannotLeaveAnOrphanRecording() {
        val service = Robolectric.buildService(TripService::class.java).create()
        try {
            app.link.value = Link(LinkPhase.FAILED, car.id)
            service.get().onStartCommand(command("old-owner"), 0, 1)
            assertTrue(app.gps.value.car.isEmpty())
        } finally {
            service.destroy()
        }
    }
}
