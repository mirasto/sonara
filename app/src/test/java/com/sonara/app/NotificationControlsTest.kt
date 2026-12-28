package com.sonara.app

import com.sonara.app.data.*
import com.sonara.app.logic.*
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class NotificationControlsTest {
    private fun row(id: Long, text: String, pkg: String = "example") =
        NotifRecord(id, pkg, "Example", "Shop", text, id, Action.ALLOW, "ML?")

    @Test fun oneSignalPerAppInFiveSeconds() {
        val gate = AlertGate()
        assertTrue(gate.accept("chat", 0))
        repeat(10) { assertFalse(gate.accept("chat", it * 400L)) }
        assertTrue(gate.accept("other", 4000))
        assertTrue(gate.accept("chat", 5000))
        assertFalse(gate.accept("other", 5100))
    }

    @Test fun muteDurationsAndMorning() {
        val now = ZonedDateTime.parse("2026-12-21T21:15+02:00[Europe/Kyiv]")
        for ((option, minutes) in MutePeriod.entries.zip(listOf(15L, 60L, 480L, 645L))) {
            assertEquals(now.plusMinutes(minutes).toInstant().toEpochMilli(), option.until(now))
        }
        assertEquals(now.withHour(8).withMinute(0).toInstant().toEpochMilli(), MutePeriod.MORNING.until(now.withHour(7)))
    }

    private fun reviewGroups(pending: List<NotifRecord>, labeled: List<NotifRecord>) =
        learningSnapshot(pending, labeled).groups

    @Test fun reviewIsLocalAndSkipsLearnedTemplates() {
        val a = row(1, "Замовлення 123 готове")
        val b = row(2, "Замовлення 456 готове")
        val other = a.copy(id = 3, pkg = "other")
        val pending = listOf(a, b, other, a.copy(pkg = "com.sonara.app.qa17"))
        assertEquals(listOf(listOf(a, b), listOf(other)), reviewGroups(pending, emptyList()))
        assertEquals(listOf(listOf(other)), reviewGroups(pending, listOf(a.copy(userLabel = Action.BLOCK))))
        assertEquals(2, reviewGroups(pending, listOf(a.copy(userLabel = Action.BLOCK), b.copy(userLabel = Action.ALLOW))).size)
    }

    @Test fun numericVariationsMatchIndividualParsing() {
        val rows = listOf("Order 123", "Order 456", "123", "456", "2fa login 1234",
            "3fa login 1234", "OTP 123", "OTP 1234", "Платіж 200 грн", "Платіж 300 грн",
            "12:30", "14:58", "Телефон +380123456789", "Телефон +380987654321")
            .mapIndexed { index, text -> row(index.toLong(), text) }
        val expected = rows.groupBy {
            com.sonara.app.ml.MessageFeatures.parse(it.title, it.text).key ?: it.text
        }.values.toList()
        assertEquals(expected, reviewGroups(rows, emptyList()))
    }

    @Test fun indicatorsNeedVarietyAndNoUnresolvedTemplates() {
        val examples = listOf("Сплачено 100", "Пропозиція", "Посилка готова").mapIndexed { i, text ->
            row(i.toLong(), text).copy(userLabel = Action.ALLOW)
        }
        fun state(labels: List<NotifRecord>, pending: List<NotifRecord> = emptyList(), run: Int = 5) =
            learningSnapshot(pending, labels).state("example", run)
        assertEquals(LearningState.EMPTY, state(emptyList()))
        assertEquals(LearningState.LEARNING, state(List(10) { examples.first().copy(text = "Сплачено $it") }))
        assertEquals(LearningState.LEARNING, state(examples, run = 4))
        assertEquals(LearningState.CONFIDENT, state(examples))
        assertEquals(LearningState.CONFIDENT, state(examples, listOf(row(8, "Сплачено 700"))))
        assertEquals(LearningState.LEARNING, state(examples, listOf(row(9, "Незнайома подія"))))
        assertEquals(LearningState.LEARNING, state(examples + examples.first().copy(userLabel = Action.BLOCK)))
    }

    @Test fun noRequestsForRulesCallsOrConfidentPredictions() {
        val a = row(1, "Новий товар")
        val rows = listOf(a, a.copy(id = 2, verdictSource = "ML · Шаблон"),
            a.copy(id = 3, isCall = true), a.copy(id = 4, userLabel = Action.ALLOW))
        assertEquals(listOf(listOf(a)), learningSnapshot(rows, emptyList()).groups)
        assertTrue(learningSnapshot(rows, emptyList(), setOf(a.pkg)).groups.isEmpty())
        val rules = RuleSet(listOf(SenderRule(pkg = a.pkg, pattern = "товар", inText = false,
            action = Action.BLOCK, contentMode = "PHRASE")))
        assertTrue(learningSnapshot(rows, emptyList(), rules = rules).groups.isEmpty())
    }

    @Test fun repeatsKeepDifferentDecisionsAndCallsSeparate() {
        val first = row(1, "Повтор")
        val rows = listOf(first, first.copy(id = 2), first.copy(id = 3, userLabel = Action.BLOCK),
            first.copy(id = 4, verdict = Action.SILENCE), first.copy(id = 5, postedAt = 86400001),
            first.copy(id = 6, isCall = true), first.copy(id = 7, isCall = true))
        assertEquals(listOf(2, 1, 1, 1, 1, 1), groupRepeats(rows).map { it.size })
    }

    @Test fun qaHiddenWithoutHidingOtherApps() {
        assertTrue(isSonaraQa("com.sonara.app.qa16.test"))
        assertFalse(isSonaraQa("com.sonara.app"))
        assertFalse(isSonaraQa("example.qa17"))
    }

    @Test fun appGroupsFollowTheNewestRow() {
        fun of(id: Long, pkg: String, call: Boolean = false) = com.sonara.app.data.NotifRecord(id, pkg, "", "", "", id,
            com.sonara.app.data.Action.ALLOW, "", isCall = call)
        val rows = listOf(of(6, "a"), of(5, "tel", true), of(4, "b"), of(3, "a"), of(2, "tel", true), of(1, "b"))
        assertEquals(listOf(listOf(6L, 3L), listOf(5L), listOf(4L, 1L), listOf(2L)),
            com.sonara.app.logic.groupByApp(rows).map { group -> group.map { it.id } })
    }
}
