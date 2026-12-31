package io.github.panizzutti.pitstop.i18n

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import androidx.core.content.edit
import java.util.Locale

/** Order of voice choices and persisted identifiers is stable across releases. */
enum class Language(val locale: Locale, val nativeName: String) {
    EN(Locale.UK, "English"),
    IT(Locale.ITALY, "Italiano");

    val code
        get() = locale.language

    operator fun invoke(en: String, it: String) =
        when (this) {
            EN -> en
            IT -> it
        }

    fun configuration(context: Context): Configuration =
        Configuration(context.resources.configuration).apply {
            setLocales(LocaleList(this@Language.locale))
        }

    fun resourcesIn(context: Context): Resources =
        context.createConfigurationContext(configuration(context)).resources

    fun save(context: Context) {
        context.getSharedPreferences("prefs", Context.MODE_PRIVATE).edit {
            putString("language", code)
            remove("italian")
        }
    }

    companion object {
        fun legacy(italian: Boolean) = if (italian) IT else EN

        fun fromCode(code: String?) = entries.firstOrNull { it.code == code }

        /**
         * APK downloads have no country receipt. Resolve Android's region once, without location,
         * SIM or network.
         */
        fun initial(locale: Locale): Language {
            return when (locale.country.uppercase(Locale.ROOT)) {
                "IT",
                "SM",
                "VA" -> IT
                "CH" -> if (locale.language == "it") IT else EN
                "" -> fromCode(locale.language) ?: EN
                else -> EN
            }
        }

        fun current(context: Context): Language {
            val prefs = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)
            fromCode(prefs.getString("language", null))?.let {
                return it
            }
            val selection =
                when {
                    // Users upgrading from a paused language get English, consistently across
                    // borders.
                    prefs.contains("language") -> EN
                    prefs.contains("italian") -> legacy(prefs.getBoolean("italian", false))
                    else -> initial(context.resources.configuration.locales[0])
                }
            selection.save(context)
            return selection
        }
    }
}

/** Keep long-lived service notifications in the same language as the user-selected interface. */
fun Context.appText(@androidx.annotation.StringRes id: Int): String =
    Language.current(this).resourcesIn(this).getString(id)
