package com.sonara.app

import com.sonara.app.data.*
import com.sonara.app.logic.*
import org.junit.Assert.*
import org.junit.Test

class ContentRulesTest {
    private val sender = SenderRule(1, "sms", "Київстар", false, Action.SILENCE)
    private val payment = SenderRule(2, "sms", "рахунок поповнено", false, Action.ALLOW,
        contentMode = "PHRASE", titleFilter = "Київстар")

    @Test fun oneSenderDifferentMessages() {
        val promo = payment.copy(id = 3, pattern = "акція", action = Action.BLOCK)
        fun decide(body: String) = RuleSet(listOf(sender, payment, promo)).winner("sms", "КИЇВСТАР", body)?.action
        assertEquals(Action.ALLOW, decide("Ваш рахунок поповнено на 150 грн"))
        assertEquals(Action.BLOCK, decide("Акція для вас"))
        assertEquals(Action.SILENCE, decide("Інше"))
    }

    @Test fun scopeAndFieldsAreIndependent() {
        val m = RuleMatcher(payment)
        assertFalse(m.matches("bank", "Київстар", payment.pattern))
        assertFalse(m.matches("sms", "Інший", payment.pattern))
        assertFalse(m.matches("sms", "Київстар " + payment.pattern, "текст"))
        assertFalse(RuleMatcher(sender).matches("sms", "", sender.pattern))
        assertTrue(RuleMatcher(sender.copy(inText = true)).matches("sms", "", sender.pattern))
    }

    @Test fun priorityThenAge() {
        val global = payment.copy(pkg = null, titleFilter = null, id = 1)
        val app = global.copy(pkg = "sms", id = 4)
        fun wins(vararg rules: SenderRule) = RuleSet(rules.toList()).winner("sms", "Київстар", payment.pattern)
        assertEquals(payment, wins(payment.copy(id = 0), app, global, payment))
        assertEquals(app, wins(global, app))
        assertEquals(global, wins(sender, global))
    }

    @Test fun termsPrefixAndExclusion() {
        fun test(mode: String, body: String) = RuleMatcher(payment.copy(contentMode = mode, pattern = "код акція"))
            .matches("sms", "Київстар", body)
        assertTrue(test("ANY", "код!"))
        assertFalse(test("ANY", "штрихкод"))
        assertTrue(test("ALL", "Акція, код!"))
        assertFalse(test("ALL", "код!"))
        assertTrue(test("PREFIX", "  Код акція!"))
        assertFalse(test("EXCLUDE", ""))
        assertTrue(test("EXCLUDE", "Готово"))
    }

    @Test fun validateExpressions() {
        val regex = payment.copy(contentMode = "REGEX", pattern = "сума [0-9]+")
        assertTrue(regex.validCondition())
        assertTrue(RuleMatcher(regex).matches("sms", "Київстар", "Сума 200 грн"))
        assertFalse(regex.copy(pattern = "[").validCondition())
        assertFalse(regex.copy(pattern = "x".repeat(257)).validCondition())
        assertFalse(regex.copy(contentMode = "UNKNOWN").validCondition())
        assertFalse(regex.copy(inText = true).validCondition())
    }

    @Test fun apostrophesAreEqual() {
        fun test(mode: String?, pattern: String, body: String) =
            RuleMatcher(SenderRule(1, null, pattern, inText = mode == null, action = Action.BLOCK, contentMode = mode))
                .matches("sms", "", body)
        for (mark in listOf("'", "\u2019", "\u02BC", "`")) {
            for (mode in listOf(null, "PHRASE", "PREFIX", "ANY", "ALL")) {
                assertTrue("$mode $mark", test(mode, "м'яч", "М${mark}яч у грі"))
                assertTrue("$mode $mark", test(mode, "м${mark}яч", "м'яч у грі"))
            }
            assertFalse(test("EXCLUDE", "м'яч", "М${mark}яч у грі"))
        }
        // Parts of the word must not match on their own.
        assertFalse(test("ANY", "м'яч", "Ще 500 м"))
        assertTrue(test("ANY", "слово", "Це 'слово' в лапках"))
    }
}
