package com.sonara.app.logic

import com.sonara.app.data.NotifRecord
import com.sonara.app.data.VerdictCount

/** Rows shown without a search, and the most older matches a search adds to them. */
internal const val ARCHIVE_LIMIT = 1500
internal const val SEARCH_PAGE = 1000

/** SQLite LIKE ignores case only for ASCII, so compare in Kotlin to support Cyrillic. */
internal fun NotifRecord.matchesSearch(search: String): Boolean =
    appLabel.contains(search, true) || title.contains(search, true) ||
        text.contains(search, true) || pkg.contains(search, true)

/**
 * Search rows older than [before], newest first. Read one page at a time
 * so a large archive is never held in memory.
 */
internal suspend fun searchOlder(
    before: NotifRecord,
    matches: (NotifRecord) -> Boolean,
    limit: Int = ARCHIVE_LIMIT,
    page: suspend (before: NotifRecord) -> List<NotifRecord>,
): List<NotifRecord> {
    val found = mutableListOf<NotifRecord>()
    var cursor = before
    while (found.size < limit) {
        val rows = page(cursor)
        if (rows.isEmpty()) break
        rows.filterTo(found, matches)
        cursor = rows.last()
    }
    return found.take(limit)
}

/** Totals by decision; the empty key holds all of them. Null [packages] means any source, otherwise calls are left out. */
internal fun totalsByVerdict(rows: List<VerdictCount>, packages: Set<String>?): Map<String, Int> {
    val visible = rows.filter { packages == null || (!it.isCall && it.pkg in packages) }
    return visible.groupBy { it.verdict }.mapValues { (_, same) -> same.sumOf { it.total } } +
        ("" to visible.sumOf { it.total })
}

/** Appends a count to a filter label. Large numbers are shortened to fit four filters in a row. */
internal fun withCount(label: String, count: Int?): String = when {
    count == null -> label
    count > 999 -> "$label 999+"
    else -> "$label $count"
}
