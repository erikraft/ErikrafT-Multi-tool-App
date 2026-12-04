package com.erikraft.tool

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import java.util.Locale

object AppLocale {
    fun getString(context: Context, id: Int, vararg args: Any): String = wrap(context).getString(id, *args)

    fun wrap(context: Context): Context {
        val prefs = context.getSharedPreferences("DolphyPrefs", Context.MODE_PRIVATE)
        val language = prefs.getString("app_language", "system") ?: "system"
        val systemLocales = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val locales = Resources.getSystem().configuration.locales
            (0 until locales.size()).map { locales[it] }
        } else {
            listOf(Locale.getDefault())
        }
        val locale = resolveAppLocale(language, systemLocales)
        Locale.setDefault(locale)

        val config = Configuration(context.resources.configuration)
        config.setLocales(android.os.LocaleList(locale))

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            context.createConfigurationContext(config)
        } else {
            @Suppress("DEPRECATION")
            context.resources.updateConfiguration(config, context.resources.displayMetrics)
            context
        }
    }

    internal fun resolveAppLocale(language: String, systemLocales: List<Locale>): Locale {
        return when (language) {
            "pt-BR" -> Locale.forLanguageTag("pt-BR")
            "en" -> Locale.ENGLISH
            "ru" -> Locale("ru")
            else -> {
                val systemLanguage = systemLocales.firstOrNull {
                    it.language in setOf("pt", "en", "ru")
                }?.language
                when (systemLanguage) {
                    "pt" -> Locale.forLanguageTag("pt-BR")
                    "ru" -> Locale("ru")
                    else -> Locale.ENGLISH
                }
            }
        }
    }
}
