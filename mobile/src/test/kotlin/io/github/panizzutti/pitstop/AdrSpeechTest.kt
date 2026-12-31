package io.github.panizzutti.pitstop

import io.github.panizzutti.pitstop.adr.Plate
import io.github.panizzutti.pitstop.adr.PlateReader
import io.github.panizzutti.pitstop.i18n.Language
import org.junit.Assert.*
import org.junit.Test

class AdrSpeechTest {
    private fun expect(expected: Plate, vararg phrases: String) {
        for (phrase in phrases) assertEquals(phrase, expected, PlateReader.read(phrase))
    }

    @Test
    fun eachLanguageSpeaksEveryDigitAndPreservesLeadingZeroes() {
        val digits = "0123456789"
        assertEquals(
            "zero, one, two, three, four, five, six, seven, eight, nine",
            PlateReader.say(digits, Language.EN),
        )
        assertEquals(
            "zero, uno, due, tre, quattro, cinque, sei, sette, otto, nove",
            PlateReader.say(digits, Language.IT),
        )
        assertEquals(PlateReader.say(digits, Language.EN), PlateReader.say(digits, false))
        assertEquals(PlateReader.say(digits, Language.IT), PlateReader.say(digits, true))
        for (good in AdrTest.catalog.goods) for (language in Language.entries) {
            val speech = PlateReader.say(good.un, language)
            assertEquals(speech, Plate(good.un), PlateReader.read(speech))
        }
    }

    @Test
    fun identifierCasePunctuationAndRepeatedDigits() {
        expect(
            Plate("1203"),
            "un one two zero three",
            "un uno due zero tre",
            "UN one two zero three",
            "UN, uno due zero tre",
            "U.N. one thousand two hundred and three",
            "N° ONU 1’203",
            "ONU 1'203",
            "nº ONU 1\u202f203",
            "UN-Nr. 1.203",
            "leggi il numero ONU uno due zero tre",
            "look up UN number twelve oh three",
            "twelve hundred and three",
            "milleduecentotre",
        )
        expect(Plate("1111"), "one one one one", "ONU uno uno uno uno")
        expect(Plate("1017"), "one nought one seven", "uno zero diciassette")
        expect(Plate("0004"), "triple zero four", "triplo zero quattro")
        expect(Plate("0337"), "zero double three seven", "zero doppio tre sette")
    }

    @Test
    fun groupsPausesAndCompoundsHaveTheSameMeaning() {
        expect(Plate("3082"), "thirty eighty two", "trenta ottantadue", "tremilaottantadue")
        expect(Plate("0310"), "zero three, ten", "zero tre, dieci")
        expect(Plate("0422"), "oh four, twenty-two", "zero quattro, ventidue")
        expect(Plate("6012"), "sixty, twelve", "sessanta, dodici")
        expect(Plate("3422"), "thirty-four twenty-two", "trentaquattro ventidue")
        expect(Plate("1971"), "nineteen seventy-one", "diciannove settantuno")
        expect(Plate("1993"), "nineteen hundred and ninety-three", "millenovecentonovantatré")
        expect(Plate("3480"), "thirty-four eighty", "tremilaquattrocentottanta")
        expect(Plate("1088"), "milleottantotto", "one thousand and eighty-eight")
        expect(Plate("1188"), "millecentottantotto", "millecentoottantotto")
        expect(Plate("3555"), "thirty-five fifty-five", "trentacinque cinquantacinque")
        expect(Plate("2011"), "twenty, one one")
        assertNull(PlateReader.read("twenty one one"))
    }

    @Test
    fun bothRowsAndExplicitLabelsSurviveSpokenSeparators() {
        expect(
            Plate("1203", "33"),
            "thirty three slash one two zero three",
            "top thirty three bottom twelve oh three",
            "33 numero ONU 1203",
            "33 / UN 1203",
            "33 UN number 1203",
            "sopra tre tre sotto dodici zero tre",
            "trenta tré sopra dodici zero tre",
        )
        expect(
            Plate("1402", "X423"),
            "ex four two three over one four oh two",
            "ics quattro due tre fratto uno quattro zero due",
            "X423 ONU 1402",
            "X423 / UN-Nr. 1402",
        )
        expect(
            Plate("0331", "1.5D"),
            "1,5D / ONU 0331",
            "uno virgola cinque D barra zero tre tre uno",
            "one point five D slash zero three three one",
        )
    }

    @Test
    fun noMissingDigitsExtraGuessesOrIncompatibleTopRows() {
        for (phrase in
            listOf(
                "one two three",
                "uno due zero tre quattro",
                "one two three four five six seven eight",
                "UN 203",
                "UN, 203",
                "un two zero three",
                "33 UN, 203",
                "-uno due zero tre",
                "ONU 203",
                "UN number 203",
                "trenta tre sopra dodici tre",
                "X 423 / 142",
                "X423 1402 or 1403",
                "33 over 1203 over 1202",
                "33 / 1203 sì",
                "benzina 1203",
                "doppio dodici zero tre",
                "triple twelve three",
                "1,5D/",
                "1.5D / slash 0331",
                "12?03",
                "33 / -1203",
            )) assertNull(phrase, PlateReader.read(phrase))
        val catalog = AdrTest.catalog
        val same = listOf("one two zero three", "uno due zero tre")
        assertTrue(PlateReader.interpret(catalog, same, enteredHin = "33").certain)
        assertFalse(PlateReader.interpret(catalog, same, floatArrayOf(.5f)).certain)
        assertFalse(PlateReader.interpret(catalog, listOf("one two", same.first())).certain)
        assertFalse(PlateReader.interpret(catalog, same + "dodici zero due").certain)
        assertTrue(PlateReader.interpret(catalog, same, enteredHin = "30").choices.isEmpty())
    }
}
