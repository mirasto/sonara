package com.sonara.app.logic

import com.sonara.app.data.NotifRecord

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
    before: Long,
    matches: (NotifRecord) -> Boolean,
    limit: Int = ARCHIVE_LIMIT,
    page: suspend (before: Long) -> List<NotifRecord>,
): List<NotifRecord> {
    val found = mutableListOf<NotifRecord>()
    var cursor = before
    while (found.size < limit) {
        val rows = page(cursor)
        if (rows.isEmpty()) break
        rows.filterTo(found, matches)
        cursor = rows.last().id
    }
    return found.take(limit)
}
