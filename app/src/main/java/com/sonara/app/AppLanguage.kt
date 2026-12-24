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
    private data class Selection(val preference: String, val code: String, val resources: Resources)

    @Volatile private var selection: Selection? = null
    val preference: String get() = selection?.preference ?: "system"
    val code: String get() = selection?.code ?: "en"
    val locale: Locale get() = Locale.forLanguageTag(code)

    fun initialize(app: Context) {
        val stored = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        load(app, stored?.takeIf { it == "uk" || it == "en" } ?: "system")
    }

    fun select(context: Context, language: String): Boolean {
        require(language in setOf("system", "uk", "en"))
        if (language == preference) return false
        val app = context.applicationContext
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, language).apply()
        load(app, language)
        return true
    }

    internal fun resolve(preference: String, systemLanguage: String): String = when (preference) {
        "uk", "en" -> preference
        else -> if (systemLanguage == "uk") "uk" else "en"
    }

    private fun load(app: Context, preference: String) {
        val language = resolve(preference, app.resources.configuration.locales[0].language)
        selection = Selection(preference, language, localized(app, language).resources)
    }

    fun systemChanged(app: Context): Boolean {
        if (preference != "system") return false
        val before = code
        load(app, "system")
        return before != code
    }

    fun localized(base: Context, language: String = code): Context {
        // Override only the locale. A full copy would freeze the size and orientation after a rotation.
        val config = Configuration()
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
