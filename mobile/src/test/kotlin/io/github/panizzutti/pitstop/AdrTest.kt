package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.adr.*
import io.github.panizzutti.pitstop.i18n.Language
import java.io.File
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class AdrTest {
    companion object {
        val catalog by lazy {
            val root =
                listOf(File("src/main/assets/adr"), File("mobile/src/main/assets/adr"))
                    .first(File::isDirectory)
            root.resolve("uses.tsv").bufferedReader().use { uses ->
                root.resolve("goods.tsv").bufferedReader().use { Catalog.read(uses, it) }
            }
        }
    }

    @Test
    fun upperRowIsPreservedAcrossDictationAndCannotBeOverridden() {
        val r = PlateReader.interpret(catalog, listOf("one two zero three"), enteredHin = "33")
        assertTrue(r.certain)
        assertEquals(Plate("1203", "33"), r.choices.single())
        assertFalse(PlateReader.interpret(catalog, listOf("1202"), enteredHin = "33").certain)
        assertTrue(
            PlateReader.interpret(catalog, listOf("30/1202"), enteredHin = "33").choices.isEmpty()
        )
        assertTrue(PlateReader.interpret(catalog, listOf("1402"), enteredHin = "X423").certain)
    }

    @Test
    fun allCardsSpeakInEveryLanguageAndAllTopRowsResolveToOneBottomNumber() {
        assertEquals(2351, catalog.goods.size)
        assertEquals(2347, catalog.goods.count { it.status != "new" })
        assertEquals(378, catalog.goods.count { it.adrClass == "1" })
        assertEquals(
            listOf("3561", "3562", "3563", "3564"),
            catalog.goods.filter { it.status == "new" }.map { it.un },
        )
        for (g in catalog.goods) {
            assertEquals(g.un, PlateReader.read("ONU " + g.un)?.un)
            assertFalse(g.un, g.variants.isEmpty())
            for (hin in g.hazards + "") {
                val p = Plate(g.un, hin)
                assertTrue(p.shown, catalog.matches(p))
                assertEquals(p.shown, p, PlateReader.read(p.shown))
                for (it in Language.entries) {
                    val story = g.narrate(hin, it)
                    assertTrue(
                        g.un + " " + it.code + " " + story.length,
                        story.length in 60..825 && !story.contains("null"),
                    )
                    assertTrue(g.un, g.name(it).isNotBlank() && g.use(it).length > 20)
                    val report = g.report(hin, it)
                    assertTrue(g.un, report.risks.isNotEmpty() && report.explosion.length > 18)
                    assertTrue(g.un, report.labels.all { l -> riskName(l, it).isNotEmpty() })
                    if (hin.startsWith("X")) assertTrue(g.un, report.risks.first().contains("X"))
                }
            }
        }
    }

    @Test
    fun numberedPanelSupportsLeadingZeroesWordsLettersAndTwoLines() {
        val samples =
            mapOf(
                Plate("1203") to
                    listOf(
                        "1203",
                        "UN1203",
                        "ONU 1203",
                        "ONU 1.203",
                        "o n u uno due zero tre",
                        "1 2 0 3",
                        "one two zero three",
                        "one two oh three",
                        "one thousand two hundred and three",
                        "twelve oh three",
                        "dodici zero tre",
                        "Cerca codice ONU milleduecentotre",
                        "mille duecento tre",
                        "un 12 03",
                        "U.N. 12-03",
                        "12:03",
                    ),
                Plate("3082") to
                    listOf(
                        "tremilaottantadue",
                        "three zero eight two",
                        "thirty eighty two",
                        "trenta ottantadue",
                    ),
                Plate("0337") to listOf("zero tre tre sette", "oh double three seven", "UN0337"),
                Plate("0004") to listOf("zero zero zero quattro", "triple zero four", "0004"),
                Plate("1203", "33") to
                    listOf(
                        "33 / 1203",
                        "33 ONU 1203",
                        "trenta tré barra uno due zero tre",
                        "33\n1203",
                        "33 1203",
                        "trentatré sopra dodici zero tre",
                        "thirty three over twelve oh three",
                        "331203",
                    ),
                Plate("1402", "X423") to
                    listOf(
                        "X423 1402",
                        "ics quattro due tre barra uno quattro zero due",
                        "X423/1402",
                    ),
                Plate("0331", "1.5D") to listOf("1.5D / 0331", "1,5 D 0331"),
            )
        for ((expected, inputs) in samples) for (input in inputs) assertEquals(
            input,
            expected,
            PlateReader.read(input),
        )
    }

    @Test
    fun mistakesAreNotSilentlyPaddedOrTurnedIntoSightings() {
        for (s in
            listOf(
                "",
                "0",
                "123",
                "uno due tre",
                "-1203",
                "11111",
                "X1203",
                "x",
                "UN12Z4",
                "33/120",
                "33/1203/1234",
                "🚛1203",
                "car 1203 then 1202",
                "call 1234",
                "0004 1234",
                "1.5D/",
                "33 1203 thanks",
                "3/1203",
                "numero ONU",
                "3".repeat(800),
            )) assertNull(s, PlateReader.read(s))
        assertNull(catalog["0000"])
        assertNull(catalog["9999"])
        assertFalse(catalog.matches(Plate("1203", "30")))
        assertFalse(catalog.matches(Plate("1202", "33")))
        assertTrue(catalog.matches(Plate("1202", "30")))
        assertTrue(catalog.matches(Plate("1203", "33")))
        assertTrue(catalog.matches(Plate("1993", "30")))
        assertTrue(catalog.matches(Plate("1993", "33")))
    }

    @Test
    fun lowConfidenceAndAlternativeRecognitionsRequireConfirmation() {
        fun hear(vararg samples: String, confidence: Float = -1f) =
            PlateReader.interpret(catalog, samples.toList(), floatArrayOf(confidence))
        assertTrue(hear("1203", "uno due zero tre").certain)
        assertTrue(hear("1203", confidence = .92f).certain)
        assertFalse(hear("1202", confidence = .3f).certain)
        assertFalse(hear("1203", "1202").certain)
        assertFalse(hear("0000", "1203").certain)
        assertFalse(hear("120", "1203").certain)
        assertEquals(0, hear("30/1203").choices.size)
    }

    @Test
    fun hazardContextAndUnknownContent() {
        assertEquals("Benzina", catalog["1203"]!!.name.it)
        assertEquals(listOf(128), catalog["1203"]!!.guides)
        assertTrue(catalog["1202"]!!.use.it.contains("HVO"))
        assertTrue(catalog["1965"]!!.narrate("23", true).contains("nube esplosiva"))
        assertTrue(catalog["1203"]!!.narrate("33", false).contains("vapour"))
        assertTrue(catalog["1993"]!!.generic)
        assertTrue(catalog["3082"]!!.use.it.contains("Non identifica"))
        assertTrue(catalog["3082"]!!.narrate("", true).contains("non basta"))
        assertTrue(catalog["1950"]!!.report("", true).uncertain)
        assertTrue(catalog["1977"]!!.report("22", true).risks.any { it.contains("freddo") })
        assertTrue(catalog["1073"]!!.report("225", true).risks.none { it.contains("asfissia") })
        assertEquals(listOf("2.3", "5.1", "8"), catalog["1017"]!!.labels("265"))
        assertTrue(catalog["0337"]!!.report("", true).explosion.contains("locali"))
        assertEquals(listOf("8", "5.1"), catalog["2031"]!!.labels("885"))
        assertEquals(listOf("8"), catalog["2031"]!!.labels("80"))
        assertTrue(catalog["3480"]!!.narrate("", false).contains("batteries"))
        assertTrue(catalog["3507"]!!.labels("").contains("7"))
        assertEquals(setOf("339", "39"), catalog["2348"]!!.hazards.toSet())
        assertEquals("old", catalog["2941"]!!.status)
        assertEquals("ban", catalog["0020"]!!.status)
        assertEquals("noadr", catalog["1845"]!!.status)
    }

    @Test
    fun searchableOfflineByNameAliasClassAndPlate() {
        assertEquals("1203", catalog.search("33/1203").single().un)
        assertEquals("1202", catalog.search("diesel").first().un)
        assertTrue(catalog.search("Gpl").any { it.un == "1965" })
        assertTrue(catalog.search("benzina").any { it.un == "1203" })
        assertTrue(catalog.search("gasoline").any { it.un == "1203" })
        assertTrue(catalog.search("HVO").any { it.un == "1202" })
        assertTrue(catalog.search("gasolio").any { it.un == "1202" })
        assertTrue(catalog.search("heizöl").any { it.un == "1202" })
        assertTrue(catalog.search("sans plomb").any { it.un == "1203" })
        assertTrue(catalog.search("propane").any { it.un == "1965" })
        assertTrue(catalog.search("litio").any { it.un == "3480" })
        assertTrue(catalog.search("X423").any { it.un == "1428" })
        assertTrue(catalog.search("00").any { it.un == "0004" })
        assertTrue(catalog.search("9999").isEmpty())
    }

    @Test
    fun rarityAnchorsAndDistinctDates() {
        assertEquals(7721, catalog.goods.sumOf { it.ticino })
        assertEquals(10, catalog.goods.count { it.destination > 0 })
        assertEquals(198203, catalog["1203"]!!.destination)
        assertEquals(Rarity.COMMON, catalog["1202"]!!.base)
        assertEquals(Rarity.RARE, catalog["1993"]!!.base)
        val g = catalog["0337"]!!
        assertEquals(Rarity.LEGENDARY, g.base)
        val p = Plate(g.un)
        val repeats = List(23) { i -> freshSighting(p, i.toLong()) }
        assertEquals(Rarity.LEGENDARY, g.rarity(Seen(repeats, ZoneOffset.UTC).days))
        val days = List(15) { i -> freshSighting(p, i * 86400000L) }
        val j = Journal(days + repeats)
        assertEquals(38, j.history.size)
        assertEquals(1, j.seen.size)
        assertEquals(days.last().id, j.seen.getValue(g.un).last.id)
        assertEquals(Rarity.COMMON, j.rank(g))
    }

    @Test
    fun backupsValidateEveryCodeAndPreserveTimes() {
        val journal =
            Journal(listOf(freshSighting(Plate("0004")), freshSighting(Plate("1203", "33"))))
        val encoded = SightingsBackup.encode(journal)
        assertEquals(journal.history, SightingsBackup.decode(encoded, catalog))
        for (bad in
            listOf(
                encoded.replace("1203", "1202"),
                encoded.replace("0004", "9999"),
                "{}",
                "[]",
                "bad",
            )) assertThrows(IllegalArgumentException::class.java) {
            SightingsBackup.decode(bad, catalog)
        }
    }
}
