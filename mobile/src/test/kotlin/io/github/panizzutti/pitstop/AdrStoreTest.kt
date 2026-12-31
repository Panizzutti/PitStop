package io.github.panizzutti.pitstop

import android.speech.RecognizerIntent
import io.github.panizzutti.pitstop.adr.*
import io.github.panizzutti.pitstop.i18n.Language
import io.github.panizzutti.pitstop.ui.*
import java.util.Locale
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class AdrStoreTest {
    private val catalog
        get() = AdrTest.catalog

    @Test
    fun packagedCatalogueIsReadableWithoutNetwork() {
        val app = RuntimeEnvironment.getApplication() as GarageApp
        app.assets.open("adr/uses.tsv").bufferedReader().use { uses ->
            app.assets.open("adr/goods.tsv").bufferedReader().use { entries ->
                assertEquals(Catalog.COUNT, Catalog.read(uses, entries).goods.size)
            }
        }
    }

    @Test
    fun logsSurviveRestartsAndEditsAndAreSeparateFromTheGarage() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as GarageApp
        val first = freshSighting(Plate("1203", "33"), 100)
        val second = freshSighting(Plate("0004"), 200)
        val third = freshSighting(Plate("1203", "33"), 300)
        val fixed = second.copy(plate = Plate("1202", "30"))
        RoadLog(app).use { log ->
            assertTrue(log.open().history.isEmpty())
            log.add(first, catalog)
            log.add(second, catalog)
            log.add(third, catalog)
            val state = log.open()
            assertEquals(2, state.seen.size)
            assertEquals(listOf(third, first), state.seen["1203"]!!.items)
            assertEquals(listOf(third, fixed, first), log.replace(fixed, catalog).history)
        }
        RoadLog(app).use { log ->
            val stored = log.open().history
            assertEquals(listOf(third, fixed, first), stored)
            assertTrue(
                runCatching { log.add(freshSighting(Plate("1202", "33")), catalog) }.isFailure
            )
            assertTrue(
                runCatching { log.merge(listOf(freshSighting(Plate("1993")), second), catalog) }
                    .isFailure
            )
            assertTrue(runCatching { log.merge(listOf(second, second), catalog) }.isFailure)
            assertEquals(stored, log.open().history)
            assertEquals(listOf(third, first), log.remove(fixed.id).history)
            val json = SightingsBackup.encode(Journal(stored))
            val restored = SightingsBackup.decode(json, catalog)
            assertEquals(stored, log.merge(restored, catalog).history)
            assertEquals(stored, log.merge(restored, catalog).history)
        }
        app.store.open()
        assertTrue(app.store.state.value.book.vehicles.isEmpty())
    }

    @Test
    fun localLogSerialisesConcurrentSightings() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as GarageApp
        RoadLog(app).use { log ->
            val hits = (1L..16L).map { freshSighting(Plate("1977", "22"), it) }
            coroutineScope { hits.map { h -> async { log.add(h, catalog) } }.awaitAll() }
            assertEquals(hits.reversed(), log.open().history)
        }
    }

    @Test
    fun speechRequestsOneLanguageAndOfflineAndVoicesPreferQualityThenAccentAndLatency() {
        for (italian in listOf(true, false)) {
            val intent = recognitionIntent(Language.legacy(italian))
            assertEquals(RecognizerIntent.ACTION_RECOGNIZE_SPEECH, intent.action)
            assertEquals(
                if (italian) "it-IT" else "en-GB",
                intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE),
            )
            assertTrue(intent.getBooleanExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false))
            assertEquals(5, intent.getIntExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 0))
        }
        val choices =
            listOf(
                ReaderVoice("en", Locale.UK, 200, 100),
                ReaderVoice("it", Locale.ITALY, 400, 310),
                ReaderVoice("gb", Locale.UK, 400, 300),
                ReaderVoice("fast", Locale.UK, 400, 100),
                ReaderVoice("us", Locale.US, 400, 150),
            )
        assertEquals(listOf("it"), choices.ranked(Language.IT).map { it.id })
        assertEquals(listOf("fast", "gb", "us", "en"), choices.ranked(Language.EN).map { it.id })
    }
}
