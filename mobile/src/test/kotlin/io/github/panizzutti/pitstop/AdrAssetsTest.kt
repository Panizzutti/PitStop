package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.adr.*
import io.github.panizzutti.pitstop.i18n.Language
import io.github.panizzutti.pitstop.ui.illustration
import java.io.File
import java.net.URI
import org.junit.Assert.*
import org.junit.Test

class AdrAssetsTest {
    private val catalog
        get() = AdrTest.catalog

    private val root =
        listOf(File("src/main/assets/adr"), File("mobile/src/main/assets/adr"))
            .first(File::isDirectory)

    private val assets = requireNotNull(root.parentFile)

    @Test
    fun eachRarityHasAShortCueAndADistinctMelody() {
        val raw = assets.parentFile.resolve("res/raw")
        val cues =
            listOf("", "simple_").flatMap { prefix ->
                Rarity.entries.map { rank ->
                    val bytes = raw.resolve("cue_${prefix}${rank.name.lowercase()}.wav").readBytes()
                    assertEquals("RIFF", String(bytes, 0, 4))
                    assertEquals("WAVE", String(bytes, 8, 4))
                    val header =
                        java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                    val bytesPerSecond = header.getInt(28)
                    assertEquals("data", String(bytes, 36, 4))
                    assertEquals(bytes.size - 44, header.getInt(40))
                    val seconds = (bytes.size - 44) / bytesPerSecond.toDouble()
                    assertTrue(
                        seconds in
                            if (prefix.isNotEmpty()) 0.1..0.5
                            else if (rank == Rarity.COMMON) 1.1..1.35 else 1.7..2.4
                    )
                    bytes.contentHashCode()
                }
            }
        assertEquals(10, cues.distinct().size)
    }

    @Test
    fun allCardsHaveArtAndATopicOfflineWithValidLocalizedLinks() {
        val data =
            root.resolve("topics.tsv").bufferedReader().use { titles ->
                root.resolve("photos.tsv").bufferedReader().use { photos ->
                    root.resolve("reading.tsv").bufferedReader().use { links ->
                        Reading.read(titles, photos, links)
                    }
                }
            }
        assertEquals(catalog.goods.map { it.un }.toSet(), data.keys)
        val files = data.values.mapNotNull { it.photo?.path?.substringAfterLast('/') }.toSet()
        assertTrue(files.size >= 50)
        assertEquals(files, root.resolve("photos").list()!!.toSet())
        for (name in files) {
            val bytes = root.resolve("photos/$name").readBytes()
            assertEquals("RIFF", String(bytes, 0, 4))
            assertEquals("WEBP", String(bytes, 8, 4))
        }
        val stored =
            Language.entries.associateWith { l ->
                val article = Article("placeholder", l, false)
                val index =
                    assets.resolve(article.snapshotPath).readLines().associate { row ->
                        val key = row.substringBefore('\t')
                        val a = article.copy(title = key)
                        val page = row.reader().buffered().use(a::introduction)!!
                        assertEquals(l.code + ".wikipedia.org", URI(page.source).host)
                        assertTrue(page.source.endsWith("?oldid=" + page.revision))
                        assertTrue(page.body.length in 30..12000)
                        assertFalse(page.body.contains("=="))
                        assertFalse(page.body.contains("http:"))
                        assertFalse(page.body.contains("https:"))
                        assertFalse(page.body.contains("\\n"))
                        key to page
                    }
                assertTrue(index.size > 600)
                index
            }
        assertEquals(
            mapOf(Language.EN to 959, Language.IT to 647),
            stored.mapValues { it.value.size },
        )
        assertEquals(
            Language.entries.map { it.code + ".tsv" }.toSet(),
            root.resolve("wiki").list()!!.toSet(),
        )
        val topics = mutableSetOf<String>()
        for (g in catalog.goods) {
            assertTrue(g.un, g.illustration in 0..31)
            val info = data.getValue(g.un)
            for (l in Language.entries) {
                val links = info.articles(l)
                assertFalse(g.un, links.isEmpty())
                assertEquals(g.un, l, links.first().language)
                for (link in links) {
                    assertNotNull(
                        g.un + " " + link.title,
                        stored.getValue(link.language)[link.title],
                    )
                    assertTrue(g.un, link.language == l || link.language == Language.EN)
                    assertTrue(link.title.isNotBlank())
                    val uri = URI(link.url)
                    assertEquals("https", uri.scheme)
                    assertEquals(link.language.code + ".wikipedia.org", uri.host)
                    assertEquals("/wiki/" + link.title.replace(' ', '_'), uri.path)
                    assertNull(uri.rawQuery)
                    assertNull(uri.fragment)
                }
            }
            topics += info.topic.en
        }
        assertTrue(topics.size >= 900)
        assertEquals("Gasolio", data.getValue("1202").articles(Language.IT).first().title)
        val petrol = data.getValue("1203").articles(Language.IT).first()
        assertEquals("Benzina", petrol.title)
        assertFalse(petrol.related)
        val local = assets.resolve(petrol.snapshotPath).bufferedReader().use(petrol::introduction)!!
        assertEquals(stored.getValue(Language.IT).getValue("Benzina").body, local.body)
        assertNull("Benzina speciale".reader().buffered().use(petrol::introduction))
        // The title "Colla" is a broader reading for the specific UN entry in Italian.
        assertTrue(data.getValue("1133").articles(Language.IT).first().related)
        assertFalse(data.getValue("1133").articles(Language.EN).first().related)
        assertEquals(295, data.values.count { Language.IT.code in it.broader })
        assertTrue(data.getValue("1993").articles(Language.IT).all { it.related })
        assertFalse(data.getValue("1993").topic.en.contains("Thiirane"))
    }

    @Test
    fun industryExamplesAreSearchableAndSpokenOnce() {
        val examples = catalog.goods.filter { it.industry != null }
        assertTrue(examples.size >= 439)
        assertTrue(catalog.goods.filter { it.base <= Rarity.UNCOMMON }.all { it.industry != null })
        assertEquals(Industry.entries.toSet(), examples.map { it.industry }.toSet())
        for (language in Language.entries) for (industry in Industry.entries) {
            val hits = catalog.search(industry.title(language)).map(Good::un).toSet()
            assertTrue(
                industry.name,
                hits.containsAll(examples.filter { it.industry == industry }.map(Good::un)),
            )
        }
        assertEquals(Industry.FOOD, catalog["1977"]!!.industry)
        assertTrue(catalog["3077"]!!.generic)
        assertTrue(catalog["3077"]!!.references.contains("zincOxide"))
        assertTrue(catalog["3077"]!!.use.it.contains("Un esempio"))
        for ((code, word) in
            listOf("3077" to "pneumatici", "2014" to "inchiostro", "1977" to "surgelare")) {
            assertEquals(1, Regex(word).findAll(catalog[code]!!.narrate("", true)).count())
        }
    }

    @Test
    fun narrationStartsWithTheMaterialAndKeepsTheDescriptionWithoutReadingBackTheCode() {
        val petrol = catalog["1203"]!!
        for (hin in listOf("", "33")) {
            assertTrue(petrol.narrate(hin, Language.IT).startsWith("Benzina. "))
            assertEquals("Benzina.", speechPhrases(petrol.narrate(hin, Language.IT)).first())
            assertTrue(petrol.narrate(hin, Language.EN).startsWith("Petrol. "))
        }
        for (g in catalog.goods) for (language in Language.entries) {
            val text = g.narrate("", language)
            val phrases = speechPhrases(text)
            assertFalse(g.un, text.contains(PlateReader.say(g.un, language)))
            assertTrue(g.un, phrases.first().length <= 86)
            assertTrue(g.un, phrases.all { it.isNotBlank() && it.length <= 158 })
            assertEquals(
                g.un,
                text.filterNot { it.isWhitespace() },
                phrases.joinToString("").filterNot { it.isWhitespace() },
            )
        }
        assertTrue(speechPhrases("   ").isEmpty())
    }

    @Test
    fun everySummaryHasAReferenceAndStaysShort() {
        val materialIds = mutableSetOf<String>()
        val used = mutableSetOf<String>()
        val sizes = mutableListOf<Int>()
        for (g in catalog.goods) {
            assertEquals(g.un, g.status == "new", g.tablePage == null)
            g.tablePage?.let { assertTrue(it in 302..553) }
            assertTrue(g.references.isNotEmpty())
            for (guide in g.guides) assertTrue(
                URI(Sources.ergUrl(guide)).fragment.startsWith("page=")
            )
            for (key in g.references) if (key != "A" && key != "W") {
                materialIds += key
                val ref = Sources.materials.getValue(key)
                assertEquals("https", URI(ref.url).scheme)
                assertNotNull(URI(ref.url).host)
                assertTrue(ref.title.isNotBlank())
            }
            for (l in Language.entries) {
                val text = g.use(l)
                if (l == Language.IT) used += text
                assertTrue(g.un, text.length in 25..165 && text.endsWith(".") && '\t' !in text)
                val spoken = g.narrate("", l)
                sizes += spoken.split(' ').size
                assertFalse(spoken.contains("Wikipedia"))
                assertFalse(spoken.contains("http"))
            }
        }
        assertEquals(Sources.materials.keys, materialIds)
        assertTrue(used.size > 1800)
        assertEquals(350, catalog["1203"]!!.tablePage)
        assertTrue(Sources.ergUrl(128).endsWith("#page=188"))
        assertTrue(catalog["1203"]!!.narrate("33", true).contains("Evapora facilmente"))
        assertTrue(catalog["1202"]!!.narrate("30", true).contains("acca vu o"))
        assertTrue(catalog["3257"]!!.narrate("", true).contains("Può essere bitume"))
        assertTrue(catalog["1202"]!!.use.it.contains("olio di frittura"))
        val coating = catalog["3129"]!!.narrate("X382", true)
        assertTrue(coating.contains("rivestimento ceramico"))
        assertTrue(coating.contains("La X") && coating.contains("ustionare"))
        assertTrue(coating.contains("gas infiammabili") && coating.contains("esplodere"))
        assertEquals(1, Regex("acqua").findAll(coating).count())
        val sorted = sizes.sorted()
        println(
            "UN spoken words median, p95, max: " +
                listOf(sorted[sorted.size / 2], sorted[sorted.size * 95 / 100], sorted.last())
        )
    }

    @Test
    fun collectionDependsOnlyOnDistinctNumbersAndCanBeUndone() {
        val empty = CollectionStats(catalog, Journal(emptyList()))
        assertEquals(1, empty.level)
        assertEquals(3, empty.target)
        assertEquals(0f, empty.fraction)
        val numbers = listOf("1202", "1203", "1202", "1977", "1203")
        val one =
            CollectionStats(
                catalog,
                Journal(numbers.mapIndexed { i, u -> Sighting("$i", Plate(u), i.toLong()) }),
            )
        assertEquals(3, one.distinct)
        assertEquals(2, one.fuels)
        assertEquals(2, one.level)
        assertEquals(1, one.cold)
        val all =
            CollectionStats(
                catalog,
                Journal(catalog.goods.map { Sighting(it.un, Plate(it.un), 0L) }),
            )
        assertEquals(5, all.baseGrades)
        assertTrue(all.cold >= 3)
        assertEquals(7, all.level)
        assertNull(all.target)
        assertEquals(1f, all.fraction)
    }
}
