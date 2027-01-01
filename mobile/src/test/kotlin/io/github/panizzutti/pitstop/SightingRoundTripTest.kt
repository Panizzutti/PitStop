package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.adr.*
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class SightingRoundTripTest {
    @Test
    fun anExportWithinTheSizeLimitCanBeReadEvenAfterMergingLargeLogs() {
        val hits =
            List(100_001) { i ->
                Sighting(
                    UUID(0L, i.toLong()).toString(),
                    Plate("1203", "33"),
                    1700000000000L + i * 30_000L,
                )
            }
        val journal = Journal(hits)
        val exported = SightingsBackup.encode(journal)
        assertTrue("size=" + exported.length, exported.toByteArray().size <= SightingsBackup.LIMIT)
        val restored = SightingsBackup.decode(exported, AdrTest.catalog)
        assertEquals(journal.history, restored)
    }

    @Test
    fun recognitionNeverAutoConfirmsAConflictBetweenTwoObservedValidCodes() {
        val catalog = AdrTest.catalog
        for (good in catalog.goods) {
            val alternative = if (good.un == "1202") "1203" else "1202"
            val heard =
                PlateReader.interpret(
                    catalog,
                    listOf(good.un, alternative),
                    floatArrayOf(.93f, .92f),
                )
            assertFalse(good.un, heard.certain)
            assertEquals(2, heard.choices.size)
        }
    }

    @Test
    fun everySpokenNumberSurvivesNaturalPausesWithUnsupportedLabelsRejected() {
        for (g in AdrTest.catalog.goods) {
            for (l in io.github.panizzutti.pitstop.i18n.Language.entries) {
                val speech = PlateReader.say(g.un, l).replace(", ", " ")
                val phrase = l("UN ", "ONU ") + speech
                assertEquals(phrase, Plate(g.un), PlateReader.read(phrase))
                assertNull(phrase, PlateReader.read(phrase + l(" cancel", " annulla")))
            }
        }
    }
}
