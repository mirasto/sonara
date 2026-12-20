package com.sonara.legacy

import com.sonara.legacy.data.BayesToken
import com.sonara.legacy.ml.BayesCore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BayesCoreTest {

    private fun trainRows(docs: Map<String, List<List<String>>>): List<BayesToken> {
        val rows = ArrayList<BayesToken>()
        for ((label, texts) in docs) {
            rows.add(BayesToken(BayesCore.DOC, label, texts.size))
            val counts = HashMap<String, Int>()
            for (tokens in texts) for (t in tokens) counts[t] = (counts[t] ?: 0) + 1
            for ((t, c) in counts) rows.add(BayesToken(t, label, c))
        }
        return rows
    }

    @Test
    fun emptyTrainingSetReturnsNull() {
        assertNull(BayesCore.fromRows(emptyList()))
    }

    @Test
    fun singleClassCannotClassify() {
        val core = BayesCore.fromRows(trainRows(mapOf("BLOCK" to listOf(listOf("spam", "discount")))))
        assertNotNull(core)
        assertNull(core!!.classify(listOf("spam")))
    }

    @Test
    fun spamIsBlockedWithHighConfidence() {
        val rows = trainRows(
            mapOf(
                "BLOCK" to listOf(
                    listOf("pkg:spamapp", "discount", "buy", "promo"),
                    listOf("pkg:spamapp", "discount", "coupon"),
                    listOf("pkg:spamapp", "promo", "sale"),
                ),
                "ALLOW" to listOf(
                    listOf("pkg:messenger", "hello", "meet"),
                    listOf("pkg:messenger", "call", "mom"),
                ),
            )
        )
        val core = BayesCore.fromRows(rows)!!
        val (label, conf) = core.classify(listOf("pkg:spamapp", "discount", "promo"))!!
        assertEquals("BLOCK", label)
        assertTrue("Expected confidence above 0.9, got $conf", conf > 0.9)
    }

    @Test
    fun packageOutweighsEmptyText() {
        val rows = trainRows(
            mapOf(
                "BLOCK" to listOf(
                    listOf("pkg:ads", "pkg:ads", "pkg:ads", "ads"),
                    listOf("pkg:ads", "pkg:ads", "pkg:ads", "bonus"),
                ),
                "ALLOW" to listOf(
                    listOf("pkg:bank", "pkg:bank", "pkg:bank", "transfer"),
                    listOf("pkg:bank", "pkg:bank", "pkg:bank", "credited"),
                ),
            )
        )
        val core = BayesCore.fromRows(rows)!!
        assertEquals("BLOCK", core.classify(legacyTokens("ads", "", ""))!!.first)
        assertEquals("ALLOW", core.classify(legacyTokens("bank", "", ""))!!.first)
    }

    @Test
    fun packageGetsTripleWeightAndShortTokensAreDropped() {
        val tokens = legacyTokens("com.app", "Hello, world!", "a b longword")
        assertEquals(3, tokens.count { it == "pkg:com.app" })
        assertTrue("hello" in tokens)
        assertTrue("world" in tokens)
        assertTrue("longword" in tokens)
        // Discard single-character tokens.
        assertTrue(tokens.none { it == "a" || it == "b" })
    }

    @Test
    fun confidenceIsSymmetricAndBounded() {
        val rows = trainRows(
            mapOf(
                "BLOCK" to listOf(listOf("x", "spam")),
                "ALLOW" to listOf(listOf("x", "friend")),
            )
        )
        val core = BayesCore.fromRows(rows)!!
        val (_, conf) = core.classify(listOf("unknown"))!!
        assertTrue(conf in 0.4..0.6) // An unseen token gives nearly equal probabilities
    }
}

// Sonara 1.1 baseline used by comparison tests.
internal fun legacyTokens(pkg: String, title: String, text: String): List<String> {
    val words = Regex("[\\p{L}\\p{N}]+").findAll("$title $text".lowercase())
        .map { it.value }
        .filter { it.length in 2..24 }
        .take(80)
        .toList()
    return List(3) { "pkg:$pkg" } + words
}
