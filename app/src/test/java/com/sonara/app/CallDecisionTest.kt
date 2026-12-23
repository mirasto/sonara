package com.sonara.app

import com.sonara.app.data.Action
import com.sonara.app.data.CallRule
import com.sonara.app.logic.CallMatcher
import com.sonara.app.logic.CallReason
import com.sonara.app.logic.NumberMatch
import com.sonara.app.logic.NumberProblem
import com.sonara.app.logic.decideCall
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallDecisionTest {
    private val rules = listOf(
        CallRule(1, "+38044*", Action.BLOCK),
        CallRule(2, "+380 44 555 11 22", Action.ALLOW),
        CallRule(3, "*0800*", Action.BLOCK),
    )

    @Test fun blocksOnlyListedNumbersByDefault() {
        val blocked = decideCall("+380441234567", rules, allowedOnly = false)
        assertTrue(blocked.block)
        assertEquals(CallReason.BLOCKED_NUMBER, blocked.reason)
        assertEquals(1L, blocked.rule?.id)
        val other = decideCall("+380671234567", rules, allowedOnly = false)
        assertFalse(other.block)
        assertEquals(CallReason.NO_RULE, other.reason)
        assertNull(other.rule)
    }

    @Test fun allowedNumberOverridesBlockedPrefix() {
        for (allowedOnly in listOf(false, true)) {
            val result = decideCall("0445551122", rules, allowedOnly)
            assertFalse(result.block)
            assertEquals(CallReason.ALLOWED_NUMBER, result.reason)
        }
    }

    @Test fun allowedOnlyRejectsUnknownAndHiddenNumbers() {
        assertEquals(CallReason.NOT_ON_ALLOWED_LIST, decideCall("+380671234567", rules, true).reason)
        assertTrue(decideCall("", rules, true).block)
        assertFalse(decideCall("", rules, false).block)
        assertTrue(decideCall("+380671234567", emptyList(), true).block)
    }

    @Test fun savedPatternsMatchWhatTheUserChose() {
        val exact = NumberMatch.EXACT.pattern("671234567")!!
        assertTrue(CallMatcher.matches(exact, "+380671234567"))
        assertFalse(CallMatcher.matches(exact, "+380671234568"))
        val prefix = NumberMatch.PREFIX.pattern("44")!!
        assertTrue(CallMatcher.matches(prefix, "+380441234567"))
        assertFalse(CallMatcher.matches(prefix, "+380670380441"))
        val contains = NumberMatch.CONTAINS.pattern("0800")!!
        assertTrue(CallMatcher.matches(contains, "0800123456"))
        assertFalse(CallMatcher.matches(contains, "+380671234567"))
        for ((kind, pattern) in listOf(NumberMatch.EXACT to exact, NumberMatch.PREFIX to prefix, NumberMatch.CONTAINS to contains)) {
            assertEquals(kind, NumberMatch.of(pattern))
        }
    }

    @Test fun ukrainianNumberNeedsNineDigitsAfterTheCode() {
        val exact = NumberMatch.EXACT
        assertEquals(NumberProblem.EMPTY, exact.problem(""))
        assertEquals(NumberProblem.TOO_SHORT, exact.problem("67123456"))
        assertNull(exact.problem("671234567"))
        assertEquals("671234567", exact.clean("67123456789"))
        assertEquals("+380671234567", exact.pattern("671234567"))
        assertNull(exact.pattern("101"))
    }

    @Test fun cleansPastedNumbers() {
        for (input in listOf("+380 (67) 123-45-67", "00380671234567", "0671234567", "67 123 45 67", "67a1234*567")) {
            assertEquals(input, "671234567", NumberMatch.EXACT.clean(input))
        }
        assertEquals("0800", NumberMatch.CONTAINS.clean("*0800*"))
        assertEquals("", NumberMatch.EXACT.clean("abc*"))
        assertEquals("", NumberMatch.EXACT.clean("+48123456789"))
    }

    @Test fun rejectsShortPrefixesAndParts() {
        assertEquals(NumberProblem.TOO_SHORT, NumberMatch.PREFIX.problem("4"))
        assertNull(NumberMatch.PREFIX.problem("44"))
        assertEquals(NumberProblem.TOO_SHORT, NumberMatch.CONTAINS.problem("12"))
        assertNull(NumberMatch.CONTAINS.problem("0800"))
    }

    @Test fun editsOnlyPatternsTheFormCanShow() {
        for (pattern in listOf("+380671234567", "0671234567", "+38044*", "*0800*")) assertTrue(pattern, NumberMatch.editable(pattern))
        for (pattern in listOf("+48123456789", "+48*", "+380*", "*4567")) assertFalse(pattern, NumberMatch.editable(pattern))
    }

    @Test fun findsDuplicatesRegardlessOfFormatting() {
        assertTrue(NumberMatch.same("+380 67 123-45-67", "+380671234567"))
        assertTrue(NumberMatch.same("8800", "*8800*"))
        assertFalse(NumberMatch.same("+38044*", "*38044*"))
        assertFalse(NumberMatch.same("+380671234567", "+380671234568"))
    }

    @Test fun describesPatternsSavedByEarlierVersions() {
        assertEquals(NumberMatch.CONTAINS, NumberMatch.of("8800"))
        assertEquals(NumberMatch.PREFIX, NumberMatch.of("+38067*"))
        assertEquals(NumberMatch.CUSTOM, NumberMatch.of("*4567"))
        assertEquals(NumberMatch.CUSTOM, NumberMatch.of("+380*12*45"))
    }

    @Test fun contactsPassOnlyModeUnlessBlocked() {
        val contact = decideCall("+380671234567", rules, allowedOnly = true) { true }
        assertFalse(contact.block)
        assertEquals(CallReason.CONTACT, contact.reason)
        val blocked = decideCall("+380441234567", rules, allowedOnly = true) { true }
        assertTrue(blocked.block)
        assertEquals(CallReason.BLOCKED_NUMBER, blocked.reason)
    }

    @Test fun contactsAreReadOnlyWhenNeeded() {
        val fail = { error("Contacts must not be read") }
        decideCall("+380671234567", rules, allowedOnly = false, isContact = fail)
        decideCall("+380441234567", rules, allowedOnly = true, isContact = fail)
        decideCall("+380445551122", rules, allowedOnly = true, isContact = fail)
    }
}
