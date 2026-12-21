package com.sonara.app

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.annotation.StringRes
import java.util.Locale

/** A device preference, independent of notification rules and portable backups. */
internal object AppLanguage {
    private const val PREFS = "app_language"
    private const val KEY = "locale"
    private data class Selection(val code: String, val resources: Resources)

    @Volatile private var selection: Selection? = null
    val code: String get() = selection?.code ?: "uk"
    val locale: Locale get() = Locale.forLanguageTag(code)

    fun initialize(app: Context) {
        val stored = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        load(app, if (stored == "en") "en" else "uk")
    }

    fun select(context: Context, language: String): Boolean {
        require(language == "uk" || language == "en")
        if (language == code) return false
        val app = context.applicationContext
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, language).apply()
        load(app, language)
        return true
    }

    private fun load(app: Context, language: String) {
        selection = Selection(language, localized(app, language).resources)
    }

    fun localized(base: Context, language: String = code): Context {
        val config = Configuration(base.resources.configuration)
        config.setLocale(Locale.forLanguageTag(language))
        return base.createConfigurationContext(config)
    }

    fun string(@StringRes id: Int, vararg args: Any): String {
        val resources = checkNotNull(selection).resources
        return if (args.isEmpty()) resources.getString(id) else resources.getString(id, *args)
    }
}

// Pure Kotlin rule and ML code also runs in local tests without Android resources.
internal fun choose(uk: String, en: String): String = if (AppLanguage.code == "en") en else uk
