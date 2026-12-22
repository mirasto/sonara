package com.sonara.app

import org.junit.Assert.assertEquals
import org.junit.Test

class LanguageSelectionTest {
    @Test fun usesPrimarySystemLanguageWithEnglishFallback() {
        assertEquals("uk", AppLanguage.resolve("system", "uk"))
        for (code in listOf("en", "fr", "de", "pl", "")) {
            assertEquals("en", AppLanguage.resolve("system", code))
        }
    }

    @Test fun explicitChoiceWins() {
        assertEquals("uk", AppLanguage.resolve("uk", "en"))
        assertEquals("en", AppLanguage.resolve("en", "uk"))
    }
}
