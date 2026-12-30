package io.github.panizzutti.pitstop

import android.net.Uri
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class PersistenceTest {
    @Test
    fun recoveredWindowSavesOnceAndUnclearPhotosStayInTheInbox() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as GarageApp
        app.store.open()
        val car = Vehicle("v1", "Garage test", capacityL = 60.0)
        app.store.edit { Book(vehicles = listOf(car)) }
        app.store.select(car.id)
        app.settings.edit().putInt("limit", 3).apply()
        val station =
            Station(
                "77",
                "Demo",
                "Test",
                44.0,
                12.0,
                listOf(
                    Price("Gasolio", 1800, true),
                    Price("HVO", 1700, true),
                ),
                LocalDate.now().toString(),
            )
        val start = System.currentTimeMillis()
        val watch = app.watch
        watch.begin(start, listOf(station))
        val window = requireNotNull(watch.inbox.value.active)
        assertEquals(3, window.limit)
        val hits =
            listOf(
                PhotoHit(Receipt(quantity = 15.0, total = 27.0, price = 1.8)),
                PhotoHit(Receipt(quantity = 25.0, total = 42.5, price = 1.7)),
                PhotoHit(Receipt(odometer = 45220.0, distanceUnit = "km"), true),
            )
        val scanned = window.copy(hits = hits, seen = listOf(1, 2, 3))
        watch.update(scanned)
        val recovered = Watch(app)
        recovered.open()
        assertEquals(scanned, recovered.inbox.value.active)
        assertEquals("saved", recovered.finish(false))
        assertEquals("saved", watch.finish(false)) // re-delivery after durable database commit
        val reopened = Store(app)
        reopened.open()
        val local = reopened.state.value
        assertTrue(local.ready)
        assertEquals(car, local.car)
        assertEquals(listOf("Gasolio", "HVO"), local.book.fills.map { it.fuel })
        assertEquals(6950L, local.book.summary(car.id).fuelSpent)
        assertEquals(listOf(false, true), local.book.fills.map { it.full })
        watch.begin(start + WINDOW + 1, listOf(station))
        val uncertain = requireNotNull(watch.inbox.value.active).copy(hits = hits.take(2))
        watch.update(uncertain)
        assertEquals("review", watch.finish(false))
        recovered.open()
        assertEquals(uncertain, recovered.inbox.value.pending.single())
        assertEquals(2, app.store.state.value.book.fills.size)
        recovered.dismiss(uncertain.id)
        watch.open()
        assertEquals(Inbox(), watch.inbox.value)
        reopened.close()
    }

    @Test
    fun privateStationsAreLocalAndRequireReview() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as GarageApp
        app.store.open()
        val watch = app.watch
        watch.addPlace("Roadside stop", 52.0, 5.0)
        val reopened = Watch(app)
        reopened.open()
        val place = reopened.nearbyPlaces(52.0005, 5.0).single()
        assertTrue(place.personal)
        assertTrue(reopened.nearbyPlaces(52.01, 5.0).isEmpty())
        assertFalse(
            codec.encodeToString(Book.serializer(), app.store.state.value.book).contains(place.name)
        )
        val date = LocalDate.now().toString()
        val listed =
            Station("18", "Nearby", "", 52.0, 5.0, listOf(Price("Gasolio", 1800, true)), date)
        val window =
            StopBatch(
                car = "v1",
                started = 1,
                date = date,
                stations = listOf(place, listed),
                limit = 3,
                full = true,
                auto = true,
                hits = listOf(PhotoHit(Receipt(price = 1.8))),
            )
        assertNull(window.matchingStation())
        assertEquals(listed, window.copy(stations = listOf(listed)).matchingStation())
        reopened.removePlace(place.id)
        watch.open()
        assertTrue(watch.inbox.value.places.isEmpty())
    }

    @Test
    fun localEditsAndRestoresAreAtomic() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as GarageApp
        app.store.open()
        val original =
            Book(
                vehicles = listOf(Vehicle("car", "Example")),
                drives =
                    listOf(
                        Drive(
                            "d1",
                            "car",
                            "BT",
                            listOf(Reading(1700000000000L, volts = 12.4, mil = false)),
                            listOf("P0301"),
                        )
                    ),
            )
        app.store.restore(original)
        val bad = original.copy(vehicles = emptyList())
        assertTrue(runCatching { app.store.restore(bad) }.isFailure)
        val reopened = Store(app)
        reopened.open()
        assertEquals(original, reopened.state.value.book)
        assertEquals(0L, reopened.state.value.lastSync)
        reopened.edit { it.withoutCar("car") }
        val empty = Store(app)
        empty.open()
        assertEquals(Book(), empty.state.value.book)
        reopened.close()
        empty.close()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun offlinePhotoThroughAndroidDecoderWhenAvailable() {
        val fixtures = System.getenv("PITSTOP_FIXTURES")
        org.junit.Assume.assumeTrue(fixtures != null)
        val uri = Uri.parse("content://example.test/receipt.png")
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        org.robolectric.Shadows.shadowOf(resolver)
            .registerInputStream(uri, File(fixtures, "pump-test.png").inputStream())
        val scan = runBlocking { Scanner.inspectStop(Scanner.photo(resolver, uri)) }
        assertEquals(Engine.DISPLAY, scan?.engine)
        assertFalse(requireNotNull(scan).receipt.mismatch())
        val expected =
            File(fixtures, "pump-values.csv").readText().trim().substringBefore(",").toCents()
        assertEquals(expected, totalCents(scan.receipt.quantity!!, scan.receipt.price!!))
        assertNull(scan.receipt.fuel)
    }
}
