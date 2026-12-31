package io.github.panizzutti.pitstop

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import io.github.panizzutti.pitstop.i18n.Language
import io.github.panizzutti.pitstop.i18n.appText
import io.github.panizzutti.pitstop.ui.Lang
import java.util.Locale
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "en-rUS")
class LanguageTest {
    private val app: Context
        get() = RuntimeEnvironment.getApplication()

    private val prefs
        get() = app.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    private fun region(tag: String): Context {
        val config = Configuration(app.resources.configuration)
        config.setLocales(LocaleList(Locale.forLanguageTag(tag)))
        return app.createConfigurationContext(config)
    }

    @Before
    fun clear() {
        prefs.edit().remove("italian").remove("language").commit()
    }

    @Test
    fun regionIsResolvedOnceAndManualSelectionSurvivesTravelling() {
        assertEquals(Language.EN, Language.current(region("en-AT")))
        assertEquals(Language.EN, Language.current(region("it-IT")))
        Language.IT.save(app)
        assertEquals(Language.IT, Language.current(region("en-US")))
        assertEquals("it", prefs.getString("language", null))
        assertEquals(
            Language.IT.resourcesIn(app).getString(R.string.gps_label),
            app.appText(R.string.gps_label),
        )
        assertNotEquals(app.getString(R.string.gps_label), app.appText(R.string.gps_label))
    }

    @Test
    fun preservesExplicitChoiceFromBothOldLanguages() {
        for (italian in listOf(false, true)) {
            clear()
            prefs.edit().putBoolean("italian", italian).commit()
            val old = Language.legacy(italian)
            assertEquals(old, Language.current(region("fr-FR")))
            assertFalse(prefs.contains("italian"))
            assertEquals(old.code, prefs.getString("language", null))
        }
    }

    @Test
    fun regionChoosesLanguageAndDefaultsToEnglishElsewhere() {
        mapOf(
                "it-CH" to Language.IT,
                "de-CH" to Language.EN,
                "fr-CH" to Language.EN,
                "fr-BE" to Language.EN,
                "nl-BE" to Language.EN,
                "de-LU" to Language.EN,
                "it-DE" to Language.EN,
                "en-IT" to Language.IT,
                "en-FR" to Language.EN,
                "pt-PT" to Language.EN,
                "en-GB" to Language.EN,
                "it-ES" to Language.EN,
                "en-IN" to Language.EN,
                "fr-CA" to Language.EN,
                "en-CA" to Language.EN,
                "de" to Language.EN,
                "ja" to Language.EN,
            )
            .forEach { (tag, want) ->
                assertEquals(tag, want, Language.initial(Locale.forLanguageTag(tag)))
            }
    }

    @Test
    fun previouslySelectedPausedLanguagesReturnToEnglishAndNeverPointAtItalianVoice() {
        assertEquals(listOf("en", "it"), Language.entries.map { it.code })
        for ((i, code) in listOf("fr", "de").withIndex()) {
            prefs.edit().putString("language", code).putInt("unVoiceLanguage", i + 3).commit()
            assertEquals(Language.EN, Language.current(region("it-IT")))
            assertEquals("en", prefs.getString("language", null))
            val ui = io.github.panizzutti.pitstop.ui.GarageUi(app as GarageApp)
            assertEquals(0, ui.spotter.voiceLanguage)
            assertEquals(Language.EN, ui.spotter.readingLanguage)
        }
    }

    @Test
    fun stringsAndNumbersUseTheAppLocale() {
        val digits = listOf("12.34", "12,34")
        val settings = listOf("Language", "Lingua")
        for ((i, lang) in Language.entries.withIndex()) {
            val t = Lang(app, lang)
            assertEquals(lang.code, lang.resourcesIn(app).configuration.locales[0].language)
            assertEquals(settings[i], t(R.string.ps_language))
            assertEquals(digits[i], t.num(12.34, 2))
            assertNotEquals(
                t.count(R.plurals.plate_visits, 1).drop(2),
                t.count(R.plurals.plate_visits, 2).drop(2),
            )
        }
    }
}
