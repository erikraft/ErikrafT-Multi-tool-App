package com.erikraft.tool

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class AppLocaleTest {
    @Test
    fun systemPortugueseSelectsBrazilianPortuguese() {
        assertEquals(
            Locale.forLanguageTag("pt-BR"),
            AppLocale.resolveAppLocale("system", listOf(Locale.forLanguageTag("pt-PT"))),
        )
    }

    @Test
    fun systemDetectionUsesFirstSupportedDeviceLanguage() {
        assertEquals(
            Locale("ru"),
            AppLocale.resolveAppLocale("system", listOf(Locale.FRENCH, Locale("ru"), Locale.ENGLISH)),
        )
    }

    @Test
    fun explicitLanguageOverridesDeviceLanguage() {
        assertEquals(
            Locale.forLanguageTag("pt-BR"),
            AppLocale.resolveAppLocale("pt-BR", listOf(Locale.ENGLISH)),
        )
    }
}
