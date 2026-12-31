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
        assertEquals(
            "zéro, un, deux, trois, quatre, cinq, six, sept, huit, neuf",
            PlateReader.say(digits, Language.FR),
        )
        assertEquals(
            "null, eins, zwei, drei, vier, fünf, sechs, sieben, acht, neun",
            PlateReader.say(digits, Language.DE),
        )
        for (good in AdrTest.catalog.goods) for (language in Language.entries) {
            val speech = PlateReader.say(good.un, language)
            assertEquals(speech, Plate(good.un), PlateReader.read(speech))
        }
    }

    @Test
    fun unCanBeAnIdentifierOrAFrenchDigit() {
        expect(
            Plate("1203"),
            "un deux zéro trois",
            "Un, deux, zéro, trois",
            "un-deux-zéro-trois",
            "eins-zwei-null-drei",
            "ONU un deux zéro trois",
            "UN un deux zéro trois",
            "UN, un deux zéro trois",
            "un one two zero three",
            "un eins zwei null drei",
            "numéro ONU douze zéro trois",
            "U.N. mille deux cent trois",
            "N° ONU 1’203",
            "ONU 1'203",
            "nº ONU 1\u202f203",
            "cherche le numéro ONU 1203",
            "UN-Nummer eins zwei null drei",
            "UN-Nr. 1.203",
            "U N Nummer zwölf null drei",
            "Suche UN Nummer eintausendzweihundertdrei",
            "tausend zwei hundert drei",
            "zwölfhundertdrei",
            "twelve hundred and three",
            "milleduecentotre",
        )
        expect(Plate("1111"), "un un un un", "ONU un un un un")
        expect(Plate("1017"), "un zéro un sept", "eins null eins sieben")
        expect(Plate("0004"), "triple zéro quatre", "dreimal null vier", "Doppelnull null vier")
        expect(Plate("0337"), "zéro double trois sept", "null zweimal drei sieben")
    }

    @Test
    fun regionalFormsAndCompoundsHaveTheSameMeaning() {
        expect(
            Plate("3082"),
            "trente quatre-vingt-deux",
            "trente, quatre vingt deux",
            "trente huitante-deux",
            "trois mille quatre-vingt-deux",
            "dreißig zweiundachtzig",
            "dreissig zwei und achtzig",
            "dreitausendzweiundachtzig",
        )
        expect(Plate("0310"), "null drei, zehn")
        expect(Plate("0422"), "zéro quatre, vingt-deux")
        expect(Plate("6012"), "soixante, douze")
        expect(Plate("3422"), "trente-quatre vingt-deux")
        expect(
            Plate("1971"),
            "dix-neuf soixante et onze",
            "dix neuf septante et un",
            "neunzehn einundsiebzig",
        )
        expect(
            Plate("1993"),
            "mille neuf cent quatre-vingt-treize",
            "dix-neuf nonante-trois",
            "neunzehnhundertdreiundneunzig",
        )
        expect(Plate("3480"), "trente-quatre quatre-vingts", "dreitausendvierhundertachtzig")
        expect(Plate("1088"), "milleottantotto", "mille quatre-vingt-huit", "tausendachtundachtzig")
        expect(Plate("1188"), "millecentottantotto", "millecentoottantotto")
        expect(Plate("3555"), "drei fünf fünf fünf", "fünfunddreißig fünfundfünfzig")
    }

    @Test
    fun bothRowsAndExplicitLabelsSurviveSpokenSeparators() {
        expect(
            Plate("1203", "33"),
            "trente-trois sur un deux zéro trois",
            "trente-trois barre oblique douze zéro trois",
            "trente-trois barre oblique un deux zéro trois",
            "en haut trente-trois en bas un deux zéro trois",
            "33 numéro ONU 1203",
            "33 / UN 1203",
            "dreiunddreißig Schrägstrich eins zwei null drei",
            "oben drei drei unten zwölf null drei",
            "33 UN-Nummer 1203",
            "33 über zwölf null drei",
            "trenta tré sopra dodici zero tre",
        )
        expect(
            Plate("1402", "X423"),
            "ix quatre deux trois sur un quatre zéro deux",
            "X423 ONU 1402",
            "iks vier zwei drei Schrägstrich eins vier null zwei",
            "X423 / UN-Nr. 1402",
        )
        expect(
            Plate("0331", "1.5D"),
            "1,5D / ONU 0331",
            "un virgule cinq D sur zéro trois trois un",
            "eins Komma fünf D Schrägstrich null drei drei eins",
        )
    }

    @Test
    fun noMissingDigitsExtraGuessesOrIncompatibleTopRows() {
        for (phrase in
            listOf(
                "un deux trois",
                "un deux zéro trois quatre",
                "un deux trois quatre cinq six sept huit",
                "trente quatre vingt deux",
                "UN 203",
                "UN, 203",
                "33 UN, 203",
                "-eins zwei null drei",
                "ONU 203",
                "UN-Nummer 203",
                "eins zwei drei",
                "trente trois sur douze trois",
                "X 423 / 142",
                "X423 1402 oder 1403",
                "33 sur 1203 sur 1202",
                "33 / 1203 oui",
                "benzin 1203",
                "doppel zwölf null drei",
                "triple douze trois",
                "1,5D/",
                "1.5D / sur 0331",
                "12?03",
                "33 / -1203",
            )) assertNull(phrase, PlateReader.read(phrase))
        val catalog = AdrTest.catalog
        val same = listOf("un deux zéro trois", "eins zwei null drei")
        assertTrue(PlateReader.interpret(catalog, same, enteredHin = "33").certain)
        assertFalse(PlateReader.interpret(catalog, same, floatArrayOf(.5f)).certain)
        assertFalse(PlateReader.interpret(catalog, listOf("eins zwei", same.first())).certain)
        assertFalse(PlateReader.interpret(catalog, same + "douze zéro deux").certain)
        assertTrue(PlateReader.interpret(catalog, same, enteredHin = "30").choices.isEmpty())
    }
}
