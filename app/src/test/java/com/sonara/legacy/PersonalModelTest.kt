package com.sonara.legacy

import com.sonara.legacy.data.*
import com.sonara.legacy.ml.*
import org.junit.Assert.*
import org.junit.Test

class PersonalModelTest {
    private fun sample(text: String, label: String, pkg: String = "bank", time: Long = 0) =
        NotifRecord(pkg = pkg, appLabel = pkg, title = "Банк", text = text, postedAt = time,
            verdict = Action.ALLOW, verdictSource = "test", userLabel = label)

    private val trained = listOf(
        sample("Пропонуємо кредит до 50 000 грн", Action.BLOCK),
        sample("Ваш код підтвердження 123456", Action.ALLOW),
        sample("Нараховано кешбек 15 грн", Action.SILENCE),
        sample("Код знижки 1234 на покупки", Action.BLOCK),
        sample("Знижка на покупки 20%", Action.BLOCK),
        sample("Вигідні пропозиції на вихідні", Action.BLOCK),
        sample("Акція на покупки до 30%", Action.BLOCK),
    )
    private val model = PersonalModel.train(trained)
    private fun PersonalModel.check(r: NotifRecord, policy: MlPolicy = MlPolicy()) =
        predict(r.pkg, r.title, r.text, policy)

    @Test fun compareWithVersion11() {
        val test = listOf(
            sample("Пропонуємо кредит до 85 000 грн", Action.BLOCK),
            sample("Ваш код підтвердження 836257", Action.ALLOW),
            sample("Нараховано кешбек 900,50 грн", Action.SILENCE),
            sample("Код знижки 9751 на покупки", Action.BLOCK),
            sample("Знижка на покупки 35%", Action.BLOCK),
            sample("Новий вхід у ваш акаунт", Action.ALLOW),
            sample("Поповнення картки на 500 грн", Action.ALLOW),
            sample("Нікому не повідомляйте пароль", Action.ALLOW),
        )
        val old = BayesCore.fromRows(trained.groupBy { it.userLabel!! }.flatMap { (label, group) ->
            listOf(BayesToken(BayesCore.DOC, label, group.size)) +
                group.flatMap { legacyTokens(it.pkg, it.title, it.text) }.groupingBy { it }
                    .eachCount().map { (token, count) -> BayesToken(token, label, count) }
        })!!
        val before = test.map {
            old.classify(legacyTokens(it.pkg, it.title, it.text))?.takeIf { pair -> pair.second >= .75 }?.first ?: Action.ALLOW
        }
        val after = test.map { model.check(it).action }
        val expected = test.map { it.userLabel }
        println("1.1=$before 1.2=$after expected=$expected")
        assertEquals(expected, after)
    }

    @Test fun fieldsAndCodes() {
        val words = MessageFeatures.parse("", "Код входу 231244, 2026-03-16 12:33, 12,45 грн, *1234, +380501234567 https://example.org").words
        assertTrue(words.toString(), words.containsAll(listOf("@code", "@date", "@time", "@amount", "@card", "@phone", "@url")))
        assertFalse(words.any { word -> word.any { it.isDigit() } })
        assertNull(MessageFeatures.parse("", "Номер посилки 123456").protection)
        assertNull(MessageFeatures.parse("", "Ваш промокод 123456").protection)
    }

    @Test fun safetyOverridesLearnedBlockOnlyWhenEnabled() {
        val r = sample("Ваш код входу 582299", Action.BLOCK)
        val m = PersonalModel.train(listOf(r))
        assertEquals(Action.ALLOW, m.check(r).action)
        assertEquals(Action.BLOCK, m.check(r, MlPolicy(protect = false)).action)
    }

    @Test fun templateIsolationAndConflict() {
        val a = trained.first()
        val b = a.copy(pkg = "other", userLabel = Action.SILENCE)
        val m = PersonalModel.train(listOf(a,b))
        assertEquals(Action.BLOCK, m.check(a).action)
        assertEquals(Action.SILENCE, m.check(b).action)
        val conflict = PersonalModel.train(listOf(a,b.copy(pkg = a.pkg))).check(a)
        assertEquals(2, conflict.matches)
        assertTrue(conflict.review)
        assertEquals(Action.ALLOW, conflict.action)
    }

    @Test fun noGuessFromPackageAlone() {
        for (body in listOf("", "Незнайоме повідомлення", "100 грн")) {
            val answer = model.check(sample(body, Action.ALLOW).copy(title = ""))
            assertTrue(answer.review)
            assertEquals(Action.ALLOW, answer.action)
        }
    }

    @Test fun thresholdsAndPersonalization() {
        val m = PersonalModel.train(List(4) { sample("Акція знижка подарунок $it", Action.BLOCK) } +
            List(4) { sample("Ваш товар доставлено $it", Action.ALLOW) })
        val r = sample("Знижка подарунок", Action.BLOCK)
        val soft = m.check(r, MlPolicy(block = .5f))
        assertTrue(soft.reason, "застосунку" in soft.reason)
        assertTrue(soft.evidence.contains("знижка"))
        assertEquals(Action.BLOCK, soft.action)
        assertTrue(m.check(r, MlPolicy(block = 1f)).review)
        assertFalse(m.check(r.copy(pkg = "different")).reason.contains("застосунку"))
    }

    @Test fun validationDoesNotLearnFromFutureOrDuplicateRows() {
        val older = (1..4).map { sample("Знижка на покупки $it%", Action.BLOCK, time = it.toLong()) }
        val future = sample("Знижка на покупки 99%", Action.SILENCE, time = 10)
        val result = validate(older + future + future.copy(id = 1), MlPolicy())!!
        assertEquals(4, result.trained)
        assertEquals(1, result.overall.total)
        assertEquals(0, result.overall.correct)
        assertEquals(1, result.overall.blocks)
        assertEquals(0, result.overall.correctBlocks)
        assertNull(validate(older, MlPolicy()))
    }

    @Test fun learnOnlyFromNonCallLabels() {
        assertNull(PersonalModel.train(listOf(trained.first().copy(isCall = true),
            trained.last().copy(userLabel = null))).global)
    }
}
