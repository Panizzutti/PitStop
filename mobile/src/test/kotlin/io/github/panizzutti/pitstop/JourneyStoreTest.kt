package io.github.panizzutti.pitstop

import android.content.Intent
import android.net.Uri
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.journal.*
import io.github.panizzutti.pitstop.ui.shareMoment
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class JourneyStoreTest {
    private val app
        get() = RuntimeEnvironment.getApplication() as GarageApp

    private val car = Vehicle(name = "Test")
    private val at = 1_700_000_000_000L

    @Test
    fun markPersistsWithoutCoordinatesOrNotesInBookAndCannotBeResurrected() = runBlocking {
        app.store.open()
        app.store.edit { Book(vehicles = listOf(car)) }
        val db = app.journal
        val b = db.moments
        fun next(i: Int) = b.push(car.id, "token", null, Reading(at + i * 1000L, rpm = 1500.0 + i))
        next(0)
        assertEquals(Mark.OK, b.mark(car.id, "token", at))
        db.flush()
        val card = db.cards(car.id).single()
        db.annotate(car.id, card.id, "quiet rattle")
        (1..10).forEach(::next)
        db.flush()
        JourneyStore(app).use { other ->
            val row = other.moment(car.id, card.id)!!
            assertEquals(11, row.points.size)
            assertEquals("quiet rattle", row.note)
            assertNull(other.moment("other", card.id))
            assertTrue(other.cards("other").isEmpty())
            assertEquals(1510.0, other.cards(car.id).single().peakRpm!!, 0.0)
        }
        assertFalse(codec.encodeToString(app.store.state.value.book).contains("rattle"))
        db.delete(car.id, card.id)
        next(15)
        b.finish("token")
        db.flush()
        assertTrue(db.cards(car.id).isEmpty())
        assertFalse(db.failed.value)
    }

    @Test
    fun fullWindowRoundTripsAtTenHzWithReplacementsAndBoundedWrites() = runBlocking {
        app.store.open()
        app.store.edit { Book(vehicles = listOf(car)) }
        val db = app.journal
        val b = db.moments
        fun sample(ms: Int) = Reading(at + ms, rpm = 1500.0 + ms / 100.0, speed = 80.0)
        fun push(ms: Int) = b.push(car.id, "token", "trip", sample(ms))
        (-80000..0 step 100).forEach(::push)
        assertEquals(Mark.OK, b.mark(car.id, "token", at))
        push(50)
        for (ms in 100..65000 step 100) {
            push(ms)
            if (ms == 5000) push(5020)
        }
        b.finish("token")
        db.flush()
        assertFalse(db.failed.value)
        val card = db.cards(car.id).single()
        val expected =
            (-60000..60000 step 100).map { sample(if (it == 5000) 5020 else it) }.toMutableList()
        expected.add(601, sample(50))
        assertEquals(1202, expected.size)
        assertEquals(expected.size, card.count)
        assertEquals(2100.0, card.peakRpm!!, 0.0)
        JourneyStore(app).use { other ->
            val saved = other.moment(car.id, card.id)!!
            assertEquals(expected, saved.points)
            assertEquals("trip", saved.drive)
        }
        val sql = db.readableDatabase
        sql.rawQuery(
                "SELECT count(*),max(length(c.data)),length(m.data) FROM moment_chunk c JOIN moment m ON c.id=m.id",
                null,
            )
            .use {
                assertTrue(it.moveToFirst())
                assertEquals(12, it.getInt(0))
                assertTrue(it.getInt(1) < it.getInt(2) / 2)
            }
        db.delete(car.id, card.id)
        sql.rawQuery("SELECT id FROM moment_chunk", null).use { assertFalse(it.moveToFirst()) }
    }

    @Test
    fun upgradesOriginalSingleBlobWithoutLosingNotesOrSamples() = runBlocking {
        app.store.open()
        app.store.edit { Book(vehicles = listOf(car)) }
        val reading = Reading(at, rpm = 960.0)
        val db = app.journal
        db.moments.push(car.id, "legacy", null, reading)
        assertEquals(Mark.OK, db.moments.mark(car.id, "legacy", at))
        db.flush()
        val card = db.cards(car.id).single()
        db.moments.forget(card.id)
        db.annotate(car.id, card.id, "note")
        db.writableDatabase.execSQL("DROP TABLE moment_chunk")
        db.writableDatabase.version = 1
        db.close()
        JourneyStore(app).use { other ->
            assertEquals(2, other.readableDatabase.version)
            val saved = other.moment(car.id, card.id)!!
            assertEquals(listOf(reading), saved.points)
            assertEquals("note", saved.note)
        }
    }

    @Test
    fun mechanicReceivesJustOneReadOnlyFileWithRelativeTimes() = runBlocking {
        val clip =
            Moment(
                "private-marker",
                car.id,
                "private-session",
                at,
                listOf(
                    Reading(at - 400L, rpm = 1560.0, odometer = 123456.0),
                    Reading(at + 250L, rpm = 1570.0),
                ),
                "private-note",
            )
        val intent = shareMoment(app, clip)
        assertEquals(Intent.ACTION_SEND, intent.action)
        assertEquals("text/csv", intent.type)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, intent.flags)
        assertEquals(1, intent.clipData!!.itemCount)
        val uri = intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)!!
        assertEquals(intent.clipData!!.getItemAt(0).uri, uri)
        assertEquals("content", uri.scheme)
        assertEquals(app.packageName + ".updates", uri.authority)
        assertEquals("moments", uri.pathSegments.first())
        val csv = app.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
        assertEquals(clip.csv(), csv)
        assertTrue(csv.contains("\n-400,1560.0,"))
        assertTrue(csv.contains("\n250,1570.0,"))
        for (token in listOf(car.id, "private", at.toString(), "123456", "latitude", "longitude")) {
            assertFalse(csv.contains(token))
            assertFalse(uri.toString().contains(token))
        }
    }

    @Test
    fun onlyExplicitRoutesSurviveAndDeletingTheCarPrunesBoth() = runBlocking {
        app.store.open()
        val trip =
            Drive(
                car = car.id,
                source = "GPS",
                samples =
                    listOf(
                        Reading(at, motion = Motion(0.0)),
                        Reading(at + 15000, motion = Motion(.1)),
                    ),
            )
        app.store.edit { Book(vehicles = listOf(car), drives = listOf(trip)) }
        val points =
            listOf(
                TracePoint(at, 45.12345, 9.23456, true),
                TracePoint(at + 15000, 45.1243, 9.23456),
            )
        val db = app.journal
        db.append(car.id, trip.id, points)
        assertTrue(db.trace(car.id, trip.id, at, at + 15000).isEmpty())
        app.settings.edit().putBoolean(traceKey(car.id), true).apply()
        db.append(car.id, trip.id, points)
        db.append(car.id, trip.id, points)
        assertEquals(points, db.trace(car.id, trip.id, at, at + 15000))
        assertTrue(db.trace("other", trip.id, at, at + 15000).isEmpty())
        assertEquals(points.take(1), db.trace(car.id, trip.id, at, at + 2))
        assertFalse(codec.encodeToString(app.store.state.value.book).contains("45.12345"))
        db.eraseRoutes(car.id, trip.id)
        assertTrue(db.trace(car.id, trip.id, at, at + 15000).isEmpty())
        db.append(car.id, trip.id, points)
        db.moments.push(car.id, "a", null, Reading(at, speed = 10.0))
        assertEquals(Mark.OK, db.moments.mark(car.id, "a", at))
        db.moments.finish("a")
        db.flush()
        assertEquals(1, db.cards(car.id).size)
        app.store.edit { it.withoutCar(car.id) }
        db.prune()
        assertTrue(db.trace(car.id, trip.id, at, at + 15000).isEmpty())
        assertTrue(db.cards(car.id).isEmpty())
        assertFalse(db.failed.value)
    }
}
