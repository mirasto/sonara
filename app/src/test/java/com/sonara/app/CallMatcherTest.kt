package com.sonara.app

import com.sonara.app.logic.CallMatcher
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallMatcherTest {

    @Test
    fun leadingPlusIsOptional() {
        assertTrue(CallMatcher.matches("+375291234567", "375291234567"))
        assertTrue(CallMatcher.matches("375291234567", "+375291234567"))
    }

    @Test
    fun separatorsAreIgnored() {
        assertTrue(CallMatcher.matches("+375 29 123-45-67", "tel:+375291234567".removePrefix("tel:")))
        assertTrue(CallMatcher.matches("8 (900) 123-45-67", "+79001234567"))
    }

    @Test
    fun domesticPrefixMatchesCountryCode() {
        assertTrue(CallMatcher.matches("89001234567", "+79001234567"))
        assertTrue(CallMatcher.matches("+79001234567", "89001234567"))
    }

    @Test
    fun internationalNumbersMatchBySuffix() {
        assertTrue(CallMatcher.matches("901234567", "+998901234567")) // Uzbek number without its country code
        assertTrue(CallMatcher.matches("+998901234567", "901234567"))
    }

    @Test
    fun differentNumbersDoNotMatch() {
        assertFalse(CallMatcher.matches("+375291234567", "+375291112233"))
        assertFalse(CallMatcher.matches("89001234567", "89001234568"))
    }

    @Test
    fun shortPatternMatchesSubstring() {
        assertTrue(CallMatcher.matches("8800", "88005553535"))
        assertFalse(CallMatcher.matches("8800", "+79001234567"))
    }

    @Test
    fun wildcardMatchesDigits() {
        assertTrue(CallMatcher.matches("+7900*", "+79001234567"))
        assertTrue(CallMatcher.matches("*0000", "+79000000000"))
        assertFalse(CallMatcher.matches("+7900*", "+79991234567"))
    }

    @Test
    fun emptyInputsDoNotMatch() {
        assertFalse(CallMatcher.matches("", "+79001234567"))
        assertFalse(CallMatcher.matches("+79001234567", ""))
    }

    @Test fun prefixAndSuffixAreAnchored() {
        assertTrue(CallMatcher.matches("+38067*", "+380 67 123 45 67"))
        assertFalse(CallMatcher.matches("+38067*", "+380 50 380 67 89"))
        assertTrue(CallMatcher.matches("*4567", "+380671234567"))
        assertFalse(CallMatcher.matches("*4567", "+380674567123"))
    }

    @Test fun middleWildcardDoesNotReuseDigits() {
        assertTrue(CallMatcher.matches("+380*12*45", "+380 67 120 45"))
        assertFalse(CallMatcher.matches("123*34", "1234"))
        assertFalse(CallMatcher.matches("12*9*34", "1234"))
    }

    @Test fun malformedWildcardDoesNotBlockEveryone() {
        assertFalse(CallMatcher.matches("*", "123"))
        assertFalse(CallMatcher.matches("abc*", "123"))
        assertFalse(CallMatcher.matches("+380*", ""))
    }

    @Test fun ukrainianPrefixMatchesNationalFormat() {
        assertTrue(CallMatcher.matches("+38067*", "0671234567"))
        assertFalse(CallMatcher.matches("+38067*", "0501234567"))
        assertFalse(CallMatcher.matches("+7900*", "0671234567"))
    }
}
