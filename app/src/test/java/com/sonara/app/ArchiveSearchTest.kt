package com.sonara.app

import com.sonara.app.data.Action
import com.sonara.app.data.NotifRecord
import com.sonara.app.logic.matchesSearch
import com.sonara.app.logic.searchOlder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchiveSearchTest {
    private fun row(id: Long, text: String) =
        NotifRecord(id, "example.shop", "Крамниця", "Доставка", text, id, Action.ALLOW, "ML?")

    /** Mimic the DAO: rows below the cursor, newest first, up to the page size. */
    private fun search(rows: List<NotifRecord>, before: Long, text: String, limit: Int = 1500, size: Int = 1000) =
        runBlocking {
            searchOlder(row(before, ""), { it.matchesSearch(text) }, limit) { cursor ->
                rows.filter { it.id < cursor.id }.sortedByDescending { it.id }.take(size)
            }
        }

    @Test
    fun ignoresCyrillicCaseInEveryField() {
        val row = row(1, "Ваше ЗАМОВЛЕННЯ готове")
        for (text in listOf("замовлення", "КРАМНИЦЯ", "доставка", "Example.Shop")) assertTrue(row.matchesSearch(text))
        assertFalse(row.matchesSearch("рахунок"))
    }

    @Test
    fun findsOldRowsAcrossPagesInOrder() {
        val rows = (1L..5000L).map { row(it, if (it in listOf(3L, 2500L, 4999L)) "Їжак" else "Інше") }
        assertEquals(listOf(2500L, 3L), search(rows, 4000, "їжак").map { it.id })
    }

    @Test
    fun stopsAtTheLimitAndAtTheEnd() {
        val rows = (1L..30L).map { row(it, "код") }
        assertEquals(listOf(30L, 29L, 28L), search(rows, 31, "код", limit = 3, size = 10).map { it.id })
        assertEquals(30, search(rows, 31, "код", size = 10).size)
        assertTrue(search(emptyList(), 31, "код").isEmpty())
    }
}
