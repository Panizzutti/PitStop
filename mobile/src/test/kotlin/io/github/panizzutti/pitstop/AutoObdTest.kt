@file:Suppress("DEPRECATION")

package io.github.panizzutti.pitstop

import android.Manifest
import android.bluetooth.*
import android.companion.CompanionDeviceManager
import android.content.Intent
import android.os.Looper
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.stops.*
import io.github.panizzutti.pitstop.ui.*
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class AutoObdTest {
    private val app
        get() = RuntimeEnvironment.getApplication() as GarageApp

    private val registry
        get() = app.adapters

    private val car = Vehicle("blue", "Test garage")
    private val other = Vehicle("red", "Other vehicle")
    private val elm = Endpoint("BT", "02:00:00:00:08:11")
    private val radio = CarRadio("02:00:00:00:08:12", "Car audio")
    private val bt
        get() = app.getSystemService(BluetoothManager::class.java).adapter

    private val cdm
        get() = app.getSystemService(CompanionDeviceManager::class.java)

    @Before
    fun init() {
        runBlocking {
            app.store.open()
            app.store.edit { Book(vehicles = listOf(car, other)) }
            app.store.select(car.id)
        }
        shadowOf(Looper.getMainLooper()).idle()
        shadowOf(app).grantPermissions(*connectionPermissions("BT").toTypedArray())
        shadowOf(bt).setEnabled(true)
        listOf(elm.address, radio.address).forEach {
            shadowOf(bt.getRemoteDevice(it)).setBondState(BluetoothDevice.BOND_BONDED)
        }
    }

    private fun send(address: String, connected: Boolean = true) {
        RadioReceiver()
            .onReceive(
                app,
                Intent(
                        if (connected) BluetoothDevice.ACTION_ACL_CONNECTED
                        else BluetoothDevice.ACTION_ACL_DISCONNECTED
                    )
                    .putExtra(BluetoothDevice.EXTRA_DEVICE, bt.getRemoteDevice(address)),
            )
    }

    @Test
    fun oldConnectionMigratesOnlyForOneKnownVehicleAndNeverResurrects() {
        val prefs = app.settings
        fun old() {
            prefs.edit().putInt("mode", 0).putString("bt", elm.address.lowercase()).commit()
        }
        old()
        registry.migrate(Local(book = Book(vehicles = listOf(car)), ready = false))
        assertTrue(registry.saved.value.isEmpty())
        assertTrue(prefs.contains("bt"))
        registry.migrate(app.store.state.value)
        assertTrue(registry.saved.value.isEmpty())
        assertFalse(prefs.contains("bt"))
        old()
        registry.migrate(Local(book = Book(vehicles = listOf(car)), ready = true))
        assertEquals(elm, registry.saved.value[car.id]?.endpoint)
        assertTrue(registry.saved.value.getValue(car.id).canResume)
        assertFalse(prefs.contains("bt"))
        registry.forget(car.id)
        assertTrue(AdapterRegistry(prefs).saved.value.isEmpty())
    }

    @Test
    fun wifiIsPrivateAndManualAndNeverUsedToStartFromTheCar() {
        val key = registry.remember(car.id, Endpoint("WIFI", "192.168.0.10"), "LAN")
        registry.automatic(car.id, true)
        assertFalse(registry.bindRadio(car.id, radio))
        assertFalse(registry.eligible(car.id, key))
        assertFalse(Endpoint("WIFI", "198.51.100.1").valid())
        assertFalse(Endpoint("WIFI", "192.168.0.10", 65536).valid())
        assertFalse(Endpoint("BT", "broken").valid())
    }

    @Test
    fun savedChoiceSurvivesProcessRestartAndStopOnlyPausesThisVisit() {
        registry.remember(car.id, elm, "Own adapter")
        assertTrue(registry.bindRadio(car.id, radio))
        val before = registry.saved.value.getValue(car.id)
        assertEquals(radio, before.radio)
        assertEquals(before, AdapterRegistry(app.settings).saved.value[car.id])
        assertEquals(before, registry.remember(car.id, elm, "Own adapter"))
        registry.pause(car.id)
        assertFalse(registry.eligible(car.id, before))
        registry.onOpen()
        assertTrue(registry.eligible(car.id, before))
        registry.automatic(car.id, false)
        registry.onOpen()
        assertFalse(registry.eligible(car.id, before))
        assertFalse(registry.remember(car.id, elm, "Own adapter").automatic)
        assertNull(registry.match(radio.address))
    }

    @Test
    fun notificationStopPreventsAnImmediateNewSearch() {
        val saved = registry.remember(car.id, elm, "Simulated")
        app.link.value = Link(LinkPhase.READING, car.id)
        val service = Robolectric.buildService(ObdService::class.java).create()
        try {
            service.get().onStartCommand(Intent().setAction("STOP"), 0, 2)
            assertFalse(registry.eligible(car.id, saved))
        } finally {
            service.destroy()
        }
    }

    @Test
    fun pairedEntryRequiresOnlyConnectAndNotificationsNotScanOrLocation() {
        val a = registry.remember(car.id, elm, "Test")
        assertFalse(connectionPermissions("BT").contains(Manifest.permission.BLUETOOTH_SCAN))
        assertFalse(connectionPermissions("BLE").contains(Manifest.permission.ACCESS_FINE_LOCATION))
        assertTrue(connectionPermissions("BLE", true).contains(Manifest.permission.BLUETOOTH_SCAN))
        assertEquals(Search.IDLE, app.automaticAccess(a))
        shadowOf(bt).setEnabled(false)
        assertEquals(Search.DISABLED, app.automaticAccess(a))
        shadowOf(bt).setEnabled(true)
        shadowOf(bt.getRemoteDevice(elm.address)).setBondState(BluetoothDevice.BOND_NONE)
        assertEquals(Search.UNPAIRED, app.automaticAccess(a))
        shadowOf(app).denyPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        assertEquals(Search.PERMISSION, app.automaticAccess(a))
        assertNull(shadowOf(app).nextStartedService)
    }

    @Test
    fun carRadioIsNotTheAdapterAndMayOnlyBelongToOneVehicle() {
        registry.remember(car.id, elm, "ELM")
        assertFalse(registry.bindRadio(car.id, CarRadio(elm.address, "ELM")))
        assertTrue(registry.bindRadio(car.id, radio))
        registry.remember(other.id, elm, "ELM")
        assertFalse(registry.bindRadio(other.id, radio))
        assertEquals(car.id, registry.match(radio.address))
        registry.prune(setOf(other.id))
        assertNull(registry.match(radio.address))
        assertEquals(setOf(other.id), registry.saved.value.keys)
    }

    @Test
    fun onlyAssociatedStereoStartsOneBoundedLookupAndNoGps() {
        registry.remember(car.id, elm, "ELM")
        registry.bindRadio(car.id, radio)
        val shadow = shadowOf(app)
        send(elm.address)
        send(radio.address)
        assertNull(shadow.nextStartedService)
        shadowOf(cdm).addAssociation(radio.address)
        send(radio.address)
        val wake = shadow.nextStartedService
        assertEquals(RadioStartService::class.java.name, wake?.component?.className)
        assertEquals(car.id, wake?.getStringExtra("car"))
        assertEquals(car.id, registry.starting.value)
        send(radio.address)
        send(elm.address, false)
        assertEquals(car.id, registry.starting.value)
        send(radio.address, false)
        assertNull(registry.starting.value)
        assertNull(shadow.nextStartedService)
        assertFalse(app.link.value.active)
        assertTrue(app.gps.value.car.isEmpty())
    }

    @Test
    fun disabledConnectionOrAnotherSessionCannotBeTakenOverByBluetooth() {
        registry.remember(car.id, elm, "ELM")
        registry.bindRadio(car.id, radio)
        shadowOf(cdm).addAssociation(radio.address)
        registry.automatic(car.id, false)
        send(radio.address)
        registry.automatic(car.id, true)
        app.link.value = Link(LinkPhase.READING, other.id)
        send(radio.address)
        assertNull(shadowOf(app).nextStartedService)
        assertNull(registry.starting.value)
    }

    @Test
    fun appOpenWillNotProbeWhileReplacingAGarageOrDrivingAnotherCar() {
        val ui = GarageUi(app)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(ui.mayStartObd(car.id))
        assertFalse(ui.mayStartObd(other.id))
        ui.demo(true)
        assertFalse(ui.mayStartObd(car.id))
        ui.demo(false)
        ui.restore = Book()
        assertFalse(ui.mayStartObd(car.id))
        ui.restore = null
        app.gps.value = GpsStatus(car = other.id)
        assertFalse(ui.mayStartObd(car.id))
        app.gps.value = GpsStatus()
        app.link.value = Link(LinkPhase.STORAGE, car.id)
        assertFalse(ui.mayStartObd(car.id))
    }

    private class Wire(val responds: Boolean = true, val block: Boolean = false) : ElmChannel {
        val opened = CountDownLatch(1)
        val closed = CountDownLatch(1)
        val closes = AtomicInteger()
        var calls = 0

        override fun connect() {
            calls++
            opened.countDown()
            if (block) {
                closed.await(2, TimeUnit.SECONDS)
                throw IOException()
            }
        }

        override fun query(command: String, timeoutMs: Long) =
            when {
                command.startsWith("AT") -> "OK"
                responds && command == "0100" -> "41 00 00 18 00 00"
                responds && command == "010C" -> "41 0C 0C 80"
                responds && command == "010D" -> "41 0D 00"
                else -> "NO DATA"
            }

        override fun close() {
            closes.incrementAndGet()
            closed.countDown()
        }
    }

    @Test
    fun silentEcuCannotStartGpsAndRetryBacksOff() {
        val channel = Wire(responds = false)
        app.settings.edit().putBoolean(TripService.key(car.id), true).commit()
        val failure = runBlocking {
            probeAdapter({ channel }, { ElmSession(it) }) { error("must not start") }
        }
        assertEquals(Search.IGNITION, failure)
        assertEquals(1, channel.closes.get())
        assertNull(shadowOf(app).nextStartedService)
        assertEquals(listOf(5000L, 15000L, 30000L, 60000L, 60000L), (0..4).map(::retryDelay))
    }

    @Test
    fun canceledSearchClosesBlockedConnectWithoutWaitingForBluetoothTimeout() {
        val channel = Wire(block = true)
        runBlocking {
            val probe =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    probeAdapter({ channel }, { ElmSession(it) }) { true }
                }
            assertTrue(channel.opened.await(1, TimeUnit.SECONDS))
            withTimeout(1200) { probe.cancelAndJoin() }
        }
        assertEquals(1, channel.closes.get())
        assertEquals(0L, channel.closed.count)
    }

    @Test
    fun stoppingTheSearchBeforeHandoffDropsThePreparedAdapter() {
        val channel = Wire()
        val selected = registry.remember(car.id, elm, "ELM")
        runBlocking {
            registry.search(
                car.id,
                selected,
                { Search.IDLE },
                {
                    registry.pause(car.id)
                    channel
                },
                { ElmSession(it) },
            ) {
                error("stale handoff")
            }
        }
        assertEquals(1, channel.closes.get())
        assertEquals(Search.IDLE, registry.search.value.phase)
    }

    @Test
    fun successfulProbeIsConsumedOnceWithNoSecondBluetoothConnection() {
        val channel = Wire()
        val saved = registry.remember(car.id, elm, "ELM")
        runBlocking {
            registry.search(car.id, saved, { Search.IDLE }, { channel }, { ElmSession(it) }) {
                ObdService.start(app, car.id, elm, it)
            }
        }
        val session = app.link.value.session
        assertTrue(session.isNotBlank())
        assertNull(registry.take("old"))
        val prepared = registry.take(session)
        assertSame(channel, prepared?.channel)
        assertTrue(prepared?.first?.hasValues() == true)
        assertNull(registry.take(session))
        assertEquals(1, channel.calls)
        assertEquals(0, channel.closes.get())
        assertEquals(Search.IDLE, registry.search.value.phase)
    }

    @Test
    fun carAudioDoesNotStartAfterRevocationOrUnpairing() {
        registry.remember(car.id, elm, "ELM")
        registry.bindRadio(car.id, radio)
        shadowOf(cdm).addAssociation(radio.address)
        shadowOf(app).denyPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        send(radio.address)
        assertNull(registry.starting.value)
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        shadowOf(bt.getRemoteDevice(elm.address)).setBondState(BluetoothDevice.BOND_NONE)
        send(radio.address)
        assertNull(registry.starting.value)
        assertNull(shadowOf(app).nextStartedService)
        shadowOf(bt.getRemoteDevice(elm.address)).setBondState(BluetoothDevice.BOND_BONDED)
        send(radio.address)
        assertEquals(car.id, registry.starting.value)
    }

    @Test
    fun carAudioWithBackgroundLocationStartsGpsForExactlyTheSameSession() {
        shadowOf(app)
            .grantPermissions(
                *TripService.permissions(),
                Manifest.permission.ACCESS_BACKGROUND_LOCATION,
            )
        app.settings.edit().putBoolean(TripService.key(car.id), true).commit()
        val channel = Wire()
        assertTrue(
            ObdService.start(
                app,
                car.id,
                elm,
                PreparedElm(channel, ElmSession(channel)),
                fromRadio = true,
            )
        )
        val obd = shadowOf(app).nextStartedService
        val gps = shadowOf(app).nextStartedService
        assertEquals(ObdService::class.java.name, obd.component!!.className)
        assertEquals(TripService::class.java.name, gps.component!!.className)
        assertEquals(car.id, gps.getStringExtra("car"))
        assertEquals(obd.getStringExtra("session"), gps.getStringExtra("owner"))
        assertEquals(app.link.value.session, gps.getStringExtra("owner"))
        assertNull(registry.deferredGps)
        assertNull(shadowOf(app).nextStartedService)
    }

    @Test
    fun backgroundBluetoothDefersGpsUntilVisibleWhenOnlyWhileInUseIsGranted() {
        shadowOf(app).grantPermissions(*TripService.permissions())
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        app.settings.edit().putBoolean(TripService.key(car.id), true).commit()
        val channel = Wire()
        assertTrue(
            ObdService.start(
                app,
                car.id,
                elm,
                PreparedElm(channel, ElmSession(channel)),
                fromRadio = true,
            )
        )
        assertEquals(app.link.value.session, registry.deferredGps)
        assertEquals(
            ObdService::class.java.name,
            shadowOf(app).nextStartedService.component!!.className,
        )
        assertNull(shadowOf(app).nextStartedService)
    }
}
