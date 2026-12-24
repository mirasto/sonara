package com.sonara.app

import com.sonara.app.data.Action
import com.sonara.app.data.VerdictCount
import com.sonara.app.logic.totalsByVerdict
import com.sonara.app.logic.withCount
import org.junit.Assert.assertEquals
import org.junit.Test

class VerdictCountTest {
    private val rows = listOf(
        VerdictCount("a", false, Action.ALLOW, 5),
        VerdictCount("b", false, Action.ALLOW, 2),
        VerdictCount("a", false, Action.BLOCK, 3),
        VerdictCount("a", true, Action.BLOCK, 4),
    )

    @Test fun allSourcesIncludeCalls() =
        assertEquals(mapOf(Action.ALLOW to 7, Action.BLOCK to 7, "" to 14), totalsByVerdict(rows, null))

    @Test fun chosenSourceLeavesOutCallsAndOtherApps() =
        assertEquals(mapOf(Action.ALLOW to 5, Action.BLOCK to 3, "" to 8), totalsByVerdict(rows, setOf("a")))

    @Test fun emptyArchiveHasZeroTotal() = assertEquals(mapOf("" to 0), totalsByVerdict(emptyList(), null))

    @Test fun labelsStayShort() {
        assertEquals("All", withCount("All", null))
        assertEquals("All 0", withCount("All", 0))
        assertEquals("All 999", withCount("All", 999))
        assertEquals("All 999+", withCount("All", 1000))
    }
}
