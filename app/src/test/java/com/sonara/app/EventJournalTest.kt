package com.sonara.app

import com.sonara.app.logic.Event
import com.sonara.app.logic.EventJournal
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EventJournalTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = 1700000000000L

    @Test fun persistsAndExpires() {
        val dir = tmp.newFolder()
        EventJournal(dir).append(now, Event.AUDIO_ERROR, -1)
        val log = EventJournal(dir)
        log.load(now + 100)
        assertEquals(1, log.tail(now + 100, true).size)
        assertTrue(log.tail(now + 7 * 86400000L, true).isEmpty())
        assertTrue(dir.listFiles()!!.isEmpty())
    }

    @Test fun byteLimitAndReset() {
        val log = EventJournal(tmp.newFolder(), 100)
        repeat(15) { log.append(now + it, Event.PROCESSED, it.toLong()) }
        val bytes = ByteArrayOutputStream()
        log.writeTo(bytes, now + 20)
        assertTrue(bytes.size() in 1..100)
        assertTrue(bytes.toString().contains("PROCESSED 14"))
        log.clear()
        assertTrue(log.tail(now + 21, false).isEmpty())
    }

    @Test fun damagedLineIsSkipped() {
        val dir = tmp.newFolder()
        EventJournal(dir).append(now, Event.PROCESSED, 5)
        java.io.File(dir, "$now.log").appendText("\u0000\u0000\n17000\n$now UNKNOWN 1\n")
        val log = EventJournal(dir)
        log.load(now + 1)
        log.append(now + 2, Event.PROCESSED, 6)
        assertEquals(2, log.tail(now + 3, false).size)
    }
}
