package com.sonara.app

import com.sonara.app.data.Action
import com.sonara.app.data.SenderRule
import com.sonara.app.logic.*
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/** Clock changes, daylight saving time and unusual text. */
class ClockEdgeTest {
    private val zone = TimeZone.getDefault()
    private val kyiv = ZoneId.of("Europe/Kyiv")

    @After fun restoreZone() = TimeZone.setDefault(zone)

    private fun at(text: String, zone: ZoneId = kyiv) = ZonedDateTime.parse("$text[$zone]", java.time.format.DateTimeFormatter
        .ofPattern("yyyy-MM-dd HH:mm'['VV']'"))

    @Test fun nightEndsAtTheSameLocalTimeWhenClocksChange() {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Kyiv"))
        for (evening in listOf("2026-03-28 23:30", "2026-10-24 23:30", "2026-12-31 23:30", "2028-02-28 23:30")) {
            val now = at(evening)
            val end = java.time.Instant.ofEpochMilli(Modes.nightEndAt(8 * 60, now.toInstant().toEpochMilli())).atZone(kyiv)
            assertEquals(now.toLocalDate().plusDays(1).atTime(8, 0), end.toLocalDateTime())
        }
        // 03:30 does not exist on this night. The end must still be in the future and on the same morning.
        val now = at("2026-03-29 01:00").toInstant().toEpochMilli()
        assertTrue(Modes.nightEndAt(3 * 60 + 30, now) - now in 1..4 * 3_600_000L)
    }

    @Test fun nightBoundariesAreExact() {
        for ((minutes, night) in listOf(22 * 60 + 59 to false, 23 * 60 to true, 0 to true, 479 to true, 480 to false))
            assertEquals("$minutes", night, Modes.isNight(true, 23 * 60, 8 * 60, minutes))
    }

    @Test fun timersDoNotGrowWhenTheClockGoesBack() {
        val now = at("2026-12-26 20:00").toInstant().toEpochMilli()
        val hour = 3_600_000L
        assertEquals(now + 8 * hour, Modes.validUntil(now + 8 * hour, now))
        assertEquals(now + 25 * hour, Modes.validUntil(now + 25 * hour, now)) // The longest night has an extra hour
        assertEquals(0L, Modes.validUntil(now + 8 * hour, now - 30 * 24 * hour))
        for (period in MutePeriod.entries) for (time in listOf("2026-10-25 00:10", "2026-10-24 08:00", "2026-03-29 02:59")) {
            val start = at(time)
            val until = period.until(start)
            assertEquals(until, Modes.validUntil(until, start.toInstant().toEpochMilli()))
            assertTrue(until > start.toInstant().toEpochMilli())
        }
    }

    @Test fun unusualTextDoesNotBreakRules() {
        val texts = listOf("", " ", "\u0000", "👩‍👩‍👧‍👦🇺🇦", "\u202Eабв\u202C", "\uD83D", "'".repeat(5000), "a".repeat(200_000) + "!", "\n\n\t")
        val patterns = mapOf("PHRASE" to "👩‍👩‍👧‍👦", "ANY" to "код пароль", "ALL" to "а б", "PREFIX" to "'", "EXCLUDE" to "x", "REGEX" to "(a+)+$")
        for ((mode, pattern) in patterns) {
            val rule = SenderRule(pkg = null, pattern = pattern, inText = false, action = Action.BLOCK, contentMode = mode)
            assertTrue(mode, rule.validCondition())
            val set = RuleSet(listOf(rule))
            val started = System.nanoTime()
            for (text in texts) set.winner("qa", text, text)
            assertTrue("$mode is slow", System.nanoTime() - started < 3_000_000_000L)
        }
        for (text in texts) com.sonara.app.ml.MessageFeatures.parse(text, text, includeWords = true)
    }

    @Test fun manyAppsAtOnceEachGetOneSignal() {
        val gate = AlertGate()
        assertEquals(500, (0 until 5000).count { gate.accept("app${it % 500}", 1000L + it % 7) })
        assertTrue(gate.accept("app1", 7000L))
    }
}
